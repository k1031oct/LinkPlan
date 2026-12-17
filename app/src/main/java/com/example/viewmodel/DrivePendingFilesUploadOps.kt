package com.example.viewmodel

import android.content.Context
import android.net.Uri
import com.example.data.gws.DriveMediaCache
import com.example.data.gws.DriveRemoteMapper
import com.example.data.gws.LinkPlanDriveRepository
import com.example.data.gws.isHttpUnauthorized401
import com.example.model.CreationSaveStatus
import com.example.model.DriveCreationBoardState
import com.example.model.DriveDomainLogic
import com.example.model.FolderCreateAttribute
import com.example.model.NoteItem
import com.example.model.PdfCreationLogic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Handles batch pending-file uploads (scanned PDFs, photos, local PDFs, generic files)
 * with non-destructive duplicate checks for [DriveCreationBoardExecutor].
 */
internal object DrivePendingFilesUploadOps {

    suspend fun execute(
        currentUserId: String,
        driveRepository: LinkPlanDriveRepository,
        appContext: Context,
        accessToken: String,
        state: DriveCreationBoardState,
        targetFolderId: String
    ): DriveCreationBoardExecutor.ExecutionOutcome {
        if (state.pendingFiles.isEmpty()) {
            return DriveCreationBoardExecutor.ExecutionOutcome(
                nextState = state.copy(
                    isBusy = false,
                    errorMessage = "保存するファイルが選択されていません。"
                )
            )
        }

        val updatedItems = state.pendingFiles.toMutableList()
        val created = mutableListOf<NoteItem>()
        var authExpired: String? = null
        val singleItemMode = updatedItems.size == 1 && state.editableOutputName.isNotBlank()

        for (i in updatedItems.indices) {
            val item = updatedItems[i]
            if (item.status == CreationSaveStatus.SUCCEEDED) continue
            val rawName = if (singleItemMode) state.editableOutputName else item.editableName
            val cleanName = if (state.selectedAttribute == FolderCreateAttribute.PDF) {
                PdfCreationLogic.normalizePdfFileName(rawName, "document")
            } else {
                DriveDomainLogic.sanitizeDisplayFileName(rawName, "file", "")
            }
            val allowSame = item.allowSameNameConfirmed || (singleItemMode && state.allowOutputSameNameConfirmed)
            if (!allowSame) {
                val dupRes = driveRepository.findDuplicateNamesInFolder(accessToken, targetFolderId, cleanName)
                if (dupRes.isFailure) {
                    val err = dupRes.exceptionOrNull()!!
                    if (isHttpUnauthorized401(err)) authExpired = DriveRemoteMapper.friendlyDriveError(err, "")
                    updatedItems[i] = item.copy(
                        status = CreationSaveStatus.FAILED,
                        errorMessage = DriveRemoteMapper.friendlyDriveError(err, "重複確認に失敗しました。")
                    )
                    continue
                }
                val existing = dupRes.getOrDefault(emptyList())
                if (existing.any { it.equals(cleanName, ignoreCase = true) }) {
                    val suggestion = DriveDomainLogic.suggestUniqueFileName(cleanName, existing)
                    updatedItems[i] = item.copy(
                        editableName = cleanName,
                        status = CreationSaveStatus.DUPLICATE_CONFLICT,
                        duplicateSuggestion = suggestion,
                        errorMessage = "同名ファイルが存在します（上書きしません）。"
                    )
                    continue
                }
            }

            val bytes = try {
                withContext(Dispatchers.IO) {
                    DriveMediaCache.readBytesFromUri(appContext, Uri.parse(item.localUriString))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updatedItems[i] = item.copy(
                    status = CreationSaveStatus.FAILED,
                    errorMessage = e.localizedMessage ?: "端末ファイルを読み込めませんでした。"
                )
                continue
            }

            driveRepository.uploadManagedBinaryFile(
                userId = currentUserId,
                accessToken = accessToken,
                parentFolderId = targetFolderId,
                fileName = cleanName,
                mimeType = item.mimeType,
                bytes = bytes,
                uploadId = item.id
            ).fold(
                onSuccess = { saved ->
                    created += saved
                    updatedItems[i] = item.copy(
                        editableName = saved.title,
                        duplicateSuggestion = null,
                        status = CreationSaveStatus.SUCCEEDED,
                        errorMessage = null
                    )
                },
                onFailure = { err ->
                    if (isHttpUnauthorized401(err)) authExpired = DriveRemoteMapper.friendlyDriveError(err, "")
                    updatedItems[i] = item.copy(
                        status = CreationSaveStatus.FAILED,
                        errorMessage = DriveRemoteMapper.friendlyDriveError(err, "アップロードに失敗しました。")
                    )
                }
            )
        }

        val allOk = updatedItems.isNotEmpty() && updatedItems.all { it.status == CreationSaveStatus.SUCCEEDED }
        val firstErr = updatedItems.firstOrNull { !it.errorMessage.isNullOrBlank() }?.errorMessage
        val singleSuggestion = if (updatedItems.size == 1) updatedItems.first().duplicateSuggestion else null
        return DriveCreationBoardExecutor.ExecutionOutcome(
            nextState = state.copy(
                isBusy = false,
                pendingFiles = updatedItems,
                outputDuplicateSuggestion = singleSuggestion,
                completedSuccessfully = allOk,
                errorMessage = if (allOk) null else firstErr,
                statusMessage = if (allOk) "${created.size}件を「${state.targetFolderPath}」へ保存しました" else null
            ),
            createdNotes = created,
            authExpiredMessage = authExpired
        )
    }
}

package com.example.viewmodel

import android.content.Context
import com.example.data.gws.DriveNoteBodyManager
import com.example.data.gws.DriveRemoteMapper
import com.example.data.gws.LinkPlanDriveRepository
import com.example.data.gws.NoteBodyLoadState
import com.example.data.gws.isHttpUnauthorized401
import com.example.data.pdf.AndroidPdfGenerator
import com.example.model.DriveCreationBoardState
import com.example.model.DriveDomainLogic
import com.example.model.FolderCreateAttribute
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.PdfCreateMethod
import com.example.model.PdfCreationLogic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Executes generated PDF uploads (Photos-to-PDF, Memo-to-PDF) and delegates pending-file
 * uploads to [DrivePendingFilesUploadOps] strictly into the selected LinkPlan Drive folder.
 */
class DriveCreationBoardExecutor(
    private val currentUserId: String,
    private val driveRepository: LinkPlanDriveRepository,
    private val noteBodyManager: DriveNoteBodyManager
) {
    data class ExecutionOutcome(
        val nextState: DriveCreationBoardState,
        val createdNotes: List<NoteItem> = emptyList(),
        val authExpiredMessage: String? = null
    )

    suspend fun execute(
        appContext: Context,
        accessToken: String,
        initialState: DriveCreationBoardState,
        allNotes: List<NoteItem>,
        cachedBodyState: NoteBodyLoadState
    ): ExecutionOutcome {
        val targetFolderId = initialState.targetFolderId.trim()
        if (targetFolderId.isEmpty()) {
            return ExecutionOutcome(
                nextState = initialState.copy(
                    isBusy = false,
                    errorMessage = "保存先LinkPlanフォルダが準備できていません。フォルダを再確認してください。"
                )
            )
        }

        if (initialState.selectedAttribute == FolderCreateAttribute.PDF &&
            (initialState.pdfMethod == PdfCreateMethod.PHOTOS_TO_PDF ||
                initialState.pdfMethod == PdfCreateMethod.MEMO_TO_PDF)
        ) {
            return executeGeneratedPdfUpload(
                appContext = appContext,
                accessToken = accessToken,
                state = initialState,
                targetFolderId = targetFolderId,
                allNotes = allNotes,
                cachedBodyState = cachedBodyState
            )
        }

        return DrivePendingFilesUploadOps.execute(
            currentUserId = currentUserId,
            driveRepository = driveRepository,
            appContext = appContext,
            accessToken = accessToken,
            state = initialState,
            targetFolderId = targetFolderId
        )
    }

    private suspend fun executeGeneratedPdfUpload(
        appContext: Context,
        accessToken: String,
        state: DriveCreationBoardState,
        targetFolderId: String,
        allNotes: List<NoteItem>,
        cachedBodyState: NoteBodyLoadState
    ): ExecutionOutcome {
        val pdfFileName = PdfCreationLogic.normalizePdfFileName(
            state.editableOutputName,
            if (state.pdfMethod == PdfCreateMethod.PHOTOS_TO_PDF) "photos" else "memo"
        )
        if (!state.allowOutputSameNameConfirmed) {
            val dupRes = driveRepository.findDuplicateNamesInFolder(accessToken, targetFolderId, pdfFileName)
            if (dupRes.isFailure) {
                val err = dupRes.exceptionOrNull()!!
                return failureOutcome(state, err, "保存先の重複確認に失敗しました。")
            }
            val existing = dupRes.getOrDefault(emptyList())
            if (existing.any { it.equals(pdfFileName, ignoreCase = true) }) {
                val suggested = DriveDomainLogic.suggestUniqueFileName(pdfFileName, existing)
                return ExecutionOutcome(
                    nextState = state.copy(
                        isBusy = false,
                        editableOutputName = pdfFileName,
                        outputDuplicateSuggestion = suggested,
                        errorMessage = "同じ名前のPDF「$pdfFileName」がすでに存在します（上書きしません）。提案名へ変更するか「同名で別ファイル作成」を選んでください。"
                    )
                )
            }
        }

        val exportDir = File(appContext.cacheDir, "pdf_exports").apply { mkdirs() }
        val tempOutFile = File(exportDir, "gen_${UUID.randomUUID()}.pdf")
        try {
            val generatedRes = when (state.pdfMethod) {
                PdfCreateMethod.PHOTOS_TO_PDF -> AndroidPdfGenerator.generatePdfFromPhotos(
                    context = appContext,
                    pages = state.photoPdfPages,
                    outputFile = tempOutFile
                )
                PdfCreateMethod.MEMO_TO_PDF -> {
                    val memo = allNotes.firstOrNull { it.id == state.selectedMemoNoteId }
                        ?: return ExecutionOutcome(
                            nextState = state.copy(
                                isBusy = false,
                                errorMessage = "変換対象のドキュメント・Markdownが見つかりません。"
                            )
                        )
                    val loadedBody = when {
                        cachedBodyState is NoteBodyLoadState.Loaded && cachedBodyState.noteId == memo.id -> {
                            cachedBodyState.body
                        }
                        else -> {
                            when (val res = noteBodyManager.loadNoteBodyFromDrive(currentUserId, accessToken, memo)) {
                                is NoteBodyLoadState.Loaded -> res.body
                                is NoteBodyLoadState.FailedLocked -> return ExecutionOutcome(
                                    nextState = state.copy(
                                        isBusy = false,
                                        errorMessage = res.reason
                                    ),
                                    authExpiredMessage = if (res.isAuthExpired) res.reason else null
                                )
                                else -> return ExecutionOutcome(
                                    nextState = state.copy(
                                        isBusy = false,
                                        errorMessage = "メモ本文を読み込めませんでした。"
                                    )
                                )
                            }
                        }
                    }
                    AndroidPdfGenerator.generatePdfFromNote(
                        title = memo.title,
                        format = memo.noteFormat,
                        loadedBody = loadedBody,
                        outputFile = tempOutFile
                    )
                }
                else -> Result.failure(IllegalStateException("不明なPDF作成方式です。"))
            }

            if (generatedRes.isFailure) {
                return ExecutionOutcome(
                    nextState = state.copy(
                        isBusy = false,
                        errorMessage = generatedRes.exceptionOrNull()?.localizedMessage ?: "PDFの生成に失敗しました。"
                    )
                )
            }

            val bytes = withContext(Dispatchers.IO) { tempOutFile.readBytes() }
            val uploadId = "pdf_${UUID.randomUUID()}"
            return driveRepository.uploadManagedBinaryFile(
                userId = currentUserId,
                accessToken = accessToken,
                parentFolderId = targetFolderId,
                fileName = pdfFileName,
                mimeType = NoteFormat.PDF_MIME,
                bytes = bytes,
                uploadId = uploadId
            ).fold(
                onSuccess = { saved ->
                    ExecutionOutcome(
                        nextState = state.copy(
                            isBusy = false,
                            editableOutputName = saved.title,
                            outputDuplicateSuggestion = null,
                            completedSuccessfully = true,
                            errorMessage = null,
                            statusMessage = "PDF「${saved.title}」を「${state.targetFolderPath}」へ保存しました"
                        ),
                        createdNotes = listOf(saved)
                    )
                },
                onFailure = { err ->
                    failureOutcome(state, err, "PDFのDrive保存に失敗しました。")
                }
            )
        } finally {
            runCatching { if (tempOutFile.exists()) tempOutFile.delete() }
        }
    }

    private fun failureOutcome(
        state: DriveCreationBoardState,
        error: Throwable,
        fallback: String
    ): ExecutionOutcome {
        val msg = DriveRemoteMapper.friendlyDriveError(error, fallback)
        return ExecutionOutcome(
            nextState = state.copy(isBusy = false, errorMessage = msg),
            authExpiredMessage = if (isHttpUnauthorized401(error)) msg else null
        )
    }
}

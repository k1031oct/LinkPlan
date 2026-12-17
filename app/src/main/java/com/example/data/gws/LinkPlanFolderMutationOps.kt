package com.example.data.gws

import com.example.model.DriveDomainLogic
import com.example.model.DriveEntryKind
import com.example.model.DriveFolderTreeLogic
import com.example.model.DriveMetaCodec
import com.example.model.FolderMoveCheck
import com.example.model.FolderValidationResult
import com.example.model.NoteFormat
import com.example.model.NoteItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Handles subfolder creation, entry rename, and hierarchy-safe move operations
 * for [LinkPlanDriveRepository].
 */
internal object LinkPlanFolderMutationOps {

    suspend fun createSubfolder(
        repo: LinkPlanDriveRepository,
        userId: String,
        accessToken: String,
        parentFolderId: String,
        rawName: String,
        siblingFolderNames: Collection<String>
    ): Result<NoteItem> = withContext(Dispatchers.IO) {
        try {
            val validation = DriveFolderTreeLogic.validateFolderName(rawName, siblingFolderNames)
            if (validation is FolderValidationResult.Invalid) {
                throw IllegalArgumentException(validation.message)
            }
            val cleanName = (validation as FolderValidationResult.Valid).normalizedName
            val created = repo.driveApi.createMetadataFile(
                authHeader = repo.bearer(accessToken),
                metadata = GwsDriveFileDto(
                    name = cleanName,
                    mimeType = NoteFormat.GOOGLE_FOLDER_MIME,
                    parents = listOf(parentFolderId),
                    appProperties = mapOf(
                        DriveFolderTreeLogic.APP_PROP_ROLE to DriveFolderTreeLogic.ROLE_FOLDER,
                        DriveFolderTreeLogic.APP_PROP_SCHEMA to "2"
                    )
                )
            )
            val note = DriveRemoteMapper.toDriveNoteItem(
                userId = userId,
                dto = created,
                kind = DriveEntryKind.FOLDER,
                parentFolderId = parentFolderId
            ) ?: throw IllegalStateException("フォルダ情報を取得できませんでした。")
            repo.workspaceRepository.saveNote(userId, note, createWithExplicitId = true).getOrThrow()
            Result.success(note)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun renameEntry(
        repo: LinkPlanDriveRepository,
        userId: String,
        accessToken: String,
        note: NoteItem,
        rawNewName: String,
        siblingFolderNames: Collection<String>
    ): Result<NoteItem> = withContext(Dispatchers.IO) {
        try {
            val meta = note.v2Meta ?: throw IllegalStateException("対象データが見つかりません。")
            val fileId = note.gwsFileId?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("DriveファイルIDが未設定です。")
            val cleanName = if (meta.kind == DriveEntryKind.FOLDER) {
                when (val v = DriveFolderTreeLogic.validateFolderName(rawNewName, siblingFolderNames, note.title)) {
                    is FolderValidationResult.Invalid -> throw IllegalArgumentException(v.message)
                    is FolderValidationResult.Valid -> v.normalizedName
                }
            } else {
                DriveDomainLogic.sanitizeDisplayFileName(rawNewName, "file", "").take(180)
            }
            val updatedDto = repo.driveApi.updateFileMetadata(
                authHeader = repo.bearer(accessToken),
                fileId = fileId,
                metadata = GwsDriveFileDto(name = cleanName)
            )
            val updatedNote = note.copy(
                title = (updatedDto.name ?: cleanName).take(200),
                gwsWebViewLink = updatedDto.webViewLink ?: note.gwsWebViewLink
            )
            repo.workspaceRepository.saveNote(userId, updatedNote).getOrThrow()
            Result.success(updatedNote)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun moveEntry(
        repo: LinkPlanDriveRepository,
        userId: String,
        accessToken: String,
        note: NoteItem,
        targetParentFolderId: String,
        rootFolderId: String,
        allNotes: List<NoteItem>
    ): Result<NoteItem> = withContext(Dispatchers.IO) {
        try {
            val meta = note.v2Meta ?: throw IllegalStateException("対象データが見つかりません。")
            val fileId = note.gwsFileId?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("DriveファイルIDが未設定です。")
            val foldersById = DriveFolderTreeLogic.buildFoldersById(allNotes)
            val check = if (meta.kind == DriveEntryKind.FOLDER) {
                DriveFolderTreeLogic.canMoveFolder(fileId, targetParentFolderId, rootFolderId, foldersById)
            } else {
                DriveFolderTreeLogic.canMoveFile(note, targetParentFolderId, rootFolderId, foldersById)
            }
            if (check is FolderMoveCheck.Rejected) {
                throw IllegalArgumentException(check.reason)
            }
            val oldParent = meta.parentFolderId?.takeIf { it.isNotBlank() && it != targetParentFolderId }
            val updatedDto = repo.driveApi.updateFileMetadata(
                authHeader = repo.bearer(accessToken),
                fileId = fileId,
                addParents = targetParentFolderId,
                removeParents = oldParent,
                metadata = GwsDriveFileDto()
            )
            val updatedMeta = meta.copy(
                parentFolderId = targetParentFolderId,
                modifiedEpochMillis = updatedDto.modifiedTime?.let { GwsDateParsing.parseIsoDateTime(it) }
                    ?: System.currentTimeMillis()
            )
            val updatedNote = note.copy(content = DriveMetaCodec.encode(updatedMeta))
            repo.workspaceRepository.saveNote(userId, updatedNote).getOrThrow()
            Result.success(updatedNote)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

package com.example.data.gws

import com.example.model.DriveAccessState
import com.example.model.DriveDomainLogic
import com.example.model.DriveEntryKind
import com.example.model.DriveFolderTreeLogic
import com.example.model.EntityLink
import com.example.model.EntityType
import com.example.model.NoteItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * File transfer, duplicate-name lookup, and trash/tombstone reference cleanup
 * operations for [LinkPlanDriveRepository].
 */
internal object LinkPlanDriveTransferOps {

    suspend fun trashEntry(
        repo: LinkPlanDriveRepository,
        userId: String,
        accessToken: String?,
        note: NoteItem,
        allNotes: List<NoteItem>,
        allLinks: List<EntityLink>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val meta = note.v2Meta ?: return@withContext Result.success(Unit)
            val fileId = note.gwsFileId?.takeIf { it.isNotBlank() }
            if (meta.kind == DriveEntryKind.IMPORTED_FILE) {
                // Never trash user-owned external Drive files; remove reference only
                val hasLinks = allLinks.any { it.connects(EntityType.NOTE, note.id) }
                if (hasLinks) {
                    DriveRemoteMapper.markNoteAccessState(note, DriveAccessState.TRASHED)?.let { updated ->
                        repo.workspaceRepository.saveNote(userId, updated).getOrThrow()
                    }
                } else {
                    repo.workspaceRepository.deleteNote(userId, note.id).getOrThrow()
                }
                return@withContext Result.success(Unit)
            }

            if (meta.kind == DriveEntryKind.FOLDER && fileId != null) {
                if (!accessToken.isNullOrBlank()) {
                    try {
                        repo.driveApi.updateFileMetadata(
                            repo.bearer(accessToken),
                            fileId,
                            metadata = GwsDriveFileDto(trashed = true)
                        )
                    } catch (e: Exception) {
                        if (!DriveRemoteMapper.isNotFoundOrGone(e)) throw e
                    }
                }
                val subtree = DriveFolderTreeLogic.collectSubtree(fileId, allNotes, allLinks)
                val upserts = mutableListOf<Pair<NoteItem, Boolean>>()
                val deleteIds = mutableListOf<String>()
                subtree.fileNotes.forEach { childFile ->
                    if (allLinks.any { it.connects(EntityType.NOTE, childFile.id) }) {
                        DriveRemoteMapper.markNoteAccessState(childFile, DriveAccessState.TRASHED)?.let { updated ->
                            upserts += (updated to false)
                        }
                    } else {
                        deleteIds += childFile.id
                    }
                }
                subtree.folderNotes.forEach { f -> deleteIds += f.id }
                repo.workspaceRepository.applyNotesDiffBatch(userId, upserts, deleteIds).getOrThrow()
                return@withContext Result.success(Unit)
            }

            if (fileId != null && !accessToken.isNullOrBlank()) {
                try {
                    repo.driveApi.updateFileMetadata(
                        repo.bearer(accessToken),
                        fileId,
                        metadata = GwsDriveFileDto(trashed = true)
                    )
                } catch (e: Exception) {
                    if (!DriveRemoteMapper.isNotFoundOrGone(e)) throw e
                }
            }
            val hasLinks = allLinks.any { it.connects(EntityType.NOTE, note.id) }
            if (hasLinks) {
                DriveRemoteMapper.markNoteAccessState(note, DriveAccessState.TRASHED)?.let { updated ->
                    repo.workspaceRepository.saveNote(userId, updated).getOrThrow()
                }
            } else {
                repo.workspaceRepository.deleteNote(userId, note.id).getOrThrow()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun findDuplicateNamesInFolder(
        repo: LinkPlanDriveRepository,
        accessToken: String,
        parentFolderId: String,
        fileName: String
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        try {
            val auth = repo.bearer(accessToken)
            val exactResp = repo.driveApi.listFiles(
                authHeader = auth,
                query = DriveDomainLogic.buildDuplicateNameCheckQuery(parentFolderId, fileName),
                pageSize = 10
            )
            val exactMatches = exactResp.files.orEmpty().mapNotNull { it.name }
            if (exactMatches.isEmpty()) return@withContext Result.success(emptyList())
            val siblingsResp = runCatching {
                repo.driveApi.listFiles(
                    authHeader = auth,
                    query = DriveDomainLogic.buildFolderChildrenQuery(parentFolderId),
                    pageSize = 100
                )
            }.getOrNull()
            Result.success((exactMatches + siblingsResp?.files.orEmpty().mapNotNull { it.name }).distinct())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadManagedBinaryFile(
        repo: LinkPlanDriveRepository,
        userId: String,
        accessToken: String,
        parentFolderId: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        uploadId: String
    ): Result<NoteItem> = withContext(Dispatchers.IO) {
        try {
            val auth = repo.bearer(accessToken)
            val reusedDto = if (uploadId.isNotBlank()) {
                runCatching {
                    repo.driveApi.listFiles(
                        authHeader = auth,
                        query = DriveDomainLogic.buildUploadIdempotencyQuery(uploadId),
                        pageSize = 5
                    ).files.orEmpty().firstOrNull { it.trashed != true && !it.id.isNullOrBlank() }
                }.getOrNull()
            } else {
                null
            }
            val savedDto = reusedDto ?: run {
                val metadataJson = GwsApiFactory.encodeDriveMetadataJson(
                    GwsDriveFileDto(
                        name = fileName,
                        mimeType = mimeType,
                        parents = listOf(parentFolderId),
                        appProperties = buildMap {
                            put(DriveFolderTreeLogic.APP_PROP_ROLE, DriveFolderTreeLogic.ROLE_FILE)
                            put(DriveFolderTreeLogic.APP_PROP_SCHEMA, "2")
                            if (uploadId.isNotBlank()) put("linkplanUploadId", uploadId)
                        }
                    )
                )
                val multipart = GwsApiFactory.buildDriveMultipartRelatedBody(metadataJson, mimeType, bytes)
                repo.driveApi.createMultipartFile(authHeader = auth, body = multipart)
            }
            val note = DriveRemoteMapper.toDriveNoteItem(
                userId = userId,
                dto = savedDto,
                kind = DriveEntryKind.MANAGED_FILE,
                parentFolderId = parentFolderId
            ) ?: throw IllegalStateException("保存後のファイル情報を取得できませんでした。")
            repo.workspaceRepository.saveNote(userId, note, createWithExplicitId = true).getOrThrow()
            Result.success(note)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

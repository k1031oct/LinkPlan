package com.example.data.gws

import com.example.model.DriveAccessState
import com.example.model.DriveDomainLogic
import com.example.model.DriveEntryKind
import com.example.model.DriveFolderTreeLogic
import com.example.model.EntityLink
import com.example.model.EntityType
import com.example.model.NoteFormat
import com.example.model.NoteItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.File

data class PickerImportSummary(
    val importedNotes: List<NoteItem>,
    val skippedFolders: Int = 0,
    val failedCount: Int = 0
)

/**
 * File transfer, trash/tombstone reference cleanup, Picker reference import,
 * scoped search ID lookup, and preview media cache operations for [LinkPlanDriveRepository].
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
                    repo.workspaceRepository.saveNote(
                        userId,
                        DriveRemoteMapper.markNoteAccessState(note, DriveAccessState.TRASHED)
                    ).getOrThrow()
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
                        upserts += (DriveRemoteMapper.markNoteAccessState(childFile, DriveAccessState.TRASHED) to false)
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
                repo.workspaceRepository.saveNote(
                    userId,
                    DriveRemoteMapper.markNoteAccessState(note, DriveAccessState.TRASHED)
                ).getOrThrow()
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

    suspend fun importPickedFiles(
        repo: LinkPlanDriveRepository,
        userId: String,
        accessToken: String,
        fileIds: List<String>,
        existingNotes: List<NoteItem>
    ): Result<PickerImportSummary> = withContext(Dispatchers.IO) {
        try {
            val auth = repo.bearer(accessToken)
            val existingByFileId = existingNotes
                .filter { !it.gwsFileId.isNullOrBlank() && it.isV2DriveEntry }
                .associateBy { it.gwsFileId!! }
            val imported = mutableListOf<NoteItem>()
            val upserts = mutableListOf<Pair<NoteItem, Boolean>>()
            var skippedFolders = 0
            var failed = 0

            for (rawId in fileIds.distinct()) {
                val fileId = rawId.trim()
                if (fileId.isEmpty()) continue
                val dto = try {
                    repo.driveApi.getFileMetadata(authHeader = auth, fileId = fileId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed++
                    continue
                }
                if (dto.mimeType == NoteFormat.GOOGLE_FOLDER_MIME) {
                    skippedFolders++
                    continue
                }
                val existing = existingByFileId[fileId]
                val preserveManaged = existing?.v2Meta?.kind == DriveEntryKind.MANAGED_FILE
                val targetKind = if (preserveManaged) DriveEntryKind.MANAGED_FILE else DriveEntryKind.IMPORTED_FILE
                val targetParent = if (preserveManaged) existing?.v2Meta?.parentFolderId else null
                val note = DriveRemoteMapper.toDriveNoteItem(
                    userId = userId,
                    dto = dto,
                    kind = targetKind,
                    parentFolderId = targetParent,
                    existing = existing
                ) ?: continue
                imported += note
                upserts += (note to (existing == null))
            }

            if (upserts.isNotEmpty()) {
                repo.workspaceRepository.applyNotesDiffBatch(userId, upserts, emptyList()).getOrThrow()
            }
            Result.success(PickerImportSummary(imported, skippedFolders, failed))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun queryScopedFullTextIds(
        repo: LinkPlanDriveRepository,
        accessToken: String,
        query: String,
        knownFileIds: Set<String>
    ): Result<Set<String>> = withContext(Dispatchers.IO) {
        if (query.isBlank() || knownFileIds.isEmpty()) return@withContext Result.success(emptySet())
        try {
            val resp = repo.driveApi.listFiles(
                authHeader = repo.bearer(accessToken),
                query = DriveDomainLogic.buildScopedFullTextSearchQuery(query),
                pageSize = 50
            )
            val matched = resp.files.orEmpty()
                .mapNotNull { it.id?.trim() }
                .filter { it in knownFileIds }
                .toSet()
            Result.success(matched)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun inspectOrDownloadMediaForPreview(
        repo: LinkPlanDriveRepository,
        userId: String,
        accessToken: String,
        note: NoteItem?,
        fileId: String,
        mimeType: String,
        targetFile: File
    ): Result<File?> = withContext(Dispatchers.IO) {
        try {
            val auth = repo.bearer(accessToken)
            val meta = try {
                repo.driveApi.getFileMetadata(authHeader = auth, fileId = fileId)
            } catch (e: HttpException) {
                DriveRemoteMapper.classifyHttpAccessState(e)?.let { state ->
                    if (note != null) {
                        repo.workspaceRepository.saveNote(userId, DriveRemoteMapper.markNoteAccessState(note, state))
                    }
                    throw DriveFileAccessException(
                        isMissingOrForbidden = true,
                        message = if (state == DriveAccessState.FORBIDDEN) {
                            "このファイルへのアクセス権限がありません。"
                        } else {
                            "このファイルはDrive上で削除されたか見つかりません。"
                        }
                    )
                }
                throw e
            }
            if (meta.trashed == true) {
                if (note != null) {
                    repo.workspaceRepository.saveNote(userId, DriveRemoteMapper.markNoteAccessState(note, DriveAccessState.TRASHED))
                }
                throw DriveFileAccessException(true, "このファイルはGoogleドライブのゴミ箱に移動されています。")
            }
            val effectiveMime = meta.mimeType ?: mimeType
            val format = NoteFormat.fromMimeType(effectiveMime, meta.name ?: targetFile.name)
            if (effectiveMime.startsWith("application/vnd.google-apps.") || format == NoteFormat.FILE) {
                return@withContext Result.success(null)
            }
            val modifiedMs = meta.modifiedTime?.let { GwsDateParsing.parseIsoDateTime(it) } ?: 0L
            if (targetFile.exists() && targetFile.length() > 0L && (modifiedMs == 0L || targetFile.lastModified() >= modifiedMs)) {
                return@withContext Result.success(targetFile)
            }
            val body = repo.driveApi.downloadFileMedia(authHeader = auth, fileId = fileId)
            targetFile.parentFile?.mkdirs()
            val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
            body.byteStream().use { input -> tempFile.outputStream().use { output -> input.copyTo(output) } }
            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            if (modifiedMs > 0L) targetFile.setLastModified(modifiedMs)
            Result.success(targetFile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

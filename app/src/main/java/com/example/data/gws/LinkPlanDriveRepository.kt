package com.example.data.gws

import com.example.data.NoteMetadataPersistence
import com.example.model.DriveAccessState
import com.example.model.DriveDomainLogic
import com.example.model.DriveEntryKind
import com.example.model.DriveFolderTreeLogic
import com.example.model.DriveMetaCodec
import com.example.model.EntityLink
import com.example.model.EntityType
import com.example.model.FolderMoveCheck
import com.example.model.FolderValidationResult
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.RootFolderStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.File

/**
 * Google Drive repository scoped strictly to `https://www.googleapis.com/auth/drive.file`:
 * - Manages the app-owned `LinkPlan` root folder and real Drive subfolders.
 * - Delegates binary uploads, Picker reference imports, and media previews to [LinkPlanDriveTransferOps].
 * - Never writes file or note bodies to Firestore (metadata `[[lp:drv2:...]]` only).
 */
class LinkPlanDriveRepository(
    internal val workspaceRepository: NoteMetadataPersistence,
    private val rootFolderStore: LinkPlanRootFolderStore,
    internal val driveApi: GoogleDriveApi = GwsApiFactory.driveApi
) {
    internal fun bearer(token: String) = GwsApiFactory.bearer(token)

    suspend fun ensureOrVerifyRootFolder(
        userId: String,
        accessToken: String
    ): RootFolderStatus = withContext(Dispatchers.IO) {
        val auth = bearer(accessToken)
        val storedId = rootFolderStore.getRootFolderId(userId)
        if (!storedId.isNullOrBlank()) {
            return@withContext try {
                val meta = driveApi.getFileMetadata(authHeader = auth, fileId = storedId)
                if (meta.trashed == true || meta.mimeType != NoteFormat.GOOGLE_FOLDER_MIME) {
                    RootFolderStatus.MissingNeedsRecovery(
                        previousRootFolderId = storedId,
                        reason = if (meta.trashed == true) {
                            "LinkPlanフォルダがGoogleドライブのゴミ箱にあります。"
                        } else {
                            "保存済みのLinkPlanフォルダが見つかりません。"
                        }
                    )
                } else {
                    RootFolderStatus.Ready(
                        rootFolderId = storedId,
                        rootName = meta.name?.trim()?.takeIf { it.isNotEmpty() }
                            ?: DriveFolderTreeLogic.LINKPLAN_ROOT_FOLDER_NAME
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                when (e.code()) {
                    401 -> RootFolderStatus.AuthExpired("Googleアカウントの認証期限が切れました。再連携してください。")
                    403, 404 -> RootFolderStatus.MissingNeedsRecovery(
                        previousRootFolderId = storedId,
                        reason = "LinkPlanフォルダが削除またはアクセス不可になりました。"
                    )
                    else -> RootFolderStatus.OfflineOrError("Driveフォルダを確認できませんでした（HTTP ${e.code()}）。")
                }
            } catch (e: Exception) {
                RootFolderStatus.OfflineOrError(
                    DriveRemoteMapper.friendlyDriveError(e, "Driveフォルダを確認できませんでした。")
                )
            }
        }

        // First setup on this device: search existing app-owned root via appProperties before creating
        try {
            val foundResp = driveApi.listFiles(
                authHeader = auth,
                query = DriveDomainLogic.buildRootFolderDiscoveryQuery(),
                pageSize = 5
            )
            val existing = foundResp.files.orEmpty().firstOrNull {
                it.trashed != true && it.mimeType == NoteFormat.GOOGLE_FOLDER_MIME && !it.id.isNullOrBlank()
            }
            if (existing != null) {
                val resolvedId = existing.id!!
                rootFolderStore.setRootFolderId(userId, resolvedId)
                return@withContext RootFolderStatus.Ready(
                    rootFolderId = resolvedId,
                    rootName = existing.name ?: DriveFolderTreeLogic.LINKPLAN_ROOT_FOLDER_NAME
                )
            }
            val created = createRootFolderOnDrive(auth)
            rootFolderStore.setRootFolderId(userId, created.rootFolderId)
            created
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            when (e.code()) {
                401, 403 -> RootFolderStatus.AuthExpired("Googleドライブへのアクセス権限を確認・再連携してください。")
                else -> RootFolderStatus.OfflineOrError("LinkPlanフォルダの準備に失敗しました（HTTP ${e.code()}）。")
            }
        } catch (e: Exception) {
            RootFolderStatus.OfflineOrError(
                DriveRemoteMapper.friendlyDriveError(e, "LinkPlanフォルダの準備に失敗しました。")
            )
        }
    }

    suspend fun recreateRootFolderForRecovery(
        userId: String,
        accessToken: String
    ): Result<RootFolderStatus.Ready> = withContext(Dispatchers.IO) {
        try {
            val created = createRootFolderOnDrive(bearer(accessToken))
            rootFolderStore.setRootFolderId(userId, created.rootFolderId)
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun createRootFolderOnDrive(auth: String): RootFolderStatus.Ready {
        val created = driveApi.createMetadataFile(
            authHeader = auth,
            metadata = GwsDriveFileDto(
                name = DriveFolderTreeLogic.LINKPLAN_ROOT_FOLDER_NAME,
                mimeType = NoteFormat.GOOGLE_FOLDER_MIME,
                appProperties = mapOf(
                    DriveFolderTreeLogic.APP_PROP_ROLE to DriveFolderTreeLogic.ROLE_ROOT,
                    DriveFolderTreeLogic.APP_PROP_SCHEMA to "2"
                )
            )
        )
        val newId = created.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw DriveFolderAccessException("LinkPlanルートフォルダの作成結果が不正です。")
        return RootFolderStatus.Ready(
            rootFolderId = newId,
            rootName = created.name ?: DriveFolderTreeLogic.LINKPLAN_ROOT_FOLDER_NAME
        )
    }

    suspend fun refreshFolderChildren(
        userId: String,
        accessToken: String,
        folderId: String,
        existingNotes: List<NoteItem>,
        existingLinks: List<EntityLink>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val existingByFileId = existingNotes
                .filter { !it.gwsFileId.isNullOrBlank() && it.isV2DriveEntry }
                .associateBy { it.gwsFileId!! }

            val remoteChildren = mutableListOf<GwsDriveFileDto>()
            var pageToken: String? = null
            var pages = 0
            do {
                val resp = driveApi.listFiles(
                    authHeader = auth,
                    query = DriveDomainLogic.buildFolderChildrenQuery(folderId),
                    pageSize = 100,
                    pageToken = pageToken
                )
                remoteChildren += resp.files.orEmpty()
                pageToken = resp.nextPageToken?.takeIf { it.isNotBlank() }
                pages++
            } while (pageToken != null && pages < 5)

            val upserts = mutableListOf<Pair<NoteItem, Boolean>>()
            val seenIds = HashSet<String>()

            for (dto in remoteChildren) {
                val fid = dto.id?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                if (dto.trashed == true) continue
                seenIds += fid
                val isFolder = dto.mimeType == NoteFormat.GOOGLE_FOLDER_MIME
                val matched = existingByFileId[fid]
                val mapped = DriveRemoteMapper.toDriveNoteItem(
                    userId = userId,
                    dto = dto,
                    kind = if (isFolder) DriveEntryKind.FOLDER else DriveEntryKind.MANAGED_FILE,
                    parentFolderId = folderId,
                    existing = matched
                ) ?: continue
                val isNew = matched == null
                if (isNew || matched != mapped) {
                    upserts += (mapped to isNew)
                }
            }

            // Reconcile entries previously recorded under this folder that disappeared on Drive
            val deleteIds = mutableListOf<String>()
            for (local in existingNotes) {
                val meta = local.v2Meta ?: continue
                val fid = local.gwsFileId?.takeIf { it.isNotBlank() } ?: continue
                if (meta.parentFolderId != folderId || fid in seenIds) continue
                if (meta.kind == DriveEntryKind.IMPORTED_FILE) continue
                val hasLinks = existingLinks.any { it.connects(EntityType.NOTE, local.id) }
                if (hasLinks) {
                    if (meta.accessState == DriveAccessState.OK) {
                        upserts += (DriveRemoteMapper.markNoteAccessState(local, DriveAccessState.MISSING) to false)
                    }
                } else {
                    deleteIds += local.id
                }
            }

            if (upserts.isNotEmpty() || deleteIds.isNotEmpty()) {
                workspaceRepository.applyNotesDiffBatch(userId, upserts, deleteIds).getOrThrow()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createSubfolder(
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
            val created = driveApi.createMetadataFile(
                authHeader = bearer(accessToken),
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
            workspaceRepository.saveNote(userId, note, createWithExplicitId = true).getOrThrow()
            Result.success(note)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun renameEntry(
        userId: String,
        accessToken: String,
        note: NoteItem,
        rawNewName: String,
        siblingFolderNames: Collection<String> = emptyList()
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
            val updatedDto = driveApi.updateFileMetadata(
                authHeader = bearer(accessToken),
                fileId = fileId,
                metadata = GwsDriveFileDto(name = cleanName)
            )
            val updatedNote = note.copy(
                title = (updatedDto.name ?: cleanName).take(200),
                gwsWebViewLink = updatedDto.webViewLink ?: note.gwsWebViewLink
            )
            workspaceRepository.saveNote(userId, updatedNote).getOrThrow()
            Result.success(updatedNote)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun moveEntry(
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
            val updatedDto = driveApi.updateFileMetadata(
                authHeader = bearer(accessToken),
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
            workspaceRepository.saveNote(userId, updatedNote).getOrThrow()
            Result.success(updatedNote)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun trashEntry(
        userId: String,
        accessToken: String?,
        note: NoteItem,
        allNotes: List<NoteItem>,
        allLinks: List<EntityLink>
    ): Result<Unit> = LinkPlanDriveTransferOps.trashEntry(this, userId, accessToken, note, allNotes, allLinks)

    suspend fun findDuplicateNamesInFolder(
        accessToken: String,
        parentFolderId: String,
        fileName: String
    ): Result<List<String>> = LinkPlanDriveTransferOps.findDuplicateNamesInFolder(this, accessToken, parentFolderId, fileName)

    suspend fun uploadManagedBinaryFile(
        userId: String,
        accessToken: String,
        parentFolderId: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        uploadId: String
    ): Result<NoteItem> = LinkPlanDriveTransferOps.uploadManagedBinaryFile(
        this, userId, accessToken, parentFolderId, fileName, mimeType, bytes, uploadId
    )

    suspend fun importPickedFiles(
        userId: String,
        accessToken: String,
        fileIds: List<String>,
        existingNotes: List<NoteItem>
    ): Result<PickerImportSummary> = LinkPlanDriveTransferOps.importPickedFiles(this, userId, accessToken, fileIds, existingNotes)

    suspend fun queryScopedFullTextIds(
        accessToken: String,
        query: String,
        knownFileIds: Set<String>
    ): Result<Set<String>> = LinkPlanDriveTransferOps.queryScopedFullTextIds(this, accessToken, query, knownFileIds)

    suspend fun inspectOrDownloadMediaForPreview(
        userId: String,
        accessToken: String,
        note: NoteItem?,
        fileId: String,
        mimeType: String,
        targetFile: File
    ): Result<File?> = LinkPlanDriveTransferOps.inspectOrDownloadMediaForPreview(
        this, userId, accessToken, note, fileId, mimeType, targetFile
    )
}

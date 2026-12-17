package com.example.data.gws

import com.example.data.NoteMetadataPersistence
import com.example.model.DriveAccessState
import com.example.model.DriveDomainLogic
import com.example.model.DriveEntryKind
import com.example.model.EntityLink
import com.example.model.EntityType
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.RootFolderStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class FolderRefreshResult(
    val fetchedCount: Int,
    val pagesFetched: Int,
    val isListingComplete: Boolean,
    val warningMessage: String? = null
)

/**
 * Google Drive repository scoped strictly to `https://www.googleapis.com/auth/drive.file`:
 * - Delegates root folder verification/recovery to [LinkPlanRootFolderOps].
 * - Delegates folder create/rename/move to [LinkPlanFolderMutationOps].
 * - Delegates binary uploads and trash cleanup to [LinkPlanDriveTransferOps].
 * - Delegates Picker import, paginated full-text search, and media preview to [LinkPlanDriveQueryAndPreviewOps].
 * - Never writes file or note bodies to Firestore (metadata `[[lp:drv2:...]]` only).
 */
class LinkPlanDriveRepository(
    internal val workspaceRepository: NoteMetadataPersistence,
    internal val rootFolderStore: LinkPlanRootFolderStore,
    internal val driveApi: GoogleDriveApi = GwsApiFactory.driveApi
) {
    internal fun bearer(token: String) = GwsApiFactory.bearer(token)

    suspend fun ensureOrVerifyRootFolder(
        userId: String,
        accessToken: String
    ): RootFolderStatus = LinkPlanRootFolderOps.ensureOrVerifyRootFolder(this, userId, accessToken)

    suspend fun recreateRootFolderForRecovery(
        userId: String,
        accessToken: String
    ): Result<RootFolderStatus.Ready> = LinkPlanRootFolderOps.recreateRootFolderForRecovery(this, userId, accessToken)

    suspend fun refreshFolderChildren(
        userId: String,
        accessToken: String,
        folderId: String,
        existingNotes: List<NoteItem>,
        existingLinks: List<EntityLink>,
        pageSize: Int = DEFAULT_FOLDER_PAGE_SIZE,
        maxPages: Int = DEFAULT_MAX_FOLDER_LIST_PAGES
    ): Result<FolderRefreshResult> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val existingByFileId = existingNotes
                .filter { !it.gwsFileId.isNullOrBlank() && it.isV2DriveEntry }
                .associateBy { it.gwsFileId!! }

            val safePageSize = pageSize.coerceIn(1, 1000)
            val safeMaxPages = maxPages.coerceAtLeast(1)
            val remoteChildren = mutableListOf<GwsDriveFileDto>()
            val seenPageTokens = HashSet<String>()
            var pageToken: String? = null
            var pages = 0
            var listingComplete = false

            while (true) {
                val resp = driveApi.listFiles(
                    authHeader = auth,
                    query = DriveDomainLogic.buildFolderChildrenQuery(folderId),
                    pageSize = safePageSize,
                    pageToken = pageToken
                )
                remoteChildren += resp.files.orEmpty()
                pages++
                val nextToken = resp.nextPageToken?.trim()?.takeIf { it.isNotEmpty() }
                if (nextToken == null) {
                    listingComplete = true
                    break
                }
                if (pages >= safeMaxPages || !seenPageTokens.add(nextToken)) {
                    listingComplete = false
                    break
                }
                pageToken = nextToken
            }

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

            // Only reconcile disappearances (delete or MISSING) when full enumeration is proven.
            val deleteIds = mutableListOf<String>()
            if (listingComplete) {
                for (local in existingNotes) {
                    val meta = local.v2Meta ?: continue
                    val fid = local.gwsFileId?.takeIf { it.isNotBlank() } ?: continue
                    if (meta.parentFolderId != folderId || fid in seenIds) continue
                    if (meta.kind == DriveEntryKind.IMPORTED_FILE) continue
                    val hasLinks = existingLinks.any { it.connects(EntityType.NOTE, local.id) }
                    if (hasLinks) {
                        if (meta.accessState == DriveAccessState.OK) {
                            DriveRemoteMapper.markNoteAccessState(local, DriveAccessState.MISSING)?.let { updated ->
                                upserts += (updated to false)
                            }
                        }
                    } else {
                        deleteIds += local.id
                    }
                }
            }

            if (upserts.isNotEmpty() || deleteIds.isNotEmpty()) {
                workspaceRepository.applyNotesDiffBatch(userId, upserts, deleteIds).getOrThrow()
            }
            Result.success(
                FolderRefreshResult(
                    fetchedCount = seenIds.size,
                    pagesFetched = pages,
                    isListingComplete = listingComplete,
                    warningMessage = if (!listingComplete) {
                        "このフォルダの項目数が上限を超えたため一部のみ反映しました。既存の記録は保護され、消失判定は実行していません。"
                    } else {
                        null
                    }
                )
            )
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
    ): Result<NoteItem> = LinkPlanFolderMutationOps.createSubfolder(
        this, userId, accessToken, parentFolderId, rawName, siblingFolderNames
    )

    suspend fun renameEntry(
        userId: String,
        accessToken: String,
        note: NoteItem,
        rawNewName: String,
        siblingFolderNames: Collection<String> = emptyList()
    ): Result<NoteItem> = LinkPlanFolderMutationOps.renameEntry(
        this, userId, accessToken, note, rawNewName, siblingFolderNames
    )

    suspend fun moveEntry(
        userId: String,
        accessToken: String,
        note: NoteItem,
        targetParentFolderId: String,
        rootFolderId: String,
        allNotes: List<NoteItem>
    ): Result<NoteItem> = LinkPlanFolderMutationOps.moveEntry(
        this, userId, accessToken, note, targetParentFolderId, rootFolderId, allNotes
    )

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
    ): Result<PickerImportSummary> =
        LinkPlanDriveQueryAndPreviewOps.importPickedFiles(this, userId, accessToken, fileIds, existingNotes)

    suspend fun queryScopedFullTextIds(
        accessToken: String,
        query: String,
        knownFileIds: Set<String>,
        pageSize: Int = LinkPlanDriveQueryAndPreviewOps.DEFAULT_SEARCH_PAGE_SIZE,
        maxPages: Int = LinkPlanDriveQueryAndPreviewOps.DEFAULT_MAX_SEARCH_PAGES
    ): Result<ScopedFullTextSearchResult> =
        LinkPlanDriveQueryAndPreviewOps.queryScopedFullTextIds(this, accessToken, query, knownFileIds, pageSize, maxPages)

    suspend fun inspectOrDownloadMediaForPreview(
        userId: String,
        accessToken: String,
        note: NoteItem?,
        fileId: String,
        mimeType: String,
        targetFile: File
    ): Result<File?> = LinkPlanDriveQueryAndPreviewOps.inspectOrDownloadMediaForPreview(
        this, userId, accessToken, note, fileId, mimeType, targetFile
    )

    companion object {
        const val DEFAULT_FOLDER_PAGE_SIZE = 100
        const val DEFAULT_MAX_FOLDER_LIST_PAGES = 100
    }
}

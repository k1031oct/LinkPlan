package com.example.data.gws

import com.example.model.DriveAccessState
import com.example.model.DriveDomainLogic
import com.example.model.DriveEntryKind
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

data class ScopedFullTextSearchResult(
    val matchedIds: Set<String>,
    val isTruncated: Boolean = false,
    val pagesFetched: Int = 0
)

/**
 * Handles Google Picker reference import, paginated scoped full-text search with loop/cap guards,
 * and preview media inspection/caching for [LinkPlanDriveRepository].
 */
internal object LinkPlanDriveQueryAndPreviewOps {
    const val DEFAULT_SEARCH_PAGE_SIZE = 50
    const val DEFAULT_MAX_SEARCH_PAGES = 20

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
        knownFileIds: Set<String>,
        pageSize: Int = DEFAULT_SEARCH_PAGE_SIZE,
        maxPages: Int = DEFAULT_MAX_SEARCH_PAGES
    ): Result<ScopedFullTextSearchResult> = withContext(Dispatchers.IO) {
        if (query.isBlank() || knownFileIds.isEmpty()) {
            return@withContext Result.success(ScopedFullTextSearchResult(emptySet()))
        }
        try {
            val auth = repo.bearer(accessToken)
            val searchQuery = DriveDomainLogic.buildScopedFullTextSearchQuery(query)
            val safePageSize = pageSize.coerceIn(1, 100)
            val safeMaxPages = maxPages.coerceAtLeast(1)
            val matched = LinkedHashSet<String>()
            val seenPageTokens = HashSet<String>()
            var pageToken: String? = null
            var pagesFetched = 0
            var isTruncated = false

            while (true) {
                val resp = repo.driveApi.listFiles(
                    authHeader = auth,
                    query = searchQuery,
                    pageSize = safePageSize,
                    pageToken = pageToken
                )
                pagesFetched++
                for (dto in resp.files.orEmpty()) {
                    val id = dto.id?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    if (id in knownFileIds) {
                        matched += id
                    }
                }
                val nextToken = resp.nextPageToken?.trim()?.takeIf { it.isNotEmpty() } ?: break
                if (pagesFetched >= safeMaxPages || !seenPageTokens.add(nextToken)) {
                    isTruncated = true
                    break
                }
                pageToken = nextToken
            }

            Result.success(
                ScopedFullTextSearchResult(
                    matchedIds = matched,
                    isTruncated = isTruncated,
                    pagesFetched = pagesFetched
                )
            )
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
                        DriveRemoteMapper.markNoteAccessState(note, state)?.let { updated ->
                            repo.workspaceRepository.saveNote(userId, updated)
                        }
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
                    DriveRemoteMapper.markNoteAccessState(note, DriveAccessState.TRASHED)?.let { updated ->
                        repo.workspaceRepository.saveNote(userId, updated)
                    }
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

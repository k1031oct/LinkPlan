package com.example.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.security.MessageDigest
import java.util.Locale

/**
 * Compact JSON metadata envelope stored inside `NoteItem.content` ONLY for binary media
 * items (PDF / Image) so existing `firestore.rules` (unchanged) remains 100% satisfied.
 * Google Drive remains the authoritative source for `parents`, `modifiedTime`, and `size`.
 */
@JsonClass(generateAdapter = true)
internal data class NoteFileMetaPayload(
    @Json(name = "sz") val sizeBytes: Long? = null,
    @Json(name = "mt") val modifiedEpochMillis: Long? = null,
    @Json(name = "pf") val parentFolderId: String? = null,
    @Json(name = "pn") val parentFolderName: String? = null,
    @Json(name = "tl") val thumbnailLink: String? = null,
    @Json(name = "br") val broken: Boolean? = null
)

object NoteFileMetaCodec {
    private const val PREFIX = "[[lp:filemeta:"
    private const val SUFFIX = "]]"

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()
    private val adapter = moshi.adapter(NoteFileMetaPayload::class.java)

    fun encode(meta: DriveFileMeta): String {
        val payload = NoteFileMetaPayload(
            sizeBytes = meta.fileSizeBytes?.takeIf { it >= 0L },
            modifiedEpochMillis = meta.modifiedEpochMillis?.takeIf { it > 0L },
            parentFolderId = meta.parentFolderId?.takeIf { it.isNotBlank() },
            parentFolderName = meta.parentFolderName?.takeIf { it.isNotBlank() }?.take(120),
            thumbnailLink = meta.thumbnailLink?.takeIf { it.isNotBlank() }?.take(1500),
            broken = meta.isTrashedOrMissing.takeIf { it }
        )
        return "$PREFIX${adapter.toJson(payload)}$SUFFIX"
    }

    fun decode(rawContent: String?): DriveFileMeta? {
        if (rawContent.isNullOrBlank()) return null
        val start = rawContent.indexOf(PREFIX)
        if (start < 0) return null
        val end = rawContent.indexOf(SUFFIX, startIndex = start + PREFIX.length)
        if (end < 0) return null
        val json = rawContent.substring(start + PREFIX.length, end)
        val payload = runCatching { adapter.fromJson(json) }.getOrNull() ?: return null
        return DriveFileMeta(
            fileSizeBytes = payload.sizeBytes,
            modifiedEpochMillis = payload.modifiedEpochMillis,
            parentFolderId = payload.parentFolderId,
            parentFolderName = payload.parentFolderName,
            thumbnailLink = payload.thumbnailLink,
            isTrashedOrMissing = payload.broken == true
        )
    }
}

/**
 * Unified list item representing either a Firestore-persisted NoteItem (which may also be
 * synced to Google Drive) or a paged/searched Google Drive file (PDF/Image/Doc/Markdown)
 * not yet stored in Firestore. Deduplicated strictly by `gwsFileId`.
 */
data class UnifiedNoteListItem(
    val stableKey: String,
    val noteItem: NoteItem?,
    val gwsFileId: String?,
    val title: String,
    val format: NoteFormat,
    val mimeType: String,
    val previewText: String,
    val webViewLink: String?,
    val thumbnailLink: String?,
    val fileSizeBytes: Long?,
    val updatedEpochMillis: Long,
    val pinned: Boolean,
    val colorKey: String,
    val tags: List<String>,
    val syncedWithGws: Boolean,
    val parentFolderId: String? = null,
    val parentFolderName: String? = null
) {
    val isDriveOnly: Boolean
        get() = noteItem == null && !gwsFileId.isNullOrBlank()
}

/**
 * Lightweight domain model for Google Drive files returned from Drive API v3 list/search/paging.
 */
data class DriveRemoteFile(
    val id: String,
    val name: String,
    val mimeType: String,
    val webViewLink: String? = null,
    val thumbnailLink: String? = null,
    val sizeBytes: Long? = null,
    val modifiedEpochMillis: Long? = null,
    val parentIds: List<String> = emptyList(),
    val trashed: Boolean = false
) {
    val format: NoteFormat
        get() = NoteFormat.fromMimeType(mimeType, name)
}

object DriveDomainLogic {
    val SUPPORTED_IMAGE_MIMES: Set<String> = setOf(
        "image/jpeg",
        "image/jpg",
        "image/png",
        "image/webp",
        "image/gif",
        "image/heic",
        "image/heif",
        "image/bmp",
        "image/avif"
    )

    val SUPPORTED_QUERY_MIMES: List<String> = listOf(
        NoteFormat.GOOGLE_DOC_MIME,
        NoteFormat.MARKDOWN_MIME,
        NoteFormat.PLAIN_TEXT_MIME,
        NoteFormat.PDF_MIME,
        "image/jpeg",
        "image/png",
        "image/webp",
        "image/gif",
        "image/heic",
        "image/heif"
    )

    fun isSupportedImageMime(mimeType: String?, fileName: String? = null): Boolean {
        val m = mimeType?.trim()?.lowercase(Locale.US).orEmpty()
        if (m in SUPPORTED_IMAGE_MIMES) return true
        if (m.startsWith("image/") && !m.contains("svg") && !m.contains("vnd.adobe")) return true
        val name = fileName?.trim()?.lowercase(Locale.US).orEmpty()
        return name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") ||
            name.endsWith(".webp") || name.endsWith(".gif") || name.endsWith(".heic") ||
            name.endsWith(".heif")
    }

    fun isPdfMime(mimeType: String?, fileName: String? = null): Boolean {
        val m = mimeType?.trim()?.lowercase(Locale.US).orEmpty()
        val name = fileName?.trim()?.lowercase(Locale.US).orEmpty()
        return m == NoteFormat.PDF_MIME || name.endsWith(".pdf")
    }

    fun isSupportedNoteOrMediaFile(mimeType: String?, fileName: String? = null, trashed: Boolean = false): Boolean {
        if (trashed) return false
        val m = mimeType?.trim()?.lowercase(Locale.US).orEmpty()
        if (m == NoteFormat.GOOGLE_FOLDER_MIME) return false
        if (m == NoteFormat.GOOGLE_DOC_MIME) return true
        if (m == NoteFormat.MARKDOWN_MIME || m == "text/x-markdown") return true
        if (m == NoteFormat.PLAIN_TEXT_MIME) return true
        if (isPdfMime(m, fileName)) return true
        if (isSupportedImageMime(m, fileName)) return true
        val name = fileName?.trim()?.lowercase(Locale.US).orEmpty()
        if (name.endsWith(".md") && (m.isEmpty() || m == "application/octet-stream" || m.startsWith("text/"))) {
            return true
        }
        return false
    }

    /**
     * Escapes backslashes and single quotes for Google Drive API v3 `q` parameter string literals.
     */
    fun escapeDriveQueryValue(raw: String): String {
        return raw
            .replace("\\", "\\\\")
            .replace("'", "\\'")
            .trim()
    }

    /**
     * Builds a Drive API v3 query that includes only supported note/document/markdown/PDF/image
     * files, strictly excluding folders and trashed items, with optional category filter and
     * combined filename + fullText search.
     */
    fun buildSupportedFilesQuery(
        searchQuery: String? = null,
        filterCategory: NoteFilterCategory = NoteFilterCategory.ALL
    ): String {
        val mimeClause = when (filterCategory) {
            NoteFilterCategory.ALL -> {
                val clauses = SUPPORTED_QUERY_MIMES.map { "mimeType='$it'" } +
                    "name contains '.md'"
                "(${clauses.joinToString(" or ")})"
            }
            NoteFilterCategory.DOCUMENT -> {
                "(mimeType='${NoteFormat.GOOGLE_DOC_MIME}' or mimeType='${NoteFormat.PLAIN_TEXT_MIME}')"
            }
            NoteFilterCategory.MARKDOWN -> {
                "(mimeType='${NoteFormat.MARKDOWN_MIME}' or mimeType='text/x-markdown' or name contains '.md')"
            }
            NoteFilterCategory.PDF -> {
                "mimeType='${NoteFormat.PDF_MIME}'"
            }
            NoteFilterCategory.IMAGE -> {
                val imgClauses = listOf(
                    "image/jpeg", "image/png", "image/webp", "image/gif", "image/heic", "image/heif"
                ).map { "mimeType='$it'" }
                "(${imgClauses.joinToString(" or ")})"
            }
        }

        val parts = mutableListOf(
            "trashed=false",
            "mimeType!='${NoteFormat.GOOGLE_FOLDER_MIME}'",
            mimeClause
        )

        val trimmedSearch = searchQuery?.trim().orEmpty()
        if (trimmedSearch.isNotEmpty()) {
            val escaped = escapeDriveQueryValue(trimmedSearch)
            parts += "(name contains '$escaped' or fullText contains '$escaped')"
        }

        return parts.joinToString(" and ")
    }

    fun buildFolderChildrenQuery(parentFolderId: String): String {
        val safeParent = escapeDriveQueryValue(parentFolderId.ifBlank { "root" })
        return "'$safeParent' in parents and mimeType='${NoteFormat.GOOGLE_FOLDER_MIME}' and trashed=false"
    }

    fun buildFolderSearchQuery(query: String): String {
        val escaped = escapeDriveQueryValue(query)
        return "mimeType='${NoteFormat.GOOGLE_FOLDER_MIME}' and name contains '$escaped' and trashed=false"
    }

    fun buildSharedFoldersQuery(): String =
        "sharedWithMe=true and mimeType='${NoteFormat.GOOGLE_FOLDER_MIME}' and trashed=false"

    fun buildDuplicateNameCheckQuery(parentFolderId: String, fileName: String): String {
        val safeParent = escapeDriveQueryValue(parentFolderId.ifBlank { "root" })
        val safeName = escapeDriveQueryValue(fileName)
        return "'$safeParent' in parents and name='$safeName' and trashed=false"
    }

    fun buildUploadIdempotencyQuery(uploadId: String): String {
        val safeId = escapeDriveQueryValue(uploadId)
        return "appProperties has { key='linkplanUploadId' and value='$safeId' } and trashed=false"
    }

    /**
     * Generates a non-colliding filename when a duplicate exists in the destination Drive folder.
     * Example: "photo.jpg" -> "photo (2).jpg"; if "photo (2).jpg" also exists -> "photo (3).jpg".
     */
    fun suggestUniqueFileName(desiredName: String, existingNames: Collection<String>): String {
        val cleanDesired = desiredName.trim().ifEmpty { "untitled" }
        val existingLower = existingNames.map { it.trim().lowercase(Locale.US) }.toSet()
        if (cleanDesired.lowercase(Locale.US) !in existingLower) return cleanDesired

        val dotIdx = cleanDesired.lastIndexOf('.')
        val hasExtension = dotIdx > 0 && dotIdx < cleanDesired.length - 1
        val stem = if (hasExtension) cleanDesired.substring(0, dotIdx) else cleanDesired
        val ext = if (hasExtension) cleanDesired.substring(dotIdx) else ""

        var counter = 2
        while (counter < 10_000) {
            val candidate = "$stem ($counter)$ext"
            if (candidate.lowercase(Locale.US) !in existingLower) return candidate
            counter++
        }
        return "${stem}_${System.currentTimeMillis()}$ext"
    }

    /**
     * Deterministic Firestore-rule-safe document ID (`^[a-zA-Z0-9_-]+$`, <= 128 chars) for
     * referencing a Google Drive file as a LinkPlan NoteItem without creating duplicates when
     * the same Drive file is attached to multiple events, tasks, or places.
     */
    fun buildDeterministicDriveNoteDocId(gwsFileId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(gwsFileId.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(20)
        return "drv_$digest"
    }

    /**
     * Merges Firestore-backed [notes] with paged/searched [remoteDriveFiles], deduplicating
     * strictly by `gwsFileId` so no file is ever displayed twice, and filters by [filterCategory]
     * and [searchQuery].
     */
    fun mergeAndFilterNotesAndDriveFiles(
        notes: List<NoteItem>,
        remoteDriveFiles: List<DriveRemoteFile>,
        filterCategory: NoteFilterCategory,
        searchQuery: String,
        driveFullTextHitIds: Set<String> = emptySet()
    ): List<UnifiedNoteListItem> {
        val remoteById = remoteDriveFiles
            .filter { isSupportedNoteOrMediaFile(it.mimeType, it.name, it.trashed) }
            .associateBy { it.id }

        val seenFileIds = HashSet<String>()
        val merged = ArrayList<UnifiedNoteListItem>(notes.size + remoteById.size)

        for (note in notes) {
            val fileId = note.gwsFileId?.takeIf { it.isNotBlank() }
            if (fileId != null && !seenFileIds.add(fileId)) {
                // Skip duplicate NoteItem pointing to the same Drive file
                continue
            }
            val remote = fileId?.let { remoteById[it] }
            val meta = note.fileMeta
            val format = note.noteFormat
            val updatedMs = remote?.modifiedEpochMillis
                ?: meta?.modifiedEpochMillis
                ?: (note.updatedAt ?: note.createdAt)?.toDate()?.time
                ?: 0L

            merged += UnifiedNoteListItem(
                stableKey = "note_${note.id}",
                noteItem = note,
                gwsFileId = fileId,
                title = note.title,
                format = format,
                mimeType = remote?.mimeType ?: note.gwsMimeType ?: format.mimeType,
                previewText = note.plainPreviewText(200),
                webViewLink = remote?.webViewLink ?: note.gwsWebViewLink,
                thumbnailLink = remote?.thumbnailLink ?: meta?.thumbnailLink,
                fileSizeBytes = remote?.sizeBytes ?: meta?.fileSizeBytes,
                updatedEpochMillis = updatedMs,
                pinned = note.pinned,
                colorKey = note.colorKey,
                tags = note.tags,
                syncedWithGws = note.isSyncedWithGws || fileId != null,
                parentFolderId = remote?.parentIds?.firstOrNull() ?: meta?.parentFolderId,
                parentFolderName = meta?.parentFolderName
            )
        }

        for (remote in remoteById.values) {
            if (!seenFileIds.add(remote.id)) continue
            val format = remote.format
            val sizeLabel = formatFileSize(remote.sizeBytes)
            val preview = listOfNotNull(
                when (format) {
                    NoteFormat.PDF -> "PDFファイル"
                    NoteFormat.IMAGE -> "画像ファイル"
                    NoteFormat.DOCUMENT -> "Googleドキュメント"
                    NoteFormat.MARKDOWN -> "Markdownファイル"
                    NoteFormat.LEGACY_TEXT -> "テキストファイル"
                },
                sizeLabel
            ).joinToString("・")

            merged += UnifiedNoteListItem(
                stableKey = "drive_${remote.id}",
                noteItem = null,
                gwsFileId = remote.id,
                title = remote.name,
                format = format,
                mimeType = remote.mimeType,
                previewText = preview,
                webViewLink = remote.webViewLink,
                thumbnailLink = remote.thumbnailLink,
                fileSizeBytes = remote.sizeBytes,
                updatedEpochMillis = remote.modifiedEpochMillis ?: 0L,
                pinned = false,
                colorKey = "IVORY",
                tags = listOf("Drive"),
                syncedWithGws = true,
                parentFolderId = remote.parentIds.firstOrNull(),
                parentFolderName = null
            )
        }

        val q = searchQuery.trim().lowercase(Locale.ROOT)
        return merged
            .filter { item ->
                if (!filterCategory.matches(item.format)) return@filter false
                if (q.isEmpty()) return@filter true
                val matchesLocal = item.title.lowercase(Locale.ROOT).contains(q) ||
                    item.previewText.lowercase(Locale.ROOT).contains(q) ||
                    item.tags.any { it.lowercase(Locale.ROOT).contains(q) } ||
                    (item.noteItem != null && !item.noteItem.isBinaryMedia &&
                        item.noteItem.plainPreviewText(500).lowercase(Locale.ROOT).contains(q))
                val matchesDriveFullText = item.gwsFileId != null && item.gwsFileId in driveFullTextHitIds
                matchesLocal || matchesDriveFullText
            }
            .sortedWith(
                compareByDescending<UnifiedNoteListItem> { it.pinned }
                    .thenByDescending { it.updatedEpochMillis }
                    .thenBy { it.title.lowercase(Locale.ROOT) }
            )
    }

    fun formatFileSize(bytes: Long?): String? {
        if (bytes == null || bytes < 0L) return null
        return when {
            bytes < 1024L -> "${bytes} B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        }
    }

    fun sanitizeDisplayFileName(rawName: String?, fallbackPrefix: String, fallbackExt: String): String {
        val cleaned = rawName?.trim()
            ?.replace(Regex("[/\\\\:*?\"<>|\\r\\n]"), "_")
            ?.take(180)
            ?.takeIf { it.isNotEmpty() }
        if (cleaned != null) return cleaned
        return "${fallbackPrefix}_${System.currentTimeMillis()}$fallbackExt"
    }
}

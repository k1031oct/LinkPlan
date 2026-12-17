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
        // In Phase 2 drive.file mode, generic non-folder files can also be stored/attached as FILE.
        return m.isNotEmpty() || !fileName.isNullOrBlank()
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

    fun buildRootFolderDiscoveryQuery(): String =
        "appProperties has { key='${DriveFolderTreeLogic.APP_PROP_ROLE}' and value='${DriveFolderTreeLogic.ROLE_ROOT}' } " +
            "and mimeType='${NoteFormat.GOOGLE_FOLDER_MIME}' and trashed=false"

    fun buildFolderChildrenQuery(folderId: String): String {
        val safeParent = escapeDriveQueryValue(folderId)
        return "'$safeParent' in parents and trashed=false"
    }

    fun buildDuplicateNameCheckQuery(parentFolderId: String, fileName: String): String {
        val safeParent = escapeDriveQueryValue(parentFolderId)
        val safeName = escapeDriveQueryValue(fileName)
        return "'$safeParent' in parents and name='$safeName' and trashed=false"
    }

    fun buildUploadIdempotencyQuery(uploadId: String): String {
        val safeId = escapeDriveQueryValue(uploadId)
        return "appProperties has { key='linkplanUploadId' and value='$safeId' } and trashed=false"
    }

    /**
     * Builds a `fullText` query for `drive.file` Pro-mode content search.
     * Under `drive.file`, Drive API returns ONLY files created by LinkPlan or chosen via Picker,
     * and the caller further intersects against LinkPlan's known active `v2` file IDs.
     */
    fun buildScopedFullTextSearchQuery(searchQuery: String): String {
        val escaped = escapeDriveQueryValue(searchQuery)
        return "trashed=false and mimeType!='${NoteFormat.GOOGLE_FOLDER_MIME}' and fullText contains '$escaped'"
    }

    /**
     * Generates a non-colliding filename when a duplicate exists in the destination Drive folder.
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
     * referencing a Google Drive file/folder as a LinkPlan NoteItem without creating duplicates.
     */
    fun buildDeterministicDriveNoteDocId(gwsFileId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(gwsFileId.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(20)
        return "drv_$digest"
    }

    fun noteToUnified(
        note: NoteItem,
        locationLabel: String? = null
    ): UnifiedNoteListItem {
        val v2 = note.v2Meta
        val legacyMeta = note.fileMeta
        val updatedMs = v2?.modifiedEpochMillis
            ?: legacyMeta?.modifiedEpochMillis
            ?: (note.updatedAt ?: note.createdAt)?.toDate()?.time
            ?: 0L
        return UnifiedNoteListItem(
            stableKey = "note_${note.id}",
            noteItem = note,
            gwsFileId = note.gwsFileId,
            title = note.title,
            format = note.noteFormat,
            mimeType = note.gwsMimeType ?: note.noteFormat.mimeType,
            previewText = note.plainPreviewText(120),
            webViewLink = note.gwsWebViewLink,
            thumbnailLink = v2?.thumbnailLink ?: legacyMeta?.thumbnailLink,
            fileSizeBytes = v2?.fileSizeBytes ?: legacyMeta?.fileSizeBytes,
            updatedEpochMillis = updatedMs,
            pinned = note.pinned,
            colorKey = note.colorKey,
            tags = note.tags,
            syncedWithGws = note.isSyncedWithGws || !note.gwsFileId.isNullOrBlank(),
            parentFolderId = v2?.parentFolderId ?: legacyMeta?.parentFolderId,
            parentFolderName = locationLabel ?: legacyMeta?.parentFolderName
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

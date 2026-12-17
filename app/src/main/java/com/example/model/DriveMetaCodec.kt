package com.example.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

enum class DriveEntryKind(val wireValue: String) {
    FOLDER("FOLDER"),
    MANAGED_FILE("MANAGED_FILE"),
    IMPORTED_FILE("IMPORTED_FILE");

    companion object {
        fun fromWire(raw: String?): DriveEntryKind =
            entries.firstOrNull { it.wireValue == raw } ?: MANAGED_FILE
    }
}

enum class DriveAccessState(val wireValue: String) {
    OK("OK"),
    MISSING("MISSING"),
    TRASHED("TRASHED"),
    FORBIDDEN("FORBIDDEN");

    companion object {
        fun fromWire(raw: String?): DriveAccessState =
            entries.firstOrNull { it.wireValue == raw } ?: OK
    }
}

/**
 * Compact v2 metadata-only envelope stored in `NoteItem.content` for all `drive.file` items
 * (LinkPlan managed folders, managed files, and Google Picker imported references).
 *
 * Guarantees:
 * - Zero Drive document/markdown/file body text is ever written to Firestore.
 * - Keeps 100% compatibility with existing `firestore.rules` (`content` string <= 50,000 chars).
 * - Cleanly isolates legacy auto-synced notes (which lack the `drv2` marker) without deleting user data.
 */
data class DriveEntryMetaV2(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val kind: DriveEntryKind,
    val parentFolderId: String? = null,
    val fileSizeBytes: Long? = null,
    val modifiedEpochMillis: Long? = null,
    val thumbnailLink: String? = null,
    val accessState: DriveAccessState = DriveAccessState.OK
) {
    val isFolder: Boolean
        get() = kind == DriveEntryKind.FOLDER

    val isImported: Boolean
        get() = kind == DriveEntryKind.IMPORTED_FILE

    val isBrokenOrInaccessible: Boolean
        get() = accessState != DriveAccessState.OK

    val isActiveInListing: Boolean
        get() = accessState != DriveAccessState.TRASHED

    companion object {
        const val CURRENT_SCHEMA_VERSION = 2
    }
}

@JsonClass(generateAdapter = true)
internal data class DriveEntryMetaV2Payload(
    @Json(name = "v") val schemaVersion: Int = DriveEntryMetaV2.CURRENT_SCHEMA_VERSION,
    @Json(name = "k") val kind: String = DriveEntryKind.MANAGED_FILE.wireValue,
    @Json(name = "p") val parentFolderId: String? = null,
    @Json(name = "sz") val fileSizeBytes: Long? = null,
    @Json(name = "mt") val modifiedEpochMillis: Long? = null,
    @Json(name = "tl") val thumbnailLink: String? = null,
    @Json(name = "st") val accessState: String? = null
)

sealed interface FirestoreNoteWriteDecision {
    data class Allow(val note: NoteItem) : FirestoreNoteWriteDecision
    data class RejectLegacyDriveNote(val reason: String) : FirestoreNoteWriteDecision
}

object DriveMetaCodec {
    private const val PREFIX = "[[lp:drv2:"
    private const val SUFFIX = "]]"

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()
    private val adapter = moshi.adapter(DriveEntryMetaV2Payload::class.java)

    fun isEncoded(rawContent: String?): Boolean {
        val trimmed = rawContent?.trim() ?: return false
        return trimmed.startsWith(PREFIX) && trimmed.endsWith(SUFFIX)
    }

    fun encode(meta: DriveEntryMetaV2): String {
        val safeParent = if (meta.kind == DriveEntryKind.IMPORTED_FILE) {
            null
        } else {
            meta.parentFolderId?.trim()?.takeIf { it.isNotEmpty() }?.take(256)
        }
        val payload = DriveEntryMetaV2Payload(
            schemaVersion = DriveEntryMetaV2.CURRENT_SCHEMA_VERSION,
            kind = meta.kind.wireValue,
            parentFolderId = safeParent,
            fileSizeBytes = meta.fileSizeBytes?.takeIf { it >= 0L },
            modifiedEpochMillis = meta.modifiedEpochMillis?.takeIf { it > 0L },
            thumbnailLink = meta.thumbnailLink?.trim()?.takeIf { it.isNotEmpty() }?.take(1200),
            accessState = meta.accessState.takeIf { it != DriveAccessState.OK }?.wireValue
        )
        return "$PREFIX${adapter.toJson(payload)}$SUFFIX"
    }

    fun decode(rawContent: String?): DriveEntryMetaV2? {
        if (rawContent.isNullOrBlank()) return null
        val trimmed = rawContent.trim()
        if (!trimmed.startsWith(PREFIX) || !trimmed.endsWith(SUFFIX)) return null
        val json = trimmed.substring(PREFIX.length, trimmed.length - SUFFIX.length)
        val payload = runCatching { adapter.fromJson(json) }.getOrNull() ?: return null
        if (payload.schemaVersion != DriveEntryMetaV2.CURRENT_SCHEMA_VERSION) return null
        val kind = DriveEntryKind.fromWire(payload.kind)
        return DriveEntryMetaV2(
            schemaVersion = payload.schemaVersion,
            kind = kind,
            parentFolderId = if (kind == DriveEntryKind.IMPORTED_FILE) null else payload.parentFolderId,
            fileSizeBytes = payload.fileSizeBytes,
            modifiedEpochMillis = payload.modifiedEpochMillis,
            thumbnailLink = payload.thumbnailLink,
            accessState = DriveAccessState.fromWire(payload.accessState)
        )
    }

    /**
     * Non-destructive Firestore persistence boundary for notes:
     * - Valid `[[lp:drv2:...]]` entries (including v2 entries with body text accidentally mixed in)
     *   are allowed and stripped strictly down to the canonical v2 metadata envelope so zero Drive
     *   body text is ever persisted to Firestore.
     * - Pre-Phase-2 legacy auto-synced Drive notes (raw body text, v1 `[[lp:file:...]]` filemeta,
     *   or any Drive-backed note missing a v2 envelope) are explicitly rejected so generic write
     *   paths can never overwrite legacy Firestore body copies or convert them to `MANAGED_FILE`.
     * - Pure local non-Drive notes are allowed unchanged.
     */
    fun prepareNoteForFirestoreWrite(note: NoteItem): FirestoreNoteWriteDecision {
        val decoded = decode(note.content)
        if (decoded != null) {
            return FirestoreNoteWriteDecision.Allow(note.copy(content = encode(decoded)))
        }
        val start = note.content.indexOf(PREFIX)
        if (start >= 0) {
            var searchFrom = start + PREFIX.length
            while (searchFrom < note.content.length) {
                val end = note.content.indexOf(SUFFIX, startIndex = searchFrom)
                if (end < 0) break
                val recovered = decode(note.content.substring(start, end + SUFFIX.length))
                if (recovered != null) {
                    return FirestoreNoteWriteDecision.Allow(note.copy(content = encode(recovered)))
                }
                searchFrom = end + SUFFIX.length
            }
        }
        if (isLegacyAutoSyncedDriveNote(note) || NoteFileMetaCodec.decode(note.content) != null) {
            return FirestoreNoteWriteDecision.RejectLegacyDriveNote(
                "旧同期メモまたはv2メタデータ未付与のDriveレコードは既存データ保護のためFirestoreへ書き込みません。"
            )
        }
        return FirestoreNoteWriteDecision.Allow(note)
    }

    fun isV2DriveEntry(note: NoteItem): Boolean =
        decode(note.content) != null && !note.gwsFileId.isNullOrBlank()

    fun isV2Folder(note: NoteItem): Boolean {
        val meta = decode(note.content) ?: return false
        return meta.kind == DriveEntryKind.FOLDER && !note.gwsFileId.isNullOrBlank()
    }

    fun isV2File(note: NoteItem): Boolean {
        val meta = decode(note.content) ?: return false
        return (meta.kind == DriveEntryKind.MANAGED_FILE || meta.kind == DriveEntryKind.IMPORTED_FILE) &&
            !note.gwsFileId.isNullOrBlank() &&
            meta.isActiveInListing
    }

    /**
     * Identifies legacy pre-Phase-2 notes (old automatic Drive sync notes with body content or
     * v1 filemeta, or old unmigrated Drive entries) so the new Drive workspace cleanly ignores them
     * without ever deleting user data.
     */
    fun isLegacyAutoSyncedDriveNote(note: NoteItem): Boolean {
        if (decode(note.content) != null) return false
        return note.syncSource == SyncSource.GWS_DRIVE.wireValue ||
            !note.gwsFileId.isNullOrBlank() ||
            note.id.startsWith("drv_")
    }

    fun isLegacyIgnoredInDriveWorkspace(note: NoteItem): Boolean =
        decode(note.content) == null

    fun accessStateLabel(state: DriveAccessState): String? = when (state) {
        DriveAccessState.OK -> null
        DriveAccessState.MISSING -> "Driveで見つかりません"
        DriveAccessState.TRASHED -> "ゴミ箱に移動済み"
        DriveAccessState.FORBIDDEN -> "アクセス権限がありません"
    }
}

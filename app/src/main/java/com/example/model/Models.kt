package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.security.MessageDigest

enum class EntityType(val wireValue: String, val displayLabel: String) {
    EVENT("EVENT", "予定"),
    TASK("TASK", "タスク"),
    NOTE("NOTE", "メモ"),
    PLACE("PLACE", "場所");

    companion object {
        fun fromWire(raw: String?): EntityType =
            entries.firstOrNull { it.wireValue == raw } ?: NOTE
    }
}

enum class TaskPriority(val wireValue: String, val displayLabel: String) {
    LOW("LOW", "低"),
    MEDIUM("MEDIUM", "中"),
    HIGH("HIGH", "高");

    companion object {
        fun fromWire(raw: String?): TaskPriority =
            entries.firstOrNull { it.wireValue == raw } ?: MEDIUM
    }
}

enum class PlaceCategory(val wireValue: String, val displayLabel: String) {
    HOME("HOME", "自宅"),
    WORK("OFFICE", "職場"),
    FAVORITE("MEETING", "よく使う場所"),
    OTHER("CUSTOM", "その他");

    companion object {
        val DISPLAY_ORDER: List<PlaceCategory> = listOf(HOME, WORK, FAVORITE, OTHER)

        fun fromWire(raw: String?): PlaceCategory = when (raw?.trim()?.uppercase()) {
            "HOME" -> HOME
            "WORK", "OFFICE" -> WORK
            "FAVORITE", "MEETING" -> FAVORITE
            "CAFE", "CUSTOM", "OTHER" -> OTHER
            else -> OTHER
        }
    }
}

enum class PlaceSource(val wireValue: String) {
    MANUAL("MANUAL"),
    PLACES("PLACES");

    companion object {
        fun fromWire(raw: String?): PlaceSource =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: MANUAL
    }
}

enum class SyncSource(val wireValue: String, val badgeLabel: String) {
    LOCAL("LOCAL", "クラウド保存"),
    GWS_CALENDAR("GWS_CALENDAR", "Googleカレンダー"),
    GWS_TASKS("GWS_TASKS", "Googleタスク"),
    GWS_DRIVE("GWS_DRIVE", "Googleドライブ");

    companion object {
        fun fromWire(raw: String?): SyncSource =
            entries.firstOrNull { it.wireValue == raw } ?: LOCAL
    }
}

enum class CalendarViewMode(val wireValue: String, val displayLabel: String) {
    LIST("LIST", "リスト"),
    DAY("DAY", "1日"),
    WEEK("WEEK", "1週間"),
    MONTH("MONTH", "1か月");

    companion object {
        fun fromWire(raw: String?): CalendarViewMode =
            entries.firstOrNull { it.wireValue == raw } ?: MONTH
    }
}

enum class WeekStartDay(val wireValue: String, val displayLabel: String, val calendarDayOfWeek: Int) {
    SUNDAY("SUNDAY", "日曜日", java.util.Calendar.SUNDAY),
    MONDAY("MONDAY", "月曜日", java.util.Calendar.MONDAY);

    companion object {
        fun fromWire(raw: String?): WeekStartDay =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: SUNDAY
    }
}

enum class HolidayCountry(
    val wireValue: String,
    val displayLabel: String,
    val calendarId: String?
) {
    JAPAN("JAPAN", "日本", "ja.japanese#holiday@group.v.calendar.google.com"),
    UNITED_STATES("US", "アメリカ", "en.usa#holiday@group.v.calendar.google.com"),
    UNITED_KINGDOM("UK", "イギリス", "en.uk#holiday@group.v.calendar.google.com"),
    CANADA("CA", "カナダ", "en.canadian#holiday@group.v.calendar.google.com"),
    AUSTRALIA("AU", "オーストラリア", "en.australian#holiday@group.v.calendar.google.com"),
    FRANCE("FR", "フランス", "en.french#holiday@group.v.calendar.google.com"),
    GERMANY("DE", "ドイツ", "en.german#holiday@group.v.calendar.google.com"),
    SOUTH_KOREA("KR", "韓国", "en.south_korea#holiday@group.v.calendar.google.com"),
    NONE("NONE", "表示しない", null);

    companion object {
        fun fromWire(raw: String?): HolidayCountry =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: JAPAN
    }
}

data class HolidayDayEntry(
    val dateKey: String,
    val title: String
)

data class GwsCalendarInfo(
    val id: String,
    val summary: String,
    val backgroundColorHex: String? = null,
    val primary: Boolean = false,
    val accessRole: String = "reader"
) {
    val isWritable: Boolean
        get() = accessRole.equals("owner", ignoreCase = true) ||
            accessRole.equals("writer", ignoreCase = true)
}

enum class ThemeMode(val wireValue: String, val displayLabel: String) {
    SYSTEM("SYSTEM", "システム"),
    LIGHT("LIGHT", "ライト"),
    DARK("DARK", "ダーク");

    companion object {
        fun fromWire(raw: String?): ThemeMode =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: SYSTEM
    }
}

enum class AppThemeId(
    val wireValue: String,
    val displayLabel: String
) {
    PAPER("PAPER", "ペーパー"),
    FOREST("FOREST", "フォレスト"),
    TERRACOTTA("TERRACOTTA", "テラコッタ"),
    COBALT("COBALT", "コバルト"),
    SLATE("SLATE", "スレート");

    companion object {
        fun fromWire(raw: String?): AppThemeId = when (raw?.trim()?.uppercase()) {
            "OBSIDIAN" -> SLATE
            else -> entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: PAPER
        }
    }
}


enum class NoteFormat(val mimeType: String, val displayLabel: String) {
    DOCUMENT("application/vnd.google-apps.document", "ドキュメント"),
    MARKDOWN("text/markdown", "Markdown"),
    PDF("application/pdf", "PDF"),
    IMAGE("image/jpeg", "写真"),
    FILE("application/octet-stream", "ファイル"),
    LEGACY_TEXT("text/plain", "テキスト");

    val isBinaryMedia: Boolean
        get() = this == PDF || this == IMAGE || this == FILE

    val isTextEditableNote: Boolean
        get() = this == DOCUMENT || this == MARKDOWN || this == LEGACY_TEXT

    companion object {
        const val GOOGLE_DOC_MIME = "application/vnd.google-apps.document"
        const val GOOGLE_FOLDER_MIME = "application/vnd.google-apps.folder"
        const val MARKDOWN_MIME = "text/markdown"
        const val PLAIN_TEXT_MIME = "text/plain"
        const val PDF_MIME = "application/pdf"
        const val GENERIC_FILE_MIME = "application/octet-stream"

        private val IMAGE_EXTENSIONS = setOf(
            ".jpg", ".jpeg", ".png", ".webp", ".gif", ".heic", ".heif", ".bmp", ".avif"
        )

        fun fromMimeType(mimeType: String?, fileNameHint: String? = null): NoteFormat {
            val normalized = mimeType?.trim()?.lowercase().orEmpty()
            val lowerName = fileNameHint?.trim()?.lowercase().orEmpty()
            return when {
                normalized == GOOGLE_FOLDER_MIME -> FILE
                normalized == PDF_MIME || lowerName.endsWith(".pdf") -> PDF
                normalized.startsWith("image/") || IMAGE_EXTENSIONS.any { lowerName.endsWith(it) } -> IMAGE
                normalized == GOOGLE_DOC_MIME -> DOCUMENT
                normalized == MARKDOWN_MIME || normalized == "text/x-markdown" || lowerName.endsWith(".md") -> MARKDOWN
                normalized == PLAIN_TEXT_MIME || normalized.isEmpty() -> {
                    if (normalized == PLAIN_TEXT_MIME || lowerName.endsWith(".txt") || !lowerName.contains('.')) {
                        LEGACY_TEXT
                    } else {
                        FILE
                    }
                }
                else -> FILE
            }
        }
    }
}

enum class NoteFilterCategory(val displayLabel: String) {
    ALL("すべて"),
    DOCUMENT("ドキュメント"),
    MARKDOWN("Markdown"),
    PDF("PDF"),
    IMAGE("写真"),
    FILE("ファイル");

    fun matches(format: NoteFormat): Boolean = when (this) {
        ALL -> true
        DOCUMENT -> format == NoteFormat.DOCUMENT
        MARKDOWN -> format == NoteFormat.MARKDOWN
        PDF -> format == NoteFormat.PDF
        IMAGE -> format == NoteFormat.IMAGE
        FILE -> format == NoteFormat.FILE || format == NoteFormat.LEGACY_TEXT
    }
}

data class DriveFolderRef(
    val id: String,
    val name: String,
    val pathDisplay: String
) {
    companion object {
        val LINKPLAN_ROOT = DriveFolderRef(
            id = "",
            name = "LinkPlan",
            pathDisplay = "LinkPlan"
        )
    }
}

data class DriveFileMeta(
    val fileSizeBytes: Long? = null,
    val modifiedEpochMillis: Long? = null,
    val parentFolderId: String? = null,
    val parentFolderName: String? = null,
    val thumbnailLink: String? = null,
    val isTrashedOrMissing: Boolean = false
)

enum class RecurrenceFrequency(val wireValue: String, val displayLabel: String) {
    NONE("NONE", "なし"),
    DAILY("DAILY", "毎日"),
    WEEKLY("WEEKLY", "毎週"),
    MONTHLY("MONTHLY", "毎月"),
    YEARLY("YEARLY", "毎年");

    companion object {
        fun fromWire(raw: String?): RecurrenceFrequency =
            entries.firstOrNull { it.wireValue == raw } ?: NONE
    }
}

/**
 * Recurrence rule stored in LinkPlan metadata (Google Tasks REST API v1 does not expose
 * recurrence rule fields; each occurrence is generated and synced as a regular Google Task).
 *
 * [daysOfWeek] uses Calendar.DAY_OF_WEEK values: 1 (Sunday) .. 7 (Saturday).
 */
data class TaskRecurrenceRule(
    val frequency: RecurrenceFrequency = RecurrenceFrequency.NONE,
    val interval: Int = 1,
    val daysOfWeek: List<Int> = emptyList(),
    val endDateEpochMillis: Long? = null,
    val maxOccurrences: Int? = null,
    val stopped: Boolean = false
) {
    val isActive: Boolean
        get() = frequency != RecurrenceFrequency.NONE && !stopped

    fun summaryLabel(): String {
        if (frequency == RecurrenceFrequency.NONE) return "繰り返しなし"
        val safeInterval = interval.coerceAtLeast(1)
        val base = when (frequency) {
            RecurrenceFrequency.NONE -> "なし"
            RecurrenceFrequency.DAILY -> if (safeInterval == 1) "毎日" else "${safeInterval}日ごと"
            RecurrenceFrequency.WEEKLY -> {
                val weekPrefix = if (safeInterval == 1) "毎週" else "${safeInterval}週ごと"
                val dayNames = daysOfWeek.distinct().sorted().mapNotNull { dayOfWeekShortLabel(it) }
                if (dayNames.isEmpty()) weekPrefix else "$weekPrefix ${dayNames.joinToString("・")}"
            }
            RecurrenceFrequency.MONTHLY -> if (safeInterval == 1) "毎月" else "${safeInterval}か月ごと"
            RecurrenceFrequency.YEARLY -> if (safeInterval == 1) "毎年" else "${safeInterval}年ごと"
        }
        return if (stopped) "$base（停止済）" else base
    }

    companion object {
        fun dayOfWeekShortLabel(dayOfWeek: Int): String? = when (dayOfWeek) {
            1 -> "日"
            2 -> "月"
            3 -> "火"
            4 -> "水"
            5 -> "木"
            6 -> "金"
            7 -> "土"
            else -> null
        }
    }
}

@Keep
@IgnoreExtraProperties
data class ScheduleEvent(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val description: String? = null,
    val startEpochMillis: Long = System.currentTimeMillis(),
    val endEpochMillis: Long = System.currentTimeMillis() + 3_600_000L,
    val allDay: Boolean = false,
    val colorKey: String = "INDIGO",
    val locationName: String? = null,
    val locationAddress: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val placeId: String? = null,
    val syncSource: String = SyncSource.LOCAL.wireValue,
    val gwsEventId: String? = null,
    val gwsCalendarId: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    // Google Calendar eventType & workingLocation metadata persisted backwards-compatibly inside
    // Firestore's whitelisted `description` metadata envelope via EventMetaCodec (firestore.rules untouched).
    @get:Exclude val eventType: String? = null,
    @get:Exclude val workingLocationType: String? = null,
    @get:Exclude val workingLocationLabel: String? = null,
    @get:Exclude val gwsRecurringEventId: String? = null,
    @get:Exclude val gwsOriginalStartTime: String? = null,
    @get:Exclude val gwsCreatedEpochMillis: Long? = null
) {
    val hasCoordinates: Boolean
        get() = latitude != null && longitude != null

    val isSyncedWithGws: Boolean
        get() = syncSource == SyncSource.GWS_CALENDAR.wireValue && !gwsEventId.isNullOrBlank()

    @get:Exclude
    val isWorkingLocation: Boolean
        get() = eventType == EVENT_TYPE_WORKING_LOCATION

    @get:Exclude
    val isRecurringOrException: Boolean
        get() = !gwsRecurringEventId.isNullOrBlank() || !gwsOriginalStartTime.isNullOrBlank()

    /**
     * Resolves the display label strictly for Google Calendar `workingLocation` events:
     * - `homeOffice` -> "自宅"
     * - `officeLocation` -> `officeLocation.label` trimmed if non-blank, otherwise "オフィス"
     * - `customLocation` -> `customLocation.label` trimmed if non-blank, otherwise null (omitted from place strip)
     * Never guesses working locations from event title/summary.
     */
    @get:Exclude
    val resolvedWorkingLocationDisplayLabel: String?
        get() {
            if (!isWorkingLocation) return null
            val trimmedLabel = workingLocationLabel?.trim()?.takeIf { it.isNotEmpty() }
            return when (workingLocationType) {
                WL_TYPE_HOME_OFFICE -> "自宅"
                WL_TYPE_OFFICE_LOCATION -> trimmedLabel ?: "オフィス"
                WL_TYPE_CUSTOM_LOCATION -> trimmedLabel
                else -> trimmedLabel
            }
        }

    companion object {
        const val EVENT_TYPE_DEFAULT = "default"
        const val EVENT_TYPE_WORKING_LOCATION = "workingLocation"
        const val WL_TYPE_HOME_OFFICE = "homeOffice"
        const val WL_TYPE_OFFICE_LOCATION = "officeLocation"
        const val WL_TYPE_CUSTOM_LOCATION = "customLocation"
    }
}

@Keep
@IgnoreExtraProperties
data class TaskItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val notes: String? = null,
    val completed: Boolean = false,
    val priority: String = TaskPriority.MEDIUM.wireValue,
    val dueEpochMillis: Long? = null,
    val locationName: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val placeId: String? = null,
    val syncSource: String = SyncSource.LOCAL.wireValue,
    val gwsTaskId: String? = null,
    val gwsTaskListId: String? = null,
    val gwsTaskListTitle: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    // LinkPlan domain extensions persisted backwards-compatibly inside Firestore's whitelisted `notes`
    // metadata envelope via TaskMetaCodec (keeps existing firestore.rules 100% untouched).
    @get:Exclude val parentTaskId: String? = null,
    @get:Exclude val gwsParentTaskId: String? = null,
    @get:Exclude val recurrenceRule: TaskRecurrenceRule? = null,
    @get:Exclude val recurrenceSeriesId: String? = null,
    @get:Exclude val recurrenceOccurrenceIndex: Int? = null,
    @get:Exclude val recurrenceInstanceKey: String? = null
) {
    @get:Exclude
    val priorityEnum: TaskPriority
        get() = TaskPriority.fromWire(priority)

    @get:Exclude
    val hasCoordinates: Boolean
        get() = latitude != null && longitude != null

    @get:Exclude
    val isSyncedWithGws: Boolean
        get() = syncSource == SyncSource.GWS_TASKS.wireValue && !gwsTaskId.isNullOrBlank()

    @get:Exclude
    val isSubtask: Boolean
        get() = !parentTaskId.isNullOrBlank()

    @get:Exclude
    val isRecurringActive: Boolean
        get() = recurrenceRule?.isActive == true
}

@Keep
@IgnoreExtraProperties
data class NoteItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val content: String = "",
    val pinned: Boolean = false,
    val colorKey: String = "IVORY",
    val tags: List<String> = emptyList(),
    val syncSource: String = SyncSource.LOCAL.wireValue,
    val gwsFileId: String? = null,
    val gwsMimeType: String? = null,
    val gwsWebViewLink: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val isSyncedWithGws: Boolean
        get() = syncSource == SyncSource.GWS_DRIVE.wireValue && !gwsFileId.isNullOrBlank()

    @get:Exclude
    val noteFormat: NoteFormat
        get() = NoteFormat.fromMimeType(gwsMimeType, title)

    @get:Exclude
    val isBinaryMedia: Boolean
        get() = noteFormat.isBinaryMedia

    @get:Exclude
    val v2Meta: DriveEntryMetaV2?
        get() = DriveMetaCodec.decode(content)

    @get:Exclude
    val isV2DriveEntry: Boolean
        get() = DriveMetaCodec.isV2DriveEntry(this)

    @get:Exclude
    val isV2Folder: Boolean
        get() = DriveMetaCodec.isV2Folder(this)

    @get:Exclude
    val fileMeta: DriveFileMeta?
        get() = if (isBinaryMedia) NoteFileMetaCodec.decode(content) else null

    fun plainPreviewText(maxChars: Int = 200): String {
        val v2 = v2Meta
        if (v2 != null) {
            val sizeLabel = DriveDomainLogic.formatFileSize(v2.fileSizeBytes)
            val stateLabel = DriveMetaCodec.accessStateLabel(v2.accessState)
            val originLabel = when (v2.kind) {
                DriveEntryKind.FOLDER -> "フォルダ"
                DriveEntryKind.IMPORTED_FILE -> "取り込んだ資料"
                DriveEntryKind.MANAGED_FILE -> noteFormat.displayLabel
            }
            return listOfNotNull(stateLabel ?: originLabel, sizeLabel)
                .joinToString("・")
                .take(maxChars)
        }
        if (DriveMetaCodec.isEncoded(content)) return ""
        if (isBinaryMedia) {
            val meta = fileMeta
            val sizeLabel = DriveDomainLogic.formatFileSize(meta?.fileSizeBytes)
            val folderLabel = meta?.parentFolderName?.takeIf { it.isNotBlank() }
            val typeLabel = if (noteFormat == NoteFormat.PDF) "PDFファイル" else "画像ファイル"
            return listOfNotNull(typeLabel, sizeLabel, folderLabel).joinToString("・").take(maxChars)
        }
        val normalizedContent = if (isSyncedWithGws && noteFormat == NoteFormat.DOCUMENT) {
            HtmlEntityDecoder.repairLegacyDriveDocumentHtml(content)
        } else {
            content
        }
        return extractPlainTextPreview(noteFormat, normalizedContent, maxChars)
    }
}

@Keep
@IgnoreExtraProperties
data class SavedPlace(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val address: String = "",
    val latitude: Double = 35.6812,
    val longitude: Double = 139.7671,
    val category: String = PlaceCategory.OTHER.wireValue,
    val memo: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    @get:Exclude val placeSource: PlaceSource = PlaceSource.MANUAL,
    @get:Exclude val googlePlaceId: String? = null,
    @get:Exclude val coordCachedAtEpochMillis: Long? = null
) {
    @get:Exclude
    val categoryEnum: PlaceCategory
        get() = PlaceCategory.fromWire(category)
}

@Keep
@IgnoreExtraProperties
data class EntityLink(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sourceType: String = EntityType.TASK.wireValue,
    val sourceId: String = "",
    val targetType: String = EntityType.NOTE.wireValue,
    val targetId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun connects(type: EntityType, entityId: String): Boolean =
        (sourceType == type.wireValue && sourceId == entityId) ||
            (targetType == type.wireValue && targetId == entityId)

    fun otherEnd(type: EntityType, entityId: String): Pair<EntityType, String>? = when {
        sourceType == type.wireValue && sourceId == entityId ->
            EntityType.fromWire(targetType) to targetId
        targetType == type.wireValue && targetId == entityId ->
            EntityType.fromWire(sourceType) to sourceId
        else -> null
    }

    companion object {
        fun canonicalEndpoints(
            aType: EntityType,
            aId: String,
            bType: EntityType,
            bId: String
        ): Pair<Pair<EntityType, String>, Pair<EntityType, String>> {
            val keyA = "${aType.wireValue}:$aId"
            val keyB = "${bType.wireValue}:$bId"
            return if (keyA <= keyB) {
                (aType to aId) to (bType to bId)
            } else {
                (bType to bId) to (aType to aId)
            }
        }

        fun buildDocId(
            aType: EntityType,
            aId: String,
            bType: EntityType,
            bId: String
        ): String {
            val (first, second) = canonicalEndpoints(aType, aId, bType, bId)
            val raw = "${first.first.wireValue}_${first.second}__${second.first.wireValue}_${second.second}"
            val sanitized = raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            if (sanitized.length <= 120) return sanitized
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray())
                .joinToString("") { "%02x".format(it) }
                .take(40)
            return "lnk_${first.first.wireValue}_${second.first.wireValue}_$digest"
        }
    }
}

data class LinkedItemSummary(
    val linkId: String,
    val entityType: EntityType,
    val entityId: String,
    val title: String,
    val subtitle: String?,
    val isBroken: Boolean = false
)

enum class PlaceSearchSource(val label: String) {
    GOOGLE_PLACES("Google Places"),
    NOMINATIM("Nominatim"),
    PIN_DROP("マップ選択")
}

data class PlaceAutocompleteSuggestion(
    val placeId: String,
    val primaryText: String,
    val secondaryText: String,
    val typeLabel: String? = null
)

data class PlaceSearchResult(
    val displayName: String,
    val shortName: String,
    val latitude: Double,
    val longitude: Double,
    val googlePlaceId: String? = null,
    val source: PlaceSearchSource = PlaceSearchSource.NOMINATIM,
    val typeLabel: String? = null,
    val fetchedAtEpochMillis: Long = System.currentTimeMillis()
)

data class GwsSyncState(
    val connected: Boolean = false,
    val syncing: Boolean = false,
    val needsReauth: Boolean = false,
    val lastSyncMillis: Long? = null,
    val calendarCount: Int = 0,
    val tasksCount: Int = 0,
    val driveNotesCount: Int = 0,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

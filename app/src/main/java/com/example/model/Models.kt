package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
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
    OFFICE("OFFICE", "オフィス"),
    MEETING("MEETING", "会議・商談"),
    CAFE("CAFE", "カフェ"),
    HOME("HOME", "自宅"),
    CUSTOM("CUSTOM", "その他");

    companion object {
        fun fromWire(raw: String?): PlaceCategory =
            entries.firstOrNull { it.wireValue == raw } ?: CUSTOM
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
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val hasCoordinates: Boolean
        get() = latitude != null && longitude != null

    val isSyncedWithGws: Boolean
        get() = syncSource == SyncSource.GWS_CALENDAR.wireValue && !gwsEventId.isNullOrBlank()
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
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val priorityEnum: TaskPriority
        get() = TaskPriority.fromWire(priority)

    val hasCoordinates: Boolean
        get() = latitude != null && longitude != null

    val isSyncedWithGws: Boolean
        get() = syncSource == SyncSource.GWS_TASKS.wireValue && !gwsTaskId.isNullOrBlank()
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
    val isSyncedWithGws: Boolean
        get() = syncSource == SyncSource.GWS_DRIVE.wireValue && !gwsFileId.isNullOrBlank()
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
    val category: String = PlaceCategory.CUSTOM.wireValue,
    val memo: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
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
    val subtitle: String?
)

data class PlaceSearchResult(
    val displayName: String,
    val shortName: String,
    val latitude: Double,
    val longitude: Double
)

data class GwsSyncState(
    val connected: Boolean = false,
    val syncing: Boolean = false,
    val lastSyncMillis: Long? = null,
    val calendarCount: Int = 0,
    val tasksCount: Int = 0,
    val driveNotesCount: Int = 0,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

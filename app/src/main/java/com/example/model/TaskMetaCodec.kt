package com.example.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

/**
 * Encodes and decodes LinkPlan task extensions (parent/subtask IDs and recurrence metadata)
 * inside Firestore's existing whitelisted `notes` string field so existing Firestore rules
 * and existing Task documents remain 100% compatible without schema-breaking changes.
 *
 * Google Tasks sync always receives only the clean user-facing `task.notes` (metadata stripped).
 */
@JsonClass(generateAdapter = true)
internal data class TaskMetaPayload(
    @Json(name = "p") val parentTaskId: String? = null,
    @Json(name = "gp") val gwsParentTaskId: String? = null,
    @Json(name = "rf") val recurrenceFrequency: String? = null,
    @Json(name = "ri") val recurrenceInterval: Int? = null,
    @Json(name = "rd") val recurrenceDays: List<Int>? = null,
    @Json(name = "re") val recurrenceEndDate: Long? = null,
    @Json(name = "rc") val recurrenceMaxCount: Int? = null,
    @Json(name = "rs") val recurrenceStopped: Boolean? = null,
    @Json(name = "sid") val seriesId: String? = null,
    @Json(name = "oi") val occurrenceIndex: Int? = null,
    @Json(name = "ok") val instanceKey: String? = null
)

object TaskMetaCodec {
    private const val META_PREFIX = "\n\n[[lp:taskmeta:"
    private const val META_PREFIX_NO_NEWLINE = "[[lp:taskmeta:"
    private const val META_SUFFIX = "]]"
    private const val MAX_FIRESTORE_NOTES_LEN = 5000

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val adapter = moshi.adapter(TaskMetaPayload::class.java)

    fun decodeTask(rawTask: TaskItem): TaskItem {
        val rawNotes = rawTask.notes ?: return rawTask
        val markerIdx = rawNotes.lastIndexOf(META_PREFIX_NO_NEWLINE)
        if (markerIdx < 0) return rawTask
        val endIdx = rawNotes.indexOf(META_SUFFIX, startIndex = markerIdx + META_PREFIX_NO_NEWLINE.length)
        if (endIdx < 0) return rawTask

        val jsonStr = rawNotes.substring(markerIdx + META_PREFIX_NO_NEWLINE.length, endIdx)
        val payload = runCatching { adapter.fromJson(jsonStr) }.getOrNull() ?: return rawTask

        val userNotes = rawNotes.substring(0, markerIdx).trimEnd().takeIf { it.isNotBlank() }
        val freq = RecurrenceFrequency.fromWire(payload.recurrenceFrequency)
        val rule = if (freq != RecurrenceFrequency.NONE) {
            TaskRecurrenceRule(
                frequency = freq,
                interval = (payload.recurrenceInterval ?: 1).coerceAtLeast(1),
                daysOfWeek = payload.recurrenceDays.orEmpty().filter { it in 1..7 }.distinct().sorted(),
                endDateEpochMillis = payload.recurrenceEndDate,
                maxOccurrences = payload.recurrenceMaxCount?.takeIf { it > 0 },
                stopped = payload.recurrenceStopped == true
            )
        } else {
            null
        }

        return rawTask.copy(
            notes = userNotes,
            parentTaskId = payload.parentTaskId?.takeIf { it.isNotBlank() },
            gwsParentTaskId = payload.gwsParentTaskId?.takeIf { it.isNotBlank() },
            recurrenceRule = rule,
            recurrenceSeriesId = payload.seriesId?.takeIf { it.isNotBlank() },
            recurrenceOccurrenceIndex = payload.occurrenceIndex,
            recurrenceInstanceKey = payload.instanceKey?.takeIf { it.isNotBlank() }
        )
    }

    fun encodeNotesForFirestore(task: TaskItem): String? {
        val cleanUserNotes = stripMetadataFromText(task.notes)?.trim().orEmpty()
        val rule = task.recurrenceRule?.takeIf { it.frequency != RecurrenceFrequency.NONE }
        val hasMeta = !task.parentTaskId.isNullOrBlank() ||
            !task.gwsParentTaskId.isNullOrBlank() ||
            rule != null ||
            !task.recurrenceSeriesId.isNullOrBlank() ||
            task.recurrenceOccurrenceIndex != null ||
            !task.recurrenceInstanceKey.isNullOrBlank()

        if (!hasMeta) {
            return cleanUserNotes.take(MAX_FIRESTORE_NOTES_LEN).takeIf { it.isNotEmpty() }
        }

        val payload = TaskMetaPayload(
            parentTaskId = task.parentTaskId?.takeIf { it.isNotBlank() },
            gwsParentTaskId = task.gwsParentTaskId?.takeIf { it.isNotBlank() },
            recurrenceFrequency = rule?.frequency?.wireValue,
            recurrenceInterval = rule?.interval?.coerceAtLeast(1),
            recurrenceDays = rule?.daysOfWeek?.takeIf { it.isNotEmpty() },
            recurrenceEndDate = rule?.endDateEpochMillis,
            recurrenceMaxCount = rule?.maxOccurrences?.takeIf { it > 0 },
            recurrenceStopped = rule?.stopped?.takeIf { it },
            seriesId = task.recurrenceSeriesId?.takeIf { it.isNotBlank() },
            occurrenceIndex = task.recurrenceOccurrenceIndex,
            instanceKey = task.recurrenceInstanceKey?.takeIf { it.isNotBlank() }
        )
        val json = adapter.toJson(payload)
        val suffixBlock = if (cleanUserNotes.isEmpty()) {
            "$META_PREFIX_NO_NEWLINE$json$META_SUFFIX"
        } else {
            "$META_PREFIX$json$META_SUFFIX"
        }
        val maxUserLen = (MAX_FIRESTORE_NOTES_LEN - suffixBlock.length).coerceAtLeast(0)
        return (cleanUserNotes.take(maxUserLen) + suffixBlock).take(MAX_FIRESTORE_NOTES_LEN)
    }

    fun stripMetadataFromText(raw: String?): String? {
        if (raw == null) return null
        val markerIdx = raw.lastIndexOf(META_PREFIX_NO_NEWLINE)
        if (markerIdx < 0) return raw
        val endIdx = raw.indexOf(META_SUFFIX, startIndex = markerIdx + META_PREFIX_NO_NEWLINE.length)
        if (endIdx < 0) return raw
        return raw.substring(0, markerIdx).trimEnd().takeIf { it.isNotBlank() }
    }
}

package com.example.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

/**
 * Encodes and decodes Google Calendar `eventType` / `workingLocationProperties` and
 * overlap-priority metadata inside Firestore's existing whitelisted `description` string field
 * so existing `firestore.rules` and existing Event documents remain 100% compatible without
 * schema-breaking changes.
 *
 * Google Calendar push operations always strip this metadata envelope before sending descriptions.
 */
@JsonClass(generateAdapter = true)
internal data class EventMetaPayload(
    @Json(name = "et") val eventType: String? = null,
    @Json(name = "wt") val workingLocationType: String? = null,
    @Json(name = "wl") val workingLocationLabel: String? = null,
    @Json(name = "re") val recurringEventId: String? = null,
    @Json(name = "os") val originalStartTime: String? = null,
    @Json(name = "cr") val createdEpochMillis: Long? = null
)

object EventMetaCodec {
    private const val META_PREFIX = "\n\n[[lp:eventmeta:"
    private const val META_PREFIX_NO_NEWLINE = "[[lp:eventmeta:"
    private const val META_SUFFIX = "]]"
    private const val MAX_FIRESTORE_DESC_LEN = 5000

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val adapter = moshi.adapter(EventMetaPayload::class.java)

    fun decodeEvent(rawEvent: ScheduleEvent): ScheduleEvent {
        val rawDesc = rawEvent.description ?: return rawEvent
        val markerIdx = rawDesc.lastIndexOf(META_PREFIX_NO_NEWLINE)
        if (markerIdx < 0) return rawEvent
        val endIdx = rawDesc.indexOf(META_SUFFIX, startIndex = markerIdx + META_PREFIX_NO_NEWLINE.length)
        if (endIdx < 0) return rawEvent

        val jsonStr = rawDesc.substring(markerIdx + META_PREFIX_NO_NEWLINE.length, endIdx)
        val payload = runCatching { adapter.fromJson(jsonStr) }.getOrNull() ?: return rawEvent

        val userDesc = rawDesc.substring(0, markerIdx).trimEnd().takeIf { it.isNotBlank() }
        return rawEvent.copy(
            description = userDesc,
            eventType = payload.eventType?.trim()?.takeIf { it.isNotEmpty() },
            workingLocationType = payload.workingLocationType?.trim()?.takeIf { it.isNotEmpty() },
            workingLocationLabel = payload.workingLocationLabel?.trim()?.takeIf { it.isNotEmpty() },
            gwsRecurringEventId = payload.recurringEventId?.trim()?.takeIf { it.isNotEmpty() },
            gwsOriginalStartTime = payload.originalStartTime?.trim()?.takeIf { it.isNotEmpty() },
            gwsCreatedEpochMillis = payload.createdEpochMillis
        )
    }

    fun encodeDescriptionForFirestore(event: ScheduleEvent): String? {
        val cleanUserDesc = stripMetadataFromText(event.description)?.trim().orEmpty()
        val cleanEventType = event.eventType?.trim()?.takeIf { it.isNotEmpty() }
        val cleanWlType = event.workingLocationType?.trim()?.takeIf { it.isNotEmpty() }
        val cleanWlLabel = event.workingLocationLabel?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRecurringId = event.gwsRecurringEventId?.trim()?.takeIf { it.isNotEmpty() }
        val cleanOrigStart = event.gwsOriginalStartTime?.trim()?.takeIf { it.isNotEmpty() }
        val createdMs = event.gwsCreatedEpochMillis

        val hasMeta = cleanEventType != null ||
            cleanWlType != null ||
            cleanWlLabel != null ||
            cleanRecurringId != null ||
            cleanOrigStart != null ||
            createdMs != null

        if (!hasMeta) {
            return cleanUserDesc.take(MAX_FIRESTORE_DESC_LEN).takeIf { it.isNotEmpty() }
        }

        val payload = EventMetaPayload(
            eventType = cleanEventType,
            workingLocationType = cleanWlType,
            workingLocationLabel = cleanWlLabel,
            recurringEventId = cleanRecurringId,
            originalStartTime = cleanOrigStart,
            createdEpochMillis = createdMs
        )
        val json = adapter.toJson(payload)
        val suffixBlock = if (cleanUserDesc.isEmpty()) {
            "$META_PREFIX_NO_NEWLINE$json$META_SUFFIX"
        } else {
            "$META_PREFIX$json$META_SUFFIX"
        }
        val maxUserLen = (MAX_FIRESTORE_DESC_LEN - suffixBlock.length).coerceAtLeast(0)
        return (cleanUserDesc.take(maxUserLen) + suffixBlock).take(MAX_FIRESTORE_DESC_LEN)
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

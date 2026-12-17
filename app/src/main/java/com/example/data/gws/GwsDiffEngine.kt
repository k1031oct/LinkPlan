package com.example.data.gws

import com.example.model.CalendarDomainLogic
import com.example.model.DriveDomainLogic
import com.example.model.DriveFileMeta
import com.example.model.EventMetaCodec
import com.example.model.HtmlEntityDecoder
import com.example.model.NoteFileMetaCodec
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.ScheduleEvent
import com.example.model.SyncSource
import com.example.model.TaskDomainLogic
import com.example.model.TaskItem
import com.example.model.TaskMetaCodec
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Thrown when a stored incremental sync token (Calendar syncToken, Drive pageToken, or Tasks updatedMin)
 * is rejected by Google APIs (typically HTTP 410 GONE or HTTP 400 invalid sync token) and requires
 * clearing the token and performing a clean full resync.
 */
class SyncTokenExpiredException(
    val statusCode: Int = 410,
    message: String = "Incremental sync token expired"
) : IllegalStateException(message)

internal fun isSyncTokenInvalidError(error: Throwable): Boolean {
    if (error is SyncTokenExpiredException) return true
    if (error is HttpException && (error.code() == 410 || error.code() == 400)) return true
    return false
}

data class IncrementalSyncMetrics(
    val changedCount: Int = 0,
    val upsertedCount: Int = 0,
    val deletedCount: Int = 0,
    val skippedUnchangedCount: Int = 0,
    val usedIncremental: Boolean = false,
    val fellBackToFullSync: Boolean = false
)

internal object GwsDateParsing {
    fun formatIsoDateTimeUtc(epochMillis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(epochMillis))
    }

    fun formatLocalDate(epochMillis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getDefault()
        return sdf.format(Date(epochMillis))
    }

    fun parseGwsDateTime(dt: GwsCalendarEventDateTime?): Long? {
        if (dt == null) return null
        dt.dateTime?.let { parseIsoDateTime(it)?.let { ms -> return ms } }
        dt.date?.let { dateStr ->
            return try {
                val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                sdf.timeZone = TimeZone.getDefault()
                sdf.parse(dateStr)?.time
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    fun parseIsoDateTime(iso: String): Long? {
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                if (pattern.endsWith("'Z'")) {
                    sdf.timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = sdf.parse(iso)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // Try next pattern
            }
        }
        return null
    }
}

/**
 * Pure content-equality comparators and incremental diff coordinators for Google Calendar,
 * Google Tasks, and Google Drive. Keeps network orchestration decoupled from Android/Retrofit
 * so every diff rule (add/update/delete, 410 fallback, partial failure preservation, zero
 * redundant writes) is directly unit-testable on the JVM.
 */
object GwsDiffEngine {
    /**
     * Per-calendar backfill version for Google Calendar `workingLocation` metadata.
     * Any calendar stored at version < CALENDAR_BACKFILL_VERSION performs a one-time full fetch
     * over the sync window (`now - 60d .. now + 180d`) without wiping existing records first,
     * updating previously synced events in place (preserving document IDs) and advancing this
     * version ONLY after the batch commit succeeds.
     */
    const val CALENDAR_BACKFILL_VERSION = 2

    /**
     * Explicit `eventTypes` list for primary calendars per Google Calendar API v3:
     * includes all standard types so no previously visible events are dropped, plus `workingLocation`.
     */
    val PRIMARY_CALENDAR_EVENT_TYPES: List<String> = listOf(
        "default",
        "focusTime",
        "fromGmail",
        "outOfOffice",
        "birthday",
        "workingLocation"
    )

    fun isPrimaryCalendar(calendarId: String, primaryCalendarId: String?): Boolean =
        calendarId == "primary" || (!primaryCalendarId.isNullOrBlank() && calendarId == primaryCalendarId)

    /**
     * Google Calendar API only supports `workingLocation` events on primary calendars.
     * Secondary/shared calendars omit `eventTypes` to preserve standard event sync without HTTP 400 errors.
     */
    fun resolveEventTypesForCalendar(calendarId: String, primaryCalendarId: String?): List<String>? =
        if (isPrimaryCalendar(calendarId, primaryCalendarId)) PRIMARY_CALENDAR_EVENT_TYPES else null

    /**
     * Executes a full-sync calendar page fetch with `eventTypes` and falls back cleanly to
     * `eventTypes = null` if the server returns HTTP 400 for `eventTypes` on a full fetch,
     * ensuring normal events are never lost.
     */
    suspend fun fetchEventsPageWithEventTypesFallback(
        eventTypes: List<String>?,
        syncToken: String?,
        isEventTypesRejectedError: (Throwable) -> Boolean = { it is HttpException && it.code() == 400 },
        onFallbackTriggered: () -> Unit = {},
        block: suspend (effectiveEventTypes: List<String>?) -> GwsCalendarEventsResponse
    ): GwsCalendarEventsResponse {
        if (eventTypes == null || syncToken != null) {
            return block(eventTypes)
        }
        return try {
            block(eventTypes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isEventTypesRejectedError(e)) {
                onFallbackTriggered()
                block(null)
            } else {
                throw e
            }
        }
    }

    fun isEventContentEqual(existing: ScheduleEvent?, candidate: ScheduleEvent): Boolean {
        if (existing == null || existing.id.isBlank()) return false
        return existing.title.trim().take(200) == candidate.title.trim().take(200) &&
            EventMetaCodec.encodeDescriptionForFirestore(existing) ==
            EventMetaCodec.encodeDescriptionForFirestore(candidate) &&
            existing.startEpochMillis == candidate.startEpochMillis &&
            existing.endEpochMillis == candidate.endEpochMillis &&
            existing.allDay == candidate.allDay &&
            existing.colorKey == candidate.colorKey &&
            existing.locationName?.trim()?.take(300)?.takeIf { it.isNotEmpty() } ==
            candidate.locationName?.trim()?.take(300)?.takeIf { it.isNotEmpty() } &&
            existing.locationAddress?.trim()?.take(500)?.takeIf { it.isNotEmpty() } ==
            candidate.locationAddress?.trim()?.take(500)?.takeIf { it.isNotEmpty() } &&
            existing.syncSource == candidate.syncSource &&
            existing.gwsEventId == candidate.gwsEventId &&
            existing.gwsCalendarId == candidate.gwsCalendarId &&
            existing.eventType == candidate.eventType &&
            existing.workingLocationType == candidate.workingLocationType &&
            existing.workingLocationLabel == candidate.workingLocationLabel &&
            existing.gwsRecurringEventId == candidate.gwsRecurringEventId &&
            existing.gwsOriginalStartTime == candidate.gwsOriginalStartTime &&
            existing.gwsCreatedEpochMillis == candidate.gwsCreatedEpochMillis
    }

    fun isTaskContentEqual(existing: TaskItem?, candidate: TaskItem): Boolean {
        if (existing == null || existing.id.isBlank()) return false
        val existingNotes = TaskMetaCodec.encodeNotesForFirestore(existing)?.take(5000)?.takeIf { it.isNotEmpty() }
        val candidateNotes = TaskMetaCodec.encodeNotesForFirestore(candidate)?.take(5000)?.takeIf { it.isNotEmpty() }
        return existing.title.trim().take(200) == candidate.title.trim().take(200) &&
            existingNotes == candidateNotes &&
            existing.completed == candidate.completed &&
            existing.priority == candidate.priority &&
            existing.dueEpochMillis == candidate.dueEpochMillis &&
            existing.syncSource == candidate.syncSource &&
            existing.gwsTaskId == candidate.gwsTaskId &&
            existing.gwsTaskListId == candidate.gwsTaskListId &&
            existing.gwsTaskListTitle == candidate.gwsTaskListTitle &&
            existing.parentTaskId == candidate.parentTaskId &&
            existing.gwsParentTaskId == candidate.gwsParentTaskId
    }

    fun isNoteContentEqual(existing: NoteItem?, candidate: NoteItem): Boolean {
        if (existing == null || existing.id.isBlank()) return false
        return existing.title.trim().take(200) == candidate.title.trim().take(200) &&
            existing.content.take(50_000) == candidate.content.take(50_000) &&
            existing.pinned == candidate.pinned &&
            existing.colorKey == candidate.colorKey &&
            existing.tags == candidate.tags &&
            existing.syncSource == candidate.syncSource &&
            existing.gwsFileId == candidate.gwsFileId &&
            existing.gwsMimeType == candidate.gwsMimeType &&
            existing.gwsWebViewLink == candidate.gwsWebViewLink
    }

    fun buildTaskFingerprint(dto: GwsTaskDto): String = listOf(
        dto.etag.orEmpty(),
        dto.updated.orEmpty(),
        dto.title.orEmpty(),
        dto.status.orEmpty(),
        dto.due.orEmpty(),
        dto.parent.orEmpty(),
        dto.notes.orEmpty(),
        (dto.deleted == true).toString()
    ).joinToString("|")

    fun buildDriveFileFingerprint(dto: GwsDriveFileDto): String = listOf(
        dto.modifiedTime.orEmpty(),
        dto.name.orEmpty(),
        dto.mimeType.orEmpty(),
        dto.size.orEmpty(),
        dto.webViewLink.orEmpty(),
        dto.thumbnailLink.orEmpty(),
        dto.parents?.firstOrNull().orEmpty(),
        (dto.trashed == true).toString()
    ).joinToString("|")

    /**
     * Incremental Google Calendar sync per calendar using `syncToken` / `nextSyncToken`:
     * - When `syncToken` is available: omits `timeMin`, `timeMax`, and `orderBy` per Calendar v3 spec.
     * - On HTTP 410 GONE / 400 invalid token: clears the stored token and falls back cleanly to full sync.
     * - Deletes local events ONLY on explicit `status == "cancelled"`.
     * - Skips unchanged events (zero redundant writes).
     * - Advances a calendar's `syncToken` ONLY after its batch commit succeeds.
     * - On partial failure across multiple calendars, retains unaffected calendars' data & advances only
     *   the tokens of calendars that succeeded.
     */
    suspend fun syncCalendarsIncremental(
        userId: String,
        targetCalendars: List<String>,
        existingEvents: List<ScheduleEvent>,
        syncStateStore: GwsSyncStateStore,
        nowMillis: Long = System.currentTimeMillis(),
        requiredBackfillVersion: Int = CALENDAR_BACKFILL_VERSION,
        fetchEventsPage: suspend (
            calendarId: String,
            syncToken: String?,
            timeMin: String?,
            timeMax: String?,
            pageToken: String?
        ) -> GwsCalendarEventsResponse,
        commitCalendarBatch: suspend (
            upserts: List<ScheduleEvent>,
            deleteIds: List<String>
        ) -> Result<Int>
    ): IncrementalSyncMetrics {
        val timeMin = GwsDateParsing.formatIsoDateTimeUtc(nowMillis - 60L * 86_400_000L)
        val timeMax = GwsDateParsing.formatIsoDateTimeUtc(nowMillis + 180L * 86_400_000L)

        val existingByCalAndEventId = existingEvents
            .filter { !it.gwsEventId.isNullOrBlank() && !it.gwsCalendarId.isNullOrBlank() }
            .associateBy { "${it.gwsCalendarId!!.trim()}:${it.gwsEventId!!.trim()}" }
            .toMutableMap()
        val legacyByEventId = existingEvents
            .filter { !it.gwsEventId.isNullOrBlank() && it.gwsCalendarId.isNullOrBlank() }
            .associateBy { it.gwsEventId!!.trim() }
            .toMutableMap()

        var totalUpserts = 0
        var totalDeletes = 0
        var totalSkipped = 0
        var anyIncremental = false
        var anyFallback = false
        var calendarSuccesses = 0
        var firstError: Exception? = null

        for (calId in targetCalendars) {
            try {
                val storedToken = syncStateStore.getCalendarSyncToken(userId, calId)
                val needsBackfill = syncStateStore.getCalendarBackfillVersion(userId, calId) < requiredBackfillVersion
                // One-time backfill ignores pre-upgrade syncToken so existing workingLocation events
                // are re-fetched with eventType/workingLocationProperties and updated in place.
                var activeToken = if (needsBackfill) null else storedToken
                var fellBack = false

                suspend fun fetchAllPages(tokenToUse: String?): Pair<List<GwsCalendarEventDto>, String?> {
                    val items = mutableListOf<GwsCalendarEventDto>()
                    var pageToken: String? = null
                    var nextSyncToken: String? = null
                    var pageCount = 0
                    do {
                        val resp = fetchEventsPage(
                            calId,
                            tokenToUse,
                            if (tokenToUse == null) timeMin else null,
                            if (tokenToUse == null) timeMax else null,
                            pageToken
                        )
                        items += resp.items.orEmpty()
                        pageToken = resp.nextPageToken?.takeIf { it.isNotBlank() }
                        if (!resp.nextSyncToken.isNullOrBlank()) {
                            nextSyncToken = resp.nextSyncToken
                        }
                        pageCount++
                    } while (pageToken != null && pageCount < 8)
                    return items to nextSyncToken
                }

                val (dtos, nextSyncToken) = try {
                    if (activeToken != null) {
                        anyIncremental = true
                    }
                    fetchAllPages(activeToken)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (activeToken != null && isSyncTokenInvalidError(e)) {
                        // Token expired (410) or rejected (400): clear only this calendar's token and resync cleanly
                        syncStateStore.clearCalendarSyncToken(userId, calId)
                        activeToken = null
                        fellBack = true
                        anyFallback = true
                        fetchAllPages(null)
                    } else {
                        throw e
                    }
                }

                val upserts = mutableListOf<ScheduleEvent>()
                val deleteIds = mutableListOf<String>()
                var calSkipped = 0

                for (dto in dtos) {
                    val gwsId = dto.id?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    val matched = existingByCalAndEventId["$calId:$gwsId"] ?: legacyByEventId[gwsId]

                    if (dto.status == "cancelled") {
                        // Explicit cancellation from GWS diff: delete only matching synced event
                        if (matched != null && matched.id.isNotBlank()) {
                            deleteIds += matched.id
                            existingByCalAndEventId.remove("$calId:$gwsId")
                            legacyByEventId.remove(gwsId)
                        }
                        continue
                    }

                    val isAllDay = dto.start?.date != null && dto.start.dateTime == null
                    val startMs = GwsDateParsing.parseGwsDateTime(dto.start) ?: continue
                    val rawEndMs = GwsDateParsing.parseGwsDateTime(dto.end)
                    val endMs = if (isAllDay) {
                        if (rawEndMs != null && rawEndMs > startMs) {
                            (rawEndMs - 1L).coerceAtLeast(startMs)
                        } else {
                            CalendarDomainLogic.endOfDayInclusiveMillis(startMs)
                        }
                    } else {
                        rawEndMs?.coerceAtLeast(startMs) ?: (startMs + 3_600_000L)
                    }

                    val rawEventType = dto.eventType?.trim()?.takeIf { it.isNotEmpty() }
                    val isWorkingLocation = rawEventType == ScheduleEvent.EVENT_TYPE_WORKING_LOCATION
                    val storedEventType = rawEventType?.takeIf { it != ScheduleEvent.EVENT_TYPE_DEFAULT }
                    val wlProps = if (isWorkingLocation) dto.workingLocationProperties else null
                    val wlType = wlProps?.type?.trim()?.takeIf { it.isNotEmpty() }
                    val wlLabel = if (isWorkingLocation && wlProps != null) {
                        when (wlType) {
                            ScheduleEvent.WL_TYPE_HOME_OFFICE -> null
                            ScheduleEvent.WL_TYPE_OFFICE_LOCATION ->
                                wlProps.officeLocation?.label?.trim()?.takeIf { it.isNotEmpty() }
                            ScheduleEvent.WL_TYPE_CUSTOM_LOCATION ->
                                wlProps.customLocation?.label?.trim()?.takeIf { it.isNotEmpty() }
                            else ->
                                wlProps.officeLocation?.label?.trim()?.takeIf { it.isNotEmpty() }
                                    ?: wlProps.customLocation?.label?.trim()?.takeIf { it.isNotEmpty() }
                        }
                    } else {
                        null
                    }
                    val gwsRecurringId = if (isWorkingLocation) {
                        dto.recurringEventId?.trim()?.takeIf { it.isNotEmpty() }
                    } else {
                        null
                    }
                    val gwsOrigStart = if (isWorkingLocation) {
                        (dto.originalStartTime?.dateTime ?: dto.originalStartTime?.date)
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                    } else {
                        null
                    }
                    val gwsCreatedMs = if (isWorkingLocation) {
                        dto.created?.let { GwsDateParsing.parseIsoDateTime(it) }
                    } else {
                        null
                    }

                    val fallbackWlTitle = if (isWorkingLocation) {
                        when (wlType) {
                            ScheduleEvent.WL_TYPE_HOME_OFFICE -> "自宅"
                            ScheduleEvent.WL_TYPE_OFFICE_LOCATION -> wlLabel ?: "オフィス"
                            ScheduleEvent.WL_TYPE_CUSTOM_LOCATION -> wlLabel ?: "(勤務場所)"
                            else -> wlLabel ?: "(勤務場所)"
                        }
                    } else {
                        "(タイトルなし)"
                    }

                    val candidate = ScheduleEvent(
                        id = matched?.id ?: "",
                        userId = userId,
                        title = dto.summary?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackWlTitle,
                        description = EventMetaCodec.stripMetadataFromText(dto.description)?.takeIf { it.isNotBlank() },
                        startEpochMillis = startMs,
                        endEpochMillis = endMs,
                        allDay = isAllDay,
                        colorKey = matched?.colorKey ?: "INDIGO",
                        locationName = dto.location?.trim()?.takeIf { it.isNotEmpty() } ?: matched?.locationName,
                        locationAddress = matched?.locationAddress ?: dto.location?.trim()?.takeIf { it.isNotEmpty() },
                        latitude = matched?.latitude,
                        longitude = matched?.longitude,
                        placeId = matched?.placeId,
                        syncSource = SyncSource.GWS_CALENDAR.wireValue,
                        gwsEventId = gwsId,
                        gwsCalendarId = calId,
                        eventType = storedEventType,
                        workingLocationType = wlType,
                        workingLocationLabel = wlLabel,
                        gwsRecurringEventId = gwsRecurringId,
                        gwsOriginalStartTime = gwsOrigStart,
                        gwsCreatedEpochMillis = gwsCreatedMs
                    )

                    if (isEventContentEqual(matched, candidate)) {
                        calSkipped++
                        continue
                    }
                    upserts += candidate
                }

                if (upserts.isNotEmpty() || deleteIds.isNotEmpty()) {
                    val commitRes = commitCalendarBatch(upserts, deleteIds)
                    if (commitRes.isFailure) {
                        throw (commitRes.exceptionOrNull()
                            ?: IllegalStateException("カレンダー差分の保存に失敗しました。"))
                    }
                }

                // Mark backfill complete & advance syncToken ONLY after this calendar's diff commit succeeded
                syncStateStore.markCacheValid(userId)
                if (needsBackfill) {
                    syncStateStore.setCalendarBackfillVersion(userId, calId, requiredBackfillVersion)
                }
                if (!nextSyncToken.isNullOrBlank()) {
                    syncStateStore.setCalendarSyncToken(userId, calId, nextSyncToken)
                }

                totalUpserts += upserts.size
                totalDeletes += deleteIds.size
                totalSkipped += calSkipped
                if (fellBack) anyFallback = true
                calendarSuccesses++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isGwsAuthError(e)) throw e
                if (firstError == null) firstError = e
            }
        }

        if (calendarSuccesses == 0 && firstError != null) {
            throw firstError
        }

        return IncrementalSyncMetrics(
            changedCount = totalUpserts + totalDeletes,
            upsertedCount = totalUpserts,
            deletedCount = totalDeletes,
            skippedUnchangedCount = totalSkipped,
            usedIncremental = anyIncremental,
            fellBackToFullSync = anyFallback
        )
    }

    /**
     * Incremental Google Tasks sync per task list using `updatedMin` + `showDeleted=true` +
     * per-task content/etag fingerprints:
     * - Skips unchanged tasks via fingerprint & content comparison (0 writes).
     * - Deletes local tasks ONLY when `dto.deleted == true`.
     * - Falls back to full fetch if `updatedMin` is rejected (400/410).
     * - Advances `updatedMin` & fingerprints per list ONLY after that list's batch commit succeeds.
     */
    suspend fun syncTasksIncremental(
        userId: String,
        taskLists: List<GwsTaskListDto>,
        existingTasks: List<TaskItem>,
        syncStateStore: GwsSyncStateStore,
        nowMillis: Long = System.currentTimeMillis(),
        fetchTasksPage: suspend (
            taskListId: String,
            updatedMin: String?,
            pageToken: String?
        ) -> GwsTasksResponse,
        commitTasksBatch: suspend (
            upserts: List<TaskItem>,
            deleteIds: List<String>
        ) -> Result<Map<String, String>>
    ): IncrementalSyncMetrics {
        val existingByGwsId = existingTasks
            .filter { !it.gwsTaskId.isNullOrBlank() }
            .associateBy { it.gwsTaskId!! }
            .toMutableMap()

        val gwsIdToLocalId = mutableMapOf<String, String>()
        existingByGwsId.forEach { (gwsId, task) ->
            if (task.id.isNotBlank()) gwsIdToLocalId[gwsId] = task.id
        }

        var totalUpserts = 0
        var totalDeletes = 0
        var totalSkipped = 0
        var anyIncremental = false
        var anyFallback = false
        var listSuccesses = 0
        var firstError: Exception? = null
        val savedTasksForParentPass = mutableListOf<TaskItem>()

        for (listDto in taskLists.take(5)) {
            val listId = listDto.id?.takeIf { it.isNotBlank() } ?: continue
            val listTitle = listDto.title?.takeIf { it.isNotBlank() } ?: "マイタスク"
            val fpKey = "tasks:$listId"

            try {
                val storedUpdatedMin = syncStateStore.getTasksUpdatedMin(userId, listId)
                val storedFingerprints = syncStateStore.getFingerprints(userId, fpKey).toMutableMap()

                suspend fun fetchAllPages(updatedMinToUse: String?): List<GwsTaskDto> {
                    val items = mutableListOf<GwsTaskDto>()
                    var pageToken: String? = null
                    var pages = 0
                    do {
                        val resp = fetchTasksPage(listId, updatedMinToUse, pageToken)
                        items += resp.items.orEmpty()
                        pageToken = resp.nextPageToken?.takeIf { it.isNotBlank() }
                        pages++
                    } while (pageToken != null && pages < 6)
                    return items
                }

                val dtos = try {
                    if (storedUpdatedMin != null) anyIncremental = true
                    fetchAllPages(storedUpdatedMin)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (storedUpdatedMin != null && isSyncTokenInvalidError(e)) {
                        syncStateStore.clearTasksUpdatedMin(userId, listId)
                        anyFallback = true
                        fetchAllPages(null)
                    } else {
                        throw e
                    }
                }

                val upserts = mutableListOf<TaskItem>()
                val deleteIds = mutableListOf<String>()
                var listSkipped = 0
                var maxUpdatedMillis = storedUpdatedMin?.let { GwsDateParsing.parseIsoDateTime(it) } ?: 0L

                for (dto in dtos) {
                    val gwsTaskId = dto.id?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    dto.updated?.let { GwsDateParsing.parseIsoDateTime(it) }?.let { ms ->
                        if (ms > maxUpdatedMillis) maxUpdatedMillis = ms
                    }
                    val matched = existingByGwsId[gwsTaskId]

                    if (dto.deleted == true) {
                        if (matched != null && matched.id.isNotBlank()) {
                            deleteIds += matched.id
                            existingByGwsId.remove(gwsTaskId)
                        }
                        storedFingerprints.remove(gwsTaskId)
                        continue
                    }

                    val title = dto.title?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    val fp = buildTaskFingerprint(dto)
                    if (matched != null && storedFingerprints[gwsTaskId] == fp) {
                        listSkipped++
                        continue
                    }

                    val dueMs = dto.due?.let { GwsDateParsing.parseIsoDateTime(it) }
                    val gwsParentId = dto.parent?.trim()?.takeIf { it.isNotEmpty() }
                    val initialParentLocalId = when {
                        gwsParentId != null -> gwsIdToLocalId[gwsParentId] ?: matched?.parentTaskId
                        else -> null
                    }
                    val candidate = TaskItem(
                        id = matched?.id ?: "",
                        userId = userId,
                        title = title,
                        notes = TaskMetaCodec.stripMetadataFromText(dto.notes)?.takeIf { it.isNotBlank() },
                        completed = dto.status == "completed",
                        priority = matched?.priority ?: "MEDIUM",
                        dueEpochMillis = dueMs,
                        locationName = matched?.locationName,
                        latitude = matched?.latitude,
                        longitude = matched?.longitude,
                        placeId = matched?.placeId,
                        syncSource = SyncSource.GWS_TASKS.wireValue,
                        gwsTaskId = gwsTaskId,
                        gwsTaskListId = listId,
                        gwsTaskListTitle = listTitle,
                        parentTaskId = initialParentLocalId,
                        gwsParentTaskId = gwsParentId,
                        recurrenceRule = matched?.recurrenceRule,
                        recurrenceSeriesId = matched?.recurrenceSeriesId,
                        recurrenceOccurrenceIndex = matched?.recurrenceOccurrenceIndex,
                        recurrenceInstanceKey = matched?.recurrenceInstanceKey
                    )

                    if (isTaskContentEqual(matched, candidate)) {
                        storedFingerprints[gwsTaskId] = fp
                        listSkipped++
                        continue
                    }

                    upserts += candidate
                    storedFingerprints[gwsTaskId] = fp
                }

                if (upserts.isNotEmpty() || deleteIds.isNotEmpty()) {
                    val commitRes = commitTasksBatch(upserts, deleteIds)
                    val assigned = commitRes.getOrElse { throw it }
                    upserts.forEach { task ->
                        val gwsId = task.gwsTaskId ?: return@forEach
                        val localId = assigned[gwsId] ?: task.id
                        if (localId.isNotBlank()) {
                            gwsIdToLocalId[gwsId] = localId
                            savedTasksForParentPass += task.copy(id = localId)
                        }
                    }
                }

                // Advance updatedMin & fingerprints ONLY after commit succeeds
                val nextWatermarkMs = if (maxUpdatedMillis > 0L) {
                    maxUpdatedMillis
                } else {
                    nowMillis
                }
                syncStateStore.markCacheValid(userId)
                syncStateStore.setTasksUpdatedMin(
                    userId,
                    listId,
                    GwsDateParsing.formatIsoDateTimeUtc(nextWatermarkMs)
                )
                syncStateStore.setFingerprints(userId, fpKey, storedFingerprints)

                totalUpserts += upserts.size
                totalDeletes += deleteIds.size
                totalSkipped += listSkipped
                listSuccesses++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isGwsAuthError(e)) throw e
                if (firstError == null) firstError = e
            }
        }

        // Second pass: resolve parentTaskId for subtasks whose parent arrived later in the same diff batch
        if (savedTasksForParentPass.isNotEmpty()) {
            val allKnown = (existingTasks + savedTasksForParentPass).associateBy { it.id }.values.toList()
            val parentUpdates = savedTasksForParentPass.mapNotNull { task ->
                val gwsParent = task.gwsParentTaskId ?: return@mapNotNull null
                val resolvedParentLocalId = gwsIdToLocalId[gwsParent] ?: return@mapNotNull null
                if (resolvedParentLocalId != task.parentTaskId &&
                    !TaskDomainLogic.wouldCreateCycle(task.id, resolvedParentLocalId, allKnown)
                ) {
                    task.copy(parentTaskId = resolvedParentLocalId)
                } else {
                    null
                }
            }
            if (parentUpdates.isNotEmpty()) {
                commitTasksBatch(parentUpdates, emptyList())
            }
        }

        if (listSuccesses == 0 && firstError != null) {
            throw firstError
        }

        return IncrementalSyncMetrics(
            changedCount = totalUpserts + totalDeletes,
            upsertedCount = totalUpserts,
            deletedCount = totalDeletes,
            skippedUnchangedCount = totalSkipped,
            usedIncremental = anyIncremental,
            fellBackToFullSync = anyFallback
        )
    }

    /**
     * Incremental Google Drive sync using `changes.getStartPageToken` + `changes.list(pageToken)`:
     * - When `drivePageToken` is present: consumes only changed/removed file deltas.
     * - On HTTP 410/400: clears `drivePageToken` and falls back to initial baseline sync.
     * - Deletes local synced notes ONLY when `change.removed == true` or `file.trashed == true`.
     * - Skips re-downloading/exporting and Firestore writes when file fingerprint is unchanged.
     * - Advances `drivePageToken` & fingerprints ONLY after batch commit succeeds.
     */
    suspend fun syncDriveIncremental(
        userId: String,
        existingNotes: List<NoteItem>,
        syncStateStore: GwsSyncStateStore,
        fetchStartPageToken: suspend () -> String,
        fetchChangesPage: suspend (pageToken: String) -> GwsDriveChangesResponse,
        fetchInitialFiles: suspend () -> List<GwsDriveFileDto>,
        resolveTextContent: suspend (fileDto: GwsDriveFileDto, format: NoteFormat, matched: NoteItem?) -> String,
        commitNotesBatch: suspend (
            upserts: List<Pair<NoteItem, Boolean>>,
            deleteIds: List<String>
        ) -> Result<Int>
    ): IncrementalSyncMetrics {
        val fpKey = "drive"
        val existingByFileId = existingNotes
            .filter { !it.gwsFileId.isNullOrBlank() }
            .associateBy { it.gwsFileId!! }
            .toMutableMap()
        val storedFingerprints = syncStateStore.getFingerprints(userId, fpKey).toMutableMap()

        var activePageToken = syncStateStore.getDrivePageToken(userId)
        var usedIncremental = false
        var fellBackToFull = false

        val upserts = mutableListOf<Pair<NoteItem, Boolean>>()
        val deleteIds = mutableListOf<String>()
        var skipped = 0
        var nextPageTokenToSave: String? = null

        suspend fun processActiveFile(fileDto: GwsDriveFileDto) {
            val fileId = fileDto.id?.trim()?.takeIf { it.isNotEmpty() } ?: return
            val fileName = fileDto.name?.trim()?.takeIf { it.isNotEmpty() } ?: "無題のファイル"
            val rawMime = fileDto.mimeType ?: NoteFormat.PLAIN_TEXT_MIME
            if (!DriveDomainLogic.isSupportedNoteOrMediaFile(rawMime, fileName, fileDto.trashed == true)) {
                return
            }

            val matched = existingByFileId[fileId]
            val fp = buildDriveFileFingerprint(fileDto)
            val format = NoteFormat.fromMimeType(rawMime, fileName)
            val needsLegacyEntityRepair = matched != null &&
                format == NoteFormat.DOCUMENT &&
                HtmlEntityDecoder.containsEncodedNumericEntity(matched.content)
            if (matched != null && storedFingerprints[fileId] == fp && !needsLegacyEntityRepair) {
                skipped++
                return
            }

            val resolvedMime = when (format) {
                NoteFormat.DOCUMENT -> NoteFormat.GOOGLE_DOC_MIME
                NoteFormat.MARKDOWN -> NoteFormat.MARKDOWN_MIME
                NoteFormat.PDF -> NoteFormat.PDF_MIME
                NoteFormat.IMAGE, NoteFormat.LEGACY_TEXT -> rawMime
            }
            val bodyText = when (format) {
                NoteFormat.PDF, NoteFormat.IMAGE -> {
                    val existingMeta = matched?.fileMeta
                    val meta = DriveFileMeta(
                        fileSizeBytes = fileDto.size?.toLongOrNull() ?: existingMeta?.fileSizeBytes,
                        modifiedEpochMillis = fileDto.modifiedTime?.let { GwsDateParsing.parseIsoDateTime(it) }
                            ?: existingMeta?.modifiedEpochMillis,
                        parentFolderId = fileDto.parents?.firstOrNull() ?: existingMeta?.parentFolderId,
                        parentFolderName = existingMeta?.parentFolderName,
                        thumbnailLink = fileDto.thumbnailLink ?: existingMeta?.thumbnailLink,
                        isTrashedOrMissing = false
                    )
                    NoteFileMetaCodec.encode(meta)
                }
                NoteFormat.DOCUMENT, NoteFormat.MARKDOWN, NoteFormat.LEGACY_TEXT -> {
                    resolveTextContent(fileDto, format, matched)
                }
            }

            val displayTitle = if (format.isBinaryMedia) {
                fileName
            } else {
                fileName.removeSuffix(".txt").removeSuffix(".md").ifBlank { fileName }
            }
            val deterministicId = when {
                matched != null -> matched.id
                format.isBinaryMedia -> DriveDomainLogic.buildDeterministicDriveNoteDocId(fileId)
                else -> ""
            }
            val candidate = NoteItem(
                id = deterministicId,
                userId = userId,
                title = displayTitle.take(200),
                content = bodyText,
                pinned = matched?.pinned ?: false,
                colorKey = matched?.colorKey ?: "IVORY",
                tags = matched?.tags ?: listOf("Drive"),
                syncSource = SyncSource.GWS_DRIVE.wireValue,
                gwsFileId = fileId,
                gwsMimeType = resolvedMime,
                gwsWebViewLink = fileDto.webViewLink
            )

            if (isNoteContentEqual(matched, candidate)) {
                storedFingerprints[fileId] = fp
                skipped++
                return
            }

            val createWithExplicitId = matched == null && deterministicId.isNotBlank()
            upserts += (candidate to createWithExplicitId)
            storedFingerprints[fileId] = fp
        }

        if (activePageToken != null) {
            try {
                usedIncremental = true
                var cursor: String? = activePageToken
                var pages = 0
                val latestByFileId = linkedMapOf<String, GwsDriveChangeDto>()
                while (cursor != null && pages < 10) {
                    val resp = fetchChangesPage(cursor)
                    resp.changes.orEmpty().forEach { change ->
                        val fid = change.fileId?.trim()?.takeIf { it.isNotEmpty() }
                            ?: change.file?.id?.trim()?.takeIf { it.isNotEmpty() }
                            ?: return@forEach
                        latestByFileId[fid] = change
                    }
                    if (!resp.newStartPageToken.isNullOrBlank()) {
                        nextPageTokenToSave = resp.newStartPageToken
                    }
                    cursor = resp.nextPageToken?.takeIf { it.isNotBlank() }
                    pages++
                }

                for ((fileId, change) in latestByFileId) {
                    val fileDto = change.file
                    if (change.removed == true || fileDto?.trashed == true) {
                        val matched = existingByFileId[fileId]
                        if (matched != null && matched.id.isNotBlank()) {
                            deleteIds += matched.id
                            existingByFileId.remove(fileId)
                        }
                        storedFingerprints.remove(fileId)
                    } else if (fileDto != null) {
                        processActiveFile(fileDto)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isSyncTokenInvalidError(e)) {
                    syncStateStore.clearDrivePageToken(userId)
                    activePageToken = null
                    fellBackToFull = true
                    usedIncremental = false
                    upserts.clear()
                    deleteIds.clear()
                    skipped = 0
                } else {
                    throw e
                }
            }
        }

        if (activePageToken == null) {
            // Capture startPageToken before listing baseline files so changes during baseline scan aren't missed
            val baselineStartToken = fetchStartPageToken().takeIf { it.isNotBlank() }
            val files = fetchInitialFiles()
            for (fileDto in files) {
                processActiveFile(fileDto)
            }
            nextPageTokenToSave = baselineStartToken
        }

        if (upserts.isNotEmpty() || deleteIds.isNotEmpty()) {
            val commitRes = commitNotesBatch(upserts, deleteIds)
            if (commitRes.isFailure) {
                throw (commitRes.exceptionOrNull()
                    ?: IllegalStateException("Googleドライブ差分の保存に失敗しました。"))
            }
        }

        // Advance Drive pageToken & fingerprints ONLY after commit succeeds
        syncStateStore.markCacheValid(userId)
        if (!nextPageTokenToSave.isNullOrBlank()) {
            syncStateStore.setDrivePageToken(userId, nextPageTokenToSave)
        }
        syncStateStore.setFingerprints(userId, fpKey, storedFingerprints)

        return IncrementalSyncMetrics(
            changedCount = upserts.size + deleteIds.size,
            upsertedCount = upserts.size,
            deletedCount = deleteIds.size,
            skippedUnchangedCount = skipped,
            usedIncremental = usedIncremental,
            fellBackToFullSync = fellBackToFull
        )
    }
}

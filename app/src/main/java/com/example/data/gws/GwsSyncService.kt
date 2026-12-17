package com.example.data.gws

import com.example.data.WorkspaceRepository
import com.example.model.CalendarDomainLogic
import com.example.model.EventMetaCodec
import com.example.model.GwsCalendarInfo
import com.example.model.HolidayDayEntry
import com.example.model.ScheduleEvent
import com.example.model.SyncSource
import com.example.model.TaskItem
import com.example.model.TaskMetaCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class GwsPullSummary(
    val calendarSynced: Int,
    val tasksSynced: Int,
    val failedServices: List<String> = emptyList(),
    val partialErrorMessage: String? = null,
    val authExpired: Boolean = false
)

internal suspend fun executeGwsPullAll(
    pullCalendar: suspend () -> Int,
    pullTasks: suspend () -> Int
): Result<GwsPullSummary> {
    var successServices = 0
    val failedServices = mutableListOf<String>()
    var firstError: Throwable? = null
    var authExpired = false

    suspend fun runService(label: String, block: suspend () -> Int): Int {
        return try {
            val count = block()
            successServices++
            count
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (firstError == null) firstError = e
            if (isGwsAuthError(e)) authExpired = true
            failedServices += label
            0
        }
    }

    val calendarCount = runService("Googleカレンダー", pullCalendar)
    val tasksCount = runService("Googleタスク", pullTasks)

    return if (successServices == 0) {
        Result.failure(firstError ?: IllegalStateException("同期中にエラーが発生しました。"))
    } else {
        val partialMsg = if (failedServices.isEmpty()) {
            null
        } else {
            val detail = firstError?.localizedMessage?.takeIf { it.isNotBlank() }
            if (detail != null) {
                "${failedServices.joinToString("・")}の同期に失敗しました（$detail）"
            } else {
                "${failedServices.joinToString("・")}の同期に失敗しました"
            }
        }
        Result.success(
            GwsPullSummary(
                calendarSynced = calendarCount,
                tasksSynced = tasksCount,
                failedServices = failedServices,
                partialErrorMessage = partialMsg,
                authExpired = authExpired
            )
        )
    }
}

/**
 * Syncs Google Calendar (events + read-only holidays) and Google Tasks using incremental
 * diff tokens (`syncToken` / `updatedMin`). Google Drive operations live in
 * `LinkPlanDriveRepository` and `DriveNoteBodyManager` under `drive.file` only.
 */
class GwsSyncService(
    private val workspaceRepository: WorkspaceRepository,
    private val syncStateStore: GwsSyncStateStore = InMemoryGwsSyncStateStore(),
    private val calendarApi: GoogleCalendarApi = GwsApiFactory.calendarApi,
    private val tasksApi: GoogleTasksApi = GwsApiFactory.tasksApi
) {
    private fun bearer(token: String) = GwsApiFactory.bearer(token)

    suspend fun syncAllFromGws(
        userId: String,
        accessToken: String,
        existingEvents: List<ScheduleEvent>,
        existingTasks: List<TaskItem>,
        selectedCalendarIds: Set<String>? = null,
        primaryCalendarId: String? = null
    ): Result<GwsPullSummary> = withContext(Dispatchers.IO) {
        val auth = bearer(accessToken)
        executeGwsPullAll(
            pullCalendar = {
                pullCalendarEvents(
                    userId = userId,
                    authHeader = auth,
                    existingEvents = existingEvents,
                    selectedCalendarIds = selectedCalendarIds,
                    primaryCalendarId = primaryCalendarId
                )
            },
            pullTasks = { pullGoogleTasks(userId, auth, existingTasks) }
        )
    }

    suspend fun fetchUserCalendars(accessToken: String): Result<List<GwsCalendarInfo>> =
        withContext(Dispatchers.IO) {
            try {
                val auth = bearer(accessToken)
                val collected = mutableListOf<GwsCalendarInfo>()
                var pageToken: String? = null
                var pageCount = 0
                do {
                    val resp = calendarApi.listCalendars(
                        authHeader = auth,
                        maxResults = 100,
                        pageToken = pageToken
                    )
                    resp.items.orEmpty().forEach { dto ->
                        val id = dto.id?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
                        if (dto.deleted == true) return@forEach
                        val summary = dto.summaryOverride?.trim()?.takeIf { it.isNotEmpty() }
                            ?: dto.summary?.trim()?.takeIf { it.isNotEmpty() }
                            ?: id
                        collected += GwsCalendarInfo(
                            id = id,
                            summary = summary,
                            backgroundColorHex = dto.backgroundColor?.trim()?.takeIf { it.isNotEmpty() },
                            primary = dto.primary == true,
                            accessRole = dto.accessRole?.trim()?.takeIf { it.isNotEmpty() } ?: "reader"
                        )
                    }
                    pageToken = resp.nextPageToken?.takeIf { it.isNotBlank() }
                    pageCount++
                } while (pageToken != null && pageCount < 5)

                val sorted = collected
                    .distinctBy { it.id }
                    .sortedWith(
                        compareByDescending<GwsCalendarInfo> { it.primary }
                            .thenByDescending { it.isWritable }
                            .thenBy { it.summary.lowercase(Locale.ROOT) }
                    )
                Result.success(sorted)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun fetchPublicHolidaysReadOnly(
        accessToken: String,
        holidayCalendarId: String,
        timeMinMillis: Long,
        timeMaxMillis: Long
    ): Result<List<HolidayDayEntry>> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val timeMin = formatIsoDateTimeUtc(timeMinMillis)
            val timeMax = formatIsoDateTimeUtc(timeMaxMillis)
            val entries = mutableListOf<HolidayDayEntry>()
            var pageToken: String? = null
            var pages = 0
            do {
                val resp = calendarApi.listEvents(
                    authHeader = auth,
                    calendarId = holidayCalendarId,
                    timeMin = timeMin,
                    timeMax = timeMax,
                    maxResults = 250,
                    pageToken = pageToken
                )
                for (dto in resp.items.orEmpty()) {
                    if (dto.status == "cancelled") continue
                    val title = dto.summary?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    val startDate = dto.start?.date?.trim()?.takeIf { it.isNotEmpty() }
                    if (startDate != null) {
                        entries += CalendarDomainLogic.expandHolidayDateRange(
                            startDateStr = startDate,
                            endDateExclusiveStr = dto.end?.date,
                            title = title
                        )
                    } else {
                        val ms = parseGwsDateTime(dto.start) ?: continue
                        entries += HolidayDayEntry(
                            dateKey = CalendarDomainLogic.dateKeyForMillis(ms),
                            title = title
                        )
                    }
                }
                pageToken = resp.nextPageToken?.takeIf { it.isNotBlank() }
                pages++
            } while (pageToken != null && pages < 4)

            Result.success(
                entries
                    .distinctBy { it.dateKey to it.title }
                    .sortedBy { it.dateKey }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun pullCalendarEvents(
        userId: String,
        authHeader: String,
        existingEvents: List<ScheduleEvent>,
        selectedCalendarIds: Set<String>?,
        primaryCalendarId: String?
    ): Int {
        val targetCalendars = selectedCalendarIds
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.take(15)
            ?.ifEmpty { null }
            ?: listOf("primary")

        val calendarsWithoutEventTypes = mutableSetOf<String>()

        val metrics = GwsDiffEngine.syncCalendarsIncremental(
            userId = userId,
            targetCalendars = targetCalendars,
            existingEvents = existingEvents,
            syncStateStore = syncStateStore,
            fetchEventsPage = { calId, syncToken, timeMin, timeMax, pageToken ->
                val requestedEventTypes = if (calId in calendarsWithoutEventTypes) {
                    null
                } else {
                    GwsDiffEngine.resolveEventTypesForCalendar(calId, primaryCalendarId)
                }
                GwsDiffEngine.fetchEventsPageWithEventTypesFallback(
                    eventTypes = requestedEventTypes,
                    syncToken = syncToken,
                    onFallbackTriggered = { calendarsWithoutEventTypes.add(calId) }
                ) { effectiveEventTypes ->
                    calendarApi.listEvents(
                        authHeader = authHeader,
                        calendarId = calId,
                        timeMin = if (syncToken == null) timeMin else null,
                        timeMax = if (syncToken == null) timeMax else null,
                        singleEvents = true,
                        orderBy = null,
                        syncToken = syncToken,
                        showDeleted = null,
                        eventTypes = effectiveEventTypes,
                        maxResults = 250,
                        pageToken = pageToken
                    )
                }
            },
            commitCalendarBatch = { upserts, deleteIds ->
                workspaceRepository.applyEventsDiffBatch(userId, upserts, deleteIds)
            }
        )
        return metrics.changedCount
    }

    private suspend fun pullGoogleTasks(
        userId: String,
        authHeader: String,
        existingTasks: List<TaskItem>
    ): Int {
        val listsResponse = tasksApi.listTaskLists(authHeader = authHeader)
        val taskLists = listsResponse.items.orEmpty().ifEmpty {
            listOf(GwsTaskListDto(id = "@default", title = "マイタスク"))
        }
        val metrics = GwsDiffEngine.syncTasksIncremental(
            userId = userId,
            taskLists = taskLists,
            existingTasks = existingTasks,
            syncStateStore = syncStateStore,
            fetchTasksPage = { listId, updatedMin, pageToken ->
                tasksApi.listTasks(
                    authHeader = authHeader,
                    taskListId = listId,
                    showCompleted = true,
                    showHidden = true,
                    showDeleted = true,
                    updatedMin = updatedMin,
                    maxResults = 100,
                    pageToken = pageToken
                )
            },
            commitTasksBatch = { upserts, deleteIds ->
                workspaceRepository.applyTasksDiffBatch(userId, upserts, deleteIds)
            }
        )
        return metrics.changedCount
    }

    // --- PUSH OPERATIONS (CALENDAR & TASKS IN GWS) ---

    suspend fun pushEventToGws(
        accessToken: String,
        event: ScheduleEvent,
        defaultWriteCalendarId: String = "primary"
    ): Result<ScheduleEvent> = withContext(Dispatchers.IO) {
        if (event.isWorkingLocation) {
            return@withContext Result.success(event)
        }
        try {
            val auth = bearer(accessToken)
            val calendarId = event.gwsCalendarId?.takeIf { it.isNotBlank() }
                ?: defaultWriteCalendarId.takeIf { it.isNotBlank() }
                ?: "primary"
            val locationString = listOfNotNull(
                event.locationName?.takeIf { it.isNotBlank() },
                event.locationAddress?.takeIf { it.isNotBlank() && it != event.locationName }
            ).joinToString(" / ").takeIf { it.isNotBlank() }

            val startDt = if (event.allDay) {
                GwsCalendarEventDateTime(date = formatLocalDate(event.startEpochMillis))
            } else {
                GwsCalendarEventDateTime(
                    dateTime = formatIsoDateTimeUtc(event.startEpochMillis),
                    timeZone = TimeZone.getDefault().id
                )
            }
            val endDt = if (event.allDay) {
                val (_, inclusiveEnd) = CalendarDomainLogic.effectiveInclusiveBounds(event)
                val exclusiveEndCal = Calendar.getInstance().apply {
                    timeInMillis = CalendarDomainLogic.startOfDayMillis(inclusiveEnd)
                    add(Calendar.DAY_OF_YEAR, 1)
                }
                GwsCalendarEventDateTime(date = formatLocalDate(exclusiveEndCal.timeInMillis))
            } else {
                GwsCalendarEventDateTime(
                    dateTime = formatIsoDateTimeUtc(event.endEpochMillis),
                    timeZone = TimeZone.getDefault().id
                )
            }

            val dto = GwsCalendarEventDto(
                summary = event.title,
                description = EventMetaCodec.stripMetadataFromText(event.description),
                location = locationString,
                start = startDt,
                end = endDt
            )

            val savedDto = if (!event.gwsEventId.isNullOrBlank()) {
                calendarApi.patchEvent(auth, calendarId, event.gwsEventId, dto)
            } else {
                calendarApi.createEvent(auth, calendarId, dto)
            }
            Result.success(
                event.copy(
                    syncSource = SyncSource.GWS_CALENDAR.wireValue,
                    gwsEventId = savedDto.id ?: event.gwsEventId,
                    gwsCalendarId = calendarId
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteEventFromGws(accessToken: String, event: ScheduleEvent): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (event.isWorkingLocation) return@withContext Result.success(Unit)
            val gwsId = event.gwsEventId ?: return@withContext Result.success(Unit)
            try {
                calendarApi.deleteEvent(
                    authHeader = bearer(accessToken),
                    calendarId = event.gwsCalendarId ?: "primary",
                    eventId = gwsId
                )
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun pushTaskToGws(
        accessToken: String,
        task: TaskItem,
        parentGwsTaskId: String? = task.gwsParentTaskId,
        previousParentGwsTaskId: String? = task.gwsParentTaskId
    ): Result<TaskItem> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val listId = task.gwsTaskListId?.takeIf { it.isNotBlank() } ?: "@default"
            val cleanNotes = TaskMetaCodec.stripMetadataFromText(task.notes)
            val dto = GwsTaskDto(
                title = task.title,
                notes = cleanNotes,
                status = if (task.completed) "completed" else "needsAction",
                due = task.dueEpochMillis?.let { formatIsoDateTimeUtc(it) }
            )
            val targetParent = parentGwsTaskId?.takeIf { it.isNotBlank() }
            val savedDto = if (!task.gwsTaskId.isNullOrBlank()) {
                val patched = tasksApi.patchTask(auth, listId, task.gwsTaskId, dto)
                if (targetParent != previousParentGwsTaskId?.takeIf { it.isNotBlank() }) {
                    runCatching {
                        tasksApi.moveTask(auth, listId, task.gwsTaskId, parent = targetParent)
                    }.getOrDefault(patched)
                } else {
                    patched
                }
            } else {
                tasksApi.createTask(auth, listId, dto, parent = targetParent)
            }
            Result.success(
                task.copy(
                    syncSource = SyncSource.GWS_TASKS.wireValue,
                    gwsTaskId = savedDto.id ?: task.gwsTaskId,
                    gwsTaskListId = listId,
                    gwsTaskListTitle = task.gwsTaskListTitle ?: "マイタスク",
                    gwsParentTaskId = savedDto.parent?.takeIf { it.isNotBlank() } ?: targetParent
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteTaskFromGws(accessToken: String, task: TaskItem): Result<Unit> =
        withContext(Dispatchers.IO) {
            val gwsId = task.gwsTaskId ?: return@withContext Result.success(Unit)
            try {
                tasksApi.deleteTask(
                    authHeader = bearer(accessToken),
                    taskListId = task.gwsTaskListId ?: "@default",
                    taskId = gwsId
                )
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun formatIsoDateTimeUtc(epochMillis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(epochMillis))
    }

    private fun formatLocalDate(epochMillis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getDefault()
        return sdf.format(Date(epochMillis))
    }

    private fun parseGwsDateTime(dt: GwsCalendarEventDateTime?): Long? {
        if (dt == null) return null
        dt.dateTime?.let { GwsDateParsing.parseIsoDateTime(it)?.let { ms -> return ms } }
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
}

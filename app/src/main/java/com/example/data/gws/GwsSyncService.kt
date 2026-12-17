package com.example.data.gws

import com.example.data.WorkspaceRepository
import com.example.model.CalendarDomainLogic
import com.example.model.DocumentHtmlCodec
import com.example.model.DriveDomainLogic
import com.example.model.DriveFileMeta
import com.example.model.DriveFolderRef
import com.example.model.DriveRemoteFile
import com.example.model.EventMetaCodec
import com.example.model.GwsCalendarInfo
import com.example.model.HolidayDayEntry
import com.example.model.HtmlEntityDecoder
import com.example.model.NoteFileMetaCodec
import com.example.model.NoteFilterCategory
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.ScheduleEvent
import com.example.model.SyncSource
import com.example.model.TaskDomainLogic
import com.example.model.TaskItem
import com.example.model.TaskMetaCodec
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class DriveFilesPageResult(
    val files: List<DriveRemoteFile>,
    val nextPageToken: String?
)

class DriveFolderAccessException(message: String) : IllegalStateException(message)

class DriveFileAccessException(
    val isMissingOrForbidden: Boolean,
    message: String
) : IllegalStateException(message)

data class GwsPullSummary(
    val calendarSynced: Int,
    val tasksSynced: Int,
    val driveNotesSynced: Int,
    val failedServices: List<String> = emptyList(),
    val partialErrorMessage: String? = null,
    val authExpired: Boolean = false
)

internal fun isGwsAuthError(error: Throwable, message: String? = error.localizedMessage): Boolean {
    if (error is HttpException && (error.code() == 401 || error.code() == 403)) {
        return true
    }
    val msg = message.orEmpty()
    return msg.contains("401") || msg.contains("403")
}

internal suspend fun executeGwsPullAll(
    pullCalendar: suspend () -> Int,
    pullTasks: suspend () -> Int,
    pullDrive: suspend () -> Int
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
    val driveCount = runService("Googleドライブ", pullDrive)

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
                driveNotesSynced = driveCount,
                failedServices = failedServices,
                partialErrorMessage = partialMsg,
                authExpired = authExpired
            )
        )
    }
}

class GwsSyncService(
    private val workspaceRepository: WorkspaceRepository,
    private val syncStateStore: GwsSyncStateStore = InMemoryGwsSyncStateStore()
) {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val calendarApi: GoogleCalendarApi = Retrofit.Builder()
        .baseUrl("https://www.googleapis.com/calendar/v3/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(GoogleCalendarApi::class.java)

    private val tasksApi: GoogleTasksApi = Retrofit.Builder()
        .baseUrl("https://tasks.googleapis.com/tasks/v1/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(GoogleTasksApi::class.java)

    private val driveApi: GoogleDriveApi = Retrofit.Builder()
        .baseUrl("https://www.googleapis.com/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(GoogleDriveApi::class.java)

    private fun bearer(token: String) = "Bearer $token"

    suspend fun syncAllFromGws(
        userId: String,
        accessToken: String,
        existingEvents: List<ScheduleEvent>,
        existingTasks: List<TaskItem>,
        existingNotes: List<NoteItem>,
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
            pullTasks = { pullGoogleTasks(userId, auth, existingTasks) },
            pullDrive = { pullDriveNotes(userId, auth, existingNotes) }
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

    /**
     * Fetches public holidays from Google's read-only holiday calendar using the existing Calendar
     * API scope without subscribing or writing to `calendarList` or Firestore.
     */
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
                // Per Calendar v3 spec:
                // - Omit timeMin, timeMax, orderBy when syncToken is active
                // - Request eventTypes including `workingLocation` on primary calendar only,
                //   falling back cleanly to eventTypes = null on HTTP 400 so normal events are never lost.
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

    private suspend fun pullDriveNotes(
        userId: String,
        authHeader: String,
        existingNotes: List<NoteItem>
    ): Int {
        val baselineQuery = DriveDomainLogic.buildSupportedFilesQuery(
            searchQuery = null,
            filterCategory = NoteFilterCategory.ALL
        )
        val metrics = GwsDiffEngine.syncDriveIncremental(
            userId = userId,
            existingNotes = existingNotes,
            syncStateStore = syncStateStore,
            fetchStartPageToken = {
                driveApi.getStartPageToken(authHeader = authHeader).startPageToken.orEmpty()
            },
            fetchChangesPage = { pageToken ->
                driveApi.listChanges(
                    authHeader = authHeader,
                    pageToken = pageToken,
                    pageSize = 100
                )
            },
            fetchInitialFiles = {
                driveApi.listFiles(
                    authHeader = authHeader,
                    query = baselineQuery,
                    pageSize = 30
                ).files.orEmpty()
            },
            resolveTextContent = { fileDto, format, matched ->
                val fileId = fileDto.id.orEmpty()
                when (format) {
                    NoteFormat.DOCUMENT -> {
                        try {
                            val exportedHtml = runCatching {
                                driveApi.exportGoogleDoc(
                                    authHeader = authHeader,
                                    fileId = fileId,
                                    mimeType = "text/html"
                                ).string()
                            }.getOrNull()
                            if (!exportedHtml.isNullOrBlank()) {
                                val parsed = DocumentHtmlCodec.fromDriveHtml(exportedHtml)
                                DocumentHtmlCodec.toHtml(parsed).take(48_000)
                            } else {
                                driveApi.exportGoogleDoc(
                                    authHeader = authHeader,
                                    fileId = fileId,
                                    mimeType = "text/plain"
                                ).string().take(48_000)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            HtmlEntityDecoder.repairLegacyDriveDocumentHtml(matched?.content.orEmpty())
                        }
                    }
                    NoteFormat.MARKDOWN, NoteFormat.LEGACY_TEXT -> {
                        try {
                            driveApi.downloadFileMedia(authHeader = authHeader, fileId = fileId)
                                .string()
                                .take(48_000)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            matched?.content.orEmpty()
                        }
                    }
                    NoteFormat.PDF, NoteFormat.IMAGE -> matched?.content.orEmpty()
                }
            },
            commitNotesBatch = { upserts, deleteIds ->
                workspaceRepository.applyNotesDiffBatch(userId, upserts, deleteIds)
            }
        )
        return metrics.changedCount
    }

    // --- PUSH OPERATIONS (CREATE / UPDATE / DELETE IN GWS) ---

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

    suspend fun pushNoteToGws(
        accessToken: String,
        note: NoteItem,
        destinationFolderId: String? = null
    ): Result<NoteItem> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val format = note.noteFormat
            val targetMime: String
            val mediaContentType: String
            val uploadContent: String
            val fileName: String

            when (format) {
                NoteFormat.DOCUMENT -> {
                    targetMime = NoteFormat.GOOGLE_DOC_MIME
                    mediaContentType = "text/html; charset=UTF-8"
                    val parsed = DocumentHtmlCodec.fromHtml(note.content)
                    uploadContent = "<!DOCTYPE html><html><head><meta charset=\"UTF-8\"></head><body>${DocumentHtmlCodec.toHtml(parsed)}</body></html>"
                    fileName = note.title.removeSuffix(".txt").removeSuffix(".md").ifBlank { note.title }
                }
                NoteFormat.MARKDOWN -> {
                    targetMime = NoteFormat.MARKDOWN_MIME
                    mediaContentType = "text/markdown; charset=UTF-8"
                    uploadContent = note.content
                    fileName = if (note.title.lowercase().endsWith(".md")) note.title else "${note.title}.md"
                }
                NoteFormat.LEGACY_TEXT, NoteFormat.PDF, NoteFormat.IMAGE -> {
                    targetMime = note.gwsMimeType?.takeIf { it.isNotBlank() } ?: NoteFormat.PLAIN_TEXT_MIME
                    mediaContentType = "text/plain; charset=UTF-8"
                    uploadContent = note.content
                    fileName = if (note.title.endsWith(".txt") || note.title.endsWith(".md")) note.title else "${note.title}.txt"
                }
            }

            val isCreating = note.gwsFileId.isNullOrBlank()
            val targetParent = destinationFolderId?.trim()?.takeIf { it.isNotEmpty() }
            if (isCreating && targetParent != null && targetParent != "root") {
                verifyWritableFolderInternal(auth, targetParent)
            }

            val metadataJson = JSONObject().apply {
                put("name", fileName)
                if (isCreating) {
                    put("mimeType", targetMime)
                    if (targetParent != null) {
                        put("parents", JSONArray(listOf(targetParent)))
                    }
                }
            }.toString()

            val multipartBody = buildDriveMultipartRelatedBody(
                metadataJson = metadataJson,
                mediaContentType = mediaContentType,
                bodyBytes = uploadContent.toByteArray(Charsets.UTF_8)
            )
            val savedDto = if (!isCreating) {
                driveApi.updateMultipartFile(auth, note.gwsFileId!!, body = multipartBody)
            } else {
                driveApi.createMultipartFile(auth, body = multipartBody)
            }
            Result.success(
                note.copy(
                    syncSource = SyncSource.GWS_DRIVE.wireValue,
                    gwsFileId = savedDto.id ?: note.gwsFileId,
                    gwsMimeType = savedDto.mimeType ?: targetMime,
                    gwsWebViewLink = savedDto.webViewLink ?: note.gwsWebViewLink
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun trashNoteInGws(accessToken: String, note: NoteItem): Result<Unit> =
        withContext(Dispatchers.IO) {
            val fileId = note.gwsFileId ?: return@withContext Result.success(Unit)
            try {
                driveApi.updateFileMetadata(
                    authHeader = bearer(accessToken),
                    fileId = fileId,
                    metadata = GwsDriveFileDto(trashed = true)
                )
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    // --- DRIVE MEDIA BROWSING, SEARCH, FOLDER PICKER & IDEMPOTENT UPLOAD ---

    suspend fun listDriveFilesPage(
        accessToken: String,
        searchQuery: String?,
        filterCategory: NoteFilterCategory,
        pageToken: String? = null,
        pageSize: Int = 25
    ): Result<DriveFilesPageResult> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val q = DriveDomainLogic.buildSupportedFilesQuery(searchQuery, filterCategory)
            val resp = driveApi.listFiles(
                authHeader = auth,
                query = q,
                pageSize = pageSize,
                pageToken = pageToken
            )
            val mapped = resp.files.orEmpty().mapNotNull { dto -> dtoToRemoteFile(dto) }
            Result.success(DriveFilesPageResult(files = mapped, nextPageToken = resp.nextPageToken))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun listFoldersInParent(
        accessToken: String,
        parentFolderId: String
    ): Result<List<DriveFolderRef>> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val q = DriveDomainLogic.buildFolderChildrenQuery(parentFolderId)
            val resp = driveApi.listFiles(
                authHeader = auth,
                query = q,
                orderBy = "name",
                pageSize = 50
            )
            val folders = resp.files.orEmpty().mapNotNull { dto ->
                val id = dto.id ?: return@mapNotNull null
                val name = dto.name?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                DriveFolderRef(id = id, name = name, pathDisplay = name)
            }
            Result.success(folders)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun searchFolders(
        accessToken: String,
        query: String
    ): Result<List<DriveFolderRef>> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val q = DriveDomainLogic.buildFolderSearchQuery(query)
            val resp = driveApi.listFiles(
                authHeader = auth,
                query = q,
                orderBy = "name",
                pageSize = 30
            )
            val folders = resp.files.orEmpty().mapNotNull { dto ->
                val id = dto.id ?: return@mapNotNull null
                val name = dto.name?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                DriveFolderRef(id = id, name = name, pathDisplay = name)
            }
            Result.success(folders)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun listSharedFoldersAndDrives(
        accessToken: String
    ): Result<List<DriveFolderRef>> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val combined = mutableListOf<DriveFolderRef>()
            // 1. Shared Drives (if available for this Google account under existing drive scope)
            runCatching {
                val drivesResp = driveApi.listSharedDrives(authHeader = auth, pageSize = 20)
                drivesResp.drives.orEmpty().forEach { d ->
                    val id = d.id ?: return@forEach
                    val name = d.name?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
                    combined += DriveFolderRef(
                        id = id,
                        name = name,
                        pathDisplay = "共有ドライブ / $name",
                        isShared = true
                    )
                }
            }
            // 2. Shared-with-me folders
            runCatching {
                val sharedResp = driveApi.listFiles(
                    authHeader = auth,
                    query = DriveDomainLogic.buildSharedFoldersQuery(),
                    orderBy = "name",
                    pageSize = 25
                )
                sharedResp.files.orEmpty().forEach { f ->
                    val id = f.id ?: return@forEach
                    val name = f.name?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEach
                    if (combined.none { it.id == id }) {
                        combined += DriveFolderRef(
                            id = id,
                            name = name,
                            pathDisplay = "共有アイテム / $name",
                            isShared = true
                        )
                    }
                }
            }
            Result.success(combined)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun verifyWritableFolder(
        accessToken: String,
        folderId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            verifyWritableFolderInternal(bearer(accessToken), folderId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun verifyWritableFolderInternal(authHeader: String, folderId: String) {
        val safeId = folderId.trim().ifEmpty { "root" }
        val meta = try {
            driveApi.getFileMetadata(authHeader = authHeader, fileId = safeId)
        } catch (e: HttpException) {
            if (e.code() == 404 || e.code() == 403) {
                throw DriveFolderAccessException("保存先フォルダが見つからないか、書き込み権限がありません。別のフォルダを選び直してください。")
            }
            throw DriveFolderAccessException("保存先フォルダを確認できませんでした（通信エラー）。再試行するかフォルダを選び直してください。")
        }
        if (meta.trashed == true || meta.mimeType != NoteFormat.GOOGLE_FOLDER_MIME) {
            throw DriveFolderAccessException("保存先フォルダは削除されているか無効です。保存先フォルダを再選択してください。")
        }
        if (meta.capabilities?.canAddChildren == false) {
            throw DriveFolderAccessException("このフォルダにはファイルを追加する権限がありません。別のフォルダを選択してください。")
        }
    }

    suspend fun createDriveFolder(
        accessToken: String,
        parentFolderId: String,
        parentPathDisplay: String,
        folderName: String
    ): Result<DriveFolderRef> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val cleanName = folderName.trim().take(120)
            require(cleanName.isNotEmpty()) { "フォルダ名を入力してください。" }
            val safeParent = parentFolderId.trim().ifEmpty { "root" }
            verifyWritableFolderInternal(auth, safeParent)

            val created = driveApi.createMetadataFile(
                authHeader = auth,
                metadata = GwsDriveFileDto(
                    name = cleanName,
                    mimeType = NoteFormat.GOOGLE_FOLDER_MIME,
                    parents = listOf(safeParent)
                )
            )
            val newId = created.id ?: throw IllegalStateException("フォルダIDを取得できませんでした。")
            val newName = created.name ?: cleanName
            Result.success(
                DriveFolderRef(
                    id = newId,
                    name = newName,
                    pathDisplay = "$parentPathDisplay / $newName"
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun findDuplicateNamesInFolder(
        accessToken: String,
        parentFolderId: String,
        fileName: String
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val safeParent = parentFolderId.trim().ifEmpty { "root" }
            verifyWritableFolderInternal(auth, safeParent)

            val exactResp = driveApi.listFiles(
                authHeader = auth,
                query = DriveDomainLogic.buildDuplicateNameCheckQuery(safeParent, fileName),
                pageSize = 10
            )
            val exactMatches = exactResp.files.orEmpty().mapNotNull { it.name }
            if (exactMatches.isEmpty()) {
                return@withContext Result.success(emptyList())
            }
            // Also fetch sibling names in the same folder to compute a guaranteed non-colliding "(2)", "(3)" suggestion
            val escapedParent = DriveDomainLogic.escapeDriveQueryValue(safeParent)
            val siblingsResp = runCatching {
                driveApi.listFiles(
                    authHeader = auth,
                    query = "'$escapedParent' in parents and trashed=false",
                    pageSize = 100
                )
            }.getOrNull()
            val allSiblingNames = (exactMatches + siblingsResp?.files.orEmpty().mapNotNull { it.name }).distinct()
            Result.success(allSiblingNames)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Uploads original raw file bytes to the specified Drive folder with idempotency protection
     * via `appProperties["linkplanUploadId"]` so retries after transient failures never create duplicates.
     */
    suspend fun uploadBinaryFileToDrive(
        accessToken: String,
        parentFolderId: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        uploadId: String
    ): Result<DriveRemoteFile> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val safeParent = parentFolderId.trim().ifEmpty { "root" }
            verifyWritableFolderInternal(auth, safeParent)

            // Idempotency check: if a previous attempt already created this uploadId on Drive, reuse it
            if (uploadId.isNotBlank()) {
                val existingResp = runCatching {
                    driveApi.listFiles(
                        authHeader = auth,
                        query = DriveDomainLogic.buildUploadIdempotencyQuery(uploadId),
                        pageSize = 5
                    )
                }.getOrNull()
                val alreadyUploaded = existingResp?.files.orEmpty()
                    .firstOrNull { it.trashed != true && !it.id.isNullOrBlank() }
                if (alreadyUploaded != null) {
                    val mapped = dtoToRemoteFile(alreadyUploaded)
                    if (mapped != null) return@withContext Result.success(mapped)
                }
            }

            val metadataJson = JSONObject().apply {
                put("name", fileName)
                put("mimeType", mimeType)
                put("parents", JSONArray(listOf(safeParent)))
                if (uploadId.isNotBlank()) {
                    put("appProperties", JSONObject().put("linkplanUploadId", uploadId))
                }
            }.toString()

            val multipartBody = buildDriveMultipartRelatedBody(
                metadataJson = metadataJson,
                mediaContentType = mimeType,
                bodyBytes = bytes
            )
            val createdDto = driveApi.createMultipartFile(authHeader = auth, body = multipartBody)
            val mapped = dtoToRemoteFile(createdDto)
                ?: throw IllegalStateException("アップロード結果のファイル情報を取得できませんでした。")
            Result.success(mapped)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadDriveFileToCache(
        accessToken: String,
        fileId: String,
        targetFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            // First check metadata to confirm file is not trashed/deleted or inaccessible
            val meta = try {
                driveApi.getFileMetadata(authHeader = auth, fileId = fileId)
            } catch (e: HttpException) {
                if (e.code() == 404 || e.code() == 403) {
                    throw DriveFileAccessException(
                        isMissingOrForbidden = true,
                        message = "このファイルは削除されたか、アクセス権限がありません。"
                    )
                }
                throw e
            }
            if (meta.trashed == true) {
                throw DriveFileAccessException(
                    isMissingOrForbidden = true,
                    message = "このファイルはGoogleドライブのゴミ箱に移動されています。"
                )
            }

            val modifiedMs = meta.modifiedTime?.let { parseIsoDateTime(it) } ?: 0L
            if (targetFile.exists() && targetFile.length() > 0L &&
                (modifiedMs == 0L || targetFile.lastModified() >= modifiedMs)
            ) {
                return@withContext Result.success(targetFile)
            }

            val body = driveApi.downloadFileMedia(authHeader = auth, fileId = fileId)
            targetFile.parentFile?.mkdirs()
            val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
            body.byteStream().use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            if (modifiedMs > 0L) {
                targetFile.setLastModified(modifiedMs)
            }
            Result.success(targetFile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun dtoToRemoteFile(dto: GwsDriveFileDto): DriveRemoteFile? {
        val id = dto.id?.takeIf { it.isNotBlank() } ?: return null
        val name = dto.name?.trim()?.takeIf { it.isNotEmpty() } ?: "無題のファイル"
        val mime = dto.mimeType?.takeIf { it.isNotBlank() } ?: NoteFormat.PLAIN_TEXT_MIME
        return DriveRemoteFile(
            id = id,
            name = name,
            mimeType = mime,
            webViewLink = dto.webViewLink,
            thumbnailLink = dto.thumbnailLink,
            sizeBytes = dto.size?.toLongOrNull(),
            modifiedEpochMillis = dto.modifiedTime?.let { parseIsoDateTime(it) },
            parentIds = dto.parents.orEmpty(),
            trashed = dto.trashed == true
        )
    }

    private fun buildDriveMultipartRelatedBody(
        metadataJson: String,
        mediaContentType: String,
        bodyBytes: ByteArray
    ): RequestBody {
        val boundary = "linkplan_drive_boundary_${System.currentTimeMillis()}"
        val out = ByteArrayOutputStream()
        out.write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
        out.write("Content-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray(Charsets.UTF_8))
        out.write(metadataJson.toByteArray(Charsets.UTF_8))
        out.write("\r\n--$boundary\r\n".toByteArray(Charsets.UTF_8))
        out.write("Content-Type: $mediaContentType\r\n\r\n".toByteArray(Charsets.UTF_8))
        out.write(bodyBytes)
        out.write("\r\n--$boundary--".toByteArray(Charsets.UTF_8))
        return out.toByteArray().toRequestBody("multipart/related; boundary=$boundary".toMediaType())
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

    private fun parseIsoDateTime(iso: String): Long? {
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
                // Try next format
            }
        }
        return null
    }
}

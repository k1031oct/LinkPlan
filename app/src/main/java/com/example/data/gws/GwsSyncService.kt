package com.example.data.gws

import com.example.data.WorkspaceRepository
import com.example.model.NoteItem
import com.example.model.ScheduleEvent
import com.example.model.SyncSource
import com.example.model.TaskItem
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class GwsPullSummary(
    val calendarSynced: Int,
    val tasksSynced: Int,
    val driveNotesSynced: Int
)

class GwsSyncService(
    private val workspaceRepository: WorkspaceRepository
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
        existingNotes: List<NoteItem>
    ): Result<GwsPullSummary> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val calendarCount = pullCalendarEvents(userId, auth, existingEvents)
            val tasksCount = pullGoogleTasks(userId, auth, existingTasks)
            val driveCount = pullDriveNotes(userId, auth, existingNotes)
            Result.success(GwsPullSummary(calendarCount, tasksCount, driveCount))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun pullCalendarEvents(
        userId: String,
        authHeader: String,
        existingEvents: List<ScheduleEvent>
    ): Int {
        val now = System.currentTimeMillis()
        val timeMin = formatIsoDateTimeUtc(now - 30L * 86_400_000L)
        val timeMax = formatIsoDateTimeUtc(now + 90L * 86_400_000L)
        val response = calendarApi.listEvents(
            authHeader = authHeader,
            calendarId = "primary",
            timeMin = timeMin,
            timeMax = timeMax
        )
        val existingByGwsId = existingEvents
            .filter { !it.gwsEventId.isNullOrBlank() }
            .associateBy { it.gwsEventId!! }

        var count = 0
        for (dto in response.items.orEmpty()) {
            val gwsId = dto.id ?: continue
            if (dto.status == "cancelled") continue
            val isAllDay = dto.start?.date != null && dto.start.dateTime == null
            val startMs = parseGwsDateTime(dto.start) ?: continue
            val endMs = parseGwsDateTime(dto.end)?.coerceAtLeast(startMs)
                ?: (startMs + 3_600_000L)

            val matched = existingByGwsId[gwsId]
            val merged = ScheduleEvent(
                id = matched?.id ?: "",
                userId = userId,
                title = dto.summary?.trim()?.takeIf { it.isNotEmpty() } ?: "(タイトルなし)",
                description = dto.description?.takeIf { it.isNotBlank() },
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
                gwsCalendarId = "primary"
            )
            workspaceRepository.saveEvent(userId, merged)
            count++
        }
        return count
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
        val existingByGwsId = existingTasks
            .filter { !it.gwsTaskId.isNullOrBlank() }
            .associateBy { it.gwsTaskId!! }

        var count = 0
        for (listDto in taskLists.take(5)) {
            val listId = listDto.id ?: continue
            val listTitle = listDto.title ?: "マイタスク"
            val tasksResp = tasksApi.listTasks(authHeader = authHeader, taskListId = listId)
            for (dto in tasksResp.items.orEmpty()) {
                val gwsTaskId = dto.id ?: continue
                val title = dto.title?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                val matched = existingByGwsId[gwsTaskId]
                val dueMs = dto.due?.let { parseIsoDateTime(it) }
                val merged = TaskItem(
                    id = matched?.id ?: "",
                    userId = userId,
                    title = title,
                    notes = dto.notes?.takeIf { it.isNotBlank() },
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
                    gwsTaskListTitle = listTitle
                )
                workspaceRepository.saveTask(userId, merged)
                count++
            }
        }
        return count
    }

    private suspend fun pullDriveNotes(
        userId: String,
        authHeader: String,
        existingNotes: List<NoteItem>
    ): Int {
        val query = "(mimeType='text/plain' or mimeType='text/markdown' or mimeType='application/vnd.google-apps.document') and trashed=false"
        val response = driveApi.listFiles(
            authHeader = authHeader,
            query = query,
            pageSize = 20
        )
        val existingByFileId = existingNotes
            .filter { !it.gwsFileId.isNullOrBlank() }
            .associateBy { it.gwsFileId!! }

        var count = 0
        for (fileDto in response.files.orEmpty()) {
            val fileId = fileDto.id ?: continue
            val fileName = fileDto.name?.trim()?.takeIf { it.isNotEmpty() } ?: "無題のメモ"
            val mimeType = fileDto.mimeType ?: "text/plain"
            val bodyText = try {
                val rawBody = if (mimeType == GOOGLE_DOC_MIME) {
                    driveApi.exportGoogleDoc(authHeader = authHeader, fileId = fileId)
                } else {
                    driveApi.downloadFileMedia(authHeader = authHeader, fileId = fileId)
                }
                rawBody.string().take(48_000)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ""
            }

            val matched = existingByFileId[fileId]
            val cleanTitle = fileName.removeSuffix(".txt").removeSuffix(".md").ifBlank { fileName }
            val merged = NoteItem(
                id = matched?.id ?: "",
                userId = userId,
                title = cleanTitle.take(200),
                content = bodyText,
                pinned = matched?.pinned ?: false,
                colorKey = matched?.colorKey ?: "IVORY",
                tags = matched?.tags ?: listOf("Drive"),
                syncSource = SyncSource.GWS_DRIVE.wireValue,
                gwsFileId = fileId,
                gwsMimeType = mimeType,
                gwsWebViewLink = fileDto.webViewLink
            )
            workspaceRepository.saveNote(userId, merged)
            count++
        }
        return count
    }

    // --- PUSH OPERATIONS (CREATE / UPDATE / DELETE IN GWS) ---

    suspend fun pushEventToGws(
        accessToken: String,
        event: ScheduleEvent
    ): Result<ScheduleEvent> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val calendarId = event.gwsCalendarId?.takeIf { it.isNotBlank() } ?: "primary"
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
                val endDayMillis = (event.endEpochMillis + 86_400_000L).coerceAtLeast(event.startEpochMillis + 86_400_000L)
                GwsCalendarEventDateTime(date = formatLocalDate(endDayMillis))
            } else {
                GwsCalendarEventDateTime(
                    dateTime = formatIsoDateTimeUtc(event.endEpochMillis),
                    timeZone = TimeZone.getDefault().id
                )
            }

            val dto = GwsCalendarEventDto(
                summary = event.title,
                description = event.description,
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
        task: TaskItem
    ): Result<TaskItem> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val listId = task.gwsTaskListId?.takeIf { it.isNotBlank() } ?: "@default"
            val dto = GwsTaskDto(
                title = task.title,
                notes = task.notes,
                status = if (task.completed) "completed" else "needsAction",
                due = task.dueEpochMillis?.let { formatIsoDateTimeUtc(it) }
            )
            val savedDto = if (!task.gwsTaskId.isNullOrBlank()) {
                tasksApi.patchTask(auth, listId, task.gwsTaskId, dto)
            } else {
                tasksApi.createTask(auth, listId, dto)
            }
            Result.success(
                task.copy(
                    syncSource = SyncSource.GWS_TASKS.wireValue,
                    gwsTaskId = savedDto.id ?: task.gwsTaskId,
                    gwsTaskListId = listId,
                    gwsTaskListTitle = task.gwsTaskListTitle ?: "マイタスク"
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
        note: NoteItem
    ): Result<NoteItem> = withContext(Dispatchers.IO) {
        try {
            val auth = bearer(accessToken)
            val targetMime = note.gwsMimeType?.takeIf { it.isNotBlank() } ?: "text/plain"
            val fileName = if (targetMime == GOOGLE_DOC_MIME || note.title.endsWith(".txt") || note.title.endsWith(".md")) {
                note.title
            } else {
                "${note.title}.txt"
            }
            val metadataJson = JSONObject().apply {
                put("name", fileName)
                if (note.gwsFileId.isNullOrBlank()) {
                    put("mimeType", targetMime)
                }
            }.toString()

            val multipartBody = buildDriveMultipartRelatedBody(metadataJson, note.content)
            val savedDto = if (!note.gwsFileId.isNullOrBlank()) {
                driveApi.updateMultipartFile(auth, note.gwsFileId, body = multipartBody)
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

    private fun buildDriveMultipartRelatedBody(metadataJson: String, plainTextContent: String): RequestBody {
        val boundary = "linkplan_drive_boundary_${System.currentTimeMillis()}"
        val payload = buildString {
            append("--").append(boundary).append("\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadataJson).append("\r\n")
            append("--").append(boundary).append("\r\n")
            append("Content-Type: text/plain; charset=UTF-8\r\n\r\n")
            append(plainTextContent).append("\r\n")
            append("--").append(boundary).append("--")
        }
        return payload.toRequestBody("multipart/related; boundary=$boundary".toMediaType())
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

    companion object {
        private const val GOOGLE_DOC_MIME = "application/vnd.google-apps.document"
    }
}

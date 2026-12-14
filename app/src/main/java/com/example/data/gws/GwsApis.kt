package com.example.data.gws

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

// --- GOOGLE CALENDAR API v3 DTOs ---

@JsonClass(generateAdapter = true)
data class GwsCalendarEventDateTime(
    @Json(name = "dateTime") val dateTime: String? = null,
    @Json(name = "date") val date: String? = null,
    @Json(name = "timeZone") val timeZone: String? = null
)

@JsonClass(generateAdapter = true)
data class GwsCalendarEventDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "summary") val summary: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "location") val location: String? = null,
    @Json(name = "start") val start: GwsCalendarEventDateTime? = null,
    @Json(name = "end") val end: GwsCalendarEventDateTime? = null,
    @Json(name = "status") val status: String? = null
)

@JsonClass(generateAdapter = true)
data class GwsCalendarEventsResponse(
    @Json(name = "items") val items: List<GwsCalendarEventDto>? = null
)

interface GoogleCalendarApi {
    @GET("calendars/{calendarId}/events")
    suspend fun listEvents(
        @Header("Authorization") authHeader: String,
        @Path("calendarId") calendarId: String = "primary",
        @Query("timeMin") timeMin: String,
        @Query("timeMax") timeMax: String,
        @Query("singleEvents") singleEvents: Boolean = true,
        @Query("orderBy") orderBy: String = "startTime",
        @Query("maxResults") maxResults: Int = 100
    ): GwsCalendarEventsResponse

    @POST("calendars/{calendarId}/events")
    suspend fun createEvent(
        @Header("Authorization") authHeader: String,
        @Path("calendarId") calendarId: String = "primary",
        @Body event: GwsCalendarEventDto
    ): GwsCalendarEventDto

    @PATCH("calendars/{calendarId}/events/{eventId}")
    suspend fun patchEvent(
        @Header("Authorization") authHeader: String,
        @Path("calendarId") calendarId: String = "primary",
        @Path("eventId") eventId: String,
        @Body event: GwsCalendarEventDto
    ): GwsCalendarEventDto

    @DELETE("calendars/{calendarId}/events/{eventId}")
    suspend fun deleteEvent(
        @Header("Authorization") authHeader: String,
        @Path("calendarId") calendarId: String = "primary",
        @Path("eventId") eventId: String
    ): Response<Unit>
}

// --- GOOGLE TASKS API v1 DTOs ---

@JsonClass(generateAdapter = true)
data class GwsTaskListDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "title") val title: String? = null
)

@JsonClass(generateAdapter = true)
data class GwsTaskListsResponse(
    @Json(name = "items") val items: List<GwsTaskListDto>? = null
)

@JsonClass(generateAdapter = true)
data class GwsTaskDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "notes") val notes: String? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "due") val due: String? = null
)

@JsonClass(generateAdapter = true)
data class GwsTasksResponse(
    @Json(name = "items") val items: List<GwsTaskDto>? = null
)

interface GoogleTasksApi {
    @GET("users/@me/lists")
    suspend fun listTaskLists(
        @Header("Authorization") authHeader: String,
        @Query("maxResults") maxResults: Int = 20
    ): GwsTaskListsResponse

    @GET("lists/{tasklist}/tasks")
    suspend fun listTasks(
        @Header("Authorization") authHeader: String,
        @Path("tasklist") taskListId: String,
        @Query("showCompleted") showCompleted: Boolean = true,
        @Query("showHidden") showHidden: Boolean = true,
        @Query("maxResults") maxResults: Int = 100
    ): GwsTasksResponse

    @POST("lists/{tasklist}/tasks")
    suspend fun createTask(
        @Header("Authorization") authHeader: String,
        @Path("tasklist") taskListId: String,
        @Body task: GwsTaskDto
    ): GwsTaskDto

    @PATCH("lists/{tasklist}/tasks/{task}")
    suspend fun patchTask(
        @Header("Authorization") authHeader: String,
        @Path("tasklist") taskListId: String,
        @Path("task") taskId: String,
        @Body task: GwsTaskDto
    ): GwsTaskDto

    @DELETE("lists/{tasklist}/tasks/{task}")
    suspend fun deleteTask(
        @Header("Authorization") authHeader: String,
        @Path("tasklist") taskListId: String,
        @Path("task") taskId: String
    ): Response<Unit>
}

// --- GOOGLE DRIVE API v3 DTOs ---

@JsonClass(generateAdapter = true)
data class GwsDriveFileDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "mimeType") val mimeType: String? = null,
    @Json(name = "webViewLink") val webViewLink: String? = null,
    @Json(name = "modifiedTime") val modifiedTime: String? = null,
    @Json(name = "trashed") val trashed: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class GwsDriveFilesResponse(
    @Json(name = "files") val files: List<GwsDriveFileDto>? = null
)

interface GoogleDriveApi {
    @GET("drive/v3/files")
    suspend fun listFiles(
        @Header("Authorization") authHeader: String,
        @Query("q") query: String,
        @Query("fields") fields: String = "files(id,name,mimeType,webViewLink,modifiedTime)",
        @Query("orderBy") orderBy: String = "modifiedTime desc",
        @Query("pageSize") pageSize: Int = 25
    ): GwsDriveFilesResponse

    @GET("drive/v3/files/{fileId}")
    suspend fun downloadFileMedia(
        @Header("Authorization") authHeader: String,
        @Path("fileId") fileId: String,
        @Query("alt") alt: String = "media"
    ): ResponseBody

    @GET("drive/v3/files/{fileId}/export")
    suspend fun exportGoogleDoc(
        @Header("Authorization") authHeader: String,
        @Path("fileId") fileId: String,
        @Query("mimeType") mimeType: String = "text/plain"
    ): ResponseBody

    @POST("upload/drive/v3/files")
    suspend fun createMultipartFile(
        @Header("Authorization") authHeader: String,
        @Query("uploadType") uploadType: String = "multipart",
        @Query("fields") fields: String = "id,name,mimeType,webViewLink,modifiedTime",
        @Body body: RequestBody
    ): GwsDriveFileDto

    @PATCH("upload/drive/v3/files/{fileId}")
    suspend fun updateMultipartFile(
        @Header("Authorization") authHeader: String,
        @Path("fileId") fileId: String,
        @Query("uploadType") uploadType: String = "multipart",
        @Query("fields") fields: String = "id,name,mimeType,webViewLink,modifiedTime",
        @Body body: RequestBody
    ): GwsDriveFileDto

    @PATCH("drive/v3/files/{fileId}")
    suspend fun updateFileMetadata(
        @Header("Authorization") authHeader: String,
        @Path("fileId") fileId: String,
        @Body metadata: GwsDriveFileDto
    ): GwsDriveFileDto
}

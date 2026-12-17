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
data class GwsWorkingLocationOfficeDto(
    @Json(name = "label") val label: String? = null,
    @Json(name = "buildingId") val buildingId: String? = null,
    @Json(name = "floorId") val floorId: String? = null,
    @Json(name = "floorSectionId") val floorSectionId: String? = null,
    @Json(name = "deskId") val deskId: String? = null
)

@JsonClass(generateAdapter = true)
data class GwsWorkingLocationCustomDto(
    @Json(name = "label") val label: String? = null
)

@JsonClass(generateAdapter = true)
data class GwsWorkingLocationPropertiesDto(
    @Json(name = "type") val type: String? = null,
    @Json(name = "officeLocation") val officeLocation: GwsWorkingLocationOfficeDto? = null,
    @Json(name = "customLocation") val customLocation: GwsWorkingLocationCustomDto? = null
)

@JsonClass(generateAdapter = true)
data class GwsCalendarEventDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "summary") val summary: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "location") val location: String? = null,
    @Json(name = "start") val start: GwsCalendarEventDateTime? = null,
    @Json(name = "end") val end: GwsCalendarEventDateTime? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "created") val created: String? = null,
    @Json(name = "updated") val updated: String? = null,
    @Json(name = "etag") val etag: String? = null,
    @Json(name = "eventType") val eventType: String? = null,
    @Json(name = "workingLocationProperties") val workingLocationProperties: GwsWorkingLocationPropertiesDto? = null,
    @Json(name = "recurringEventId") val recurringEventId: String? = null,
    @Json(name = "originalStartTime") val originalStartTime: GwsCalendarEventDateTime? = null
)

@JsonClass(generateAdapter = true)
data class GwsCalendarEventsResponse(
    @Json(name = "items") val items: List<GwsCalendarEventDto>? = null,
    @Json(name = "nextPageToken") val nextPageToken: String? = null,
    @Json(name = "nextSyncToken") val nextSyncToken: String? = null
)

@JsonClass(generateAdapter = true)
data class GwsCalendarListEntryDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "summary") val summary: String? = null,
    @Json(name = "summaryOverride") val summaryOverride: String? = null,
    @Json(name = "primary") val primary: Boolean? = null,
    @Json(name = "accessRole") val accessRole: String? = null,
    @Json(name = "backgroundColor") val backgroundColor: String? = null,
    @Json(name = "foregroundColor") val foregroundColor: String? = null,
    @Json(name = "selected") val selected: Boolean? = null,
    @Json(name = "deleted") val deleted: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class GwsCalendarListResponse(
    @Json(name = "items") val items: List<GwsCalendarListEntryDto>? = null,
    @Json(name = "nextPageToken") val nextPageToken: String? = null
)

interface GoogleCalendarApi {
    @GET("users/me/calendarList")
    suspend fun listCalendars(
        @Header("Authorization") authHeader: String,
        @Query("minAccessRole") minAccessRole: String? = null,
        @Query("maxResults") maxResults: Int = 100,
        @Query("pageToken") pageToken: String? = null
    ): GwsCalendarListResponse

    @GET("calendars/{calendarId}/events")
    suspend fun listEvents(
        @Header("Authorization") authHeader: String,
        @Path("calendarId") calendarId: String = "primary",
        @Query("timeMin") timeMin: String? = null,
        @Query("timeMax") timeMax: String? = null,
        @Query("singleEvents") singleEvents: Boolean? = true,
        @Query("orderBy") orderBy: String? = null,
        @Query("syncToken") syncToken: String? = null,
        @Query("showDeleted") showDeleted: Boolean? = null,
        @Query("eventTypes") eventTypes: List<String>? = null,
        @Query("maxResults") maxResults: Int = 250,
        @Query("pageToken") pageToken: String? = null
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
    @Json(name = "due") val due: String? = null,
    @Json(name = "parent") val parent: String? = null,
    @Json(name = "position") val position: String? = null,
    @Json(name = "updated") val updated: String? = null,
    @Json(name = "etag") val etag: String? = null,
    @Json(name = "deleted") val deleted: Boolean? = null,
    @Json(name = "hidden") val hidden: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class GwsTasksResponse(
    @Json(name = "items") val items: List<GwsTaskDto>? = null,
    @Json(name = "nextPageToken") val nextPageToken: String? = null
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
        @Query("showDeleted") showDeleted: Boolean = true,
        @Query("updatedMin") updatedMin: String? = null,
        @Query("maxResults") maxResults: Int = 100,
        @Query("pageToken") pageToken: String? = null
    ): GwsTasksResponse

    @POST("lists/{tasklist}/tasks")
    suspend fun createTask(
        @Header("Authorization") authHeader: String,
        @Path("tasklist") taskListId: String,
        @Body task: GwsTaskDto,
        @Query("parent") parent: String? = null
    ): GwsTaskDto

    @PATCH("lists/{tasklist}/tasks/{task}")
    suspend fun patchTask(
        @Header("Authorization") authHeader: String,
        @Path("tasklist") taskListId: String,
        @Path("task") taskId: String,
        @Body task: GwsTaskDto
    ): GwsTaskDto

    @POST("lists/{tasklist}/tasks/{task}/move")
    suspend fun moveTask(
        @Header("Authorization") authHeader: String,
        @Path("tasklist") taskListId: String,
        @Path("task") taskId: String,
        @Query("parent") parent: String? = null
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
data class GwsDriveCapabilitiesDto(
    @Json(name = "canAddChildren") val canAddChildren: Boolean? = null,
    @Json(name = "canEdit") val canEdit: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class GwsDriveFileDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "mimeType") val mimeType: String? = null,
    @Json(name = "webViewLink") val webViewLink: String? = null,
    @Json(name = "modifiedTime") val modifiedTime: String? = null,
    @Json(name = "size") val size: String? = null,
    @Json(name = "thumbnailLink") val thumbnailLink: String? = null,
    @Json(name = "parents") val parents: List<String>? = null,
    @Json(name = "trashed") val trashed: Boolean? = null,
    @Json(name = "capabilities") val capabilities: GwsDriveCapabilitiesDto? = null,
    @Json(name = "appProperties") val appProperties: Map<String, String>? = null
)

@JsonClass(generateAdapter = true)
data class GwsDriveFilesResponse(
    @Json(name = "files") val files: List<GwsDriveFileDto>? = null,
    @Json(name = "nextPageToken") val nextPageToken: String? = null
)

@JsonClass(generateAdapter = true)
data class GwsSharedDriveDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "name") val name: String? = null
)

@JsonClass(generateAdapter = true)
data class GwsSharedDrivesResponse(
    @Json(name = "drives") val drives: List<GwsSharedDriveDto>? = null,
    @Json(name = "nextPageToken") val nextPageToken: String? = null
)

@JsonClass(generateAdapter = true)
data class GwsDriveStartPageTokenResponse(
    @Json(name = "startPageToken") val startPageToken: String? = null
)

@JsonClass(generateAdapter = true)
data class GwsDriveChangeDto(
    @Json(name = "fileId") val fileId: String? = null,
    @Json(name = "removed") val removed: Boolean? = null,
    @Json(name = "file") val file: GwsDriveFileDto? = null
)

@JsonClass(generateAdapter = true)
data class GwsDriveChangesResponse(
    @Json(name = "nextPageToken") val nextPageToken: String? = null,
    @Json(name = "newStartPageToken") val newStartPageToken: String? = null,
    @Json(name = "changes") val changes: List<GwsDriveChangeDto>? = null
)

interface GoogleDriveApi {
    @GET("drive/v3/changes/startPageToken")
    suspend fun getStartPageToken(
        @Header("Authorization") authHeader: String,
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true
    ): GwsDriveStartPageTokenResponse

    @GET("drive/v3/changes")
    suspend fun listChanges(
        @Header("Authorization") authHeader: String,
        @Query("pageToken") pageToken: String,
        @Query("spaces") spaces: String = "drive",
        @Query("includeRemoved") includeRemoved: Boolean = true,
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true,
        @Query("includeItemsFromAllDrives") includeItemsFromAllDrives: Boolean = true,
        @Query("pageSize") pageSize: Int = 100,
        @Query("fields") fields: String = DRIVE_CHANGES_FIELDS
    ): GwsDriveChangesResponse
    @GET("drive/v3/files")
    suspend fun listFiles(
        @Header("Authorization") authHeader: String,
        @Query("q") query: String,
        @Query("fields") fields: String = DRIVE_LIST_FIELDS,
        @Query("orderBy") orderBy: String = "modifiedTime desc",
        @Query("pageSize") pageSize: Int = 25,
        @Query("pageToken") pageToken: String? = null,
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true,
        @Query("includeItemsFromAllDrives") includeItemsFromAllDrives: Boolean = true
    ): GwsDriveFilesResponse

    @GET("drive/v3/files/{fileId}")
    suspend fun getFileMetadata(
        @Header("Authorization") authHeader: String,
        @Path("fileId") fileId: String,
        @Query("fields") fields: String = DRIVE_SINGLE_FILE_FIELDS,
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true
    ): GwsDriveFileDto

    @POST("drive/v3/files")
    suspend fun createMetadataFile(
        @Header("Authorization") authHeader: String,
        @Query("fields") fields: String = DRIVE_SINGLE_FILE_FIELDS,
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true,
        @Body metadata: GwsDriveFileDto
    ): GwsDriveFileDto

    @GET("drive/v3/drives")
    suspend fun listSharedDrives(
        @Header("Authorization") authHeader: String,
        @Query("pageSize") pageSize: Int = 20
    ): GwsSharedDrivesResponse

    @GET("drive/v3/files/{fileId}")
    suspend fun downloadFileMedia(
        @Header("Authorization") authHeader: String,
        @Path("fileId") fileId: String,
        @Query("alt") alt: String = "media",
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true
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
        @Query("fields") fields: String = DRIVE_SINGLE_FILE_FIELDS,
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true,
        @Body body: RequestBody
    ): GwsDriveFileDto

    @PATCH("upload/drive/v3/files/{fileId}")
    suspend fun updateMultipartFile(
        @Header("Authorization") authHeader: String,
        @Path("fileId") fileId: String,
        @Query("uploadType") uploadType: String = "multipart",
        @Query("fields") fields: String = DRIVE_SINGLE_FILE_FIELDS,
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true,
        @Body body: RequestBody
    ): GwsDriveFileDto

    @PATCH("drive/v3/files/{fileId}")
    suspend fun updateFileMetadata(
        @Header("Authorization") authHeader: String,
        @Path("fileId") fileId: String,
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true,
        @Body metadata: GwsDriveFileDto
    ): GwsDriveFileDto

    companion object {
        const val DRIVE_SINGLE_FILE_FIELDS =
            "id,name,mimeType,webViewLink,modifiedTime,size,thumbnailLink,parents,trashed,capabilities(canAddChildren,canEdit),appProperties"
        const val DRIVE_LIST_FIELDS =
            "nextPageToken,files($DRIVE_SINGLE_FILE_FIELDS)"
        const val DRIVE_CHANGES_FIELDS =
            "nextPageToken,newStartPageToken,changes(fileId,removed,file($DRIVE_SINGLE_FILE_FIELDS))"
    }
}

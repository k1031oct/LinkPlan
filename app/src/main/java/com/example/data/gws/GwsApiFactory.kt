package com.example.data.gws

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

class DriveFolderAccessException(message: String) : IllegalStateException(message)

class DriveFileAccessException(
    val isMissingOrForbidden: Boolean,
    message: String
) : IllegalStateException(message)

object GwsApiFactory {
    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    val calendarApi: GoogleCalendarApi = Retrofit.Builder()
        .baseUrl("https://www.googleapis.com/calendar/v3/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(GoogleCalendarApi::class.java)

    val tasksApi: GoogleTasksApi = Retrofit.Builder()
        .baseUrl("https://tasks.googleapis.com/tasks/v1/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(GoogleTasksApi::class.java)

    val driveApi: GoogleDriveApi = Retrofit.Builder()
        .baseUrl("https://www.googleapis.com/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(GoogleDriveApi::class.java)

    fun bearer(accessToken: String): String = "Bearer $accessToken"

    fun encodeDriveMetadataJson(metadata: GwsDriveFileDto): String =
        moshi.adapter(GwsDriveFileDto::class.java).toJson(metadata)

    fun buildDriveMultipartRelatedBody(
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
}

internal fun isGwsAuthError(error: Throwable, message: String? = error.localizedMessage): Boolean {
    if (error is HttpException && (error.code() == 401 || error.code() == 403)) {
        return true
    }
    val msg = message.orEmpty()
    return msg.contains("401") || msg.contains("403")
}

internal fun isHttpUnauthorized401(error: Throwable, message: String? = error.localizedMessage): Boolean {
    if (error is HttpException && error.code() == 401) {
        return true
    }
    val msg = message.orEmpty()
    return msg.contains("401")
}

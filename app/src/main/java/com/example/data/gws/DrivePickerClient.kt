package com.example.data.gws

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.net.URLDecoder

sealed interface DrivePickerLaunchResult {
    data class LaunchPendingIntent(val pendingIntent: PendingIntent) : DrivePickerLaunchResult
    data class ImmediatePicked(val accessToken: String?, val fileIds: List<String>) : DrivePickerLaunchResult
    data class Failure(val message: String) : DrivePickerLaunchResult
}

sealed interface DrivePickerOutcome {
    data class Picked(val accessToken: String?, val fileIds: List<String>) : DrivePickerOutcome
    data object EmptySelection : DrivePickerOutcome
    data object Cancelled : DrivePickerOutcome
    data class Error(val message: String) : DrivePickerOutcome
}

sealed interface DrivePickerUriParseResult {
    data class Picked(val fileIds: List<String>) : DrivePickerUriParseResult
    data class Error(val errorCode: String) : DrivePickerUriParseResult
    data object Empty : DrivePickerUriParseResult
}

/**
 * Pure JVM parser for Google Picker OAuth token response params and redirect URIs.
 * Separated cleanly from Play Services Activity calls for deterministic unit testing.
 */
object DrivePickerParser {
    const val KEY_PICKED_FILE_IDS = "picked_file_ids"
    private const val KEY_ERROR = "error"

    fun parsePickedFileIds(rawCsv: String?): List<String> {
        if (rawCsv.isNullOrBlank()) return emptyList()
        return rawCsv.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun parsePickedFileIdsFromRedirectUri(rawUri: String?): DrivePickerUriParseResult {
        if (rawUri.isNullOrBlank()) return DrivePickerUriParseResult.Empty
        val queryStart = rawUri.indexOf('?')
        val fragmentStart = rawUri.indexOf('#')
        val queryPart = when {
            queryStart >= 0 -> rawUri.substring(queryStart + 1)
                .substringBefore('#')
            fragmentStart >= 0 -> rawUri.substring(fragmentStart + 1)
            else -> rawUri
        }
        val params = LinkedHashMap<String, String>()
        queryPart.split("&").forEach { pair ->
            val eqIdx = pair.indexOf('=')
            if (eqIdx > 0) {
                val k = decodeQueryComponent(pair.substring(0, eqIdx))
                val v = decodeQueryComponent(pair.substring(eqIdx + 1))
                params[k] = v
            }
        }
        val err = params[KEY_ERROR]?.trim()?.takeIf { it.isNotEmpty() }
        if (err != null) {
            return DrivePickerUriParseResult.Error(err)
        }
        val ids = parsePickedFileIds(params[KEY_PICKED_FILE_IDS])
        return if (ids.isEmpty()) DrivePickerUriParseResult.Empty else DrivePickerUriParseResult.Picked(ids)
    }

    private fun decodeQueryComponent(raw: String): String =
        runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
}

/**
 * Android mobile client for Google Picker API using `drive.file` only (`PICKER_OAUTH_TRIGGER`).
 * Files chosen here remain in their original Drive folder and are granted per-file access via
 * `drive.file` without requesting broad `auth/drive` permission.
 */
object DrivePickerClient {

    fun buildPickerAuthorizationRequest(
        allowMultiple: Boolean = true,
        mimeTypes: List<String> = emptyList()
    ): AuthorizationRequest {
        val builder = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(GwsAuthManager.DRIVE_FILE_SCOPE_URI)))
            // Mandatory for Picker: token response must include drive.file only
            .setOptOutIncludingGrantedScopes(true)
            // Mandatory for Picker: always present the browser file-selection consent UI
            .setPrompt(AuthorizationRequest.Prompt.CONSENT)
            .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_OAUTH_TRIGGER, "true")
            .addResourceParameter(
                AuthorizationRequest.ResourceParameter.PICKER_ALLOW_MULTIPLE,
                if (allowMultiple) "true" else "false"
            )
        val cleanMimes = mimeTypes.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanMimes.isNotEmpty()) {
            builder.addResourceParameter(
                AuthorizationRequest.ResourceParameter.PICKER_MIMETYPES,
                cleanMimes.joinToString(",")
            )
        }
        return builder.build()
    }

    suspend fun requestPickerIntent(
        activity: Activity,
        allowMultiple: Boolean = true,
        mimeTypes: List<String> = emptyList()
    ): DrivePickerLaunchResult {
        return try {
            val request = buildPickerAuthorizationRequest(
                allowMultiple = allowMultiple,
                mimeTypes = mimeTypes
            )
            val result = Identity.getAuthorizationClient(activity)
                .authorize(request)
                .await()
            val pendingIntent = result.pendingIntent
            if (result.hasResolution() && pendingIntent != null) {
                DrivePickerLaunchResult.LaunchPendingIntent(pendingIntent)
            } else {
                val ids = DrivePickerParser.parsePickedFileIds(
                    result.tokenResponseParams?.getString(DrivePickerParser.KEY_PICKED_FILE_IDS)
                )
                if (ids.isNotEmpty()) {
                    DrivePickerLaunchResult.ImmediatePicked(result.accessToken, ids)
                } else {
                    DrivePickerLaunchResult.Failure(
                        "Googleドライブのファイル選択画面を起動できませんでした。Google Cloud側のPicker設定を確認してください。"
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DrivePickerLaunchResult.Failure(
                e.localizedMessage ?: "Googleドライブのファイル選択起動に失敗しました。"
            )
        }
    }

    fun extractPickerResult(activity: Activity, resultCode: Int, data: Intent?): DrivePickerOutcome {
        if (resultCode != Activity.RESULT_OK || data == null) {
            return DrivePickerOutcome.Cancelled
        }
        return try {
            val authResult = Identity.getAuthorizationClient(activity)
                .getAuthorizationResultFromIntent(data)
            val bundleIds = DrivePickerParser.parsePickedFileIds(
                authResult.tokenResponseParams?.getString(DrivePickerParser.KEY_PICKED_FILE_IDS)
            )
            if (bundleIds.isNotEmpty()) {
                return DrivePickerOutcome.Picked(
                    accessToken = authResult.accessToken,
                    fileIds = bundleIds
                )
            }
            when (val uriParsed = DrivePickerParser.parsePickedFileIdsFromRedirectUri(data.dataString)) {
                is DrivePickerUriParseResult.Picked -> DrivePickerOutcome.Picked(
                    accessToken = authResult.accessToken,
                    fileIds = uriParsed.fileIds
                )
                is DrivePickerUriParseResult.Error -> {
                    if (uriParsed.errorCode.equals("access_denied", ignoreCase = true)) {
                        DrivePickerOutcome.Cancelled
                    } else {
                        DrivePickerOutcome.Error("ファイル選択が完了しませんでした（${uriParsed.errorCode}）。")
                    }
                }
                DrivePickerUriParseResult.Empty -> DrivePickerOutcome.EmptySelection
            }
        } catch (e: ApiException) {
            DrivePickerOutcome.Error(
                e.localizedMessage ?: "Googleドライブのファイル選択結果を取得できませんでした。"
            )
        } catch (e: Exception) {
            DrivePickerOutcome.Error(
                e.localizedMessage ?: "Googleドライブのファイル選択結果の解析に失敗しました。"
            )
        }
    }
}

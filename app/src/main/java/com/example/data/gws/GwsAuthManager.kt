package com.example.data.gws

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

sealed interface GwsAuthResult {
    data class Authorized(val accessToken: String) : GwsAuthResult
    data class NeedsResolution(val pendingIntent: PendingIntent) : GwsAuthResult
    data class Failure(val message: String) : GwsAuthResult
}

object GwsAuthManager {
    const val DRIVE_FILE_SCOPE_URI = "https://www.googleapis.com/auth/drive.file"

    val WORKSPACE_SCOPES: List<Scope> = listOf(
        Scope("https://www.googleapis.com/auth/calendar"),
        Scope("https://www.googleapis.com/auth/tasks"),
        Scope(DRIVE_FILE_SCOPE_URI)
    )

    suspend fun requestWorkspaceAuthorization(activity: Activity): GwsAuthResult {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(WORKSPACE_SCOPES)
                .build()
            val result = Identity.getAuthorizationClient(activity)
                .authorize(request)
                .await()

            val pendingIntent = result.pendingIntent
            val token = result.accessToken
            when {
                result.hasResolution() && pendingIntent != null ->
                    GwsAuthResult.NeedsResolution(pendingIntent)
                !token.isNullOrBlank() ->
                    GwsAuthResult.Authorized(token)
                else ->
                    GwsAuthResult.Failure("Google Workspaceのアクセストークンを取得できませんでした。")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            GwsAuthResult.Failure(
                e.localizedMessage ?: "Google Workspaceの認証に失敗しました。"
            )
        }
    }

    /**
     * Checks existing Play Services Workspace authorization silently without ever launching
     * an interactive consent/resolution UI.
     */
    suspend fun checkWorkspaceAuthorizationSilently(context: Context): GwsStartupAuthCheck {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(WORKSPACE_SCOPES)
                .build()
            val result = Identity.getAuthorizationClient(context.applicationContext)
                .authorize(request)
                .await()

            val token = result.accessToken
            when {
                result.hasResolution() && result.pendingIntent != null ->
                    GwsStartupAuthCheck.NeedsResolution
                !token.isNullOrBlank() ->
                    GwsStartupAuthCheck.Authorized(token)
                else ->
                    GwsStartupAuthCheck.NeedsResolution
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            GwsStartupAuthCheck.Failure(
                e.localizedMessage ?: "Google Workspaceの認証状態確認に失敗しました。"
            )
        }
    }

    fun extractTokenFromResolutionIntent(activity: Activity, data: Intent?): GwsAuthResult {
        if (data == null) {
            return GwsAuthResult.Failure("Google Workspaceの連携がキャンセルされました。")
        }
        return try {
            val result = Identity.getAuthorizationClient(activity)
                .getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (!token.isNullOrBlank()) {
                GwsAuthResult.Authorized(token)
            } else {
                GwsAuthResult.Failure("連携は完了しましたがアクセストークンが空でした。")
            }
        } catch (e: ApiException) {
            GwsAuthResult.Failure(
                e.localizedMessage ?: "Google Workspaceの権限承認に失敗しました。"
            )
        } catch (e: Exception) {
            GwsAuthResult.Failure(
                e.localizedMessage ?: "Google Workspaceの認証結果の解析に失敗しました。"
            )
        }
    }
}

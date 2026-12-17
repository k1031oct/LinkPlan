package com.example.data.gws

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.atomic.AtomicBoolean

sealed interface GwsStartupAuthCheck {
    data class Authorized(val accessToken: String) : GwsStartupAuthCheck
    data object NeedsResolution : GwsStartupAuthCheck
    data class Failure(val message: String) : GwsStartupAuthCheck
}

sealed interface StartupSyncOutcome {
    data object Synced : StartupSyncOutcome
    data object SkippedNotSignedIn : StartupSyncOutcome
    data object SkippedAlreadyAttempted : StartupSyncOutcome
    data object SkippedSyncInProgress : StartupSyncOutcome
    data object SkippedNotConfigured : StartupSyncOutcome
    data object NeedsReauth : StartupSyncOutcome
    data class Failed(val message: String) : StartupSyncOutcome
}

interface GwsLinkStore {
    fun isLinked(userId: String): Boolean
    fun setLinked(userId: String, linked: Boolean)
}

object NoOpGwsLinkStore : GwsLinkStore {
    override fun isLinked(userId: String): Boolean = false
    override fun setLinked(userId: String, linked: Boolean) = Unit
}

class SharedPrefsGwsLinkStore(context: Context) : GwsLinkStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun isLinked(userId: String): Boolean {
        if (userId.isBlank()) return false
        return prefs.getBoolean(keyFor(userId), false)
    }

    override fun setLinked(userId: String, linked: Boolean) {
        if (userId.isBlank()) return
        prefs.edit().putBoolean(keyFor(userId), linked).apply()
    }

    private fun keyFor(userId: String): String = "gws_linked_$userId"

    companion object {
        private const val PREFS_NAME = "linkplan_gws_prefs"
    }
}

/**
 * Coordinates one-shot Google Workspace startup auto-sync per app process.
 * Guards against repeated execution across configuration changes, recompositions,
 * tab switches, and ViewModel recreations, and avoids overlapping with manual sync.
 */
class GwsStartupSyncController {
    private val attemptedInProcess = AtomicBoolean(false)

    suspend fun runOnceIfEligible(
        isSignedIn: Boolean,
        wasPreviouslyLinked: Boolean,
        isManualSyncInProgress: () -> Boolean,
        authorizeSilently: suspend () -> GwsStartupAuthCheck,
        onAuthorizedWithoutSync: (String) -> Unit,
        onTriggerExistingSync: suspend (String) -> Boolean,
        onNeedsReauth: (String) -> Unit,
        onSilentFailure: (String) -> Unit
    ): StartupSyncOutcome {
        if (!isSignedIn) {
            return StartupSyncOutcome.SkippedNotSignedIn
        }
        if (!attemptedInProcess.compareAndSet(false, true)) {
            return StartupSyncOutcome.SkippedAlreadyAttempted
        }
        if (isManualSyncInProgress()) {
            return StartupSyncOutcome.SkippedSyncInProgress
        }

        val authCheck = try {
            authorizeSilently()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            GwsStartupAuthCheck.Failure(
                e.localizedMessage ?: "Google Workspaceの認証状態確認に失敗しました。"
            )
        }

        return when (authCheck) {
            is GwsStartupAuthCheck.Authorized -> {
                if (isManualSyncInProgress()) {
                    onAuthorizedWithoutSync(authCheck.accessToken)
                    StartupSyncOutcome.SkippedSyncInProgress
                } else {
                    try {
                        val executed = onTriggerExistingSync(authCheck.accessToken)
                        if (executed) {
                            StartupSyncOutcome.Synced
                        } else {
                            StartupSyncOutcome.SkippedSyncInProgress
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val msg = e.localizedMessage ?: "起動時のGWS自動同期中にエラーが発生しました。"
                        onSilentFailure(msg)
                        StartupSyncOutcome.Failed(msg)
                    }
                }
            }

            GwsStartupAuthCheck.NeedsResolution -> {
                if (wasPreviouslyLinked) {
                    onNeedsReauth("Google Workspaceの再連携が必要です。右上のチップから再許可してください。")
                    StartupSyncOutcome.NeedsReauth
                } else {
                    StartupSyncOutcome.SkippedNotConfigured
                }
            }

            is GwsStartupAuthCheck.Failure -> {
                if (wasPreviouslyLinked) {
                    onSilentFailure(authCheck.message)
                    StartupSyncOutcome.Failed(authCheck.message)
                } else {
                    StartupSyncOutcome.SkippedNotConfigured
                }
            }
        }
    }
}

/**
 * Process-scoped singleton holding the once-per-process startup auto-sync guard
 * and shared GWS sync mutex so ViewModel recreation cannot trigger duplicate syncs.
 */
object GwsStartupSyncCoordinator {
    val controller = GwsStartupSyncController()
    val syncMutex = Mutex()
}

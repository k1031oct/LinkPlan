package com.example

import com.example.data.gws.GwsStartupAuthCheck
import com.example.data.gws.GwsStartupSyncController
import com.example.data.gws.StartupSyncOutcome
import com.example.data.gws.executeGwsPullAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class GwsStartupSyncCoordinatorTest {

    @Test
    fun signedInAndAuthorized_runsExactlyOnceAcrossRepeatedTriggers() = runTest {
        val controller = GwsStartupSyncController()
        var authCalls = 0
        var syncCalls = 0

        val first = controller.runOnceIfEligible(
            isSignedIn = true,
            wasPreviouslyLinked = true,
            isManualSyncInProgress = { false },
            authorizeSilently = {
                authCalls++
                GwsStartupAuthCheck.Authorized("test-access-token")
            },
            onAuthorizedWithoutSync = {},
            onTriggerExistingSync = {
                syncCalls++
                true
            },
            onNeedsReauth = {},
            onSilentFailure = {}
        )

        // Simulate screen rotation, recomposition, tab switch, or ViewModel recreation
        val second = controller.runOnceIfEligible(
            isSignedIn = true,
            wasPreviouslyLinked = true,
            isManualSyncInProgress = { false },
            authorizeSilently = {
                authCalls++
                GwsStartupAuthCheck.Authorized("test-access-token")
            },
            onAuthorizedWithoutSync = {},
            onTriggerExistingSync = {
                syncCalls++
                true
            },
            onNeedsReauth = {},
            onSilentFailure = {}
        )

        assertEquals(StartupSyncOutcome.Synced, first)
        assertEquals(StartupSyncOutcome.SkippedAlreadyAttempted, second)
        assertEquals(1, authCalls)
        assertEquals(1, syncCalls)
    }

    @Test
    fun notSignedIn_runsZeroTimes_andDoesNotConsumeGuard() = runTest {
        val controller = GwsStartupSyncController()
        var authCalls = 0
        var syncCalls = 0

        val skipped = controller.runOnceIfEligible(
            isSignedIn = false,
            wasPreviouslyLinked = false,
            isManualSyncInProgress = { false },
            authorizeSilently = {
                authCalls++
                GwsStartupAuthCheck.Authorized("test-access-token")
            },
            onAuthorizedWithoutSync = {},
            onTriggerExistingSync = {
                syncCalls++
                true
            },
            onNeedsReauth = {},
            onSilentFailure = {}
        )

        assertEquals(StartupSyncOutcome.SkippedNotSignedIn, skipped)
        assertEquals(0, authCalls)
        assertEquals(0, syncCalls)
    }

    @Test
    fun gwsNotConfigured_runsZeroTimesWithoutReauthError() = runTest {
        val controller = GwsStartupSyncController()
        var syncCalls = 0
        var reauthMessage: String? = null
        var failureMessage: String? = null

        val outcome = controller.runOnceIfEligible(
            isSignedIn = true,
            wasPreviouslyLinked = false,
            isManualSyncInProgress = { false },
            authorizeSilently = { GwsStartupAuthCheck.NeedsResolution },
            onAuthorizedWithoutSync = {},
            onTriggerExistingSync = {
                syncCalls++
                true
            },
            onNeedsReauth = { reauthMessage = it },
            onSilentFailure = { failureMessage = it }
        )

        assertEquals(StartupSyncOutcome.SkippedNotConfigured, outcome)
        assertEquals(0, syncCalls)
        assertNull(reauthMessage)
        assertNull(failureMessage)
    }

    @Test
    fun previouslyLinkedAndNeedsResolution_transitionsToNeedsReauthWithoutSync() = runTest {
        val controller = GwsStartupSyncController()
        var syncCalls = 0
        var reauthMessage: String? = null

        val outcome = controller.runOnceIfEligible(
            isSignedIn = true,
            wasPreviouslyLinked = true,
            isManualSyncInProgress = { false },
            authorizeSilently = { GwsStartupAuthCheck.NeedsResolution },
            onAuthorizedWithoutSync = {},
            onTriggerExistingSync = {
                syncCalls++
                true
            },
            onNeedsReauth = { reauthMessage = it },
            onSilentFailure = {}
        )

        assertEquals(StartupSyncOutcome.NeedsReauth, outcome)
        assertEquals(0, syncCalls)
        assertNotNull(reauthMessage)
    }

    @Test
    fun manualSyncAlreadyInProgress_skipsAutoSyncWithoutOverlapOrQueue() = runTest {
        val controller = GwsStartupSyncController()
        var authCalls = 0
        var autoSyncCalls = 0

        val outcome = controller.runOnceIfEligible(
            isSignedIn = true,
            wasPreviouslyLinked = true,
            isManualSyncInProgress = { true },
            authorizeSilently = {
                authCalls++
                GwsStartupAuthCheck.Authorized("test-access-token")
            },
            onAuthorizedWithoutSync = {},
            onTriggerExistingSync = {
                autoSyncCalls++
                true
            },
            onNeedsReauth = {},
            onSilentFailure = {}
        )

        assertEquals(StartupSyncOutcome.SkippedSyncInProgress, outcome)
        assertEquals(0, authCalls)
        assertEquals(0, autoSyncCalls)
    }

    @Test
    fun concurrentManualSyncStartingDuringAuth_preventsDoubleExecutionWithMutex() = runTest {
        val controller = GwsStartupSyncController()
        val sharedMutex = Mutex()
        val authStarted = CompletableDeferred<Unit>()
        val authGate = CompletableDeferred<Unit>()
        var totalSyncExecutions = 0
        var authorizedWithoutSyncCalled = false

        val autoJob = async {
            controller.runOnceIfEligible(
                isSignedIn = true,
                wasPreviouslyLinked = true,
                isManualSyncInProgress = { sharedMutex.isLocked },
                authorizeSilently = {
                    authStarted.complete(Unit)
                    authGate.await()
                    GwsStartupAuthCheck.Authorized("test-access-token")
                },
                onAuthorizedWithoutSync = { authorizedWithoutSyncCalled = true },
                onTriggerExistingSync = {
                    if (!sharedMutex.tryLock()) return@runOnceIfEligible false
                    try {
                        totalSyncExecutions++
                        true
                    } finally {
                        sharedMutex.unlock()
                    }
                },
                onNeedsReauth = {},
                onSilentFailure = {}
            )
        }

        // Wait until silent auth is actually in flight, then manual sync acquires the shared lock
        authStarted.await()
        assertTrue(sharedMutex.tryLock())
        totalSyncExecutions++
        authGate.complete(Unit)

        val outcome = autoJob.await()
        sharedMutex.unlock()

        assertEquals(StartupSyncOutcome.SkippedSyncInProgress, outcome)
        assertTrue(authorizedWithoutSyncCalled)
        assertEquals(1, totalSyncExecutions)
    }

    @Test
    fun unexpectedAuthOrSyncFailure_doesNotCrashStartup() = runTest {
        val controller = GwsStartupSyncController()
        var failureMessage: String? = null

        val outcome = controller.runOnceIfEligible(
            isSignedIn = true,
            wasPreviouslyLinked = true,
            isManualSyncInProgress = { false },
            authorizeSilently = { throw IOException("network unreachable") },
            onAuthorizedWithoutSync = {},
            onTriggerExistingSync = { true },
            onNeedsReauth = {},
            onSilentFailure = { failureMessage = it }
        )

        assertTrue(outcome is StartupSyncOutcome.Failed)
        assertEquals("network unreachable", failureMessage)
    }

    @Test
    fun syncFailureException_caughtAndReportedWithoutCrash() = runTest {
        val controller = GwsStartupSyncController()
        var failureMessage: String? = null

        val outcome = controller.runOnceIfEligible(
            isSignedIn = true,
            wasPreviouslyLinked = true,
            isManualSyncInProgress = { false },
            authorizeSilently = { GwsStartupAuthCheck.Authorized("test-access-token") },
            onAuthorizedWithoutSync = {},
            onTriggerExistingSync = { throw RuntimeException("sync boom") },
            onNeedsReauth = {},
            onSilentFailure = { failureMessage = it }
        )

        assertTrue(outcome is StartupSyncOutcome.Failed)
        assertEquals("sync boom", failureMessage)
    }

    @Test
    fun partialServiceFailure_preservesSuccessfulCountsAndReportsFailedService() = runTest {
        val result = executeGwsPullAll(
            pullCalendar = { 3 },
            pullTasks = { 5 },
            pullDrive = { throw IOException("Drive timeout") }
        )

        assertTrue(result.isSuccess)
        val summary = result.getOrThrow()
        assertEquals(3, summary.calendarSynced)
        assertEquals(5, summary.tasksSynced)
        assertEquals(0, summary.driveNotesSynced)
        assertEquals(listOf("Googleドライブ"), summary.failedServices)
        assertFalse(summary.authExpired)
        assertNotNull(summary.partialErrorMessage)
    }

    @Test
    fun allServicesFail_returnsFailureResult() = runTest {
        val result = executeGwsPullAll(
            pullCalendar = { throw IOException("offline") },
            pullTasks = { throw IOException("offline") },
            pullDrive = { throw IOException("offline") }
        )

        assertTrue(result.isFailure)
    }
}

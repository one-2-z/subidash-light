package com.o2z.subidash.light

import com.o2z.subidash.light.service.EcuLink
import com.o2z.subidash.light.service.LearningDetourHold
import com.o2z.subidash.light.service.completeLearningRecoveryRequests
import com.o2z.subidash.light.service.sameLearningEcu
import com.o2z.subidash.light.service.restoredLearningCanMatches
import com.o2z.subidash.light.service.openLearningRecoveryResource
import com.o2z.subidash.light.data.LinkLoss
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.ssm.EcuInit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningRecoveryLifecycleTest {
    private fun ecu(rom: String = "52421A4007", ssm: String = "A21002") =
        EcuInit(ssm, rom, ByteArray(8))

    @Test fun aSlowKlineOpenAndInitGetTheBoundedOverallWindowBeforeTheReadPhaseStarts() {
        val hold = LearningDetourHold()
        val start = 1_000_000L

        assertEquals(start + 35_000L, hold.begin(start))
        // A slow open, listen and blocking init took 20 s; the read phase gets its own window, capped by total.
        assertEquals(start + 32_000L, hold.klineReady(start + 20_000L))
        assertEquals(LearningDetourHold.Phase.KLINE, hold.phase)
    }

    @Test fun klineReadProgressRefreshesItsWindowButCannotExceedTheHardDeadline() {
        val hold = LearningDetourHold()
        val start = 2_000_000L
        hold.begin(start)
        hold.klineReady(start + 1_000L)

        assertEquals(start + 18_000L, hold.klineProgress(start + 6_000L))
        assertEquals(start + 35_000L, hold.klineProgress(start + 30_000L))
        assertEquals(start + 35_000L, hold.klineProgress(start + 40_000L))
    }

    @Test fun canRestoreGetsItsOwnWindowAfterTheKlineDetourAndRetriesStayBounded() {
        val hold = LearningDetourHold()
        val start = 3_000_000L
        hold.begin(start)
        hold.klineReady(start + 2_000L)

        // A single blocking CAN open/init is covered by the remaining overall window before retries refresh it.
        assertEquals(start + 35_000L, hold.beginCanRestore(start + 12_000L))
        assertEquals(start + 35_000L, hold.canRestoreProgress(start + 24_000L))
        assertEquals(start + 35_000L, hold.canRestoreProgress(start + 28_000L))
        assertEquals(start + 35_000L, hold.canRestoreProgress(start + 36_000L))
    }

    @Test fun failureLeavesOnlyAShortGraceAndSuccessReleasesTheHold() {
        val failed = LearningDetourHold()
        val start = 4_000_000L
        failed.begin(start)
        assertEquals(start + 12_000L, failed.fail(start + 10_000L))
        assertEquals(LearningDetourHold.Phase.FAILED, failed.phase)
        assertFalse(failed.requiresCanRestore)

        val restored = LearningDetourHold()
        restored.begin(start)
        restored.beginCanRestore(start + 5_000L)
        assertEquals(0L, restored.complete())
        assertEquals(LearningDetourHold.Phase.COMPLETE, restored.phase)
        assertFalse(restored.requiresCanRestore)
        assertEquals(0L, restored.fail(start + 6_000L))
    }

    @Test fun failureGraceNeverExtendsPastTheOverallDeadline() {
        val hold = LearningDetourHold()
        val start = 5_000_000L
        hold.begin(start)
        assertEquals(start + 35_000L, hold.fail(start + 40_000L))
    }

    @Test fun dashboardValuesStayVisibleAcrossSlowKlineAndCanRestorePhases() {
        val hold = LearningDetourHold()
        val loss = LinkLoss()
        val start = 7_000_000L
        var deadline = hold.begin(start)
        assertFalse(loss.due(LinkState.CONNECTING, start, deadline))

        // K-line open/init/read took longer than the old 12-second fixed hold.
        deadline = hold.klineReady(start + 20_000L)
        assertFalse(loss.due(LinkState.CONNECTING, start + 22_000L, deadline))

        // CAN is then reopened slowly; the second phase receives a fresh window.
        deadline = hold.beginCanRestore(start + 25_000L)
        assertFalse(loss.due(LinkState.CONNECTING, start + 30_000L, deadline))
        deadline = hold.canRestoreProgress(start + 30_000L)
        assertFalse(loss.due(LinkState.CONNECTING, start + 34_000L, deadline))
        assertTrue(loss.due(LinkState.CONNECTING, deadline, deadline))
    }

    @Test fun bothRomAndSsmIdentityMustMatchBeforeRecoveryCanBePublished() {
        val expected = ecu()
        assertTrue(sameLearningEcu(expected, ecu(rom = "52421a4007", ssm = "a21002")))
        assertFalse(sameLearningEcu(expected, ecu(rom = "6202154007")))
        assertFalse(sameLearningEcu(expected, ecu(ssm = "A21003")))
        assertTrue(restoredLearningCanMatches(true, expected, ecu()))
        assertFalse(restoredLearningCanMatches(false, expected, ecu()))
        assertFalse(restoredLearningCanMatches(true, expected, ecu(ssm = "A21003")))
    }

    @Test fun sessionShutdownCompletesQueuedActiveAndPendingRequestsExactlyOnce() = runBlocking {
        val init = ecu()
        val pending = EcuLink.LearningRecoveryRequest(init, CompletableDeferred())
        val active = EcuLink.LearningRecoveryRequest(init, CompletableDeferred())
        val queued = EcuLink.LearningRecoveryRequest(init, CompletableDeferred())

        completeLearningRecoveryRequests(pending, active, queued, active)

        assertTrue(pending.result.isCompleted)
        assertTrue(active.result.isCompleted)
        assertTrue(queued.result.isCompleted)
        assertNull(pending.result.await())
        assertNull(active.result.await())
        assertNull(queued.result.await())
    }

    @Test fun waiterTimeoutCancelsItsRequestAndRemovesTheSharedQueueEntry() = runBlocking {
        val request = EcuLink.LearningRecoveryRequest(ecu(), CompletableDeferred())
        EcuLink.learningRecovery = request

        try {
            assertNull(EcuLink.awaitLearningRecovery(request, 10L))
            assertTrue(request.result.isCancelled)
            assertNull(EcuLink.learningRecovery)
        } finally {
            if (EcuLink.learningRecovery === request) EcuLink.learningRecovery = null
        }
    }

    @Test fun staleSessionCleanupCannotRemoveANewerLearningRequest() = runBlocking {
        val first = EcuLink.LearningRecoveryRequest(ecu(), CompletableDeferred())
        val next = EcuLink.LearningRecoveryRequest(ecu(rom = "6202154007"), CompletableDeferred())
        EcuLink.learningRecovery = first

        try {
            assertTrue(EcuLink.takeLearningRecovery() === first)
            // The old waiter times out after the owner claimed it; a new UI request then occupies the mailbox.
            assertNull(EcuLink.awaitLearningRecovery(first, 10L))
            assertTrue(first.result.isCancelled)
            EcuLink.mutex.withLock { EcuLink.learningRecovery = next }

            assertFalse(EcuLink.clearLearningRecovery(first))
            assertTrue("stale cleanup removed the newer request", EcuLink.learningRecovery === next)
        } finally {
            EcuLink.clearLearningRecovery(next)
            first.result.cancel()
            next.result.cancel()
        }
    }

    @Test fun failedCanRestoreCanCompleteTheWaiterWithoutWaitingForItsTimeout() = runBlocking {
        val request = EcuLink.LearningRecoveryRequest(ecu(), CompletableDeferred())
        EcuLink.learningRecovery = request

        try {
            val waiter = async { EcuLink.awaitLearningRecovery(request, 5_000L) }
            yield()
            // The session owner reports null when it cannot restore the original CAN ECU.
            request.result.complete(null)

            assertNull(waiter.await())
            assertFalse(request.result.isCancelled)
            assertNull(EcuLink.learningRecovery)
        } finally {
            if (EcuLink.learningRecovery === request) EcuLink.learningRecovery = null
        }
    }

    @Test fun callerCancellationCancelsTheRequestAndRemovesTheSharedQueueEntry() = runBlocking {
        val request = EcuLink.LearningRecoveryRequest(ecu(), CompletableDeferred())
        EcuLink.learningRecovery = request

        try {
            val waiter = async { EcuLink.awaitLearningRecovery(request, 5_000L) }
            yield()
            waiter.cancelAndJoin()

            assertTrue(request.result.isCancelled)
            assertNull(EcuLink.learningRecovery)
        } finally {
            if (EcuLink.learningRecovery === request) EcuLink.learningRecovery = null
        }
    }

    @Test fun requestCancellationDuringBlockingKlineOpenClosesTheTransportAsSoonAsOpenReturns() = runBlocking {
        val request = CompletableDeferred<com.o2z.subidash.light.ssm.LearnedValues.Result?>()
        var closes = 0
        val error = runCatching {
            openLearningRecoveryResource(request, {
                // Model cancellation arriving while the synchronous adapter open is blocked.
                request.cancel()
                "temporary-kline"
            }) { closes++ }
        }.exceptionOrNull()

        assertTrue(error is kotlinx.coroutines.CancellationException)
        assertEquals(1, closes)
    }

    @Test fun sessionCancellationDuringBlockingKlineOpenAlsoClosesTheTransport() = runBlocking {
        val request = CompletableDeferred<com.o2z.subidash.light.ssm.LearnedValues.Result?>()
        var closes = 0
        val openingSession = launch {
            val sessionJob = coroutineContext[Job]!!
            runCatching {
                openLearningRecoveryResource(request, {
                    sessionJob.cancel()
                    "temporary-kline"
                }) { closes++ }
            }
        }

        openingSession.join()
        assertEquals(1, closes)
    }

    @Test fun callerTimeoutDoesNotCancelTheSessionOwnersCanRestorePhase() = runBlocking {
        val hold = LearningDetourHold()
        val start = 6_000_000L
        hold.begin(start)
        hold.beginCanRestore(start + 8_000L)
        val request = EcuLink.LearningRecoveryRequest(ecu(), CompletableDeferred())
        EcuLink.learningRecovery = request

        // The UI waiter may time out, but the session still owns the adapter and must finish restoring CAN.
        try {
            assertNull(EcuLink.awaitLearningRecovery(request, 10L))
            assertTrue(request.result.isCancelled)
            assertEquals(LearningDetourHold.Phase.CAN_RESTORE, hold.phase)
            assertTrue(hold.requiresCanRestore)
            assertEquals(start + 35_000L, hold.canRestoreProgress(start + 20_000L))
        } finally {
            if (EcuLink.learningRecovery === request) EcuLink.learningRecovery = null
        }
    }
}

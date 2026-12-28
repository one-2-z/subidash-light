package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.ObdLink
import com.o2z.subidash.light.ui.DtcClearOutcome
import com.o2z.subidash.light.ui.DtcResetBlockedException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdMode04ClearerTest {
    private class FakeObdLink(
        override val isCan: Boolean = true,
        private val requestBlock: (ByteArray) -> List<ByteArray>?,
    ) : ObdLink {
        override val name = "test"
        var closed = false
        val requests = mutableListOf<Int>()

        override fun request(req: ByteArray): List<ByteArray>? {
            requests += req[0].toInt() and 0xFF
            return requestBlock(req)
        }

        override fun close() { closed = true }
    }

    private fun initializedLink(onClear: () -> Unit = {}): FakeObdLink = FakeObdLink { req ->
        when (req[0].toInt() and 0xFF) {
            0x01 -> listOf(byteArrayOf(0x41, 0x00, 0x80.toByte(), 0, 0, 0))
            0x04 -> { onClear(); listOf(byteArrayOf(0x44)) }
            else -> null
        }
    }

    @Test fun deadlineCoversOpenRetryBackoffAndStopsBeforeInitialization() = runBlocking {
        var opens = 0
        val result = ObdMode04Clearer.clear({ opens++; null }, beforeWrite = {}, timeoutMs = 40)

        assertEquals(DtcClearOutcome.NOT_SENT, result)
        assertEquals(1, opens)
    }

    @Test fun timeoutDuringSynchronousOpenClosesTheLateLinkWithoutSending() = runBlocking {
        val link = initializedLink()

        val result = ObdMode04Clearer.clear({
            Thread.sleep(80)
            link
        }, beforeWrite = {}, timeoutMs = 20)

        assertEquals(DtcClearOutcome.NOT_SENT, result)
        assertTrue(link.requests.isEmpty())
        assertTrue(link.closed)
    }

    @Test fun timeoutDuringSynchronousInitializationClosesLinkAndDoesNotSendMode04() = runBlocking {
        val link = FakeObdLink { req ->
            if ((req[0].toInt() and 0xFF) == 0x01) {
                Thread.sleep(80)
                listOf(byteArrayOf(0x41, 0x00, 0x80.toByte(), 0, 0, 0))
            } else null
        }

        val result = ObdMode04Clearer.clear({ link }, beforeWrite = {}, timeoutMs = 20)

        assertEquals(DtcClearOutcome.NOT_SENT, result)
        assertEquals(listOf(0x01), link.requests)
        assertTrue(link.closed)
    }

    @Test fun timeoutDuringSynchronousMode04RequestIsUnknownAndClosesLink() = runBlocking {
        val link = initializedLink {
            Thread.sleep(80)
        }

        val result = ObdMode04Clearer.clear({ link }, beforeWrite = {}, timeoutMs = 20)

        assertEquals(DtcClearOutcome.UNKNOWN, result)
        assertEquals(listOf(0x01, 0x04), link.requests)
        assertTrue(link.closed)
    }

    @Test fun deadlineIncludesWaitingForTheSharedObdMutex() = runBlocking {
        val link = initializedLink()
        EcuLink.mutex.lock()
        try {
            val result = ObdMode04Clearer.clear({ link }, beforeWrite = {}, timeoutMs = 20)
            assertEquals(DtcClearOutcome.NOT_SENT, result)
            assertEquals(emptyList<Int>(), link.requests)
            assertTrue(link.closed)
        } finally {
            EcuLink.mutex.unlock()
        }
    }

    @Test fun cancellationDuringRetryBackoffStopsFurtherOpenAttempts() = runBlocking {
        var opens = 0
        val firstAttempt = CompletableDeferred<Unit>()
        val operation = launch {
            ObdMode04Clearer.clear({
                opens++
                firstAttempt.complete(Unit)
                null
            }, beforeWrite = {})
        }

        firstAttempt.await()
        operation.cancelAndJoin()

        assertEquals(1, opens)
        assertTrue(operation.isCancelled)
    }

    @Test fun cancellationWhileWaitingForMutexClosesLinkWithoutSending() = runBlocking {
        val link = initializedLink()
        val opened = CompletableDeferred<Unit>()
        EcuLink.mutex.lock()
        try {
            val operation = async {
                ObdMode04Clearer.clear({
                    opened.complete(Unit)
                    link
                }, beforeWrite = {})
            }
            // Wait until open has returned before cancelling the mutex wait.
            opened.await()
            delay(1)
            operation.cancel()
            operation.cancelAndJoin()
            assertTrue(operation.isCancelled)
            assertTrue(link.closed)
            assertTrue(link.requests.isEmpty())
        } finally {
            EcuLink.mutex.unlock()
        }
    }

    @Test fun successfulMode04StillReportsAccepted() = runBlocking {
        val link = initializedLink()

        assertEquals(DtcClearOutcome.ACCEPTED, ObdMode04Clearer.clear({ link }, beforeWrite = {}, timeoutMs = 1_000))
        assertEquals(listOf(0x01, 0x04), link.requests)
        assertTrue(link.closed)
    }

    @Test fun finalSafetyGateRunsAfterInitAndBeforeMode04() = runBlocking {
        val link = initializedLink()
        var guarded = false

        val result = ObdMode04Clearer.clear({ link }, beforeWrite = {
            guarded = true
            assertTrue(EcuLink.mutex.isLocked)
            assertEquals(listOf(0x01), link.requests)
        }, timeoutMs = 1_000)

        assertEquals(DtcClearOutcome.ACCEPTED, result)
        assertTrue(guarded)
        assertEquals(listOf(0x01, 0x04), link.requests)
    }

    @Test fun finalSafetyGateCanBlockWithoutSendingMode04() = runBlocking {
        val link = initializedLink()

        val result = ObdMode04Clearer.clear({ link }, beforeWrite = {
            throw DtcResetBlockedException("speed is unknown")
        }, timeoutMs = 1_000)

        assertEquals(DtcClearOutcome.NOT_SENT, result)
        assertEquals(listOf(0x01), link.requests)
        assertTrue(link.closed)
    }

    @Test fun queuedCancellationAtTheWriteEdgeStopsMode04AfterSafetyRead() = runBlocking {
        val link = initializedLink()
        var boundaryChecks = 0

        val result = ObdMode04Clearer.clear(
            { link },
            beforeWrite = { assertEquals(listOf(0x01), link.requests) },
            timeoutMs = 1_000,
            ensureActiveBeforeWrite = {
                boundaryChecks++
                if (boundaryChecks == 2) {
                    throw ObdMode04Clearer.OwnerQueueCancellation(
                        CancellationException("owner queue cancelled before Mode 04"),
                    )
                }
            },
        )

        assertEquals(DtcClearOutcome.NOT_SENT, result)
        assertEquals(2, boundaryChecks)
        assertEquals(listOf(0x01), link.requests)
        assertTrue(link.closed)
    }

    @Test fun passiveLineIsRecheckedAfterTheFreshVehicleSafetyRead() = runBlocking {
        val link = initializedLink()
        var passive = false
        var safetyReadCompleted = false
        val gate = ObdMode04Clearer.finalGateWithPassiveRecheck(
            ssmIsCan = true,
            isPassive = { passive },
            safetyGate = {
                // Represents the fresh PID 0D read; a second tester becomes visible while it is in progress.
                safetyReadCompleted = true
                passive = true
            },
        )

        val result = ObdMode04Clearer.clear({ link }, beforeWrite = gate, timeoutMs = 1_000)

        assertEquals(DtcClearOutcome.NOT_SENT, result)
        assertTrue(safetyReadCompleted)
        assertEquals(listOf(0x01), link.requests)
        assertTrue(link.closed)
    }

    @Test fun klineSsmTransportIsRejectedBeforeStartingTheObdHandoff() {
        assertTrue(ObdMode04Clearer.mode04TransportBlockReason(ssmIsCan = false)?.contains("K-line") == true)
        assertEquals(null, ObdMode04Clearer.mode04TransportBlockReason(ssmIsCan = true))
    }

    @Test fun klineObdTransportIsRejectedBeforeSafetyReadAndMode04() = runBlocking {
        val link = FakeObdLink(
            requestBlock = { req ->
                if ((req[0].toInt() and 0xFF) == 0x01) listOf(byteArrayOf(0x41, 0x00, 0x80.toByte(), 0, 0, 0)) else null
            },
            isCan = false,
        )
        var safetyReadCompleted = false
        val gate = ObdMode04Clearer.finalGateWithPassiveRecheck(
            ssmIsCan = true,
            isPassive = { false },
            safetyGate = { safetyReadCompleted = true },
        )

        val result = ObdMode04Clearer.clear({ link }, beforeWrite = gate, timeoutMs = 1_000)

        assertEquals(DtcClearOutcome.NOT_SENT, result)
        assertTrue(!safetyReadCompleted)
        assertEquals(listOf(0x01), link.requests)
        assertTrue(link.closed)
    }

    @Test fun directObdMode04PolicyRejectsKlineWithoutIssuingAnyRequest() {
        val link = FakeObdLink(isCan = false) { null }

        val failure = runCatching { ObdMode04Clearer.requireCanObd(com.o2z.subidash.light.ssm.Obd2(link)) }.exceptionOrNull()

        assertTrue(failure is DtcResetBlockedException)
        assertTrue(link.requests.isEmpty())
    }
}

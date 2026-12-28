package com.o2z.subidash.light

import com.o2z.subidash.light.data.LinkLoss
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.CanChannels
import com.o2z.subidash.light.service.CodeWatch
import com.o2z.subidash.light.service.RelayEngine
import com.o2z.subidash.light.ssm.Multitronics
import com.o2z.subidash.light.ssm.MultitronicsBox
import com.o2z.subidash.light.ssm.TcuSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

class MonotonicTimingTest {
    @Test fun linkLossAndRecoveryDeadlineUseOneElapsedRealtimeDomain() {
        val watch = LinkLoss()
        val holdUntilElapsed = 8_000L

        assertFalse(watch.due(LinkState.NO_ECU, nowElapsedMs = 1_000L, holdUntilElapsedMs = holdUntilElapsed))
        assertFalse(watch.due(LinkState.NO_ECU, nowElapsedMs = 3_000L, holdUntilElapsedMs = holdUntilElapsed))
        assertFalse(watch.due(LinkState.NO_ECU, nowElapsedMs = 7_999L, holdUntilElapsedMs = holdUntilElapsed))
        assertTrue(watch.due(LinkState.NO_ECU, nowElapsedMs = 8_000L, holdUntilElapsedMs = holdUntilElapsed))
    }

    @Test fun codeWatchThrottleUsesElapsedTimeRatherThanWallTime() {
        var elapsed = 50_000L
        val watch = CodeWatch { elapsed }
        watch.newConnection(now = 1_700_000_000_000L)

        elapsed += CodeWatch.FIRST_MS - 1
        assertFalse(watch.due(now = 1L))
        elapsed++
        assertTrue(watch.due(now = Long.MAX_VALUE))
        watch.done(now = Long.MIN_VALUE)

        elapsed += CodeWatch.EVERY_MS - 1
        assertFalse(watch.due(now = Long.MAX_VALUE))
        elapsed++
        assertTrue(watch.due(now = Long.MIN_VALUE))
    }

    @Test fun relaySampleExpiryUsesMonotonicSampleStamp() {
        assertTrue(RelayEngine.sampleFresh(sampleElapsedMs = 10_000L, nowElapsedMs = 11_999L))
        assertFalse(RelayEngine.sampleFresh(sampleElapsedMs = 10_000L, nowElapsedMs = 12_000L))
        assertTrue(RelayEngine.sampleFresh(sampleElapsedMs = 10_000L, nowElapsedMs = 11_800L, ageAtSampleMs = 100L))
        assertFalse(RelayEngine.sampleFresh(sampleElapsedMs = 10_000L, nowElapsedMs = 11_900L, ageAtSampleMs = 100L))
        assertFalse(RelayEngine.sampleFresh(sampleElapsedMs = 0L, nowElapsedMs = 20_000L))
        assertTrue(RelayEngine.sampleFresh(sampleElapsedMs = 0L, nowElapsedMs = 20_000L, demo = true))
    }

    @Test fun relayAtfUsesTheTcuSampleClock() {
        val tcu = TcuSnapshot(timeMs = 1_700_000_000_000L, atfC = 82, sampleElapsedMs = 10_000L)
        assertEquals(82f, RelayEngine.atfValue(tcu, 11_999L)!!, 0f)
        assertNull(RelayEngine.atfValue(tcu, 12_000L))
        assertEquals(82f, RelayEngine.atfValue(tcu.copy(sampleElapsedMs = 0L), 20_000L, demo = true)!!, 0f)
    }

    @Test fun customCanChannelExpiryRejectsBackwardAndForwardClockMovement() {
        assertTrue(CanChannels.isFresh(sampleElapsedMs = 10_000L, elapsedAt = 12_999L, maxAgeMs = 3_000L))
        assertFalse(CanChannels.isFresh(sampleElapsedMs = 10_000L, elapsedAt = 9_999L, maxAgeMs = 3_000L))
        assertFalse(CanChannels.isFresh(sampleElapsedMs = 10_000L, elapsedAt = 13_001L, maxAgeMs = 3_000L))
    }

    @Test fun multitronicsRequestDeadlineUsesInjectedElapsedClock() = runBlocking {
        val elapsed = AtomicLong(0L)
        val output = ByteArrayOutputStream()
        val box = MultitronicsBox(
            ByteArrayInputStream(byteArrayOf()), output,
            elapsedNow = { elapsed.incrementAndGet() },
        )
        assertNull(box.request(Multitronics.STATUS, timeoutMs = 4L))
        assertTrue(output.toByteArray().isNotEmpty())
        assertTrue(elapsed.get() >= 5L)
    }

    @Test fun multitronicsRequestStopsPromptlyWhenItsCoroutineIsCancelled() = runBlocking {
        val writeEntered = CountDownLatch(1)
        val released = CountDownLatch(1)
        val resource = object : Closeable {
            @Volatile var closed = false
            override fun close() { closed = true; released.countDown() }
        }
        val output = object : OutputStream() {
            override fun write(b: Int) {}
            override fun write(b: ByteArray, off: Int, len: Int) {
                writeEntered.countDown()
                released.await()
            }
        }
        val box = MultitronicsBox(ByteArrayInputStream(byteArrayOf()), output, cancellationResource = resource)
        val request = launch { box.request(Multitronics.STATUS, timeoutMs = Long.MAX_VALUE) }

        withContext(Dispatchers.IO) { assertTrue(writeEntered.await(2, TimeUnit.SECONDS)) }
        request.cancelAndJoin()

        assertTrue(request.isCancelled)
        assertTrue(resource.closed)
    }
}

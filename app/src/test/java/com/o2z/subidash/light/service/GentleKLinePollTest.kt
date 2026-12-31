package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTransport
import com.o2z.subidash.light.ui.DtcClearOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GentleKLinePollTest {
    private class Line(override val maxReadAddrs: Int = 64, override val isCan: Boolean = false) : SsmTransport {
        override val name = "test"
        override var passive = false
        override var retired = false
        var failAt = -1
        val requests = mutableListOf<List<Int>>()

        override fun exchange(dest: Int, body: ByteArray): ByteArray? {
            check(dest == SsmClient.ECU && body[0] == 0xA8.toByte() && body[1] == 0.toByte())
            val addresses = body.drop(2).chunked(3).map { bytes ->
                bytes.fold(0) { a, b -> (a shl 8) or (b.toInt() and 0xff) }
            }
            requests += addresses
            if (requests.size == failAt) return null
            return byteArrayOf(0xE8.toByte()) + addresses.map { it.toByte() }.toByteArray()
        }

        override fun close() = Unit
    }

    private fun withLine(line: Line = Line(), test: suspend (SsmClient, Line) -> Unit) = runBlocking {
        val client = SsmClient(line)
        val previous = EcuLink.mutex.withLock { EcuLink.client.also { EcuLink.client = client } }
        try {
            withTimeout(5000L) { test(client, line) }
        } finally {
            EcuLink.mutex.withLock {
                EcuLink.retireQueuedClearRequest(client)
                EcuLink.client = previous
            }
        }
    }

    @Test fun optInOnlyAndNoChangeToCanOrStiConsent() {
        val poll = GentleKLinePoll(SsmClient(Line()))
        assertNull(poll.select(false))
        assertSame(poll, poll.select(true))
        assertNull(GentleKLinePoll(SsmClient(Line(isCan = true))).select(true))
        assertTrue(FastPollPolicy.enabled("other", global = true, stiOptIn = false))
        assertFalse(FastPollPolicy.enabled("other", global = true, stiOptIn = false, gentle = true))
        assertFalse(FastPollPolicy.enabled("4D42594006", global = true, stiOptIn = true, gentle = true))
        assertFalse(FastPollPolicy.enabled("4D42594006", global = true, stiOptIn = false))
        assertTrue(FastPollPolicy.enabled("4D42594006", global = false, stiOptIn = true))
    }

    @Test fun startupProbesAreShortOnlyWhenEnabledIncludingOptionalSensors() = withLine { client, line ->
        val init = EcuInit("test", "test", ByteArray(34) { 0xff.toByte() })
        val expected = EcuParams.pollAddresses + EcuParams.optionalSupported(init)
        val chooser = SsmAddressNegotiator { error("all addresses should work") }
        val poll = GentleKLinePoll(client, pause = {})
        assertArrayEquals(expected, chooser.choose(client, init, poll.select(false)))
        assertEquals(listOf(EcuParams.pollAddresses.toList(), expected.toList()), line.requests)
        line.requests.clear()
        assertArrayEquals(expected, chooser.choose(client, init, poll.select(true)))
        assertTrue(line.requests.all { it.size in 1..8 })
        assertEquals((EcuParams.pollAddresses + expected).toList(), line.requests.flatten())
    }

    @Test fun interruptedStartupDoesNotProbeIndividualAddresses() = withLine { client, line ->
        val chooser = SsmAddressNegotiator { error("session loss is not an ECU refusal") }
        val poll = GentleKLinePoll(client, pause = { line.retired = true })
        assertNull(chooser.choose(client, EcuInit("test", "test", ByteArray(34)), poll))
        assertEquals(1, line.requests.size)
    }

    @Test fun fullFirstRoundAndRotationsKeepPairsAndOverlappingFormulasInOrder() = withLine { client, line ->
        val a = 0xff8010
        val group = setOf(a, a + 1, a + 2, a + 20)
        val groups = listOf(setOf(a, a + 1, a + 2), setOf(a + 2, a + 20))
        // RPM and the formula straddle naive eight-address boundaries.
        val read = IntArray(7) { 1000 + it * 2 } + EcuParams.RPM_H + EcuParams.RPM_L +
            intArrayOf(a, a + 1) + EcuParams.pollAddresses + intArrayOf(a + 2, a + 20)
        val slow = SlowPoll(SlowPoll.KLINE_SLICE)
        slow.watch(groups, setOf(a))
        val pauses = mutableListOf<Long>()
        val poll = GentleKLinePoll(client, pause = { pauses += it })
        repeat(5) { round ->
            val ask = slow.plan(read)
            if (round == 0) assertArrayEquals(read, ask)
            val start = line.requests.size
            val result = poll.read(ask, groups) as EcuCommandResult.Completed
            val parts = line.requests.drop(start)
            assertTrue(parts.all { it.size in 1..8 })
            assertEquals(ask.toSet(), parts.flatten().toSet())
            assertTrue(parts.any { EcuParams.RPM_H in it && EcuParams.RPM_L in it })
            assertTrue(parts.any { EcuParams.MAF_H in it && EcuParams.MAF_L in it })
            assertTrue(parts.any { it.containsAll(group) })
            val raw = checkNotNull(result.value)
            assertArrayEquals(ByteArray(ask.size) { ask[it].toByte() }, raw)
            assertArrayEquals(ByteArray(read.size) { read[it].toByte() }, slow.fill(read, ask, raw))
        }
        assertEquals(List(line.requests.size - 1) { 55L }, pauses)
        assertEquals(0, client.ecuReadLimit)
    }

    @Test fun singleAddressAdapterStillPublishesTheWholeValueOrNothing() = withLine(Line(1)) { client, line ->
        val poll = GentleKLinePoll(client, pause = {})
        val pair = intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L)
        assertArrayEquals(byteArrayOf(14, 15), (poll.read(pair) as EcuCommandResult.Completed).value)
        line.failAt = 4
        assertEquals(EcuCommandResult.Completed(null), poll.read(pair))
        assertEquals(listOf(listOf(14), listOf(15), listOf(14), listOf(15)), line.requests)
    }

    @Test fun missedSecondPartStopsWithoutAnUnpacedRetryOrPartialSample() = withLine { client, line ->
        val poll = GentleKLinePoll(client, pause = {})
        line.failAt = 2
        assertEquals(EcuCommandResult.Completed(null), poll.read(IntArray(20) { 100 + it }))
        assertEquals(2, line.requests.size)
        assertEquals(0, client.ecuReadLimit)
    }

    @Test fun diagnosticsCanUseTheQueueAndMutexBetweenRequests() = withLine { client, line ->
        val poll = GentleKLinePoll(client, pause = {
            val dtc = EcuLink.readSsmBatch(client, listOf(intArrayOf(0x61)), SsmClient.ECU) { true }
            assertArrayEquals(byteArrayOf(0x61), dtc!!.single())
        })
        val read = IntArray(10) { 200 + it }
        val result = poll.read(read) as EcuCommandResult.Completed
        assertArrayEquals(ByteArray(read.size) { read[it].toByte() }, result.value)
        assertEquals(3, line.requests.size)
        assertEquals(listOf(0x61), line.requests[1])
    }

    @Test fun handoffToClearCodesYieldsBeforeTheNextChunk() = withLine { client, line ->
        val request = CompletableDeferred<DtcClearOutcome>()
        val poll = GentleKLinePoll(client, pause = { assertTrue(EcuLink.queueClearRequest(request) {}) })
        assertSame(EcuCommandResult.NotSent, poll.read(EcuParams.pollAddresses))
        assertEquals(1, line.requests.size)
        assertSame(request, EcuLink.claimClearRequest(client))
        EcuLink.completeClearRequest(request, DtcClearOutcome.NOT_SENT)
    }

    @Test fun replacedSessionGetsNoTailAndOldSessionPublishesNothing() = withLine { client, line ->
        val next = Line()
        val poll = GentleKLinePoll(client, pause = {
            EcuLink.mutex.withLock {
                EcuLink.retireQueuedClearRequest(client)
                EcuLink.client = SsmClient(next)
            }
        })
        assertSame(EcuCommandResult.NotSent, poll.read(EcuParams.pollAddresses))
        assertEquals(1, line.requests.size)
        assertTrue(next.requests.isEmpty())
    }

    @Test fun passiveOrRetiredLineStopsEvenAfterOneSuccessfulChunk() = withLine { client, line ->
        for (passive in listOf(true, false)) {
            line.passive = false
            val poll = GentleKLinePoll(client, pause = { line.passive = passive; line.retired = !passive })
            assertSame(EcuCommandResult.NotSent, poll.read(EcuParams.pollAddresses))
        }
        assertEquals(2, line.requests.size)
    }

    @Test fun cancellationDuringPauseSendsNothingElse() = withLine { client, line ->
        coroutineScope {
            val paused = CompletableDeferred<Unit>()
            val poll = GentleKLinePoll(client, pause = { paused.complete(Unit); awaitCancellation() })
            val job = launch { poll.read(EcuParams.pollAddresses) }
            paused.await()
            job.cancelAndJoin()
            assertEquals(1, line.requests.size)
        }
    }
}

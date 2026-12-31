package com.o2z.subidash.light

import com.o2z.subidash.light.data.CustomParam
import com.o2z.subidash.light.service.FastPollPlan
import com.o2z.subidash.light.service.FastPollStarts
import com.o2z.subidash.light.service.CrankWindow
import com.o2z.subidash.light.service.StreamFrames
import kotlinx.coroutines.runBlocking
import com.o2z.subidash.light.ssm.KLineTransport
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.RrExpr
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.SsmClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** A K-line with an ECU on it: echoes every request, answers A8 00 once and A8 01 over and over until the next one. */
private class FakeLine(private val streamLimit: Int = Int.MAX_VALUE, private val memory: (Int) -> Int) : KLineTransport() {
    override val name = "fake"
    @Volatile private var streamer: Thread? = null

    override fun writeRaw(packet: ByteArray) {
        streamer?.interrupt(); streamer?.join()
        streamer = null
        onBytes(packet) // loopback
        val body = packet.copyOfRange(4, packet.size - 1)
        if (body[0] != 0xA8.toByte() || body.size < 5) return // the stop request (A8 00 alone) gets no answer
        val addrs = IntArray((body.size - 2) / 3) { k ->
            ((body[2 + k * 3].toInt() and 0xFF) shl 16) or ((body[3 + k * 3].toInt() and 0xFF) shl 8) or (body[4 + k * 3].toInt() and 0xFF)
        }
        fun answer() = frame(byteArrayOf(0xE8.toByte()) + ByteArray(addrs.size) { memory(addrs[it]).toByte() })
        if (body[1] == 0x00.toByte()) { onBytes(answer()); return }
        if (addrs.size > streamLimit) return
        streamer = Thread {
            try { while (true) { onBytes(answer()); Thread.sleep(20) } } catch (_: InterruptedException) {}
        }.also { it.start() }
    }

    private fun frame(body: ByteArray): ByteArray {
        val f = byteArrayOf(0x80.toByte(), 0xF0.toByte(), SsmClient.ECU.toByte(), body.size.toByte()) + body + 0
        f[f.size - 1] = checksum(f, f.size - 1)
        return f
    }

    override fun close() { streamer?.interrupt() }
}

class FastPollTest {
    @Test fun streamDeliversValuesAndStops() {
        var rpm = 0x10
        val client = SsmClient(FakeLine { a -> if (a == 0x0E) rpm else a })
        val got = CopyOnWriteArrayList<ByteArray>()
        assertTrue(client.startStream(intArrayOf(0x08, 0x0E)) { got += it })
        Thread.sleep(200)
        assertTrue("several answers to one request", got.size >= 3)
        assertArrayEquals(byteArrayOf(0x08, 0x10), got.last())
        rpm = 0x20
        Thread.sleep(100)
        assertArrayEquals(byteArrayOf(0x08, 0x20), got.last())
        client.stopStream()
        assertFalse(client.streaming)
        val n = got.size
        Thread.sleep(100)
        assertEquals("nothing after the stop", n, got.size)
        // a plain request afterwards gets its own answer, not a leftover of the stream
        assertArrayEquals(byteArrayOf(0x12), client.read(intArrayOf(0x12)))
        client.close()
    }

    @Test fun diagnosticsWakeTheWaitAndOldCallbacksCannotSupplyTheNewStream() = runBlocking {
        val client = SsmClient(FakeLine { it })
        val inbox = StreamFrames({}, { 200L })
        val old = inbox.begin()
        try {
            assertTrue(client.startStream(intArrayOf(8), old))
            assertEquals(200L, inbox.receive { client.streaming }?.receivedMs)
            assertArrayEquals(byteArrayOf(9), client.read(intArrayOf(9)))
            assertEquals(null, inbox.receive { client.streaming })
            val next = inbox.begin()
            old(byteArrayOf(8))
            assertTrue(client.startStream(intArrayOf(16, 17), next))
            assertArrayEquals(byteArrayOf(16, 17), inbox.receive { client.streaming }?.bytes)
        } finally {
            client.stopStream()
            client.close()
        }
    }

    @Test fun queuedFramesKeepTheirOwnReceiveTimeAndInterruptionsAreNotTimeouts() = runBlocking {
        var now = 100L
        var dropped = 0
        val inbox = StreamFrames({ dropped++ }, { now })
        val previous = inbox.begin()
        previous(byteArrayOf(1))
        val next = inbox.begin()
        previous(byteArrayOf(2))
        next(byteArrayOf(3))
        now = 150L
        assertEquals(100L, inbox.receive { true }?.receivedMs)
        assertEquals(2, dropped)
        var checks = 0
        assertEquals(null, inbox.receive { ++checks == 1 })
        assertEquals(2, checks)
    }

    @Test fun aStarterDipOnlyExemptsOneSilentRestartNearTheStart() {
        val c = CrankWindow()
        c.observe(0, 0)
        assertFalse(c.consume(1000))
        c.observe(220, 1200)
        c.observe(850, 1800)
        assertTrue(c.consume(3000))
        assertFalse(c.consume(3100))
        c.observe(1000, 3200)
        assertFalse(c.consume(3400))
        c.observe(0, 4000)
        c.observe(750, 4100)
        assertFalse(c.consume(7101))
        c.observe(null, 8000)
        assertFalse(c.consume(8500))
    }

    @Test fun anotherRequestStopsTheStream() {
        val client = SsmClient(FakeLine { it })
        assertTrue(client.startStream(intArrayOf(0x08)) { })
        Thread.sleep(100)
        assertArrayEquals(byteArrayOf(0x15, 0x20), client.read(intArrayOf(0x15, 0x20)))
        assertFalse(client.streaming)
        client.close()
    }

    @Test fun unansweredWatchAndOversizedFormulasNeverJoinPartially() {
        val base = intArrayOf(8, 14)
        val plan = FastPollPlan(base)
        val watch = intArrayOf(14, 19, 20, 19)
        assertArrayEquals(base, plan.select(watch, false, 64))
        assertFalse(plan.retryBase(0, true, false, false))
        assertArrayEquals(base, plan.select(watch, true, 3))
        assertTrue(plan.separate)
        assertFalse(plan.retryBase(0, true, false, false))
        assertArrayEquals(intArrayOf(8, 14, 19, 20), FastPollPlan(base).select(watch, true, 4))
    }

    @Test fun onlyOneFallbackPerSelectionEvenAfterTransmissionOrLearningStops() {
        val base = intArrayOf(8)
        val watch = intArrayOf(9, 10)
        val plan = FastPollPlan(base)
        assertArrayEquals(base + watch, plan.select(watch, true, 64))
        assertTrue(plan.retryBase(0, true, false, false))
        repeat(3) {
            assertArrayEquals(base, plan.select(watch.copyOf(), true, 64))
            assertFalse(plan.retryBase(0, true, false, false))
        }
        assertArrayEquals(base + watch, FastPollPlan(base).select(watch, true, 64))
        assertArrayEquals(intArrayOf(8, 11), plan.select(intArrayOf(11), true, 64))
        assertFalse(plan.separate)
    }

    @Test fun unsafeStopsPassiveLinesAndEstablishedStreamsDoNotTriggerProbes() {
        val plan = FastPollPlan(intArrayOf(8))
        plan.select(intArrayOf(9), true, 64)
        assertFalse(plan.retryBase(0, false, false, false))
        assertFalse(plan.retryBase(0, true, true, false))
        assertFalse(plan.retryBase(0, true, false, true))
        assertFalse(plan.retryBase(1, true, false, false))
        assertFalse(plan.separate)
    }

    private val profile = FastPollStarts.Profile(
        "6202154007", "A00001", "KKL", "stock", listOf(8, 14), listOf(19, 20), 64,
    )

    private fun FastPollStarts.session(p: FastPollStarts.Profile = profile) =
        FastPollPlan(p.base.toIntArray(), this, p.rom, p.ssm, p.adapter)
    private fun FastPollPlan.start(p: FastPollStarts.Profile = profile, answered: Boolean = true) =
        select(p.watch.toIntArray(), answered, p.limit, p.logger)

    @Test fun aSentStartAndShortRunsDoNotTeachTheNextConnection() {
        val starts = FastPollStarts()
        val plan = starts.session()
        plan.start()
        assertTrue(plan.retryBase(0, true, false, false))
        repeat(2) {
            assertArrayEquals(profile.base.toIntArray(), plan.start())
            plan.frame(1)
            plan.frame(2)
            assertFalse(plan.confirmed)
            assertEquals(null, starts.preferred(profile))
            assertArrayEquals(intArrayOf(8, 14, 19, 20), starts.session().start())
        }
        plan.frame(3)
        assertTrue(plan.confirmed)
        assertEquals(FastPollStarts.Mode.BASE, starts.preferred(profile))
        assertFalse(starts.session().confirmed)
    }

    @Test fun onlyTheExactOrderedProfileReusesTheBase() {
        val starts = FastPollStarts()
        val plan = starts.session()
        plan.start()
        assertTrue(plan.retryBase(0, true, false, false))
        plan.start()
        (1..3).forEach(plan::frame)
        for (changed in listOf(
            profile.copy(rom = "52421A4007"), profile.copy(ssm = "A00002"),
            profile.copy(adapter = "OpenPort 2.0"), profile.copy(logger = "carberry42"),
            profile.copy(base = listOf(14, 8)), profile.copy(watch = listOf(20, 19)),
            profile.copy(limit = 32),
        )) {
            assertArrayEquals((changed.base + changed.watch).toIntArray(), starts.session(changed).start(changed))
        }
        val next = starts.session()
        assertArrayEquals(intArrayOf(8, 14), next.start())
        assertTrue(next.separate)
        assertFalse(next.retryBase(0, true, false, false))
        assertArrayEquals(intArrayOf(8, 14, 19, 20), next.start(profile.copy(logger = "carberry42")))
        assertFalse(next.separate)
        assertArrayEquals(intArrayOf(8, 14), next.start())
    }

    @Test fun noEvidenceFromMissingWatchAnswersAdapterLimitsOrUnknownRom() {
        val starts = FastPollStarts()
        for (p in listOf(profile, profile.copy(limit = 3), profile.copy(rom = ""), profile.copy(watch = listOf(8)))) {
            val plan = starts.session(p)
            plan.start(p, answered = p != profile)
            (1..3).forEach(plan::frame)
            assertTrue(plan.confirmed)
            assertEquals(null, starts.preferred(p))
        }
        assertArrayEquals(intArrayOf(8, 14, 19, 20), starts.session().start())
    }

    @Test fun crankSilenceDoesNotReplaceAConfirmedCombinedStart() {
        val starts = FastPollStarts()
        val plan = starts.session()
        plan.start()
        (1..3).forEach(plan::frame)
        assertEquals(FastPollStarts.Mode.COMBINED, starts.preferred(profile))
        val crank = CrankWindow()
        crank.observe(230, 1000)
        plan.start()
        assertTrue(plan.retryBase(0, true, false, false, crank.active(2500)))
        assertArrayEquals(intArrayOf(8, 14), plan.start())
        (1..3).forEach(plan::frame)
        assertTrue(crank.consume(2600))
        assertFalse(crank.consume(2700))
        assertEquals(FastPollStarts.Mode.COMBINED, starts.preferred(profile))
        val next = starts.session()
        assertArrayEquals(intArrayOf(8, 14), next.start(answered = false))
        assertArrayEquals(intArrayOf(8, 14, 19, 20), next.start())
    }

    @Test fun silentExtendedStreamFallsBackToWorkingBaseAndReadsWatchSeparately() {
        val line = FakeLine(streamLimit = 2) { it }
        val client = SsmClient(line)
        val base = intArrayOf(8, 14)
        val watch = intArrayOf(19, 20)
        val starts = FastPollStarts()
        val plan = starts.session()
        val frames = java.util.concurrent.LinkedBlockingQueue<ByteArray>()
        try {
            val combined = plan.select(watch, client.read(watch) != null, 64)
            assertArrayEquals(base + watch, combined)
            assertTrue(client.startStream(combined) { frames.offer(it) })
            assertTrue(frames.isEmpty()) // FakeLine deliberately emits no response for this list
            assertTrue(plan.retryBase(0, client.stopStream() == true, line.passive, line.retired))
            val read = plan.select(watch, true, 64)
            assertArrayEquals(base, read)
            assertTrue(client.startStream(read) { frames.offer(it) })
            repeat(3) {
                assertArrayEquals(byteArrayOf(8, 14), frames.poll(2, java.util.concurrent.TimeUnit.SECONDS))
                plan.frame(it + 1)
            }
            assertArrayEquals(byteArrayOf(19, 20), client.read(watch))
            assertArrayEquals(base, plan.select(watch, true, 64))
            val reconnected = starts.session()
            assertArrayEquals("reuse the confirmed base on reconnect", base, reconnected.select(watch, client.read(watch) != null, 64))
        } finally {
            client.close()
        }
    }

    @Test fun formulaOverOtherValues() {
        fun std(id: String, addr: Int, len: Int, f: String) = RrParam(id, RrParam.Kind.STD, 1, id, id, "", addr, len, -1, "", "0.00", "",
            RrExpr.parse(f), emptyList(), emptyMap())
        val rpm = std("P8", 0x0E, 2, "x/4")
        val maf = std("P12", 0x13, 2, "x/100")
        // g/rev from MAF and rpm, no address of its own
        val load = CustomParam("U1", "Нагрузка", -1, 1, "", "P12*60/P8", "г/об", 2, "").toParam()
        val all = listOf(rpm, maf, load)
        val read = RomRaider.readList(listOf(load), all)
        assertEquals(setOf(0x0E, 0x0F, 0x13, 0x14), read.toSet())
        // 3000 rpm (12000 = 0x2EE0), 30.00 g/s (3000 = 0x0BB8)
        val mem = mapOf(0x0E to 0x2E, 0x0F to 0xE0, 0x13 to 0x0B, 0x14 to 0xB8)
        val v = RomRaider.decode(listOf(load), read, ByteArray(read.size) { mem.getValue(read[it]).toByte() }, all)
        assertEquals(0.6, v.getValue("U1"), 1e-9)
    }
}

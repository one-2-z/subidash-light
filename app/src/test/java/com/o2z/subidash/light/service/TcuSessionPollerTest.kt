package com.o2z.subidash.light.service

import android.app.Application
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.LockState
import com.o2z.subidash.light.ssm.TcuSnapshot
import com.o2z.subidash.light.data.SampleLog
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTransport
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class TcuSessionPollerTest {
    @Test fun onlyBracketedMonotonicSamplesWithinTwoSecondsCanAlign() {
        assertEquals(1500, TcuSessionPoller.alignedRpm(100, 1000, 600, 2100, 3000))
        assertEquals(2500, TcuSessionPoller.alignedRpm(100, 3000, 600, 2100, 1000))
        assertNull(TcuSessionPoller.alignedRpm(100, 1000, 600, 2101, 3000))
        assertNull(TcuSessionPoller.alignedRpm(100, 1000, 99, 1100, 3000))
        assertNull(TcuSessionPoller.alignedRpm(100, 1000, 1101, 1100, 3000))
        assertNull(TcuSessionPoller.alignedRpm(100, 1000, 100, 100, 3000))
    }

    @Test fun refinedSlipUsesOneHistoryPointAndTheSameCsvValueWithoutExtendingFreshness() {
        val history = SampleLog<TcuSnapshot>(2) { 600L }
        val previous = TcuSnapshot(timeMs = 100, sampleElapsedMs = 600, turbineRpm = 1470, lockUpPct = 90f,
            converterRpm = 2000, slipPct = 26.5f, lock = LockState.ENGAGING)
        history.add(previous)
        val aligned = TcuSessionPoller.refine(previous, 1500)
        history.replaceLast(previous, aligned)
        val samples = mutableListOf<Pair<Long, TcuSnapshot>>()
        history.since(0) { stamp, item -> samples += stamp to item }
        assertEquals(listOf(600L to aligned), samples)
        assertEquals(600L, aligned.sampleElapsedMs)
        assertEquals(1500, aligned.converterRpm)
        assertEquals(2f, aligned.slipPct)
        assertEquals(LockState.LOCKED, aligned.lock)
        assertEquals(LockState.SLIPPING, TcuSessionPoller.refine(previous.copy(lock = LockState.SLIPPING), 1500).lock)
        assertNull(EngineGuard.freshTcu(aligned, 2601L))
        val row = LogRow(EcuSnapshot(), null, 0.0, aligned, GuardState())
        assertEquals("2.00", LogColumns.all.single { it.key == "converter_slip_pct" }.get(row))
        history.add(previous.copy(timeMs = 500))
        history.replaceLast(previous, aligned)
        history.since(600) { _, item -> assertEquals(500L, item.timeMs) }
    }

    @Test fun alignmentIsConsumedOnceAndNeverCrossesAnEcuSession() = runBlocking {
        val client = SsmClient(object : SsmTransport {
            override val name = "test"
            override val isCan = false
            override fun exchange(dest: Int, body: ByteArray): ByteArray? = null
            override fun close() = Unit
        })
        val poller = TcuSessionPoller(TelemetryWatch(Application(), SsmClient.TCU, true, {}, {}))
        val previousClient = EcuLink.mutex.withLock { EcuLink.client.also { EcuLink.client = client } }
        val previousSample = Repo.tcu.value
        try {
            poller.engineFrame(client, 2000, 100)
            val sample = TcuSnapshot(sampleElapsedMs = 600, turbineRpm = 1470, lockUpPct = 90f)
            EcuLink.mutex.withLock { poller.publish(sample) }
            poller.engineFrame(client, 2100, 90)
            poller.engineFrame(client, null, 800)
            poller.engineFrame(client, 1000, 1100)
            poller.engineFrame(client, 900, 1200)
            assertEquals(1500, Repo.tcu.value?.converterRpm)
            assertEquals(2f, Repo.tcu.value?.slipPct)
            EcuLink.mutex.withLock { poller.publish(sample.copy(sampleElapsedMs = 1300)) }
            poller.resetForEcuSession()
            poller.engineFrame(client, 1900, 1400)
            assertEquals(900, Repo.tcu.value?.converterRpm)
        } finally {
            EcuLink.mutex.withLock { EcuLink.client = previousClient }
            Repo.tcu.value = previousSample
            Repo.tcuHistory.clear()
        }
    }

    @Test fun engineFlagsAndSilentTcuDoNotProveASharedController() = runBlocking {
        // Synthetic beta40 example, not a confirmed EJ202 ROM. Init byte 16 lists ATF, gear, lock-up and turbine.
        val engine = EcuInit("A11111", "1122334455", ByteArray(9).apply { this[8] = 0x69 })
        val (std, roms) = RomRaider.parseBase(File("src/main/assets/romraider_ssm.json").readText())
        val ecu = RomRaider.availableBaseFrom(engine, false, "stock", std, roms, roms.keys)
        assertEquals(listOf("P60"), ecu.map { it.id }.filter { it in setOf("P60", "P94", "P96", "P99") })

        val requests = mutableListOf<Pair<Int, Int>>()
        val client = SsmClient(object : SsmTransport {
            override val name = "test"
            override val isCan = false
            override fun exchange(dest: Int, body: ByteArray): ByteArray? {
                requests += dest to (body.first().toInt() and 0xff)
                return null
            }
            override fun close() = Unit
        })
        val watch = TelemetryWatch(Application(), SsmClient.TCU, true, {}, {})
        val poller = TcuSessionPoller(watch)
        val stats = PollStats {}
        val previousClient = EcuLink.mutex.withLock { EcuLink.client.also { EcuLink.client = client } }
        val previousEngine = Repo.ecuInit.value
        val previousStatus = Repo.tcuStatus.value
        val previousInit = Repo.tcuInit.value
        val previousSample = Repo.tcu.value
        try {
            Repo.ecuInit.value = engine
            Repo.tcuInit.value = null
            Repo.tcu.value = null
            poller.poll(client, 1_000, stats)
            poller.poll(client, 60_999, stats)
            assertEquals(listOf(0x18 to 0xBF), requests)
            poller.poll(client, 61_000, stats)
            assertEquals(listOf(0x18 to 0xBF, 0x18 to 0xBF), requests)
            assertNull(Repo.tcuInit.value)
            assertNull(Repo.tcu.value)
            assertNull(watch.catalogIdentity())
        } finally {
            EcuLink.mutex.withLock {
                EcuLink.retireQueuedClearRequest(client)
                EcuLink.client = previousClient
            }
            Repo.ecuInit.value = previousEngine
            Repo.tcuStatus.value = previousStatus
            Repo.tcuInit.value = previousInit
            Repo.tcu.value = previousSample
        }
    }
}

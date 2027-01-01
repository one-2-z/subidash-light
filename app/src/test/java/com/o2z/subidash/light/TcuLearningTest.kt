package com.o2z.subidash.light

import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.service.EcuLink
import com.o2z.subidash.light.ssm.*
import com.o2z.subidash.light.ssm.TcuLearning.Step
import com.o2z.subidash.light.ui.DtcDef
import com.o2z.subidash.light.ui.learningCodesClear
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.*
import org.junit.Test

class TcuLearningTest {
    // Synthetic IDs. Eligibility comes from the service manual and plate, never this ROM pair.
    private val ecu = EcuInit("A11002", "1122334455", byteArrayOf(1, 0, 0, 4))
    private val before = EcuInit("A11021", "9988776655", ByteArray(40).apply {
        this[9] = 2
        this[21] = 7
        this[39] = 2
    })
    private var box = before.copy(capabilities = before.capabilities.copyOf())
    private fun guide(
        disposition: TcuReset.ClearDisposition = TcuReset.ClearDisposition.ACCEPTED,
        stage: TcuReset.Stage = TcuReset.Stage.SAME_UNIT,
        original: EcuInit = before, returned: EcuInit = box, engine: EcuInit = ecu,
    ) = TcuLearning.afterReset(disposition, stage, original, engine, returned, engine)
    private val wizard = guide()!!
    private var now = 10_000L
    private val model = "BP9CLHL"
    private val transmission = "TZ1B7LAAAA"

    private fun frame(
        bits: Int = 1, rpm: Int = 0, pedal: Float = 0f, atf: Int = 70, linked: Boolean = true,
    ) = TcuLearning.Frame(now, TcuReset.Line(tcu = box, connected = linked), ecu,
        EcuSnapshot(sampleElapsedMs = now, rpm = rpm, pedalPct = pedal),
        TcuParams.decode(intArrayOf(TcuParams.RANGE, TcuParams.ATF_NEW),
            byteArrayOf(bits.toByte(), (atf + 50).toByte()), 1L, box, now))

    private fun tick(bits: Int = 1, rpm: Int = 0, pedal: Float = 0f, confirm: Step? = null, linked: Boolean = true) =
        wizard.update(frame(bits, rpm, pedal, linked = linked), confirm)

    @Test fun requiresConfirmedResetOriginalControllersPlateAndAllDeclaredChannels() {
        TcuReset.ClearDisposition.entries.filter { it != TcuReset.ClearDisposition.ACCEPTED }.forEach {
            assertNull(guide(it))
        }
        assertNull(guide(stage = TcuReset.Stage.OTHER_UNIT))
        assertNull(guide(returned = before))
        assertNull(guide(returned = box.copy(romId = "1122003344")))
        assertNull(guide(returned = box.copy(capabilities = box.capabilities + 1.toByte())))
        assertNull(guide(engine = ecu.copy(capabilities = byteArrayOf(1))))
        assertNull(guide(engine = ecu.copy(romId = box.romId)))
        // FreeSSM identifies 22 as E-5AT and 40 as CVT only on a transmission endpoint.
        for (id in listOf("A11022", "A11040", "A11030", "A11121", "A11000")) {
            val wrong = before.copy(ssmId = id)
            assertNull(guide(original = wrong, returned = wrong.copy()))
        }
        assertNull(guide(engine = ecu.copy(ssmId = "A31008"))) // 2.0 SOHC is outside this procedure
        assertFalse(wizard.applicable("BL5CL9S", transmission))
        assertTrue(guide(engine = ecu.copy(ssmId = "A11009"))!!.applicable("BL5CL9S", transmission))
        for (index in listOf(9, 21, 39)) {
            val missing = before.copy(capabilities = before.capabilities.copyOf().apply { this[index] = 0 })
            assertNull(guide(original = missing, returned = missing.copy()))
        }
        for ((m, t) in listOf("SG5CLHL" to transmission, "BP9ELHL" to transmission,
                model to "TG5C7CAAAA", model to "6202154007", model to "TZ1B7L", "" to "")) {
            assertFalse(TcuLearning.matchesPlate(m, t))
            assertEquals(Step.PREPARE, wizard.begin(frame(), m, t, true, true).step)
        }
        assertEquals(Step.PREPARE, wizard.begin(frame(), model, transmission, false, true).step)
        assertEquals(Step.PREPARE, wizard.begin(frame(), model, transmission, true, false).step)
        assertEquals(Step.STOPPED, wizard.update(frame().copy(fault = true)).step)
    }

    @Test fun missingSwitchPedalRpmAtfOrByteAgeCannotEnableStart() {
        val f = frame()
        assertEquals("P/N", frame(0).tcu?.range)
        for (b in listOf(0, 3, 5, 6, 8, 0xff)) assertNull(frame(b).tcu?.serviceRange)
        val manual = box.copy(capabilities = box.capabilities.copyOf().apply { this[20] = 0x80.toByte() })
        assertNull(TcuParams.decode(intArrayOf(0x6B), byteArrayOf(1), 1, manual, now).serviceRange)
        for (bad in listOf(frame(0), frame(2), frame(5), frame(rpm = 800), frame(pedal = 1f),
                f.copy(tcu = null), f.copy(tcu = f.tcu!!.copy(atfC = null)),
                f.copy(tcu = f.tcu.copy(sampleElapsedMs = now + 1)),
                f.copy(live = f.live.copy(pedalPct = null, throttlePct = 0f)),
                f.copy(live = f.live.copy(rpm = null)), f.copy(live = f.live.copy(pedalPct = Float.NaN)),
                f.copy(live = f.live.copy(ages = ReadAges(intArrayOf(), intArrayOf()))))) {
            assertFalse(wizard.update(bad).confirm)
        }
        val bytes = intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L, EcuParams.PEDAL)
        for (i in bytes.indices) {
            fun aged(ms: Int) = f.copy(live = f.live.copy(sampleElapsedMs = now - 2000,
                ages = ReadAges(bytes, IntArray(3).apply { this[i] = ms })))
            assertTrue(wizard.update(aged(500)).confirm)
            assertFalse(wizard.update(aged(501)).confirm)
        }
        assertTrue(wizard.update(f.copy(tcu = f.tcu.copy(sampleElapsedMs = now - 2500))).confirm)
        assertFalse(wizard.update(f.copy(tcu = f.tcu.copy(sampleElapsedMs = now - 2501))).confirm)
    }

    private fun toWait() {
        assertEquals(Step.WARM, wizard.begin(frame(), model, transmission, true, true).step)
        for (temp in listOf(59, 91)) {
            val wait = wizard.update(frame(rpm = 750, atf = temp))
            assertFalse(wait.confirm)
            assertEquals(temp < 60, wait.showAction)
        }
        assertTrue(wizard.update(frame(rpm = 750, atf = 60)).confirm)
        assertEquals(Step.REVERSE, wizard.update(frame(rpm = 750, atf = 90), Step.WARM).step)
        assertFalse(tick(1, 2500).showAction)
        assertEquals(Step.REVERSE, tick(4, 750, confirm = Step.REVERSE).step)
        assertEquals(Step.OFF, tick(2, 750, confirm = Step.REVERSE).step)
        assertFalse(tick(2, confirm = Step.OFF).confirm)
        assertEquals(Step.OFF, tick(linked = false).step)
        now += 32_000
        assertEquals(30_000L, tick(confirm = Step.OFF, linked = false).remainingMs)
    }

    private fun toPark() {
        toWait()
        now += 29_999
        assertEquals(1L, tick(confirm = Step.WAIT, linked = false).remainingMs)
        now++
        assertEquals(Step.RECONNECT, tick(confirm = Step.WAIT, linked = false).step)
        now++
        assertFalse(tick(2, confirm = Step.RECONNECT).confirm)
        box = box.copy(capabilities = box.capabilities.copyOf())
        assertEquals(Step.PARK, tick(2, confirm = Step.RECONNECT).step)
    }

    @Test fun unexpectedPowerReturnOrAnotherControllerEndsTheGuide() {
        toWait()
        now += 10_000
        assertEquals(Step.STOPPED, tick(2).step)
        assertEquals(Step.STOPPED, tick(linked = false).step)
        val other = guide()!!
        box = box.copy(ssmId = "123456")
        assertEquals(Step.STOPPED, other.update(frame()).step)
    }

    @Test fun wrongOrderStaleValuesDisconnectAndGapsRestartTheHold() {
        toPark()
        assertTrue(tick().confirm)
        assertEquals(3001L, tick(confirm = Step.PARK).remainingMs)
        now += 1700
        assertNull(tick(4).remainingMs)
        assertTrue(tick().confirm)
        tick(confirm = Step.PARK)
        now += 1500
        assertNull(tick(linked = false).remainingMs)
        assertTrue(tick().confirm)
        tick(confirm = Step.PARK)
        now += 2501
        assertTrue(tick().confirm)
        tick(confirm = Step.PARK)
        val cached = frame()
        now += 2000
        assertEquals(3001L, wizard.update(cached.copy(now = now)).remainingMs)
        now += 501
        assertNull(wizard.update(cached.copy(now = now)).remainingMs)
        assertTrue(tick().confirm)
        assertEquals(Step.PARK, tick(confirm = Step.NEUTRAL).step)
        assertNull(tick(pedal = 10f).remainingMs)
        assertFalse(tick(rpm = 900).showAction)
        val e = frame()
        val ages = ReadAges(intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L, EcuParams.PEDAL), intArrayOf(0, 0, 1500))
        wizard.update(e.copy(live = e.live.copy(ages = ages)), Step.PARK)
        now += 1100
        assertTrue(tick().confirm)
    }

    @Test fun olderTransmissionSampleCannotHideGapInOneEngineByte() {
        toPark()
        val bytes = intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L, EcuParams.PEDAL)
        for (index in bytes.indices) for (gap in listOf(2500L, 2501L)) {
            val start = now
            assertEquals(3001L, tick(confirm = Step.PARK).remainingMs)
            // The TCU is still reporting a sample from 200 ms into the hold.
            val tcu = frame().tcu!!.copy(sampleElapsedMs = start + 200)
            now = start + 2300
            val partial = frame()
            val ages = ReadAges(bytes, IntArray(bytes.size).apply { this[index] = 2300 })
            val cached = partial.copy(live = partial.live.copy(ages = ages), tcu = tcu)
            assertEquals(3001L, wizard.update(cached).remainingMs)

            now = start + gap
            val next = wizard.update(frame().copy(tcu = tcu))
            if (gap == 2500L) {
                assertEquals(2801L, next.remainingMs)
                assertNull(tick(linked = false).remainingMs)
            } else {
                assertNull("gap for byte " + bytes[index], next.remainingMs)
                assertTrue(next.confirm)
            }
        }
    }

    private fun hold(step: Step, bits: Int, next: Step) {
        if (bits == 1) assertTrue(tick(bits).confirm)
        assertEquals(3001L, tick(bits, confirm = step).remainingMs)
        now += 1500
        tick(bits)
        now += 1500
        assertEquals(1L, tick(bits).remainingMs)
        now++
        assertEquals(next, tick(bits).step)
    }

    @Test fun completeGuideOnlyReadsTransmissionCodesAndNeverClaimsControllerSuccess() = runBlocking {
        val requests = mutableListOf<Pair<Int, Int>>()
        var response = 0
        val client = SsmClient(object : SsmTransport {
            override val name = "guide"
            override val isCan = false
            override fun close() = Unit
            override fun exchange(dest: Int, body: ByteArray): ByteArray {
                requests += dest to (body[0].toInt() and 255)
                return byteArrayOf(0xe8.toByte(), response.toByte(), 0)
            }
        })
        val previousClient = EcuLink.mutex.withLock { EcuLink.client.also { EcuLink.client = client } }
        val previousBox = Repo.tcuInit.value
        try {
            Repo.tcuInit.value = box
            val defs = listOf(DtcDef("P0700", "", 0x8e, 0xae, 0))
            assertFalse(learningCodesClear(emptyList(), client, box))
            response = 0xff
            assertFalse(learningCodesClear(defs, client, box))
            response = 1
            assertFalse(learningCodesClear(defs, client, box))
            response = 0
            assertTrue(learningCodesClear(defs, client, box))
            toPark()
            hold(Step.PARK, 1, Step.BACK)
            hold(Step.BACK, 2, Step.NEUTRAL)
            hold(Step.NEUTRAL, 1, Step.DRIVE)
            hold(Step.DRIVE, 4, Step.NEUTRAL_AGAIN)
            hold(Step.NEUTRAL_AGAIN, 1, Step.PRESS)
            assertEquals(Step.PRESS, tick(pedal = 99f).step)
            assertEquals(Step.RELEASE, tick(pedal = 100f).step)
            assertEquals(Step.RELEASE, tick(pedal = 1f).step)
            assertEquals(Step.IDLE, tick().step)
            assertFalse(tick(rpm = 3000).confirm)
            assertEquals(Step.SPORT, tick(rpm = 750, confirm = Step.IDLE).step)
            assertEquals(Step.SPORT, tick(4, 750).step)
            assertEquals(Step.SPORT_END, tick(4, 750, confirm = Step.SPORT).step)
            assertEquals(Step.SPORT_END, tick(4, 750).step)
            assertEquals(Step.FINAL_N, tick(4, 750, confirm = Step.SPORT_END).step)
            assertEquals(Step.FINAL_OFF, tick(1, 750, confirm = Step.FINAL_N).step)
            assertEquals(Step.FINAL_OFF, tick(linked = false).step)
            assertEquals(Step.FINAL_P, tick(confirm = Step.FINAL_OFF, linked = false).step)
            assertEquals(Step.FINISHED, tick(confirm = Step.FINAL_P, linked = false).step)
            assertEquals(List(3) { SsmClient.TCU to 0xa8 }, requests)
        } finally {
            EcuLink.mutex.withLock { EcuLink.client = previousClient }
            Repo.tcuInit.value = previousBox
        }
    }
}

package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.*
import org.junit.Assert.*
import org.junit.Test

class LockSlipTest {
    private val events = mutableListOf<Pair<String, Alerts.Level>>()
    private var enabled = true
    private val analyzer = Analyzer(MemoryRuleStore(), { id, _, level, _ ->
        if (id.startsWith("lockSlip")) events += id to level
    }, { enabled }) {}
    private val poller = TcuSessionPoller(TelemetryWatch(android.app.Application(), SsmClient.TCU, true, {}, {}))
    private val danger = "lockSlip" to Alerts.Level.DANGER

    private fun frame(i: Int, at: Int? = i, duty: Float = 95f, gear: Int = 4, speed: Int = 90,
                      throttle: Float = 15f, turbine: Int = 2000, rpm: Int = 2500,
                      aligned: Int? = rpm, ages: ReadAges? = null, atf: Int = 70): TcuSnapshot? {
        val now = 100_000L + i * 500L
        val e = EcuSnapshot(timeMs = now, sampleElapsedMs = now, rpm = rpm, throttlePct = throttle,
            speedKmh = speed, coolantC = 90, ages = ages)
        val t = at?.let {
            val stamp = 100_000L + it * 500L
            val raw = TcuSnapshot(timeMs = stamp, sampleElapsedMs = stamp, atfC = atf, gear = gear,
                lockUpPct = duty, turbineRpm = turbine, range = "D")
            val provisional = poller.lockUp(raw, rpm, stamp - 100L)
            if (aligned == null) provisional else TcuSessionPoller.refine(provisional, aligned)
        }
        return analyzer.process(RuleInput(e, EngineGuard.freshTcu(t, now), automatic = true))
    }

    @Test fun fullLockWarnsOnceEvenWhenBothThresholdsAreMet() {
        for (i in 0..26) frame(i, duty = 89.99f)
        for (i in 27..32) frame(i, duty = 90f)
        assertTrue(events.isEmpty())
        for (i in 33..80) frame(i, duty = 90f)
        assertEquals(listOf(danger), events)
    }

    @Test fun accelerationKickdownShiftsAndColdOilDoNotAccumulate() {
        for (i in 0..30) frame(i, speed = 30 + i * 2)
        for (i in 31..60) frame(i, throttle = 95f)
        for (i in 61..90) frame(i, gear = 3 + i % 2)
        for (i in 91..120) frame(i, atf = 49)
        assertTrue(events.isEmpty())
    }

    @Test fun heldSamplesCannotCompleteTheWindowAndBackoffBreaksIt() {
        for (i in 0..35) frame(i, at = minOf(i, 4))
        for (i in 36..40) frame(i)
        assertTrue(events.isEmpty())
        for (i in 41..65) frame(i, at = 36 + (i - 36) / 7 * 7)
        assertEquals(listOf(danger), events)
    }

    @Test fun onlyAlignedRpmCountsAndADelayedByteCannotConfirmSlip() {
        for (i in 0..25) frame(i, aligned = 2010)
        val stale = ReadAges(intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L), intArrayOf(0, 2100))
        for (i in 26..52) frame(i, ages = stale)
        assertTrue(events.isEmpty())
    }

    @Test fun moderateSlipCanEscalateAndRecoveryRearms() {
        for (i in 0..24) frame(i, turbine = 2380)
        assertEquals(listOf("lockSlip" to Alerts.Level.WARN), events)
        for (i in 25..40) frame(i)
        assertEquals(danger, events.last())
        for (i in 41..44) frame(i, turbine = 2480)
        for (i in 45..60) frame(i)
        assertEquals(listOf("lockSlip" to Alerts.Level.WARN, danger, danger), events)
    }

    @Test fun onlyOneObservationPerTimestampAndNoWarningBeforeAlignment() {
        for (i in 0..5) {
            assertNull(frame(i, aligned = null))
            assertNull(frame(i))
            assertNull(frame(i, aligned = 2010))
        }
        assertNull(frame(6, aligned = null))
        assertTrue(events.isEmpty())
        assertEquals(LockState.SLIPPING, frame(6)?.lock)
        assertNull(frame(6))
        assertEquals(listOf(danger), events)
    }

    @Test fun aNormalFastPollGapIsAllowedButAnInterveningKickdownOrBackoffBreaksIt() {
        frame(0)
        for (i in 1..6) frame(i, at = null, throttle = if (i == 3) 95f else 15f)
        frame(7)
        frame(20)
        assertTrue(events.isEmpty())
        assertEquals(LockState.SLIPPING, frame(27)?.lock)
        assertEquals(listOf(danger), events)
    }

    @Test fun disableAndSessionResetDiscardPendingEvidence() {
        for (i in 0..4) frame(i)
        enabled = false
        for (i in 5..14) frame(i)
        enabled = true
        for (i in 15..19) frame(i)
        analyzer.reset()
        for (i in 20..24) frame(i)
        assertTrue(events.isEmpty())
    }
}

package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.TimedRole
import com.o2z.subidash.light.ssm.EcuSnapshot
import org.junit.Assert.*
import org.junit.Test

class FuelRegulatorTest {
    private val monitor = FuelRegulator()
    private var at = 5000L

    private fun sample(kpa: Int, rail: Float, delay: Long = 0, source: String = "A"): FuelObservation {
        at += 500
        val e = EcuSnapshot(rpm = if (kpa == -60) 800 else 2400, boostKpa = kpa.toFloat(), sampleElapsedMs = at)
        return monitor.observe(e, TimedRole(rail, at - delay, source), at)
    }

    private fun learn(rail: Float): Regulator {
        repeat(3) { sample(-60, 2.4f) }
        repeat(5) { assertEquals(Regulator.UNKNOWN, sample(-10, rail).mode) }
        return sample(-10, rail).mode
    }

    @Test fun onlyTrackingHasAnIdleReferenceForAnUnderboostWarning() {
        assertEquals(Regulator.MANIFOLD, learn(2.9f))
        repeat(4) { assertFalse(sample(60, 2.9f).low) }
        assertTrue(sample(60, 2.9f).low)
        assertFalse(sample(60, 3.6f).low)
        assertEquals(Regulator.UNKNOWN, sample(60, 2.9f, source = "B").mode)
        monitor.reset()
        assertEquals(Regulator.CONSTANT, learn(2.4f))
        repeat(8) { assertFalse(sample(60, 2.4f).low) }
    }

    @Test fun ambiguousStaleNoisyAndRepeatedValuesDoNotConfirmARegulator() {
        assertEquals(Regulator.UNKNOWN, learn(2.65f))
        repeat(10) { assertEquals(Regulator.UNKNOWN, sample(-10, 2.9f, delay = 301).mode) }
        repeat(10) { assertEquals(Regulator.UNKNOWN, sample(-10, if (it % 2 == 0) 2.7f else 2.9f).mode) }
        val e = EcuSnapshot(rpm = 2300, boostKpa = -10f, sampleElapsedMs = at + 500)
        repeat(20) {
            assertEquals(Regulator.UNKNOWN, monitor.observe(e, TimedRole(2.9f, at + 500, "A"), at + 500).mode)
        }
        assertNull(TimedRole.of("fuelP", 1f, "V", 1000, "A"))
        assertEquals(3f, TimedRole.of("fuelP", 300f, "kPa", 1000, "A")!!.value)
    }
}

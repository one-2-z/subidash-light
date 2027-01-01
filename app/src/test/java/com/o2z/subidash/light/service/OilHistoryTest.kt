package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.TimedRole
import com.o2z.subidash.light.ssm.EcuSnapshot
import org.junit.Assert.*
import org.junit.Test

class OilHistoryTest {
    private val saved = mutableMapOf<String, Float>()
    private val history = OilHistory(saved::get) { key, value -> saved[key] = value }
    private var car = OilHistory.Profile("A".repeat(16) + "1", "ROM", "EJ205", "P", "T")
    private var at = 10000L
    private fun sample(rpm: Int, bar: Float, temp: Float = 90f, delay: Long = 0): OilComparison? {
        at += 500L
        return history.observe(car, EcuSnapshot(rpm = rpm, sampleElapsedMs = at),
            TimedRole(bar, at - delay, "P"), TimedRole(temp, at, "T"), at)
    }

    @Test fun healthyReferenceSurvivesDropAndIsScopedToVehicleTemperatureAndSpeed() {
        sample(800, 1.5f)
        repeat(33) { sample(2200, 4f) }
        assertEquals(4f, saved.values.single())
        repeat(10) { assertFalse(sample(2200, 2.8f)!!.below) }
        assertTrue(sample(2200, 2.8f)!!.below)
        assertNull(sample(2700, 4f)!!.usual)
        assertNull(sample(2200, 4f, 82f)!!.usual)
        val first = car
        car = car.copy(vin = "B".repeat(16) + "2")
        sample(800, 1.5f)
        assertNull(sample(2200, 4f)!!.usual)
        car = first
        sample(800, 1.5f)
        assertEquals(4f, sample(2200, 3f)!!.usual)
        assertEquals(1, saved.size)
    }

    @Test fun exactTwentyPercentDropCountsAfterFiveSecondsButNotBefore() {
        sample(800, 1.5f)
        repeat(33) { sample(2200, 4f) }
        repeat(12) { assertFalse(sample(2200, 3.21f)!!.below) }
        repeat(10) { assertFalse(sample(2200, 3.2f)!!.below) }
        assertTrue(sample(2200, 3.2f)!!.below)
        assertFalse(sample(2200, 3.21f)!!.below)
    }

    @Test fun twentyPercentAloneIsInsufficientForLowPressureAtIdle() {
        sample(2200, 4f)
        repeat(33) { sample(800, 1.5f) }
        repeat(12) { assertFalse(sample(800, 1.2f)!!.below) }
        repeat(10) { assertFalse(sample(800, 1.1f)!!.below) }
        assertTrue(sample(800, 1.1f)!!.below)
    }

    @Test fun missingColdStuckDelayedOrLowPressureNeverTeaches() {
        assertEquals(0.98f, oilMinimumBar(800), 0.001f)
        assertEquals(2.94f, oilMinimumBar(5000), 0.001f)
        assertNull(car.copy(vin = "").key())
        assertNull(car.copy(engine = "FA20").key())
        assertNotEquals(car.key(), car.copy(pressure = "other").key())
        sample(800, 1.5f)
        repeat(40) { assertNull(sample(2200, 1.5f)) }
        repeat(40) { assertNull(sample(2200, 4f, 55f)) }
        repeat(40) { assertNull(sample(2200, 4f, delay = 301)) }
        repeat(40) { sample(3500, 3.5f) }
        repeat(40) { sample(2200, 1.2f) }
        repeat(40) { sample(2200, 4f - it * 0.01f) }
        assertTrue(saved.isEmpty())
    }
}

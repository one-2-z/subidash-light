package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.DistanceUnits
import com.o2z.subidash.light.data.MixtureUnit
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ui.SensorDefinition
import com.o2z.subidash.light.ui.SensorRow
import com.o2z.subidash.light.ui.ruleUnits
import com.o2z.subidash.light.ui.ruleMessage
import org.junit.Assert.*
import org.junit.Test

class SensorRuleTest {
    private val hot = SensorRule(true, 100.0, 95.0, 2, true)
    private val speed = RrParam("P9", RrParam.Kind.STD, 1, "speed", "speed", "", 16, 1, -1, "km/h", "0",
        "", null, emptyList(), emptyMap())

    @Test fun repeatedSamplesAndThresholdChatterDoNotFireOrRearm() {
        val h = SensorHold(hot)
        assertFalse(h.observe(100, 101.0, 800))
        assertFalse(h.observe(100, 102.0, 800))
        assertFalse(h.observe(1100, 100.0, 800))
        assertFalse(h.observe(2100, 101.0, 800))
        assertTrue(h.observe(4100, 102.0, 800))
        assertFalse(h.observe(4200, 99.0, 800))
        assertFalse(h.observe(6200, 101.0, 800))
        assertFalse(h.observe(8200, 102.0, 800))
        assertFalse(h.observe(8300, 95.0, 800))
        assertFalse(h.observe(8400, 101.0, 800))
        assertTrue(h.observe(10400, 101.0, 800))
    }

    @Test fun lostSignalLongGapAndInvalidValueResetPendingTime() {
        val h = SensorHold(hot)
        assertFalse(h.observe(1, 101.0, 900))
        h.lost()
        assertFalse(h.observe(2001, 101.0, 900))
        assertFalse(h.observe(4502, 101.0, 900))
        assertFalse(h.observe(5002, Double.NaN, 900))
        assertFalse(h.observe(6502, 101.0, 900))
        assertTrue(h.observe(8502, 101.0, 900))
        h.lost()
        assertFalse(h.observe(14000, 102.0, 900))
        assertFalse(h.observe(16000, 102.0, 900))
    }

    @Test fun lowAlarmCanRunBeforeIgnitionAndRearmsAtTheUpperBoundary() {
        val low = SensorRule(false, -5.0, -2.0, 0, false)
        val h = SensorHold(low)
        assertFalse(h.observe(1, -5.0, 0))
        assertTrue(h.observe(2, -6.0, null))
        assertFalse(h.observe(3, -3.0, 0))
        assertFalse(h.observe(4, -6.0, 0))
        assertFalse(h.observe(5, -2.0, 0))
        assertTrue(h.observe(6, -6.0, 0))
    }

    @Test fun runningRequiresAMeasuredAndFreshEngineFrame() {
        val sample = EcuSnapshot(rpm = 850, sampleElapsedMs = 100)
        assertEquals(850, sample.ruleRpm(2600))
        assertNull(sample.ruleRpm(2601))
        assertNull(sample.ruleRpm(99))
        assertNull(sample.copy(sampleElapsedMs = 0).ruleRpm(100))
        assertNull(sample.copy(rpm = null).ruleRpm(101))
    }

    @Test fun stoppedOrUnknownEngineBreaksTheHold() {
        val h = SensorHold(hot)
        assertFalse(h.observe(1, 110.0, 900))
        assertFalse(h.observe(2001, 110.0, null))
        assertFalse(h.observe(3001, 110.0, 900))
        assertFalse(h.observe(5001, 110.0, 400))
        assertFalse(h.observe(5501, 110.0, 901))
        assertTrue(h.observe(7501, 110.0, 901))
    }

    @Test fun rejectInvalidHysteresisNonFiniteThresholdAndExcessiveDelay() {
        assertFalse(hot.copy(release = hot.limit).valid)
        assertFalse(hot.copy(above = false).valid)
        assertFalse(hot.copy(limit = Double.POSITIVE_INFINITY).valid)
        assertFalse(hot.copy(seconds = -1).valid)
        assertFalse(hot.copy(seconds = 3601).valid)
    }

    @Test fun milesAreOnlyAnEditingUnitAndUnchangedFieldsRetainPrecision() {
        val row = SensorRow(speed, SensorDefinition.GENERAL, 0)
        val before = DistanceUnits.miles
        try {
            DistanceUnits.miles = true
            val miles = row.ruleUnits(true, MixtureUnit.AFR)
            val raw = miles.raw("60,5", null)!!
            assertEquals(60.5 * DistanceUnits.KM_IN_MILE, raw, 0.00001)
            assertEquals(100.0, miles.raw(miles.text(100.0), 100.0)!!, 0.0)
            assertNull(miles.raw("NaN", null))
            val message = speed.ruleMessage(100.0, hot.copy(limit = raw, release = 90.0))
            assertTrue(message, "60.5 миль/ч" in message)
            assertTrue(message, "62.13711922 миль/ч" in message)
            DistanceUnits.miles = false
            val metric = row.ruleUnits(false, MixtureUnit.AFR)
            assertEquals(raw, metric.text(raw).toDouble(), 0.00001)
            assertEquals("60.5", miles.text(raw))
        } finally {
            DistanceUnits.miles = before
        }
    }

    @Test fun consumptionRuleNeverInvertsDirectionWhenDisplayUsesMpg() {
        val consumption = speed.copy(units = "l/100km")
        val before = DistanceUnits.miles
        try {
            DistanceUnits.miles = true
            val message = consumption.ruleMessage(11.8, hot.copy(limit = 11.5, release = 10.0))
            assertTrue(message, "11.8 л/100 км" in message)
            assertTrue(message, "11.5 л/100 км" in message)
        } finally {
            DistanceUnits.miles = before
        }
    }

    @Test fun persistenceIsScopedAndAStaleEditorCannotModifyAnotherCar() {
        val saved = mutableMapOf<String, String>()
        fun open() = SensorRuleStore({ saved[it] }, { k, v -> saved[k] = v })
        val a = "A".repeat(16) + "1"
        val b = "B".repeat(16) + "2"
        val first = open()
        val id = speed.ruleKey()
        assertTrue(first.change(first.forCar(1, a), id, hot))
        val before = first.forCar(1, a)
        assertEquals(hot, before.rules[id])
        assertTrue(first.forCar(2, b).rules.isEmpty())
        assertFalse(first.change(before, id, null))
        assertFalse(saved.toString().contains(a))
        val next = open()
        assertEquals(hot, next.forCar(3, a).rules[id])
        assertTrue(next.change(next.forCar(3, a), id, null))
        assertTrue(open().forCar(4, a).rules.isEmpty())
    }

    @Test fun noVinMeansNoPersistenceAndReconnectClearsTheRule() {
        val store = SensorRuleStore({ error("unexpected read") }, { _, _ -> error("unexpected write") })
        val session = store.forCar(7, "")
        assertFalse(session.persistent)
        assertTrue(store.change(session, speed.ruleKey(), hot))
        assertTrue(store.forCar(7, "").rules.isNotEmpty())
        assertTrue(store.forCar(8, "").rules.isEmpty())
    }

    @Test fun ambiguousUnselectedAndChangedDefinitionsDoNotBind() {
        val monitor = SensorRuleMonitor()
        val book = SensorRuleSet(false, mapOf(speed.ruleKey() to hot))
        val ids = setOf(speed.id)
        assertEquals(1, monitor.bindings(book, listOf(speed), ids).size)
        assertTrue(monitor.bindings(book, listOf(speed, speed.copy(target = 2)), ids).isEmpty())
        assertTrue(monitor.bindings(book, listOf(speed.copy(units = "mph")), ids).isEmpty())
        assertTrue(monitor.bindings(book, listOf(speed.copy(addr = 23)), ids).isEmpty())
        assertTrue(monitor.bindings(book, listOf(speed), emptySet()).isEmpty())
        assertEquals(AlertGroup.SENSORS, AlertGroup.of("sensor:1:P9"))
    }
}

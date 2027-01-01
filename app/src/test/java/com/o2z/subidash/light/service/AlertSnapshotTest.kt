package com.o2z.subidash.light.service

import com.o2z.subidash.light.service.AlertSnapshot.Field
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.ReadAges
import com.o2z.subidash.light.ssm.TcuSnapshot
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AlertSnapshotTest {
    private val engine = EcuSnapshot(timeMs = 111, sampleElapsedMs = 5000, rpm = 2150, speedKmh = 70, coolantC = 88)
    private fun event(s: AlertSnapshot? = null) = Alerts.Alert("test", "local text", Alerts.Level.WARN, 100, s)

    @Test fun snapshotSurvivesRestartWithOriginalAgeAndDelivery() {
        val s = AlertSnapshot.capture(5020, false, true, engine, null)
        val result = AlertHistory.decode(AlertHistory.encode(listOf(event(s)))).single()
        assertEquals(event(s), result)
        assertEquals(AlertSnapshot.Reading(2150f, 20L), result.snapshot!!.readings[Field.RPM])
        assertFalse(s.incomplete)
        assertFalse(s.banner)
        assertTrue(s.sound)
    }

    @Test fun oldestByteAndUntrackedChannelsAreNotTreatedAsFresh() {
        val ages = ReadAges(intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L), intArrayOf(130, 360))
        val s = AlertSnapshot.capture(5040, true, false, engine.copy(ages = ages), null)
        assertEquals(400L, s.readings[Field.RPM]?.ageMs)
        assertNull(s.readings.getValue(Field.SPEED).ageMs)
        assertTrue(s.incomplete)
    }

    @Test fun slipUsesTheTriggeringTransmissionAndOlderEngineReading() {
        val t = TcuSnapshot(sampleElapsedMs = 5010, lockUpPct = 94f, turbineRpm = 1800, converterRpm = 2100, slipPct = 14.3f)
        val s = AlertSnapshot.capture(5050, true, false, engine, t.copy(converterAtMs = 4730))
        assertEquals(AlertSnapshot.Reading(94f, 40L), s.readings[Field.DUTY])
        assertEquals(AlertSnapshot.Reading(2100f, 320L), s.readings[Field.CONVERTER])
        assertEquals(AlertSnapshot.Reading(14.3f, 320L), s.readings[Field.SLIP])
        assertEquals(AlertSnapshot.Reading(2150f, 50L), s.readings[Field.RPM])
        assertEquals(s, AlertSnapshot.fromJson(s.json()))
    }

    @Test fun unknownAndStaleInputsAreMarked() {
        assertTrue(AlertSnapshot.capture(4999, false, false, engine, null).incomplete)
        assertFalse(AlertSnapshot.capture(7500, false, false, engine, null).incomplete)
        assertTrue(AlertSnapshot.capture(7501, false, false, engine, null).incomplete)
        val s = AlertSnapshot.capture(5050, true, false, EcuSnapshot(batteryV = Float.NaN), null)
        assertTrue(s.incomplete)
        assertTrue(s.readings.isEmpty())
    }

    @Test fun oldAndBrokenRowsCannotEraseValidHistory() {
        val raw = JSONArray(AlertHistory.encode(listOf(event(), event().copy(timeMs = 99))))
        assertFalse(raw.getJSONObject(0).has("snapshot"))
        raw.getJSONObject(1).put("snapshot", JSONObject().put("samples", "bad"))
        raw.put(0, JSONObject().put("broken", true))
        raw.put(JSONObject().put("id", "legacy").put("time", 98).put("text", "old").put("level", "INFO"))
        val events = AlertHistory.decode(raw.toString())
        assertEquals(listOf(99L, 98L), events.map { it.timeMs })
        assertTrue(events.all { it.snapshot == null })
        assertTrue(AlertHistory.decode("not json").isEmpty())
    }

    @Test fun onlyNumericFieldsSurviveAndNoIdentificationIsExported() {
        val x = RuleInput(e = engine.copy(knockSource = "private-label"), iam = 0.75f, boostNormCar = "vehicle-key",
            box = BoxInput(oilBar = 2.5f))
        val s = AlertSnapshot.capture(5001, false, false, x.e, null, x)
        val raw = s.json().toString()
        assertFalse(raw.contains("private-label"))
        assertFalse(raw.contains("vehicle-key"))
        assertFalse(raw.contains("local text"))
        assertEquals(0.75f, s.readings[Field.IAM]?.value)
        assertEquals(2.5f, s.readings[Field.OIL]?.value)
        assertNull(s.readings.getValue(Field.OIL).ageMs)
        assertEquals(s, AlertSnapshot.fromJson(JSONObject(raw)))
    }

    @Test fun dangerBreaksThroughCooldownButDuplicatesDoNotReplaceTheOriginalSnapshot() {
        val gate = AlertCooldown()
        assertTrue(gate.accept("hot", Alerts.Level.WARN, 1000, 10000))
        assertFalse(gate.accept("hot", Alerts.Level.WARN, 1001, 10000))
        assertTrue(gate.accept("hot", Alerts.Level.DANGER, 1002, 10000))
        assertFalse(gate.accept("hot", Alerts.Level.WARN, 1003, 10000))
        assertTrue(gate.accept("other", Alerts.Level.INFO, 1003, 10000))
        assertFalse(gate.accept("hot", Alerts.Level.DANGER, 11001, 10000))
        assertTrue(gate.accept("hot", Alerts.Level.DANGER, 11002, 10000))
    }

    @Test fun newestFiftyEventsAreKept() {
        val list = (60L downTo 1L).map { event().copy(timeMs = it) }
        assertEquals(list.take(50), AlertHistory.decode(AlertHistory.encode(list)))
    }
}

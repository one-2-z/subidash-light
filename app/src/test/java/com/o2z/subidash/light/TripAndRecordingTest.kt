package com.o2z.subidash.light

import com.o2z.subidash.light.data.KnockEvent
import com.o2z.subidash.light.data.LogCtl
import com.o2z.subidash.light.data.MeterPair
import com.o2z.subidash.light.data.Recording
import com.o2z.subidash.light.data.TripMeter
import com.o2z.subidash.light.service.*
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TelemetryProvenance
import org.junit.Assert.*
import org.junit.Test

class TripAndRecordingTest {
    @Test fun separateResetsAndRestartCountOnlyNewIntervals() {
        val delta = TripMeter(1.0, 0.125, 60.0)
        val pair = MeterPair("car").add(delta).reset(true).add(delta)
        assertEquals(delta, pair.a)
        assertEquals(TripMeter(2.0, 0.25, 120.0), pair.b)
        val restored = MeterPair("car", TripMeter.decode(pair.a.encode()), TripMeter.decode(pair.b.encode()))
        assertEquals(pair, restored)
        assertEquals(3.0, restored.add(delta).b.km, 0.0)
        assertEquals(delta, restored.reset(false).a)
        assertNull(restored.reset(false).b.per100)
        assertEquals(12.5, pair.b.per100!!, 0.0)
        assertEquals(TripMeter(), TripMeter.decode("NaN,4,5"))
        assertFalse(MeterPair("session/42").persistent)
        assertTrue(MeterPair("rom/sample").persistent)
    }

    @Test fun ignitionRecordingIsOnlyForThisConnection() {
        val none = Recording()
        assertFalse(none.start().active(false, true))
        val connected = Recording(Any())
        assertFalse(connected.active(false, true))
        val manual = connected.start()
        assertTrue(manual.active(false, false))
        assertTrue(manual.active(true, true))
        assertEquals(LogCtl.PAUSED, manual.pause().forFrame(false, true).mode)
        assertEquals(manual, manual.pause().pause())
        assertFalse(manual.stop().active(false, true))
        assertEquals(LogCtl.STOPPED, manual.stop().forFrame(true, true).mode)
        assertEquals(connected, manual.stop().forFrame(false, true))
        val next = Recording(Any())
        assertNotEquals(connected, next)
        assertFalse(next.active(false, true))
    }

    private fun sensor(id: String) = RrParam(id, RrParam.Kind.EXT, 1, id, id, "", 140, 1, -1, "kPa",
        "%.1f", "", null, emptyList(), emptyMap())
    private val base = CsvLayout(LogVehicle(4, "rom", "car"), mapOf("ECU" to ("rom" to "ssm")), "mt",
        listOf("rpm", "afr"), emptyList(), emptyList(), 0, 0, "stock")
    private val empty = CsvChoice(emptySet(), emptySet())
    private fun layout(vararg ids: String) = base.copy(extras = ids.map(::sensor), sources = ids.map { TelemetryProvenance() })
    private fun choice(vararg ids: String) = CsvChoice(ids.toSet(), emptySet())

    @Test fun rapidWatchEditsKeepOneFileUntilFinalChoiceAndCancelOnUndo() {
        val plan = CsvPlan()
        assertEquals(CsvPlan.Action.OPEN, plan.next(base, empty, 0))
        assertEquals(CsvPlan.Action.SETTLING, plan.next(layout("a"), choice("a"), 10))
        assertEquals(CsvPlan.Action.KEEP, plan.next(base, empty, 100))
        // A changed preference can reach the service before the new parameter list.
        assertEquals(CsvPlan.Action.KEEP, plan.next(base, choice("a"), 500))
        assertEquals(CsvPlan.Action.SETTLING, plan.next(layout("a"), choice("a"), 550))
        assertEquals(CsvPlan.Action.SETTLING, plan.next(layout("a", "b"), choice("a", "b"), 950))
        assertEquals(CsvPlan.Action.SETTLING, plan.next(layout("a", "b"), choice("a", "b"), 2149))
        assertEquals(CsvPlan.Action.OPEN, plan.next(layout("a", "b"), choice("a", "b"), 2150))
        assertEquals(CsvPlan.Action.KEEP, plan.next(layout("a", "b"), choice("a", "b"), 2200))
        assertEquals(CsvPlan.Action.OPEN, plan.next(layout("a"), choice("a", "b"), 2300))
    }

    @Test fun identityDefinitionAndProvenanceMustRotateEvenDuringEdits() {
        val a = layout("a")
        listOf(a.copy(vehicle = a.vehicle.copy(vin = "other")), a.copy(vehicle = a.vehicle.copy(rom = "other")),
            a.copy(vehicle = a.vehicle.copy(session = 5)), a.copy(endpoints = emptyMap()),
            a.copy(sources = listOf(TelemetryProvenance(sourceVersion = "new"))),
            a.copy(extras = listOf(sensor("a").copy(target = 2))), a.copy(definitions = 1),
            a.copy(extras = listOf(sensor("a").copy(addr = 200)))).forEach { next ->
            val plan = CsvPlan()
            plan.next(a, choice("a"), 5)
            val off = choice("a").copy(off = setOf("afr"))
            assertEquals(CsvPlan.Action.SETTLING, plan.next(a.copy(standard = listOf("rpm")), off, 10))
            assertEquals(CsvPlan.Action.OPEN, plan.next(next.copy(standard = listOf("rpm")), off, 20))
        }
    }

    @Test fun commentAndSelectedPeaksAreScrubbedAndPreviewEqualsPayload() {
        val event = KnockEvent(123, 450, -3.5f, 3400, 1.2f, null, 70, 90, null, active = false,
            source = "FBKC", boostKpa = 71f, afr = 12.2f)
        val selection = listOf(event, event.copy(source = "FLKC", rpm = 2200)).take(1)
        val note = ManualReport(selection, "on ramp\nprivate-placeholder").section()
        val prepared = LogUpload.prepare("system", note, "trace", setOf("private-placeholder"))
        with(prepared.text) {
            assertTrue(contains("3400 rpm") && contains("FBKC") && contains("+71.0 kPa") && contains("AFR 12.20"))
            assertFalse(contains("FLKC") || contains("2200") || contains("private-placeholder"))
            assertTrue(contains("on ramp"))
            val decoded = java.util.zip.GZIPInputStream(prepared.gz.inputStream()).bufferedReader().use { it.readText() }
            assertEquals(this, decoded)
        }
        assertEquals("", ManualReport(emptyList(), "").section())
        assertFalse(ManualReport(emptyList(), "a".repeat(500) + "end").section().contains("end"))
    }
}

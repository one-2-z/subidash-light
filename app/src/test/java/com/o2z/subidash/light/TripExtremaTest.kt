package com.o2z.subidash.light

import com.o2z.subidash.light.data.ExtremaGroup
import com.o2z.subidash.light.data.TripExtrema
import com.o2z.subidash.light.service.Peaks
import org.junit.Assert.*
import org.junit.Test

class TripExtremaTest {
    private val trip = TripExtrema(10)
    private val key = TripExtrema.TableKey(1L, "", 0, 0)
    private val table = trip.tableFor(key)

    @Test fun commonUndoKeepsNewHighsAndLowsAndOriginalStart() {
        table.include(mapOf("P" to 2.0))
        trip.include(Peaks(rpm = 4500, knockDeg = -1f, speedKmh = 90), mapOf("rpm" to 4500f))
        trip.reset(ExtremaGroup.entries.toSet(), table, 20)
        assertTrue(table.mins.isEmpty())
        assertNull(trip.peaks.value.rpm)
        assertTrue(trip.ranges.value.isEmpty())
        table.include(mapOf("P" to 1.0))
        trip.include(Peaks(rpm = 800, knockDeg = -3f), mapOf("rpm" to 800f))
        trip.include(Peaks(rpm = 5000), mapOf("rpm" to 5000f, "speed" to 10f))
        trip.undo(table)
        assertEquals(Peaks(sinceMs = 10, rpm = 5000, speedKmh = 90, knockDeg = -3f), trip.peaks.value)
        assertEquals(800f to 5000f, trip.ranges.value["rpm"])
        assertEquals(10f to 10f, trip.ranges.value["speed"])
        assertEquals(1.0, table.mins["P"])
        assertEquals(2.0, table.maxs["P"])
        assertFalse(trip.canUndo.value)
    }

    @Test fun newExtremesDoNotMutateEarlierSnapshotsOrReplaceUnchangedRanges() {
        trip.include(Peaks(), mapOf("rpm" to 800f, "speed" to 0f))
        trip.include(Peaks(), mapOf("rpm" to 3000f))
        val before = trip.ranges.value
        trip.include(Peaks(), mapOf("rpm" to 1500f, "speed" to Float.NaN, "temp" to null))
        assertSame(before, trip.ranges.value)
        trip.include(Peaks(), mapOf("rpm" to 2000f, "speed" to 60f, "temp" to -12f))
        val after = trip.ranges.value
        assertSame(before["rpm"], after["rpm"])
        assertEquals(0f to 0f, before["speed"])
        assertEquals(0f to 60f, after["speed"])
        assertEquals(-12f to -12f, after["temp"])
        assertFalse("temp" in before)
    }

    @Test fun selectiveResetHasOneUndoAndCannotCarryAcrossTripsOrDefinitions() {
        table.include(mapOf("P" to 2.0))
        trip.include(Peaks(rpm = 3000), mapOf("rpm" to 3000f))
        trip.reset(setOf(ExtremaGroup.CARDS), table, 20)
        assertEquals(3000, trip.peaks.value.rpm)
        assertEquals(2.0, table.maxs["P"])
        trip.reset(setOf(ExtremaGroup.TABLE), table, 30)
        trip.undo(table)
        assertTrue(trip.ranges.value.isEmpty())
        assertEquals(2.0, table.maxs["P"])
        trip.reset(setOf(ExtremaGroup.TABLE), table, 40)
        val next = trip.tableFor(key.copy(definitions = 1))
        trip.undo(next)
        assertTrue(next.maxs.isEmpty())
        assertFalse(trip.canUndo.value)
        trip.reset(setOf(ExtremaGroup.PEAKS), next, 50)
        val newTrip = TripExtrema(60)
        newTrip.undo(next)
        assertNull(newTrip.peaks.value.rpm)
        assertFalse(newTrip.canUndo.value)
    }
}

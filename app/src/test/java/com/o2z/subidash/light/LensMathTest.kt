package com.o2z.subidash.light

import com.o2z.subidash.light.ui.LensMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What is left of the old gauge «Линза»: the end labels and the gear badge, both used by the round dials and the home widgets. */
class LensMathTest {
    @Test fun theEndLabelsReadAsTheScale() {
        assertEquals("0", LensMath.endLabel(0f, 1000f, 1000f))
        assertEquals("7", LensMath.endLabel(7000f, 1000f, 1000f))
        assertEquals("200", LensMath.endLabel(200f, 20f, 1f))
        assertEquals("1.5", LensMath.endLabel(1500f, 500f, 1000f).replace(',', '.'))
    }

    @Test fun theBadgeShowsAKnownGearOnly() {
        assertEquals("3", LensMath.gear(3, 2000, 50, false, emptyList(), false))
        assertNull(LensMath.gear(null, null, null, false, emptyList(), false))
        // an idling car or the clutch down: no gear to tell, and never a made-up N
        assertNull(LensMath.gear(null, 800, 0, false, emptyList(), false))
        assertNull(LensMath.gear(0, 800, 0, true, emptyList(), false))
    }

    @Test fun theSubaruTablesAreNotGuessedForAnotherMake() {
        val rpm = 3000; val kmh = (3000 / com.o2z.subidash.light.service.Gears.EAT4.perKmh[2]).toInt()
        assertEquals("3", LensMath.gear(null, rpm, kmh, true, emptyList(), false))
        assertNull(LensMath.gear(null, rpm, kmh, true, emptyList(), true))
        assertEquals("5", LensMath.gear(5, rpm, kmh, true, emptyList(), true))
        // learned ratios are the car's own
        assertEquals("2", LensMath.gear(null, 3000, 30, false, listOf(200f, 100f, 60f), true))
    }
}

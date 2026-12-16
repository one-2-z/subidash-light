package com.o2z.subidash.light

import com.o2z.subidash.light.ui.GaugeMath
import com.o2z.subidash.light.ui.Warn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GaugeMathTest {

    // ---- geometry ----

    @Test fun scaleIsCentredOnTheBottom() {
        assertEquals(135f, GaugeMath.startDeg(270f), 1e-4f)
        assertEquals(135f, GaugeMath.deg(0f, 270f), 1e-4f)
        assertEquals(405f, GaugeMath.deg(1f, 270f), 1e-4f)
        assertEquals(270f, GaugeMath.deg(0.5f, 270f), 1e-4f)
        assertEquals(405f, GaugeMath.deg(5f, 270f), 1e-4f)
    }

    @Test fun segmentsLightWithTheValue() {
        assertEquals(0, GaugeMath.lit(0f, 72))
        assertEquals(36, GaugeMath.lit(0.5f, 72))
        assertEquals(72, GaugeMath.lit(1f, 72))
        assertEquals(0, GaugeMath.lit(-1f, 72))
    }


    @Test fun twoNeedlesEachKeepToTheirHalf() {
        assertEquals(205f, GaugeMath.fuelNeedleDeg(0f), 1e-4f)
        assertEquals(335f, GaugeMath.fuelNeedleDeg(1f), 1e-4f)
        assertEquals(155f, GaugeMath.coolNeedleDeg(0f), 1e-4f)
        assertEquals(25f, GaugeMath.coolNeedleDeg(1f), 1e-4f)
        assertTrue(GaugeMath.fuelNeedleDeg(0.5f) > 180f)
        assertTrue(GaugeMath.coolNeedleDeg(0.5f) < 180f)
    }

    // ---- indicators: real values or nothing ----






    @Test fun theSelectorLightsItsLetters() {
        assertTrue(GaugeMath.selectorLit("D", "D"))
        assertFalse(GaugeMath.selectorLit("R", "D"))
        assertTrue(GaugeMath.selectorLit("N", "P/N"))
        assertTrue(GaugeMath.selectorLit("P", "P/N"))
        assertFalse(GaugeMath.selectorLit("D", null))
    }

    // ---- G ----

    @Test fun theDotStaysInTheCircle() {
        val (x, y) = GaugeMath.gDot(0.5f, 0.5f, 1f)
        assertEquals(0.5f, x, 1e-4f); assertEquals(-0.5f, y, 1e-4f)
        val (a, b) = GaugeMath.gDot(3f, 4f, 1f)
        assertEquals(0.6f, a, 1e-4f); assertEquals(-0.8f, b, 1e-4f)
    }

    @Test fun theRadarSectorIsWhereTheForcePoints() {
        assertNull(GaugeMath.radarSector(0.01f, 0.02f, 8))
        assertEquals(0, GaugeMath.radarSector(0f, 0.5f, 8))  // speeding up: straight up, as on the G-meter
        assertEquals(2, GaugeMath.radarSector(0.5f, 0f, 8))  // to the right
        assertEquals(4, GaugeMath.radarSector(0f, -0.5f, 8)) // braking
        assertEquals(6, GaugeMath.radarSector(-0.5f, 0f, 8)) // to the left
        assertEquals(1, GaugeMath.radarSector(0.4f, 0.4f, 8))
    }

    @Test fun theRadarFillsOutwards() {
        assertEquals(1, GaugeMath.radarRings(0.07f, 4, 1f))
        assertEquals(2, GaugeMath.radarRings(0.5f, 4, 1f))
        assertEquals(4, GaugeMath.radarRings(3f, 4, 1f))
    }

    @Test fun noCalibratedSensorNoOffer() {
        assertFalse(GaugeMath.motionOffered(false, false, true))
        assertFalse(GaugeMath.motionOffered(true, false, true))
        assertFalse(GaugeMath.motionOffered(true, true, false))
        assertTrue(GaugeMath.motionOffered(true, true, true))
    }

    @Test fun tiltStopsAtTheScaleEnds() {
        assertEquals(0.5f, GaugeMath.tiltShare(20f), 1e-4f)
        assertEquals(-1f, GaugeMath.tiltShare(-55f), 0f)
    }

    // ---- boost ----

    @Test fun theBoostScaleHasVacuumBelowZero() {
        assertEquals(-1f to 2f, GaugeMath.boostScale(1.4f))
        assertEquals(-1f to 3f, GaugeMath.boostScale(2.2f))
        assertEquals(listOf(0, 5, 10, 15, 20, 25), GaugeMath.psiMarks(2f))
    }

    // ---- spokes ----

    @Test fun sixSpokesEvenlyRound() {
        assertEquals(240f, GaugeMath.spokeDeg(0, 6), 1e-4f)
        assertEquals(300f, GaugeMath.spokeDeg(1, 6), 1e-4f)
        assertEquals(540f, GaugeMath.spokeDeg(5, 6), 1e-4f)
    }

    // ---- run charts ----

    @Test fun aCurveFitsThePlot() {
        val t = doubleArrayOf(0.0, 1.0, 2.0, 3.0, 4.0)
        val v = doubleArrayOf(100.0, 75.0, 50.0, 25.0, 0.0)
        val c = GaugeMath.chart(t, v, 0.0, 4.0, 100.0)
        assertEquals(10, c.size)
        assertEquals(0f, c[0], 0f); assertEquals(1f, c[1], 0f)
        assertEquals(1f, c[8], 0f); assertEquals(0f, c[9], 0f)
    }

    @Test fun nothingToDrawIsEmpty() {
        assertEquals(0, GaugeMath.chart(DoubleArray(0), DoubleArray(0), 0.0, 1.0, 100.0).size)
        assertEquals(0, GaugeMath.chart(doubleArrayOf(0.0, 1.0), doubleArrayOf(0.0, 1.0), 2.0, 1.0, 100.0).size)
        assertEquals(0, GaugeMath.chart(doubleArrayOf(0.0, 1.0), doubleArrayOf(0.0, 1.0), 5.0, 6.0, 100.0).size)
    }

    @Test fun theDistanceIsTheSpeedOverTime() {
        // 36 km/h = 10 m/s for 4 s
        val t = doubleArrayOf(0.0, 2.0, 4.0)
        val v = doubleArrayOf(36.0, 36.0, 36.0)
        assertEquals(40.0, GaugeMath.distanceM(t, v, 0.0, 4.0), 1e-6)
        assertEquals(20.0, GaugeMath.distanceM(t, v, 1.0, 3.0), 1e-6)
    }

    @Test fun aLongRunIsThinnedOut() {
        val t = DoubleArray(5000) { it * 0.01 }
        val v = DoubleArray(5000) { 50.0 }
        assertTrue(GaugeMath.chart(t, v, 0.0, 50.0, 100.0, 240).size <= 2 * 260)
    }

    // ---- the styles (Gauges.kt needs Android's Typeface: read as source, as LensMathTest does) ----



    @Test fun thePanelsAreOffOnEveryBoardByDefault() {
        val h = File("src/main/java/com/o2z/subidash/light/data/HomeLayout.kt").readText()
        assertTrue("(1..6).map { \"s\$it\" } + GAUGE_PANELS" in h)
        assertTrue("EXTRA_CARDS.map { TileCfg(it, false," in h)
    }

    // ---- the hooks filled after the merge: miles, own marks, numbers scale ----



    @Test fun theRunSourceLineIsInTheDictionary() {
        val hit = File("src/main/assets/i18n/en.tsv").readLines().filter { it.startsWith("ЭБУ ~# Гц ×#") }
        assertEquals(2, hit.size)
        com.o2z.subidash.light.data.I18n.install(File("src/main/assets/i18n/en.tsv").readLines())
        com.o2z.subidash.light.data.I18n.english = true
        try {
            assertEquals("ECU ~4 Hz ×1.000", com.o2z.subidash.light.data.tr("ЭБУ ~4 Гц ×1.000"))
            assertEquals("ECU ~4 Hz ×1.000 fitted to the run's GPS", com.o2z.subidash.light.data.tr("ЭБУ ~4 Гц ×1.000 по GPS замера"))
        } finally {
            com.o2z.subidash.light.data.I18n.english = false
            com.o2z.subidash.light.data.I18n.install(emptyList())
        }
    }

    // ---- previews and the classic's window ----




    @Test fun aNeedleWithNoDataRestsAtItsStart() {
        assertEquals(GaugeMath.FUEL_E_DEG, GaugeMath.fuelNeedleDeg(GaugeMath.needleRest(null)), 1e-4f)
        assertEquals(GaugeMath.COOL_C_DEG, GaugeMath.coolNeedleDeg(GaugeMath.needleRest(null)), 1e-4f)
        assertEquals(0.5f, GaugeMath.needleRest(0.5f), 1e-4f)
    }
}

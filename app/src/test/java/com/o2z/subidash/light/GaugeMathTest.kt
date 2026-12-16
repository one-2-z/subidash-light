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


    // ---- indicators: real values or nothing ----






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



}

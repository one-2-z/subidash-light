package com.o2z.subidash.light

import com.o2z.subidash.light.data.ecuTurbo
import com.o2z.subidash.light.ssm.EngineId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The one answer on a turbo for a car whose ECU answers an init: the layout, the guard and the engine title all ask [ecuTurbo]. */
class TurboDecisionTest {
    private fun text(rel: String): String =
        listOf("src/main/java/com/o2z/subidash/light", "app/src/main/java/com/o2z/subidash/light").map { File(it, rel) }.first { it.isFile }.readText()

    @Test fun everyCombination() {
        // rom, wastegate bit, long init, boost seen -> turbo
        val table = listOf(
            listOf(null, false, false, false) to false,
            listOf(null, false, false, true) to true,
            listOf(null, false, true, false) to false,
            listOf(null, false, true, true) to true,
            // the mismatch: a short init has no such byte and "reported" says yes to what it doesn't list
            listOf(null, true, false, false) to false,
            listOf(null, true, false, true) to true,
            listOf(null, true, true, false) to true,
            listOf(null, true, true, true) to true,
            listOf(true, false, false, false) to true,
            listOf(true, false, true, false) to true,
            listOf(true, true, false, false) to true,
            listOf(true, true, true, true) to true,
            listOf(false, false, false, false) to false,
            listOf(false, true, false, false) to false,
            listOf(false, true, true, false) to false,
            listOf(false, false, true, false) to false,
            // real boost beats a ROM that says atmo
            listOf(false, false, false, true) to true,
            listOf(false, true, true, true) to true,
        )
        for ((c, want) in table) {
            assertEquals(c.toString(), want, ecuTurbo(c[0] as Boolean?, c[1] as Boolean, c[2] as Boolean, c[3] as Boolean))
        }
    }

    @Test fun allThreeGoThroughTheOneFunction() {
        val service = text("service/EcuService.kt")
        val guard = text("service/EngineGuard.kt")
        val engine = text("ssm/EngineId.kt")
        assertFalse(text("data/HomeLayout.kt").contains("fun initTurbo"))
        assertFalse(service.contains("initTurbo"))
        assertTrue(service.contains("EngineId.turbo("))
        assertTrue(guard.contains("EngineId.turbo("))
        assertTrue(engine.contains("ecuTurbo("))
        assertFalse("no second reading of the wastegate bit", guard.contains("capabilities.size"))
        assertEquals("one place reads the init's length", 1, Regex("capabilities\\.size").findAll(engine).count())
    }

    @Test fun boostSeenReachesTheCards() {
        val guard = text("service/EngineGuard.kt")
        assertTrue(guard.contains("s.carTurbo = true"))
        assertTrue(guard.contains("s.boostRom = "))
        assertTrue(text("service/EcuService.kt").contains("EngineId.rememberedBoost("))
    }

    @Test fun anAtmoFactoryScreenGoesBackWhenBoostShowsUp() {
        val atmo = com.o2z.subidash.light.data.HomeLayout.atmoDefault()
        assertEquals("", com.o2z.subidash.light.data.HomeLayout.tilesAfterBoost(atmo))
        val own = com.o2z.subidash.light.data.HomeLayout.board.format(com.o2z.subidash.light.data.HomeLayout.board.defaults.take(3))
        assertEquals("a driver's own screen stays", own, com.o2z.subidash.light.data.HomeLayout.tilesAfterBoost(own))
        assertEquals("", com.o2z.subidash.light.data.HomeLayout.tilesAfterBoost(""))
    }

    @Test fun aRememberedBoostDoesNotOutvoteTheRom() {
        // the ROM ID's own bytes say no turbo: only a boost seen in this run makes it one; a ROM nobody can read keeps its memory
        val engine = text("ssm/EngineId.kt")
        assertTrue(engine.contains("Repo.settings.boostRom == init.romId && romTurbo(ctx, init.romId) != false"))
        assertEquals("52421A4007 is an EJ25 without a turbo by its bytes", false, EngineId.fromRomId("52421A4007")!!.turbo)
        assertFalse("the three callers don't read the remembered ROM themselves", engine.contains("seen || Repo.settings.boostRom"))
    }

    @Test fun aRomPressureFarFromTheByteIsNoMap() {
        // the 2008 with ROM 5242164007: its E113 read 0, the byte said 34
        assertFalse(com.o2z.subidash.light.data.romMapAgrees(34f, 99f))
        assertTrue(com.o2z.subidash.light.data.romMapAgrees(34f, 35.5f))
        // no byte, or one past what a byte holds: the parameter's turn, that is what it is for
        assertTrue(com.o2z.subidash.light.data.romMapAgrees(null, 280f))
        assertTrue(com.o2z.subidash.light.data.romMapAgrees(255f, 320f))
    }
}

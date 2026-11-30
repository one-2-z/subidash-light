package com.o2z.subidash.light

import com.o2z.subidash.light.ui.LogoScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SplashFrameTest {
    @Test fun theStartUpScreenShowsNoCar() {
        val repo = File("src/main/java/com/o2z/subidash/light/data/Repo.kt").readText()
        assertTrue("p.getString(\"splashMode\", \"subaru\")" in repo)
        val brand = File("src/main/java/com/o2z/subidash/light/ui/BrandLogo.kt").readText()
        for (mode in listOf("subaru", "car", "custom", "name")) assertTrue(mode, "\"$mode\" to" in brand)
        val res = File("src/main/res/drawable-nodpi")
        for (n in listOf("splash_carpulse_land.webp", "splash_carpulse_port.webp", "splash_route.webp")) assertTrue(n, !File(res, n).exists())
    }

    // ---- logos

    @Test fun aLogoShrinksByHalvesThenTheLastStep() {
        assertEquals(listOf(300 to 148, 150 to 74, 110 to 54), LogoScale.steps(600, 296, 110, 54))
        assertEquals(listOf(107 to 64), LogoScale.steps(214, 128, 107, 64).take(1))
        assertEquals(emptyList<Pair<Int, Int>>(), LogoScale.steps(100, 50, 100, 50))
    }

    @Test fun aLogoFitsItsBoxAndIsNeverBlownUp() {
        assertEquals(162 to 80, LogoScale.fit(600, 296, 200, 80))
        assertEquals(214 to 128, LogoScale.fit(214, 128, 1000, 1000))
    }

    @Test fun sharpeningLiftsAnEdgeAndLeavesTheOutlineAlone() {
        val dark = 0xFF202020.toInt()
        val light = 0xFF808080.toInt()
        val px = IntArray(25) { if (it % 5 >= 3) light else dark }
        val out = LogoScale.sharpen(px, 5, 5)
        assertTrue("the light side of the edge lighter", (out[5 + 3] and 0xFF) > 0x80)
        assertTrue("the dark side darker", (out[5 + 2] and 0xFF) < 0x20)
        assertEquals("the rim of the picture untouched", px[0], out[0])
        val clear = IntArray(25) { if (it == 12) 0xFF808080.toInt() else 0 }
        assertEquals("next to transparency no halo", clear.toList(), LogoScale.sharpen(clear, 5, 5).toList())
    }

}

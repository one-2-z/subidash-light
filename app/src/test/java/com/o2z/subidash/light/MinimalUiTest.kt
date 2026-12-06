package com.o2z.subidash.light

import com.o2z.subidash.light.ui.Palette
import org.junit.Assert.*
import org.junit.Test

/** The 0.57-ui.1 experimental redesign: only two flat, minimal palettes, nothing else offered. */
class MinimalUiTest {
    @Test fun onlyTwoPalettesAreOffered() {
        assertEquals(listOf("mdark", "mlight"), Palette.all.map { it.id })
    }

    @Test fun bothAreFlatThinAndSixteenDp() {
        for (p in listOf(Palette.MINIMAL_DARK, Palette.MINIMAL_LIGHT)) {
            assertTrue(p.id, p.thin)
            assertNull(p.id, p.cardGradient)
            assertNull(p.id, p.activeGlow)
            assertNull(p.id, p.iconFill)
            assertEquals(p.id, 16f, p.corner.value, 0.01f)
            assertEquals(p.id, 0f, p.border.alpha, 0.001f) // no visible border: flat cards
        }
    }

    @Test fun darkIsDarkAndLightIsLight() {
        assertEquals(1f, Palette.MINIMAL_DARK.hair.alpha, 0.001f) // white hair marks a dark theme (see Palette.dark)
        assertNotEquals(1f, Palette.MINIMAL_LIGHT.hair.red) // not pure white: a dark-text hair marks a light theme
    }

    @Test fun byIdDefaultsToMinimalDark() {
        assertEquals(Palette.MINIMAL_DARK, Palette.byId(null))
        assertEquals(Palette.MINIMAL_DARK, Palette.byId("neon")) // an old saved id falls back, not to Неон any more
        assertEquals(Palette.MINIMAL_LIGHT, Palette.byId("mlight"))
    }
}

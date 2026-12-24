package com.o2z.subidash.light

import com.o2z.subidash.light.ui.Palette
import org.junit.Assert.*
import org.junit.Test

/** The dark minimal palette and the alternate dark TestUI theme. */
class MinimalUiTest {
    @Test fun onlyDarkPalettesAreOffered() {
        assertEquals(listOf("mdark", "testui"), Palette.all.map { it.id })
    }

    @Test fun minimalPaletteIsDarkAndFlat() {
        assertEquals(1f, Palette.MINIMAL_DARK.hair.alpha, 0.001f) // white hair marks a dark theme (see Palette.dark)
        assertTrue(Palette.MINIMAL_DARK.thin)
        assertNull(Palette.MINIMAL_DARK.iconFill)
        assertEquals(16f, Palette.MINIMAL_DARK.corner.value, 0.01f)
        assertEquals(0f, Palette.MINIMAL_DARK.border.alpha, 0.001f)
    }

    @Test fun byIdDefaultsToMinimalDark() {
        assertEquals(Palette.MINIMAL_DARK, Palette.byId(null))
        assertEquals(Palette.MINIMAL_DARK, Palette.byId("neon")) // an old saved id falls back, not to Неон any more
        assertEquals(Palette.MINIMAL_DARK, Palette.byId("mlight")) // a previously saved light theme falls back to dark
    }
}

package com.o2z.subidash.light

import androidx.compose.ui.graphics.Color
import com.o2z.subidash.light.ui.AccentTheme
import com.o2z.subidash.light.ui.Palette
import com.o2z.subidash.light.ui.contrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PaletteTest {
    private fun rgb(c: Color) = (((c.red * 255 + 0.5f).toInt()) shl 16) or (((c.green * 255 + 0.5f).toInt()) shl 8) or (c.blue * 255 + 0.5f).toInt()

    /** [fg] over [bg] (which may itself be translucent, over [under]): the ratio a reader gets. */
    private fun ratio(fg: Color, bg: Color, under: Color = Color.White): Float {
        fun over(top: Color, base: Color) = Color(
            top.red * top.alpha + base.red * (1 - top.alpha), top.green * top.alpha + base.green * (1 - top.alpha),
            top.blue * top.alpha + base.blue * (1 - top.alpha), 1f,
        )
        val b = over(bg, under)
        return contrast(rgb(over(fg, b)), rgb(b))
    }

    private fun assertColor(what: String, hex: Long, c: Color) = assertEquals(what, Color(hex), c)

    @Test fun neonIsExactlyTheOldConstants() {
        val p = Palette.NEON
        assertColor("Bg", 0xFF080A12, p.bg)
        assertColor("top of the background", 0xFF0E1222, p.bgTop)
        assertColor("Card", 0xFF111522, p.card)
        assertColor("CardHi", 0xFF181D2E, p.cardHi)
        assertColor("dialog", 0xFF111522, p.sheet)
        assertColor("Border", 0xFF232A40, p.border)
        assertColor("Text", 0xFFEDEFF5, p.text)
        assertColor("Sub", 0xFFB4BACC, p.sub)
        assertColor("Blue", 0xFF3B82F6, p.blue)
        assertColor("Green", 0xFF22C55E, p.green)
        assertColor("Orange", 0xFFF59E0B, p.orange)
        assertColor("Red", 0xFFEF4444, p.red)
        assertColor("Gray", 0xFF64748B, p.gray)
        assertColor("near", 0xFFD9C24A, p.yellow)
        assertEquals(Color.White, p.ink)
        assertEquals(Color.White, p.hair)
        assertEquals(Color.White, p.onAccent)
        assertColor("banner", 0xF0101422, p.overlay)
        assertColor("veil", 0xE6070A14, p.veil)
        assertColor("rail top", 0xFF0D1120, p.railTop)
        assertColor("rail foot", 0xFF0A0C16, p.railFoot)
        assertColor("stage", 0xFF1C2233, p.stageTop)
        assertEquals(p.bg, p.stageFoot)
    }

    @Test fun neonDrawsNothingNew() {
        val p = Palette.NEON
        assertEquals(null, p.cardGradient)
        assertEquals(null, p.iconFill)
        assertEquals(null, p.accentFill)
        assertFalse(p.thin)
        assertEquals(14f, p.corner.value, 0f)
        assertEquals(14f, p.cornerSmall.value, 0f)
        assertFalse(p.race)
        assertNull(p.cornerCap); assertNull(p.highlight)
        assertFalse(p.solidSmall || p.shortCaps || p.subItalic || p.boldText)
        assertEquals(Palette.TitleCase.AS_IS, p.titleCase)
        assertSame("Настройки", "Настройки".let { p.cased(it) })
        assertEquals(0.62f, p.charEm, 0f); assertEquals(0.62f, p.digitEm, 0f)
        // the weights of the text stay
        for (w in listOf(androidx.compose.ui.text.font.FontWeight.Bold, androidx.compose.ui.text.font.FontWeight.Normal)) assertEquals(w, p.weight(w, 60f))
        val accent = AccentTheme.VIOLET.theme
        assertSame("the hue is the driver's", accent, p.accentFor(accent))
    }

    @Test fun darkIsTheDefaultAndAnUnknownIdFallsBackToIt() {
        assertSame(Palette.MINIMAL_DARK, Palette.byId(null))
        assertSame(Palette.MINIMAL_DARK, Palette.byId("what"))
        assertEquals(listOf("mdark", "testui"), Palette.all.map { it.id })
        assertEquals(listOf("Тёмная", "Другая тёмная"), Palette.all.map { it.title })
    }

    @Test fun textReadsInEveryTheme() {
        for (p in Palette.all) for (under in listOf(p.bg, p.bgTop, p.lightest)) for (panel in listOf(p.card, p.cardHi)) {
            val w = "${p.id} on ${panel} over $under"
            assertTrue("$w text", ratio(p.text, panel, under) >= 4.5f)
            assertTrue("$w secondary", ratio(p.sub, panel, under) >= 4.5f)
            assertTrue("$w value", ratio(p.ink, panel, under) >= 4.5f)
        }
        for (p in Palette.all) {
            assertTrue(p.id, ratio(p.text, p.sheet) >= 4.5f)
            assertTrue(p.id, ratio(p.sub, p.sheet) >= 4.5f)
            assertEquals("${p.id}: the dialog must not be see-through", 1f, p.sheet.alpha, 0f)
            assertEquals("${p.id}: the flat background must be solid", 1f, p.bg.alpha, 0f)
        }
    }

    @Test fun statusColoursKeepContrastAndStayRecognisable() {
        // Неон's are the old ones, whatever they measure; the new themes are held to text contrast
        for (p in Palette.all - Palette.NEON) for (under in listOf(p.bg, p.lightest)) for (panel in listOf(p.card, p.cardHi)) {
            for ((n, c) in listOf("red" to p.red, "orange" to p.orange, "green" to p.green, "yellow" to p.yellow, "blue" to p.blue)) {
                assertTrue("${p.id} $n on $panel over $under: ${ratio(c, panel, under)}", ratio(c, panel, under) >= 4.5f)
            }
        }
        for (p in Palette.all) {
            assertTrue(p.id + " red", p.red.red > p.red.green && p.red.red > p.red.blue)
            assertTrue(p.id + " green", p.green.green > p.green.red && p.green.green > p.green.blue)
            assertTrue(p.id + " orange", p.orange.red > p.orange.green && p.orange.green > p.orange.blue)
        }
    }

    @Test fun chamferedShapesStayOutOfTheConstantsThatOutliveASwitch() {
        // a shape kept in a top-level val would stay as the theme was at its first read, also after going back to Неон
        val offenders = ui.listFiles()!!.filter { it.extension == "kt" }.flatMap { f ->
            Regex("(?m)^(private |internal )?val \\w+(: *\\w+)? *= *RoundedCornerShape\\(").findAll(f.readText()).map { f.name + ": " + it.value }.toList()
        } + Regex("(?m)^(private )?val \\w+(: *\\w+)? *= *RoundedCornerShape\\(").findAll(File("src/main/java/com/o2z/subidash/light/MainActivity.kt").readText()).map { it.value }
        assertEquals(emptyList<String>(), offenders)
    }

    @Test fun theDarkStagesKeepTheirOwnRoundShapes() {
        for (n in listOf("ClusterNav.kt", "SportDisplay.kt", "SportEditor.kt", "Engine3D.kt", "MiniMap.kt")) {
            assertTrue(n, text(n).contains("import androidx.compose.foundation.shape.RoundedCornerShape"))
        }
    }

    private val ui = File("src/main/java/com/o2z/subidash/light/ui")

    private fun text(n: String) = File(ui, n).readText()

    @Test fun noBlurAndNoPerFrameGlowOnTheThemePath() {
        val src = text("Palette.kt")
        assertFalse(src.contains(".blur("))
        assertFalse(src.contains("RenderEffect"))
        assertFalse(src.contains("setShadowLayer"))
        assertTrue("the backdrop is made once per size", src.contains("drawWithCache"))
    }

    @Test fun thePaletteChangesOnlyOnASwitch() {
        val c = text("Components.kt")
        assertEquals("written only in applyPalette", 1, Regex("(?m)^\\s+palette = ").findAll(c).count())
        assertTrue(c.contains("var palette by mutableStateOf(Palette.MINIMAL_DARK)"))
        val objC = c.substring(c.indexOf("object C {"), c.indexOf("val Rounded"))
        assertFalse("every colour of C comes from the palette", objC.contains("Color(0x"))
    }

    @Test fun theChooserIsInBothPlacesAndDarkIsTheDefault() {
        assertTrue(text("LogSettingsScreens.kt").contains("UiThemeChooser()"))
        val picker = text("ThemePicker.kt")
        assertTrue(picker.substring(picker.indexOf("fun ThemeDialog"), picker.indexOf("fun UiThemeChooser")).contains("UiThemeChooser()"))
        val repo = File("src/main/java/com/o2z/subidash/light/data/Repo.kt").readText()
        assertTrue(repo.contains("p.getString(\"uiTheme\", com.o2z.subidash.light.ui.Palette.MINIMAL_DARK.id)"))
        assertTrue("applied at the start", repo.contains("C.applyPalette(settings.uiTheme)"))
    }

    @Test fun theNeonDialKeepsItsColoursWhateverThemeStartedTheApp() {
        val g = text("Gauges.kt")
        val core = g.substring(g.indexOf("private val CoreDialStyles"), g.indexOf("needle = Color(0xFFFF4D6D)"))
        assertFalse("a lazy list must not catch the theme that was on at its first read", Regex("\\bC\\.[A-Z]").containsMatchIn(core))
    }

    // ---------------------------------------------------------------- the two dark themes

    @Test fun onlyDarkThemesRemainInTheChooserAndInEnglish() {
        assertEquals(2, Palette.all.size)
        assertEquals(2, Palette.all.map { it.id }.toSet().size)
        val en = java.io.File("src/main/assets/i18n/en.tsv").readLines().associate { it.substringBefore('\t') to it.substringAfter('\t') }
        assertEquals(listOf("Dark", "Alternate dark"), Palette.all.map { en[it.title] })
        // all dark looks use the driver's chosen hue, including the alternate dark palette
        for (p in Palette.all) assertTrue(p.id, p.hueFollows)
    }

    @Test fun alternateDarkPlayerUsesItsBackgroundAndSoftensOnlyTheCoverEdges() {
        val player = text("HomeWidgets.kt").substringAfter("fun PlayerBody").substringBefore("private fun playerInk")
        assertTrue(player.contains("val plateBg = Brush.verticalGradient(listOf(C.Card, C.Card))"))
        assertTrue(player.contains("if (minimal || C.palette.id == Palette.TESTUI.id)"))
        assertTrue(player.contains("Brush.horizontalGradient(colorStops = arrayOf("))
        assertTrue(player.contains("0.2f to Color.Black, 0.8f to Color.Black"))
        assertFalse("both dark themes use the same edge treatment", player.contains("Bitmap.createScaledBitmap"))
        assertFalse("both dark themes use the same edge treatment", player.contains(".blur(16.dp)"))
        assertTrue("the album art is cropped to the card", player.contains("contentScale = ContentScale.Crop"))
        assertFalse("the buttons must not sit on an opaque black fade", player.contains("Color.Black.copy(alpha = 0.82f)"))
    }

    @Test fun testUiIsExactlyTheReferenceTokens() {
        val p = Palette.TESTUI
        assertColor("Background", 0xFF080B10, p.bg)
        assertColor("SurfaceCard", 0xFF141820, p.card)
        assertColor("SurfaceCardElevated", 0xFF191E28, p.cardHi)
        assertColor("SurfaceButtonSecondary", 0xFF1D232E, p.idleFill ?: p.cardHi)
        assertColor("BorderSubtle", 0xFF242B37, p.border)
        assertColor("AccentBlue", 0xFF5B9BFF, p.blue)
        assertColor("AccentGreen", 0xFF34D399, p.green)
        assertColor("AccentAmber", 0xFFF59E0B, p.orange)
        assertColor("AccentRedSoft", 0xFFF87171, p.red)
        assertColor("AccentAmberLight", 0xFFFBBF24, p.yellow)
        assertColor("TextPrimary", 0xFFF3F4F6, p.text)
        assertColor("TextSecondary", 0xFF9CA3AF, p.sub)
        assertColor("TextMuted", 0xFF6B7280, p.gray)
        assertColor("AccentBlueTrack", 0xFF222A38, p.track)
        assertColor("AccentBlueDark", 0xFF1E3252, p.activeFill ?: p.cardHi)
        // the accent follows the driver's selection rather than forcing the reference blue
        assertEquals(AccentTheme.BLUE.theme.main, p.accentFor(AccentTheme.BLUE.theme).main)
        assertEquals(AccentTheme.BLUE.theme.deep, p.accentFor(AccentTheme.BLUE.theme).deep)
        assertEquals(AccentTheme.GREEN.theme.main, p.accentFor(AccentTheme.GREEN.theme).main)
        assertEquals(14f, p.corner.value, 0f)
        assertEquals(12f, p.cornerSmall.value, 0f)
        assertEquals(16f, p.cornerCap!!.value, 0f)
        assertFalse(p.thin)
        assertFalse(p.race)
        assertEquals(Palette.TitleCase.UPPER, p.titleCase)
    }

    @Test fun alternateDarkKeepsTheMinimalDarkGaugeDesign() {
        val g = text("Gauges.kt")
        val theme = g.substring(g.indexOf("private fun themedDial"), g.indexOf("internal val SegmentFont"))
        assertTrue("alternate dark uses the minimal dial style", theme.contains("Palette.TESTUI.id -> st.copy("))
        assertTrue("the minimal dial hides the needle", theme.contains("needle = Color.Transparent"))
        assertTrue("the minimal dial uses a larger centred value", theme.contains("numberScale = 1.45f, minimal = true"))
        val drawing = g.substring(g.indexOf("internal fun DrawScope.drawDial"), g.indexOf("private val DialPaint"))
        assertTrue("minimal dials use the thick dark-theme arc", drawing.contains("if (st.minimal) 0.14f else 0.07f"))
        assertTrue("minimal dials keep rounded arc ends", drawing.contains("if (st.minimal) StrokeCap.Round else StrokeCap.Butt"))
        assertFalse("dial drawing follows the dial style, not a palette id", drawing.contains("C.palette.isMinimal"))
    }

    @Test fun aSheetOfNineChoicesStaysOneScroller() {
        val t = java.io.File("src/main/java/com/o2z/subidash/light/ui/ThemePicker.kt").readText()
        assertTrue("CarSheet(onClose, 620.dp, 600.dp, head = {" in t)
        assertTrue("Palette.all.chunked(perRow)" in t)
    }

    @Test fun selectionGoesThroughTheToken() {
        val src = java.io.File("src/main/java/com/o2z/subidash/light/ui/Components.kt").readText()
        assertTrue("C.activeFill(C.Purple.copy(alpha = 0.28f))" in src)
        assertTrue("C.activeText(C.Text)" in src)
        assertTrue("activeFill(C.Purple.copy(alpha = 0.3f))" in java.io.File("src/main/java/com/o2z/subidash/light/MainActivity.kt").readText())
    }

    private fun over(top: Color, base: Color) = Color(
        top.red * top.alpha + base.red * (1 - top.alpha), top.green * top.alpha + base.green * (1 - top.alpha),
        top.blue * top.alpha + base.blue * (1 - top.alpha), 1f,
    )

    /** The panel the chips lie on: the card, over the lightest the backdrop gets. */
    private fun panel(p: Palette) = over(p.card, p.lightest)

    private fun accent(p: Palette) = p.accentFor(AccentTheme.values().first().theme)

    private fun chipSelected(p: Palette) = over(p.activeFill ?: accent(p).deep.copy(alpha = 0.28f), panel(p))

    private fun chipIdle(p: Palette) = over(p.idleFill ?: p.cardHi, panel(p))

    private fun strong(a: Color, b: Color) = contrast(rgb(a), rgb(b))

    /** Fill 3:1, or an edge in the accent at 3:1 against the unselected together with another text colour. */
    @Test fun selectedDiffersFromUnselectedInEveryTheme() {
        for (p in Palette.all) {
            val sel = chipSelected(p)
            val idle = chipIdle(p)
            val fill = strong(sel, idle)
            val edge = strong(p.activeEdge ?: accent(p).deep, idle)
            val text = (p.activeText ?: p.text) != p.sub
            assertTrue("${p.id}: chip fill %.2f, edge %.2f".format(fill, edge), fill >= 3f || (edge >= 3f && text))
            // the menu's item lies on the bare background, with no fill when not selected
            val railIdle = p.bg
            val railSel = over(p.activeFill ?: accent(p).deep.copy(alpha = 0.3f), railIdle)
            val railFill = strong(railSel, railIdle)
            val railEdge = strong(p.activeEdge ?: accent(p).deep, railIdle)
            assertTrue("${p.id}: menu fill %.2f, edge %.2f".format(railFill, railEdge), railFill >= 3f || (railEdge >= 3f && text))
            // a switch: its track in the accent against the panel; the thumb's place is the second cue
            assertTrue("${p.id}: switch %.2f".format(strong(accent(p).deep, panel(p))), strong(accent(p).deep, panel(p)) >= 1.8f)
        }
    }

    @Test fun noThemeHasACapThatBreaksThePanelCorner() {
        for (p in Palette.all) p.cornerCap?.let { assertTrue(p.id, p.corner <= it) }
    }

    @Test fun noChevronsNoBracketAnywhere() {
        val ui = java.io.File("src/main/java/com/o2z/subidash/light")
        val hits = ui.walkTopDown().filter { it.extension == "kt" }.filter { "activeMark" in it.readText() }.map { it.name }.toList()
        assertEquals(emptyList<String>(), hits)
    }

    @Test fun noDashedLineUnderPanelHeaders() {
        val hits = java.io.File("src/main/java/com/o2z/subidash/light").walkTopDown().filter { it.extension == "kt" }
            .filter { "segmentedLine" in it.readText() }.map { it.name }.toList()
        assertEquals(emptyList<String>(), hits)
    }

    @Test fun onlyTheSegmentFontIsLeft() {
        // the racing themes' faces went with those themes; the LCD digits of the dials stay
        val names = java.io.File("src/main/res/font").listFiles()!!.map { it.name }.sorted()
        assertEquals(listOf("dseg7_bold_italic.ttf"), names)
        val licences = java.io.File("src/main/assets/licenses").list()!!.filter { it.startsWith("OFL-") }
        assertEquals(emptyList<String>(), licences)
        val readme = java.io.File("../README.md").readText()
        for (n in listOf("Exo 2", "Russo One", "Roboto Condensed", "Jura")) assertFalse(n, n in readme)
    }
}

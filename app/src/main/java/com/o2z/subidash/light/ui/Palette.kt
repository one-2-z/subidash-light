package com.o2z.subidash.light.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * A look of the whole interface: everything that depends on it in one immutable set, read through [C], and replaced only on a
 * switch (one state, so nothing recomposes for it the rest of the time). «Неон» is the original app, value for value.
 * Status colours stay what they mean in every theme, with the shade changed where they must read on it.
 * What has its own dark stage (map skins, the sports display, wiring diagrams, screen previews) and the gauge presets a
 * driver chose are not part of this.
 */
@Immutable
data class Palette(
    val id: String,
    val title: String,
    /** The flat background (also what a weak unit shows instead of the [backdrop]); always solid. */
    val bg: Color,
    val bgTop: Color,
    val card: Color,
    val cardHi: Color,
    /** A dialog's panel: over anything, so solid. */
    val sheet: Color,
    val border: Color,
    /** EXPERIMENTAL (0.57-ui.1): the empty track behind a dial arc or a thin progress bar. */
    val track: Color = border,
    val text: Color,
    val sub: Color,
    /** Not for text. */
    val gray: Color,
    val blue: Color,
    val green: Color,
    val orange: Color,
    val red: Color,
    /** «Near the limit» between green and orange. */
    val yellow: Color,
    /** The big values. */
    val ink: Color,
    /** What faint lines and fills are made of, with an alpha: white on the dark themes. */
    val hair: Color,
    /** Text and icons on a filled accent. */
    val onAccent: Color,
    /** The banners over the screens. */
    val overlay: Color,
    /** A screen laid over the app for a while. */
    val veil: Color,
    /** What the rail's scrolling fades to at its ends. */
    val railTop: Color,
    val railFoot: Color,
    /** Behind the engine's 3D view. */
    val stageTop: Color,
    val stageFoot: Color,
    /** The lightest thing a translucent panel can lie over, for the contrast tests. */
    val lightest: Color = bg,
    val backdrop: Backdrop = Backdrop.PLAIN,
    /** A diagonal fill for the panels; null = flat [card]. Dropped on the Low tier. */
    val cardGradient: List<Color>? = null,
    /** The fill of a filled button when the accent itself won't carry [onAccent]; null = the accent. */
    val accentFill: List<Color>? = null,
    /** The small icon buttons: their fill and whether they are round; null = no fill, as in Неон. */
    val iconFill: Color? = null,
    val iconRound: Boolean = false,
    /** Soft light behind the active item; off on the Low tier. Never redrawn per frame. */
    val activeGlow: Color? = null,
    /** Thin sans: thin weights, and very light big numerals. */
    val thin: Boolean = false,
    /** The panels' corners, and on a 7" screen. */
    val corner: Dp = 14.dp,
    val cornerSmall: Dp = corner,
    /** The chosen hue applies here. */
    val hueFollows: Boolean = true,
    /** The street-racing menus: italic tracked text, chamfered shapes. */
    val race: Boolean = false,
    /** The active item as a solid shape with [activeText] on it; null = the accent's tint with the usual text. */
    val activeFill: Color? = null,
    val activeText: Color? = null,
    /** The outline of a selected item; null = the accent, as it was. */
    val activeEdge: Color? = null,
    /** An unselected chip's fill and its thin edge; null = the usual ones. */
    val idleFill: Color? = null,
    /** A soft shadow round the panels; off on the Low tier. No blur: a few faint outlines, their shape kept per size. */
    val panelShadow: Color? = null,
    /** A danger button's text on a solid [red], where [red] is too pale for white; null = white on it at 80%. */
    val dangerText: Color? = null,
    /** Chips, tabs and period buttons solid as well, with [activeText] on them, not only the menu and the plain [Chip]. */
    val solidSmall: Boolean = race,
    /** Medium and heavier text set bold. */
    val boldText: Boolean = false,
    /** Short labels in capitals, and text in the secondary colour [sub] slanted. */
    val shortCaps: Boolean = false,
    val subItalic: Boolean = false,
    /** How a panel's or a settings section's title is written and coloured; a band: white on it, over [titleBand]. */
    val titleCase: TitleCase = TitleCase.AS_IS,
    val titleTracking: Float = 0f,
    val titleColor: Color? = null,
    val titleBand: Color? = null,
    /** The largest corner a panel or a button may have here; null = what each asks for. */
    val cornerCap: Dp? = null,
    /** A static mark on the larger panels. */
    val panelMark: PanelMark = PanelMark.NONE,
    /** The menu on its own bar, with its idle items on [navItem], written in [navText], slanted where [navSlant]. */
    val navBar: Color? = null,
    val navItem: Color? = null,
    val navText: Color? = null,
    val navSlant: Boolean = false,
    /** Peaks and timers, where the theme sets them apart from the accent. */
    val highlight: Color? = null,
    /** How wide a letter and a digit run here, for sizing text without measuring it. */
    val charEm: Float = 0.62f,
    val digitEm: Float = 0.62f,
    private val ownAccent: UiTheme? = null,
) {
    enum class Backdrop { PLAIN }
    enum class TitleCase { AS_IS, UPPER, LOWER }
    enum class PanelMark { NONE, CORNERS, STRIPE }

    val shape: androidx.compose.ui.graphics.Shape = if (race) chamferShape(corner) else androidx.compose.foundation.shape.RoundedCornerShape(corner)
    val shapeSmall: androidx.compose.ui.graphics.Shape = if (race) chamferShape(cornerSmall) else androidx.compose.foundation.shape.RoundedCornerShape(cornerSmall)

    /**
     * The style as this theme sets [text]: the very same object outside the racing theme. There: italic, and tracked as a
     * word, less so when small; anything with a digit or a dash gets none, so numbers keep their widths and don't jitter.
     * A theme with its own [font] sets it unless the text asked for a face of its own, and its numbers in steady figures.
     * [color]: what the text is written in, when not in the style.
     */
    fun textStyle(style: TextStyle, text: String, color: Color = style.color): TextStyle {
        if (!race && font == null) return style
        val number = text.isEmpty() || text.any { it in '0'..'9' || it == '—' }
        val small = style.fontSize.isSp && style.fontSize.value < SMALL_TRACK_SP
        return style.copy(
            fontFamily = style.fontFamily,
            fontStyle = if (race || (subItalic && color == sub)) FontStyle.Italic else style.fontStyle,
            // the wide-set face brings most of the width by itself
            letterSpacing = if (race) (if (number || small) 0f else 0.015f).em else style.letterSpacing,
            fontFeatureSettings = style.fontFeatureSettings ?: STEADY_FIGURES.takeIf { number && font != null },
        )
    }

    /** What the input fields draw with: the theme's type here, the very same object elsewhere. */
    fun fieldStyle(style: TextStyle): TextStyle = if (!race && font == null) style else style.copy(
        fontStyle = if (race) FontStyle.Italic else style.fontStyle, fontFamily = style.fontFamily ?: font,
    )

    /** [shown], already translated, as this theme writes it: short labels in capitals where it has them, the same string elsewhere. */
    fun cased(shown: String): String =
        if (shortCaps && shown.length in 4..CAPS_UP_TO && shown.none { it in '0'..'9' || it == '/' }) shown.uppercase() else shown

    /** A title as this theme writes it, translated first, since a dictionary knows only the original. */
    fun titled(title: String): String = when (titleCase) {
        TitleCase.AS_IS -> title
        TitleCase.UPPER -> com.o2z.subidash.light.data.tr(title).uppercase()
        TitleCase.LOWER -> com.o2z.subidash.light.data.tr(title).lowercase()
    }

    /** The accent shown for the driver's [chosen] one. Over a light surface it goes as deep as it takes to be read. */
    fun accentFor(chosen: UiTheme): UiTheme = ownAccent ?: if (dark) chosen else UiTheme(
        // main is text and icons, also on a selected item's tinted fill
        deepen(chosen.main, 5.5f), deepen(chosen.deep, 4.5f), deepen(chosen.second, 4.5f),
    )

    private val dark get() = hair == Color.White

    /** EXPERIMENTAL (0.57-ui.3): one of the two minimal palettes. */
    val isMinimal: Boolean get() = id == "mdark" || id == "mlight"

    private fun deepen(c: Color, min: Float): Color {
        fun rgb(x: Color) = (((x.red * 255 + 0.5f).toInt()) shl 16) or (((x.green * 255 + 0.5f).toInt()) shl 8) or (x.blue * 255 + 0.5f).toInt()
        // against the darkest panel it has to read on: bg, and white on it for a filled button
        val worst = listOf(bg, cardHi, card).map(::rgb)
        var k = 0f
        while (k < 1f) {
            val m = Color(c.red * (1 - k), c.green * (1 - k), c.blue * (1 - k), 1f)
            if (worst.all { contrast(rgb(m), it) >= min }) return m
            k += 0.02f
        }
        return Color(0xFF111111)
    }

    /** The weight text is set in: the same in Неон; thin here, and big numerals light. */
    fun weight(w: FontWeight, sizeSp: Float): FontWeight = when {
        boldText && w.weight >= FontWeight.Medium.weight -> FontWeight.Bold
        !thin -> w
        sizeSp >= BIG_SP -> FontWeight.Light
        w.weight >= FontWeight.SemiBold.weight -> FontWeight.Medium
        w == FontWeight.Medium -> FontWeight.Normal
        else -> w
    }

    companion object {
        /** From here up a number counts as a big numeral. */
        const val BIG_SP = 20f

        /** Below this a word is tracked less: italic at small sizes on 7" has to stay readable. */
        const val SMALL_TRACK_SP = 13f

        /** Each digit as wide as the others and no kerning between them, in the faces that have it; a number doesn't shift. */
        private const val STEADY_FIGURES = "'tnum', 'kern' 0"

        /** The longest label set in capitals: longer than this it is a sentence, or won't fit. */
        const val CAPS_UP_TO = 26

        val NEON = Palette(
            "neon", "Неон",
            bg = Color(0xFF080A12), bgTop = Color(0xFF0E1222), card = Color(0xFF111522), cardHi = Color(0xFF181D2E),
            sheet = Color(0xFF111522), border = Color(0xFF232A40), text = Color(0xFFEDEFF5), sub = Color(0xFFB4BACC),
            gray = Color(0xFF64748B), blue = Color(0xFF3B82F6), green = Color(0xFF22C55E), orange = Color(0xFFF59E0B),
            red = Color(0xFFEF4444), yellow = Color(0xFFD9C24A), ink = Color.White, hair = Color.White, onAccent = Color.White,
            overlay = Color(0xF0101422), veil = Color(0xE6070A14), railTop = Color(0xFF0D1120), railFoot = Color(0xFF0A0C16),
            stageTop = Color(0xFF1C2233), stageFoot = Color(0xFF080A12),
        )


        // EXPERIMENTAL (0.57-ui.1): the only two palettes offered in this build, replacing Неон/Светлая and the rest.
        val MINIMAL_DARK = Palette(
            "mdark", "Тёмная",
            bg = Color(0xFF0B0F17), bgTop = Color(0xFF0B0F17), card = Color(0xFF151B27), cardHi = Color(0xFF1C2433),
            sheet = Color(0xFF151B27), border = Color(0x00000000), track = Color(0xFF293244),
            text = Color(0xFFF2F4F8), sub = Color(0xFF8C97AC),
            gray = Color(0xFF8C97AC), blue = Color(0xFF4FA3FF), green = Color(0xFF34C77B), orange = Color(0xFFF2B33D),
            red = Color(0xFFEF5A5A), yellow = Color(0xFFE4C84A), ink = Color(0xFFF7F9FC), hair = Color.White, onAccent = Color.White,
            overlay = Color(0xF00B0F17), veil = Color(0xE60B0F17), railTop = Color(0xFF0B0F17), railFoot = Color(0xFF0B0F17),
            stageTop = Color(0xFF1C2433), stageFoot = Color(0xFF0B0F17),
            thin = true, corner = 16.dp, cornerSmall = 16.dp, hueFollows = true,
        )
        val MINIMAL_LIGHT = Palette(
            "mlight", "Светлая",
            bg = Color(0xFFEFF2F7), bgTop = Color(0xFFEFF2F7), card = Color(0xFFFFFFFF), cardHi = Color(0xFFF4F7FB),
            sheet = Color.White, border = Color(0x00000000), track = Color(0xFFE2E7EF),
            text = Color(0xFF14181F), sub = Color(0xFF5A6575),
            gray = Color(0xFF5A6575), blue = Color(0xFF1A5FBE), green = Color(0xFF0D7539), orange = Color(0xFF9A570C),
            red = Color(0xFFD03333), yellow = Color(0xFF8A6E12), ink = Color(0xFF14181F), hair = Color(0xFF14181F), onAccent = Color.White,
            overlay = Color(0xF7EFF2F7), veil = Color(0xEEEFF2F7), railTop = Color(0xFFEFF2F7), railFoot = Color(0xFFEFF2F7),
            stageTop = Color(0xFF1C2433), stageFoot = Color(0xFF0B0F17),
            thin = true, corner = 16.dp, cornerSmall = 16.dp, hueFollows = true,
        )












        // EXPERIMENTAL (0.57-ui.1): only the two minimal palettes are offered
        val all = listOf(MINIMAL_DARK, MINIMAL_LIGHT)

        fun byId(id: String?): Palette = all.firstOrNull { it.id == id } ?: MINIMAL_DARK
    }
}

/**
 * The background of the whole window for this palette. Неон and Светлая: the plain vertical gradient. Студия and Полночь: a few
 * gradients drawn once, per size, into one bitmap the size of the screen, then only copied: no blur, nothing per frame.
 * [flat] (the Low tier): one colour.
 */
fun Modifier.themeBackdrop(p: Palette, flat: Boolean, glass: Boolean = false): Modifier = when {
    // EXPERIMENTAL (0.57-ui.5): the glass look needs something coloured behind it: soft light spots, drawn once per size
    glass -> drawWithCache {
        val image = renderGlassBackdrop(p, size, this)
        onDrawBehind { drawImage(image) }
    }
    // one column of the gradient, stretched sideways: a gradient worked out per pixel for the whole window on every frame was
    // the costliest thing on a screen with nothing else to draw (1920x1080 on a software GPU: 36 ms a frame against 20)
    p.backdrop == Palette.Backdrop.PLAIN -> drawWithCache {
        val h = size.height.toInt().coerceAtLeast(1)
        val w = size.width.toInt().coerceAtLeast(1)
        val strip = ImageBitmap(1, h)
        CanvasDrawScope().draw(this, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(strip), Size(1f, h.toFloat())) {
            drawRect(Brush.verticalGradient(listOf(p.bgTop, p.bg), 0f, h.toFloat()))
        }
        onDrawBehind {
            drawImage(strip, dstSize = androidx.compose.ui.unit.IntSize(w, h), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
        }
    }
    else -> background(p.bg)
}

private fun renderGlassBackdrop(p: Palette, size: Size, density: Density): ImageBitmap {
    val w = size.width.toInt().coerceAtLeast(1)
    val h = size.height.toInt().coerceAtLeast(1)
    val image = ImageBitmap(w, h)
    val dark = p.hair == Color.White
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), Size(w.toFloat(), h.toFloat())) {
        drawRect(Brush.verticalGradient(listOf(p.bgTop, p.bg)))
        val big = maxOf(w, h).toFloat()
        val a = if (dark) 0.10f else 0.14f
        fun spot(c: Color, x: Float, y: Float, r: Float) =
            drawRect(Brush.radialGradient(listOf(c.copy(alpha = a), Color.Transparent), Offset(w * x, h * y), big * r))
    }
    return image
}


/** A corner cut at an angle: two opposite corners deep, the other two barely, as the menus of a street-racing game. */
fun chamferShape(size: Dp): androidx.compose.ui.graphics.Shape {
    val deep = minOf(size, 16.dp)
    val slight = deep * 0.3f
    return androidx.compose.foundation.shape.CutCornerShape(topStart = slight, topEnd = deep, bottomEnd = slight, bottomStart = deep)
}

/** Round corners smaller than this stay round in the racing theme: dots, bars and tracks are no panels. */
private val CHAMFER_FROM = 6.dp

/**
 * Shadows foundation's in this package, so a panel or a button anywhere takes the theme's corners by a removed import
 * line. Outside the racing theme it is foundation's own. Never in a top-level val: that would keep the first theme's shape.
 */
fun RoundedCornerShape(size: Dp): androidx.compose.ui.graphics.Shape = when {
    size < CHAMFER_FROM -> androidx.compose.foundation.shape.RoundedCornerShape(size)
    C.palette.race -> chamferShape(size)
    else -> androidx.compose.foundation.shape.RoundedCornerShape(C.palette.cornerCap?.let { minOf(size, it) } ?: size)
}

/** Where a slanted menu item sits: on a bar it leans both ways, in a side rail its edge against the screen is straight. */
enum class SlantSide { BAR, LEFT, RIGHT }

/** A menu item on the slant, in px of [lean]: on a bar its top edge moved right and its foot left; beside the screen's edge only the inner edge leans. */
fun slantShape(lean: Dp, side: SlantSide = SlantSide.BAR): androidx.compose.ui.graphics.Shape = androidx.compose.foundation.shape.GenericShape { size, _ ->
    val d = (lean.value * 2f).coerceAtMost(size.width / 4f)
    val top = slantSpan(side, size.width, d, 0f)
    val foot = slantSpan(side, size.width, d, 1f)
    moveTo(top.first, 0f); lineTo(top.second, 0f); lineTo(foot.second, size.height); lineTo(foot.first, size.height); close()
}

/** From where to where a slanted item of width [w] reaches at height [y], 0 at its top and 1 at its foot, [d] being its whole lean. */
fun slantSpan(side: SlantSide, w: Float, d: Float, y: Float): Pair<Float, Float> = when (side) {
    SlantSide.BAR -> d * (1f - y) to w - d * y
    SlantSide.LEFT -> 0f to w - d * y
    SlantSide.RIGHT -> d * y to w
}

/** The heights a slanted item's label takes, as parts of the item: its room is what the shape leaves it over all of them. */
private const val SLANT_LABEL_TOP = 0.55f
private const val SLANT_LABEL_FOOT = 0.85f

/** What the shape takes from a label's room, start and end, in the units of [d]. */
fun slantLabelInsets(side: SlantSide, d: Float): Pair<Float, Float> {
    val top = slantSpan(side, 0f, d, SLANT_LABEL_TOP)
    val foot = slantSpan(side, 0f, d, SLANT_LABEL_FOOT)
    return maxOf(top.first, foot.first) to maxOf(-top.second, -foot.second)
}

/** How far an icon moves from the item's middle to stand in the middle of the shape at its own height, a third of the way down. */
fun slantIconShift(side: SlantSide, d: Float): Float = slantSpan(side, 0f, d, 0.3f).let { (it.first + it.second) / 2f }

/** The menu's own bar, where the theme has one. */
fun Modifier.navBarFill(): Modifier = C.palette.navBar?.let { background(it) } ?: this

/**
 * The theme's static mark on a larger panel, drawn behind its content, once per size: white corner brackets, or a red stripe
 * down its side. Nothing at all in the other themes, and none on what is too small to carry it, chips above all.
 */
fun Modifier.panelMarks(): Modifier {
    val mark = C.palette.panelMark
    if (mark == Palette.PanelMark.NONE) return this
    return drawWithCache {
        val big = size.minDimension >= PANEL_MARK_FROM.toPx()
        val len = 12.dp.toPx()
        val w = 1.5.dp.toPx()
        val inset = 4.dp.toPx()
        val stripe = 3.dp.toPx()
        onDrawBehind {
            if (big && mark == Palette.PanelMark.STRIPE) drawRect(Color(0xFFC8141E), Offset.Zero, Size(stripe, size.height))
            if (big && mark == Palette.PanelMark.CORNERS) for (right in listOf(false, true)) for (foot in listOf(false, true)) {
                val x = if (right) size.width - inset else inset
                val y = if (foot) size.height - inset else inset
                val dx = if (right) -len else len
                val dy = if (foot) -len else len
                drawLine(Color.White, Offset(x, y), Offset(x + dx, y), w)
                drawLine(Color.White, Offset(x, y), Offset(x, y + dy), w)
            }
        }
    }
}

private val PANEL_MARK_FROM = 72.dp

fun RoundedCornerShape(topStart: Dp = 0.dp, topEnd: Dp = 0.dp, bottomEnd: Dp = 0.dp, bottomStart: Dp = 0.dp): androidx.compose.ui.graphics.Shape =
    androidx.compose.foundation.shape.RoundedCornerShape(topStart, topEnd, bottomEnd, bottomStart)

/** Soft light behind the active item, where the theme has it: drawn once for its size, only while it is the active one. */
fun Modifier.activeGlow(): Modifier {
    val g = C.palette.activeGlow
    if (g == null || C.flat) return this
    return drawWithCache {
        val b = Brush.radialGradient(listOf(g.copy(alpha = 0.42f), g.copy(alpha = 0.12f), Color.Transparent), Offset(size.width / 2, size.height / 2), size.maxDimension * 0.7f)
        onDrawBehind { drawRect(b) }
    }
}

/** A soft rim round a shape, where there's room outside it: no blur, a few faint outlines growing outwards. Off on the Low tier. */
private fun Modifier.softRim(color: Color, reach: Dp, strength: Float, down: Dp, corner: Dp): Modifier = drawWithCache {
    val px = reach.toPx()
    val fall = down.toPx()
    val r = corner.toPx()
    val steps = 4
    val tint = color.copy(alpha = strength)
    onDrawBehind {
        for (i in 1..steps) {
            val o = px * i / steps
            drawRoundRect(
                tint, Offset(-o, -o + fall), Size(size.width + o * 2, size.height + o * 2),
                androidx.compose.ui.geometry.CornerRadius(r + o),
            )
        }
    }
}

/** The theme's shadow round a panel, put before its clip. */
fun Modifier.panelShadow(): Modifier {
    val p = C.palette
    val c = p.panelShadow
    if (c == null || C.flat) return this
    return softRim(c, 6.dp, 0.022f, 2.dp, if (C.smallCorners) p.cornerSmall else p.corner)
}

/** The soft light round a solid active item (the white disk of Нуар), put before its clip. */
fun Modifier.activeHalo(corner: Dp): Modifier {
    val p = C.palette
    val g = p.activeGlow
    if (g == null || p.activeFill == null || C.flat) return this
    return softRim(g, 7.dp, 0.07f, 0.dp, corner)
}

/**
 * The ends of a scrolling rail fade out into whatever is behind it: for a backdrop no fade colour can match. Draws in a layer
 * of the rail's own size, only for these themes, and only when something is scrolled past that end.
 */
fun Modifier.fadeEnds(top: Boolean, bottom: Boolean, topPx: Float, bottomPx: Float): Modifier =
    graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        if (top) drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), 0f, topPx), size = Size(size.width, topPx), blendMode = androidx.compose.ui.graphics.BlendMode.DstOut)
        if (bottom) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), size.height - bottomPx, size.height), Offset(0f, size.height - bottomPx), Size(size.width, bottomPx), blendMode = androidx.compose.ui.graphics.BlendMode.DstOut)
    }

/**
 * Chrome that changes a few times a second at most, in a texture of its own: the frames of a needle elsewhere copy it instead of
 * drawing every icon and text of it again. Not where the theme draws outside its bounds (a soft shadow or halo): a texture would cut that.
 */
fun Modifier.chromeLayer(): Modifier {
    val p = C.palette
    return if (p.panelShadow != null || p.activeGlow != null) this
    else graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
}

/** What the theme depends on from the tier and the screen, kept in [C] for the plain reads there. */
@androidx.compose.runtime.Composable
fun ThemeSizes() {
    val tier by com.o2z.subidash.light.data.DeviceTier.current.collectAsStateWithLifecycle()
    val small = LocalCar.current.small
    // read here, in the composition: a read inside the effect would not bring it back on a change
    val low = tier == com.o2z.subidash.light.data.Tier.LOW
    androidx.compose.runtime.SideEffect {
        C.flat = low
        C.smallCorners = small
    }
}

/** What the screens keep only to be quicker next time: gone when the app leaves the screen or memory runs short. */
fun trimUiCaches() {
    AppIcons.cache.evictAll()
}

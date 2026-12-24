package com.o2z.subidash.light.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The colour tokens of the alternate dark theme (the SubieScope reference look, a dark automotive
 * telemetry palette). Every shade the theme uses comes from here: no hex values in the screens.
 * The app-wide [com.o2z.subidash.light.ui.Palette.TESTUI] maps the same values onto the palette
 * slots the rest of the app reads, so both ways of drawing stay in step.
 */
object SubieColors {
    /** The main background of the screens. */
    val Background = Color(0xFF080B10)

    /** The fill of the standard cards and panels. */
    val SurfaceCard = Color(0xFF141820)

    /** Raised buttons and chips (Record, 1x). */
    val SurfaceCardElevated = Color(0xFF191E28)

    /** Secondary buttons (Skip step, Replay log, Run again). */
    val SurfaceButtonSecondary = Color(0xFF1D232E)

    /** The bottom / side navigation bar. */
    val SurfaceNavBar = Color(0xFF0E1219)

    /** Thin outlines of cards, buttons and chips. */
    val BorderSubtle = Color(0xFF242B37)

    /** The main accent: gauge arcs, graphs, active tabs. */
    val AccentBlue = Color(0xFF5B9BFF)

    /** Primary CTA buttons (Record, Done). */
    val AccentBlueBright = Color(0xFF4D8DF6)

    /** The fill behind an active icon or segment. */
    val AccentBlueDark = Color(0xFF1E3252)

    /** The empty track of progress bars and scales. */
    val AccentBlueTrack = Color(0xFF222A38)

    /** The «in range» status, successful checks, «Good pull». */
    val AccentGreen = Color(0xFF34D399)

    /** The fill behind green banners and icons. */
    val AccentGreenDark = Color(0xFF112B22)

    /** The recording dot (REC). */
    val AccentRed = Color(0xFFEF4444)

    /** Error text / «Stop...» / «Retry this pull». */
    val AccentRedSoft = Color(0xFFF87171)

    /** The fill behind red error banners and icons. */
    val AccentRedBg = Color(0xFF281316)

    /** The outline of the red error banner. */
    val AccentRedBorder = Color(0xFF5C2228)

    /** The second graph (Torque) and warnings. */
    val AccentAmber = Color(0xFFF59E0B)

    /** The yellow tick marks on gauges, torque peaks. */
    val AccentAmberLight = Color(0xFFFBBF24)

    /** The fill behind the yellow «!» icon. */
    val AccentAmberBg = Color(0xFF2B1D0E)

    /** The main text and the big numbers. */
    val TextPrimary = Color(0xFFF3F4F6)

    /** Card titles and unit captions. */
    val TextSecondary = Color(0xFF9CA3AF)

    /** Min/max captions, inactive checkboxes. */
    val TextMuted = Color(0xFF6B7280)

    /** Text on the blue buttons, the graph cursor. */
    val White = Color(0xFFFFFFFF)
}

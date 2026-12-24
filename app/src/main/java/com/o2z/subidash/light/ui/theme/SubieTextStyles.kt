package com.o2z.subidash.light.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The type scale of the TestUI theme (the SubieScope reference look). Sizes, weights and letter
 * spacing follow the design tokens exactly; the colours are baked in, so a caller picks a style and
 * goes. Identifiers and CSV lines are set in [SubieTextStyles.Mono].
 */
object SubieTextStyles {
    /** The title of a screen. */
    val ScreenTitle = TextStyle(
        fontSize = 22.sp, fontWeight = FontWeight.Bold, color = SubieColors.TextPrimary,
        letterSpacing = (-0.3).sp,
    )

    /** A hero headline, e.g. «FULL-THROTTLE PULL». */
    val HeroTitle = TextStyle(
        fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, color = SubieColors.TextPrimary,
        letterSpacing = 0.2.sp, lineHeight = 30.sp,
    )

    /** The title of a card. */
    val CardTitle = TextStyle(
        fontSize = 12.sp, fontWeight = FontWeight.Medium, color = SubieColors.TextSecondary,
        lineHeight = 15.sp,
    )

    /** A big metric number. */
    val MetricBig = TextStyle(
        fontSize = 27.sp, fontWeight = FontWeight.Bold, color = SubieColors.TextPrimary,
        letterSpacing = (-0.5).sp,
    )

    /** A medium metric number. */
    val MetricMedium = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = SubieColors.TextPrimary)

    /** The unit beside a number: align it to the bottom of the digits with 2–4 dp to spare below. */
    val MetricUnit = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, color = SubieColors.TextSecondary)

    /** The main body text. */
    val Body = TextStyle(
        fontSize = 14.sp, fontWeight = FontWeight.Normal, color = SubieColors.TextPrimary,
        lineHeight = 20.sp,
    )

    /** The secondary body text. */
    val BodySecondary = TextStyle(
        fontSize = 13.sp, fontWeight = FontWeight.Normal, color = SubieColors.TextSecondary,
        lineHeight = 18.sp,
    )

    /** The smallest captions. */
    val Caption = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Normal, color = SubieColors.TextMuted)

    /** The green status line. */
    val StatusGreen = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = SubieColors.AccentGreen)

    /** What a button says. */
    val ButtonLabel = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SubieColors.TextPrimary)

    /** Identifiers and CSV lines. */
    val Mono = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, color = SubieColors.TextSecondary, fontFamily = FontFamily.Monospace)

    /** A caption over a graph's min and max. */
    val GraphLabel = TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Normal, color = SubieColors.TextMuted)
}

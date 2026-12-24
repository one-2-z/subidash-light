package com.o2z.subidash.light.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The shapes and the spacing grid of the TestUI theme (the SubieScope reference look). Every
 * corner and inset a TestUI screen lays out comes from here, so the cards, banners and gauges keep
 * one rhythm. Values: cards and secondary buttons 14 dp, chips and banners 12 dp, pills 20 dp,
 * the large tablet panels 16 dp.
 */
object SubieShapes {
    /** A card, a panel or a secondary button. */
    val Card: Dp = 14.dp

    /** A chip, a banner, a small segment. */
    val Chip: Dp = 12.dp

    /** A pill (Record, the speed chip). */
    val Pill: Dp = 20.dp

    /** A large panel on a tablet. */
    val PanelLarge: Dp = 16.dp

    /** A tiny custom checkbox. */
    val Checkbox: Dp = 4.dp

    /** The graph's Values | Graphs segment switch. */
    val Segment: Dp = 10.dp

    fun card(): Shape = RoundedCornerShape(Card)
    fun chip(): Shape = RoundedCornerShape(Chip)
    fun pill(): Shape = RoundedCornerShape(Pill)
    fun panelLarge(): Shape = RoundedCornerShape(PanelLarge)
    fun checkbox(): Shape = RoundedCornerShape(Checkbox)
    fun segment(): Shape = RoundedCornerShape(Segment)
}

/** The spacing grid of the TestUI theme: the paddings and the gaps the screens are laid out with. */
object SubieSpacing {
    /** A card's inner padding. */
    val CardPaddingHorizontal: Dp = 14.dp
    val CardPaddingVertical: Dp = 12.dp

    /** A compact card's inner padding. */
    val CardPaddingCompact: Dp = 12.dp

    /** The screen's horizontal padding. */
    val ScreenPaddingHorizontal: Dp = 16.dp

    /** The gap between the cards of a grid (12 dp on a tablet). */
    val GridGap: Dp = 10.dp
    val GridGapTablet: Dp = 12.dp

    /** The vertical gap between sections: keep it inside [Min]/[Max]. */
    val SectionGapMin: Dp = 12.dp
    val SectionGapMax: Dp = 18.dp
    val SectionGap: Dp = 14.dp

    /** From a title to what follows it. */
    val TitleGap: Dp = 6.dp

    /** From a value to its footer line. */
    val FooterGap: Dp = 4.dp

    /** The height of the primary and secondary buttons. */
    val PrimaryButtonHeight: Dp = 52.dp
    val SecondaryButtonHeight: Dp = 50.dp

    /** The width of the side rail on a wide screen. */
    val SideRailWidth: Dp = 64.dp
}

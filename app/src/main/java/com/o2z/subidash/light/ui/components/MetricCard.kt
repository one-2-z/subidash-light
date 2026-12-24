package com.o2z.subidash.light.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.o2z.subidash.light.ui.theme.SubieColors
import com.o2z.subidash.light.ui.theme.SubieShapes
import com.o2z.subidash.light.ui.theme.SubieSpacing
import com.o2z.subidash.light.ui.theme.SubieTextStyles

/**
 * A standard TestUI metric card (the SubieScope reference): a title over either a big number with
 * its unit or a custom [content] block, and an optional footer line. Long titles shrink to one line,
 * so a narrow cell never pushes the grid wider (see the Manifold Relative Pressure card).
 *
 * [footerColor] defaults to the green of a passing status; pass [SubieColors.AccentRedSoft] or
 * [SubieColors.AccentAmberLight] for a failing or a warning one.
 */
@Composable
fun MetricCard(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    unit: String,
    footer: String? = null,
    footerColor: androidx.compose.ui.graphics.Color = SubieColors.AccentGreen,
    content: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier
            .clip(SubieShapes.card())
            .background(SubieColors.SurfaceCard)
            .padding(horizontal = SubieSpacing.CardPaddingHorizontal, vertical = SubieSpacing.CardPaddingVertical),
    ) {
        Text(
            title,
            style = SubieTextStyles.CardTitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(SubieSpacing.TitleGap))
        if (content != null) content()
        else Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = SubieTextStyles.MetricBig)
            Spacer(Modifier.width(2.dp))
            Text(
                unit,
                style = SubieTextStyles.MetricUnit,
                modifier = Modifier.padding(bottom = 3.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (footer != null) {
            Spacer(Modifier.height(SubieSpacing.FooterGap))
            Text(
                footer,
                style = SubieTextStyles.StatusGreen.copy(color = footerColor),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Preview(name = "MetricCard", showBackground = true, backgroundColor = 0xFF080B10, widthDp = 160)
@Composable
private fun PreviewMetricCard() {
    Column(
        Modifier.background(SubieColors.Background).padding(SubieSpacing.ScreenPaddingHorizontal),
        verticalArrangement = Arrangement.spacedBy(SubieSpacing.GridGap),
    ) {
        MetricCard(title = "WHEEL POWER", value = "247", unit = "PS", footer = "+8 PS vs last pull")
        MetricCard(title = "AIR / FUEL", value = "12.8", unit = "AFR", footerColor = SubieColors.AccentAmberLight, footer = "Watch on the next pull")
        MetricCard(title = "OIL PRESSURE", value = "4.2", unit = "bar", footer = "in range")
    }
}

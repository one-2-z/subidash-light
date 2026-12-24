package com.o2z.subidash.light.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.ui.theme.SubieColors
import com.o2z.subidash.light.ui.theme.SubieShapes
import com.o2z.subidash.light.ui.theme.SubieSpacing
import com.o2z.subidash.light.ui.theme.SubieTextStyles

/** What a [StatusBanner] tells the driver: an error to fix, a pass, or a warning to watch. */
enum class SubieStatus { ERROR, SUCCESS, WARNING }

/**
 * The status banners of the TestUI theme (the SubieScope reference): an error one in dark red with
 * a 36 dp square icon stroked soft red, a success one in dark green, a warning one with the round
 * yellow «!» badge. Tapping the whole banner is optional ([onClick]).
 */
@Composable
fun StatusBanner(
    kind: SubieStatus,
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val (bg, edge, titleColor) = when (kind) {
        SubieStatus.ERROR -> Triple(SubieColors.AccentRedBg, SubieColors.AccentRedBorder, SubieColors.AccentRedSoft)
        SubieStatus.SUCCESS -> Triple(SubieColors.AccentGreenDark, Color.Transparent, SubieColors.AccentGreen)
        SubieStatus.WARNING -> Triple(SubieColors.AccentAmberBg, Color.Transparent, SubieColors.AccentAmberLight)
    }
    val shape = SubieShapes.chip()
    Row(
        modifier
            .defaultMinSize(minHeight = 44.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, edge, shape)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (kind) {
            SubieStatus.ERROR -> Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(SubieColors.AccentRedSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Close, contentDescription = "Error",
                    tint = SubieColors.AccentRedBg, modifier = Modifier.size(22.dp),
                )
            }
            SubieStatus.SUCCESS -> Icon(
                Icons.Rounded.CheckCircle, contentDescription = "Passed",
                tint = SubieColors.AccentGreen, modifier = Modifier.size(20.dp),
            )
            SubieStatus.WARNING -> StatusBadge(SubieColors.AccentAmberBg, SubieColors.AccentAmberLight, "!")
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = SubieTextStyles.ButtonLabel.copy(color = titleColor), maxLines = 1)
            if (message != null) {
                Spacer(Modifier.size(2.dp))
                Text(message, style = SubieTextStyles.BodySecondary)
            }
        }
    }
}

/** The round 20 dp badge: [bg] behind a yellow (or any) [mark]. */
@Composable
fun StatusBadge(bg: Color, mark: Color, symbol: String, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Box(
        modifier.size(size).clip(CircleShape).background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, style = SubieTextStyles.ButtonLabel.copy(fontSize = 11.sp, color = mark))
    }
}

/** The little round status dot (a connection's «linked» green, a fault's red). */
@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(modifier.size(size).clip(CircleShape).background(color))
}

@Preview(name = "Banners", showBackground = true, backgroundColor = 0xFF080B10, widthDp = 340, heightDp = 250)
@Composable
private fun PreviewStatusBanner() {
    Column(
        Modifier.padding(SubieSpacing.ScreenPaddingHorizontal),
        androidx.compose.foundation.layout.Arrangement.spacedBy(SubieSpacing.GridGap),
    ) {
        StatusBanner(SubieStatus.ERROR, "Misfire detected", message = "Cylinder 3: 14 events this pull. Stop the pull and retry it.")
        StatusBanner(SubieStatus.SUCCESS, "Good pull", message = "The run held the boost and the knock stayed at 0.0 dB.")
        StatusBanner(SubieStatus.WARNING, "Fuel pressure near the limit", message = "3.6 bar at the top of the pull.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(SubieColors.AccentGreen)
            Spacer(Modifier.width(8.dp))
            Text("Linked · 30 Hz", style = SubieTextStyles.Caption)
        }
    }
}

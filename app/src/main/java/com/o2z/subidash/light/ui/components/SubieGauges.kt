package com.o2z.subidash.light.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.o2z.subidash.light.ui.theme.SubieColors
import com.o2z.subidash.light.ui.theme.SubieSpacing
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The circular gauge of the TestUI theme (the SubieScope reference), drawn on a Canvas: a 250° arc
 * from 145°, round caps, a yellow tick mark near the top of the scale, and whatever the caller
 * places in the middle — usually a big number and its unit (24–38 sp Bold + unit, bottom-aligned).
 * Also the compact variant: 46 dp with a 5 dp stroke and no tick.
 *
 * [fraction] is clamped to 0..1, so a live value out of scale draws a full (or empty) arc, never a crash.
 */
@Composable
fun SubieArcGauge(
    modifier: Modifier = Modifier,
    fraction: Float,
    strokeWidth: Dp = 11.dp,
    trackColor: Color = SubieColors.AccentBlueTrack,
    activeColor: Color = SubieColors.AccentBlue,
    showYellowTick: Boolean = true,
    content: @Composable () -> Unit = {},
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = strokeWidth.toPx()
            val inset = stroke / 2f + 4.dp.toPx()
            val radius = min(size.width, size.height) / 2f - inset
            if (radius <= 0f) return@Canvas
            val topLeft = Offset(size.width / 2f - radius, size.height / 2f - radius)
            val arcSize = Size(radius * 2f, radius * 2f)
            drawArc(
                trackColor, SUBIE_ARC_START, SUBIE_ARC_SWEEP, false,
                topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
            )
            val clamped = fraction.coerceIn(0f, 1f)
            if (clamped > 0f) drawArc(
                activeColor, SUBIE_ARC_START, SUBIE_ARC_SWEEP * clamped, false,
                topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
            )
            if (showYellowTick) {
                val angle = (SUBIE_ARC_START + SUBIE_ARC_SWEEP * SUBIE_ARC_TICK_FRACTION) * PI / 180f
                val tickRadius = radius + stroke / 2f + 2.dp.toPx()
                val tick = Offset(
                    size.width / 2f + cos(angle).toFloat() * tickRadius,
                    size.height / 2f + sin(angle).toFloat() * tickRadius,
                )
                drawCircle(SubieColors.AccentAmberLight, 3.dp.toPx(), tick)
            }
        }
        content()
    }
}

/** The arc's geometry: starts at 145° (left, below the middle) and runs 250° clockwise. */
const val SUBIE_ARC_START = 145f
const val SUBIE_ARC_SWEEP = 250f

/** The yellow tick sits at 88 % of the arc: just before the red line of the scale. */
const val SUBIE_ARC_TICK_FRACTION = 0.88f

/**
 * The linear indicator with an optional marker (the SubieScope reference): a 4 dp track rounded to
 * 2 dp in a 14 dp row, filled by [fraction], and a vertical yellow tick at [markerFraction]
 * (12 dp tall, centred on the track). Both fractions are clamped; the null marker draws nothing.
 */
@Composable
fun MiniBarIndicator(
    modifier: Modifier = Modifier,
    fraction: Float,
    barColor: Color = SubieColors.AccentBlue,
    markerFraction: Float? = null,
    trackColor: Color = SubieColors.AccentBlueTrack,
) {
    Box(modifier.then(Modifier.height(14.dp)), contentAlignment = Alignment.CenterStart) {
        Canvas(Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val trackHeight = 4.dp.toPx()
            val round = CornerRadius(2.dp.toPx())
            drawRoundRect(trackColor, Offset(0f, cy - trackHeight / 2f), Size(size.width, trackHeight), round)
            val fill = size.width * fraction.coerceIn(0f, 1f)
            if (fill > 0.5f) drawRoundRect(barColor, Offset(0f, cy - trackHeight / 2f), Size(fill, trackHeight), round)
            markerFraction?.let { marker ->
                val x = size.width * marker.coerceIn(0f, 1f)
                drawLine(
                    SubieColors.AccentAmberLight,
                    Offset(x, cy - 6.dp.toPx()), Offset(x, cy + 6.dp.toPx()),
                    strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Preview(name = "Arc gauges", showBackground = true, backgroundColor = 0xFF080B10, widthDp = 320, heightDp = 190)
@Composable
private fun PreviewSubieGauges() {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxSize().padding(SubieSpacing.ScreenPaddingHorizontal),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(SubieSpacing.GridGap),
    ) {
        SubieArcGauge(Modifier.weight(1f).height(160.dp), fraction = 0.62f) {
            androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.Text("0.94", style = com.o2z.subidash.light.ui.theme.SubieTextStyles.MetricBig)
                androidx.compose.material3.Text("bar boost", style = com.o2z.subidash.light.ui.theme.SubieTextStyles.MetricUnit)
            }
        }
        SubieArcGauge(Modifier.weight(1f).height(160.dp), fraction = 0.78f, activeColor = SubieColors.AccentAmberLight) {
            androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.Text("92", style = com.o2z.subidash.light.ui.theme.SubieTextStyles.MetricBig)
                androidx.compose.material3.Text("°C oil", style = com.o2z.subidash.light.ui.theme.SubieTextStyles.MetricUnit)
            }
        }
        SubieArcGauge(Modifier.height(46.dp).width(46.dp), fraction = 0.41f, strokeWidth = 5.dp, showYellowTick = false)
    }
}

package com.o2z.subidash.light.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.ui.theme.SubieColors
import com.o2z.subidash.light.ui.theme.SubieShapes
import com.o2z.subidash.light.ui.theme.SubieSpacing
import com.o2z.subidash.light.ui.theme.SubieTextStyles

/**
 * The TestUI sparkline (the SubieScope reference), drawn on a Canvas: the series normalised to its
 * own min..max with 8 % of breathing room top and bottom, a 2 dp line with round caps and joins, and
 * an optional fill under it fading from 28 % of the line colour to nothing. [stepStyle] draws the
 * stepped (sampled) form — horizontal and vertical segments through the middle of each X step;
 * [cursorFraction] puts the white 1.5 dp replay cursor on the chart.
 *
 * Empty-safe: fewer than two samples draw nothing instead of dividing by zero.
 */
@Composable
fun SparklineGraph(
    modifier: Modifier = Modifier,
    data: List<Float>,
    lineColor: Color,
    stepStyle: Boolean = true,
    fillArea: Boolean = true,
    cursorFraction: Float? = null,
) {
    Canvas(modifier) {
        val n = data.size
        if (n < 2) return@Canvas
        val lo = data.min()
        val hi = data.max()
        val vPad = size.height * 0.08f
        val span = hi - lo
        fun yOf(v: Float): Float {
            val t = if (span <= 1e-6f) 0.5f else (v - lo) / span
            return vPad + (1f - t) * (size.height - vPad * 2f)
        }
        fun xOf(i: Int): Float = size.width * i / (n - 1)
        val line = Path()
        if (stepStyle) {
            line.moveTo(0f, yOf(data[0]))
            for (i in 1 until n) {
                val mid = (xOf(i - 1) + xOf(i)) / 2f
                line.lineTo(mid, yOf(data[i - 1]))
                line.lineTo(mid, yOf(data[i]))
            }
            line.lineTo(size.width, yOf(data[n - 1]))
        } else {
            line.moveTo(xOf(0), yOf(data[0]))
            for (i in 1 until n) line.lineTo(xOf(i), yOf(data[i]))
        }
        if (fillArea) {
            val area = Path().apply {
                addPath(line)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(
                area,
                Brush.verticalGradient(
                    listOf(lineColor.copy(alpha = 0.28f), lineColor.copy(alpha = 0f)),
                    startY = 0f, endY = size.height,
                ),
            )
        }
        drawPath(line, lineColor, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        cursorFraction?.let { at ->
            val x = size.width * at.coerceIn(0f, 1f)
            drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5.dp.toPx())
        }
    }
}

/**
 * The virtual dyno chart (the SubieScope reference): wheel power in PS on the blue curve, torque in
 * Nm on the yellow one, each on its own scale over the same baseline; a grid of four lines at
 * 300 / 200 / 100 / 0 PS; rpm along the bottom; the dashed white cursor at [cursorFraction] of the
 * width (the reference puts it on 4511 rpm); and a ring on each curve's peak — a 5 dp dot filled
 * with the card colour and stroked in the curve's own colour.
 *
 * The samples run evenly from 0 to [rpmMax] rpm. Empty-safe: fewer than two samples still draw the
 * grid, just no curves and no peaks.
 */
@Composable
fun VirtualDynoChart(
    modifier: Modifier = Modifier,
    power: List<Float>,
    torque: List<Float>,
    rpmMax: Float = 6500f,
    cursorFraction: Float? = 0.43f,
    powerColor: Color = SubieColors.AccentBlue,
    torqueColor: Color = SubieColors.AccentAmberLight,
) {
    Canvas(modifier) {
        val left = 32.dp.toPx()
        val bottom = size.height - 22.dp.toPx()
        val top = 12.dp.toPx()
        val plotWidth = size.width - left
        if (plotWidth <= 0f || bottom - top <= 0f) return@Canvas
        val plotHeight = bottom - top

        // the scales: PS stops at a round 50 with headroom over its peak; torque gets its own
        fun ceiling50(v: Float) = (v / 50f + 0.999f).toInt() * 50f
        val psTop = ceiling50(maxOf(300f, (power.maxOrNull() ?: 300f) * 1.15f))
        val nmTop = ceiling50(maxOf(100f, (torque.maxOrNull() ?: 100f) * 1.15f))
        fun yPs(v: Float) = bottom - (v / psTop) * plotHeight
        fun yNm(v: Float) = bottom - (v / nmTop) * plotHeight
        fun xRpm(rpm: Float) = left + (rpm / rpmMax) * plotWidth

        for (v in listOf(300f, 200f, 100f, 0f)) {
            val y = yPs(v).coerceIn(top, bottom)
            drawLine(SubieColors.BorderSubtle, Offset(left, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        }

        val label = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 9.sp.toPx()
            color = SubieColors.TextMuted.toArgb()
        }
        val text = drawContext.canvas.nativeCanvas
        for (v in listOf(300, 200, 100, 0)) {
            val y = yPs(v.toFloat()).coerceIn(top, bottom)
            text.drawText(v.toString(), 4.dp.toPx(), y + label.textSize * 0.35f, label)
        }
        var rpm = 0f
        while (rpm <= rpmMax + 1f) {
            val s = rpm.toInt().toString()
            val x = xRpm(rpm)
            text.drawText(s, x - label.measureText(s) / 2f, size.height - 6.dp.toPx(), label)
            rpm += 2000f
        }

        if (power.size >= 2) {
            val np = power.size
            val line = Path()
            line.moveTo(xRpm(0f), yPs(power[0]))
            for (i in 1 until np) line.lineTo(xRpm(rpmMax * i / (np - 1f)), yPs(power[i]))
            drawPath(line, powerColor, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            val peak = power.indices.maxBy { power[it] }
            drawPeakRing(xRpm(rpmMax * peak / (np - 1f)), yPs(power[peak]), powerColor)
        }
        if (torque.size >= 2) {
            val nt = torque.size
            val line = Path()
            line.moveTo(xRpm(0f), yNm(torque[0]))
            for (i in 1 until nt) line.lineTo(xRpm(rpmMax * i / (nt - 1f)), yNm(torque[i]))
            drawPath(line, torqueColor, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            val peak = torque.indices.maxBy { torque[it] }
            drawPeakRing(xRpm(rpmMax * peak / (nt - 1f)), yNm(torque[peak]), torqueColor)
        }
        cursorFraction?.let { at ->
            val x = left + plotWidth * at.coerceIn(0f, 1f)
            drawLine(
                SubieColors.White, Offset(x, top), Offset(x, bottom),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f),
            )
        }
    }
}

/** The peak marker: a 5 dp dot filled with the card colour, stroked in the curve's own colour. */
private fun DrawScope.drawPeakRing(x: Float, y: Float, color: Color) {
    drawCircle(SubieColors.SurfaceCard, radius = 5.dp.toPx(), center = Offset(x, y))
    drawCircle(color, radius = 5.dp.toPx(), center = Offset(x, y), style = Stroke(2.2.dp.toPx()))
}

@Preview(name = "Charts", showBackground = true, backgroundColor = 0xFF080B10, widthDp = 340, heightDp = 300)
@Composable
private fun PreviewSubieCharts() {
    val ignition = listOf(8f, 9f, 10f, 11f, 12f, 11f, 10f, 9f, 12f, 14f, 15f, 14f)
    Column(
        Modifier.fillMaxWidth().padding(SubieSpacing.ScreenPaddingHorizontal),
        Arrangement.spacedBy(SubieSpacing.SectionGap),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .clip(SubieShapes.card())
                .background(SubieColors.SurfaceCard)
                .padding(horizontal = SubieSpacing.CardPaddingHorizontal, vertical = SubieSpacing.CardPaddingVertical),
        ) {
            Text("IGNITION TOTAL TIMING", style = SubieTextStyles.CardTitle)
            SparklineGraph(
                Modifier.fillMaxWidth().height(72.dp).padding(top = SubieSpacing.TitleGap),
                data = ignition, lineColor = SubieColors.AccentBlue, cursorFraction = 0.35f,
            )
        }
        Column(
            Modifier.fillMaxWidth()
                .clip(SubieShapes.card())
                .background(SubieColors.SurfaceCard)
                .padding(horizontal = SubieSpacing.CardPaddingHorizontal, vertical = SubieSpacing.CardPaddingVertical),
        ) {
            VirtualDynoChart(
                Modifier.fillMaxWidth().height(150.dp),
                power = listOf(12f, 45f, 96f, 148f, 196f, 224f, 241f, 247f, 238f, 216f, 181f, 132f),
                torque = listOf(95f, 172f, 245f, 296f, 322f, 334f, 328f, 312f, 288f, 254f, 214f, 169f),
            )
        }
    }
}

package com.o2z.subidash.light.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.ui.theme.SubieColors
import com.o2z.subidash.light.ui.theme.SubieShapes
import com.o2z.subidash.light.ui.theme.SubieSpacing
import com.o2z.subidash.light.ui.theme.SubieTextStyles

/** One line of the metric grid: what the card shows and what its footer promises. */
data class SubieMetric(
    val title: String,
    val value: String,
    val unit: String,
    val footer: String? = null,
    val footerColor: Color = SubieColors.AccentGreen,
)

/** One compact card with a mini arc inside. */
data class SubieCompactGauge(
    val title: String,
    val value: String,
    val unit: String,
    val fraction: Float,
    val color: Color = SubieColors.AccentBlue,
)

/** One linear-indicator row: a title, a value, the fill and an optional amber marker on the scale. */
data class SubieBarMetric(
    val title: String,
    val value: String,
    val unit: String,
    val fraction: Float,
    val markerFraction: Float? = null,
    val color: Color = SubieColors.AccentBlue,
)

/** The state of the link to the car, as the connection pill shows it. */
data class SubieConnection(
    val name: String,
    val id: String,
    val pollRate: String,
    val linked: Boolean = true,
)

/**
 * The TestUI dashboard (the SubieScope reference, section «Дашборд»): the DASHBOARD header with the
 * add action and the record pill; the connection strip with the green dot, the car, its monospace
 * CAN id and the poll rate; two big arc gauges; the metric grid (three columns from 840 dp, as the
 * side rail appears); the wide ignition-timing sparkline card; the compact mini-arc cards; the
 * linear-indicator cards. Every number arrives as state — the components hold nothing hardcoded.
 */
@Composable
fun SubieDashboardScreen(
    title: String,
    connection: SubieConnection,
    gauges: List<SubieGaugeValue>,
    metrics: List<SubieMetric>,
    sparklineTitle: String,
    sparklineData: List<Float>,
    sparklineCursorFraction: Float? = null,
    compactGauges: List<SubieCompactGauge> = emptyList(),
    barMetrics: List<SubieBarMetric> = emptyList(),
    modifier: Modifier = Modifier,
    onRecord: () -> Unit = {},
    recording: Boolean = false,
    onAdd: () -> Unit = {},
    onOpenConnection: () -> Unit = {},
) {
    Column(
        modifier
            .fillMaxSize()
            .background(SubieColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = SubieSpacing.ScreenPaddingHorizontal),
        verticalArrangement = Arrangement.spacedBy(SubieSpacing.SectionGap),
    ) {
        Spacer(Modifier.height(SubieSpacing.SectionGapMin))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title, style = SubieTextStyles.ScreenTitle,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Icon(
                Icons.Rounded.Add, contentDescription = "Add a card",
                tint = SubieColors.TextSecondary,
                modifier = Modifier.size(26.dp).clip(SubieShapes.chip()).clickable(onClick = onAdd).padding(2.dp),
            )
            Spacer(Modifier.width(10.dp))
            RecordPill("Record", onClick = onRecord, recording = recording)
        }
        ConnectionPill(connection, onClick = onOpenConnection)
        gauges.take(2).chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(SubieSpacing.GridGap)) {
                row.forEach { g ->
                    GaugeCard(g, Modifier.weight(1f))
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 840.dp) 3 else 2
            Column(verticalArrangement = Arrangement.spacedBy(SubieSpacing.GridGap)) {
                metrics.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(SubieSpacing.GridGap)) {
                        row.forEach { m -> MetricCard(Modifier.weight(1f), m.title, m.value, m.unit, m.footer, m.footerColor) }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (sparklineData.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(SubieShapes.card())
                    .background(SubieColors.SurfaceCard)
                    .padding(horizontal = SubieSpacing.CardPaddingHorizontal, vertical = SubieSpacing.CardPaddingVertical),
            ) {
                Text(sparklineTitle, style = SubieTextStyles.CardTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                SparklineGraph(
                    Modifier.fillMaxWidth().height(72.dp).padding(top = SubieSpacing.TitleGap),
                    data = sparklineData,
                    lineColor = SubieColors.AccentBlue,
                    cursorFraction = sparklineCursorFraction,
                )
            }
        }
        if (compactGauges.isNotEmpty()) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth >= 840.dp) 4 else 2
                Column(verticalArrangement = Arrangement.spacedBy(SubieSpacing.GridGap)) {
                    compactGauges.chunked(columns).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(SubieSpacing.GridGap)) {
                            row.forEach { g -> CompactGaugeCard(g, Modifier.weight(1f)) }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        if (barMetrics.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(SubieShapes.card())
                    .background(SubieColors.SurfaceCard)
                    .padding(horizontal = SubieSpacing.CardPaddingHorizontal, vertical = SubieSpacing.CardPaddingVertical),
                verticalArrangement = Arrangement.spacedBy(SubieSpacing.GridGap + 2.dp),
            ) {
                barMetrics.forEach { bar ->
                    Column {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(bar.title, style = SubieTextStyles.CardTitle, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.width(8.dp))
                            Text(bar.value, style = SubieTextStyles.MetricMedium)
                            Spacer(Modifier.width(2.dp))
                            Text(bar.unit, style = SubieTextStyles.MetricUnit, modifier = Modifier.padding(bottom = 3.dp))
                        }
                        Spacer(Modifier.height(SubieSpacing.FooterGap))
                        MiniBarIndicator(Modifier.fillMaxWidth(), fraction = bar.fraction, barColor = bar.color, markerFraction = bar.markerFraction)
                    }
                }
            }
        }
        Spacer(Modifier.height(SubieSpacing.SectionGapMin))
    }
}

/** The big gauge's readout: a value and its unit under the card's title. */
data class SubieGaugeValue(
    val title: String,
    val value: String,
    val unit: String,
    val fraction: Float,
    val color: Color = SubieColors.AccentBlue,
)

/** A big arc gauge on its own card: title, the arc with the number and the unit in the middle. */
@Composable
fun GaugeCard(g: SubieGaugeValue, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(SubieShapes.card())
            .background(SubieColors.SurfaceCard)
            .padding(horizontal = SubieSpacing.CardPaddingHorizontal, vertical = SubieSpacing.CardPaddingVertical),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(g.title, style = SubieTextStyles.CardTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        SubieArcGauge(Modifier.fillMaxWidth().height(148.dp).padding(top = SubieSpacing.TitleGap), fraction = g.fraction, activeColor = g.color) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(g.value, style = SubieTextStyles.MetricBig.copy(fontSize = 32.sp))
                Text(g.unit, style = SubieTextStyles.MetricUnit)
            }
        }
    }
}

/** A compact card with a 46 dp mini arc, a 5 dp stroke and no tick, and the readout beside it. */
@Composable
fun CompactGaugeCard(g: SubieCompactGauge, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(SubieShapes.card())
            .background(SubieColors.SurfaceCard)
            .padding(SubieSpacing.CardPaddingCompact),
    ) {
        Text(g.title, style = SubieTextStyles.CardTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(SubieSpacing.TitleGap))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SubieArcGauge(Modifier.size(46.dp), fraction = g.fraction, strokeWidth = 5.dp, showYellowTick = false, activeColor = g.color)
            Spacer(Modifier.width(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(g.value, style = SubieTextStyles.MetricMedium)
                Spacer(Modifier.width(2.dp))
                Text(g.unit, style = SubieTextStyles.MetricUnit, modifier = Modifier.padding(bottom = 2.dp))
            }
        }
    }
}

/** The connection strip: a green dot when linked, the car, its monospace id, the poll rate, an arrow. */
@Composable
fun ConnectionPill(connection: SubieConnection, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    Row(
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp)
            .clip(SubieShapes.card())
            .background(SubieColors.SurfaceCard)
            .clickable(onClick = onClick)
            .padding(horizontal = SubieSpacing.CardPaddingHorizontal, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(if (connection.linked) SubieColors.AccentGreen else SubieColors.AccentRed)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(connection.name, style = SubieTextStyles.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(connection.id, style = SubieTextStyles.Mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(connection.pollRate, style = SubieTextStyles.Caption)
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Rounded.ChevronRight, contentDescription = "Open the connection", tint = SubieColors.TextMuted, modifier = Modifier.size(18.dp))
    }
}

/**
 * The pull wizard's header (the reference's «Wizard / Pull Step» pattern): the small caption over
 * «Step X of Y» on the left, the red Stop action on the right, and the three-segment progress bar
 * under them.
 */
@Composable
fun SubieWizardHeader(
    caption: String,
    step: Int,
    stepsTotal: Int,
    modifier: Modifier = Modifier,
    onStop: () -> Unit = {},
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(SubieSpacing.SectionGapMin)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(caption, style = SubieTextStyles.Caption)
                Text("Step $step of $stepsTotal", style = SubieTextStyles.Body.copy(fontWeight = FontWeight.Bold))
            }
            Text(
                "Stop...", style = SubieTextStyles.Body.copy(color = SubieColors.AccentRedSoft, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.clip(SubieShapes.chip()).clickable(onClick = onStop).padding(6.dp),
            )
        }
        SubieStepProgress(stepsTotal, step)
    }
}

/** The three-segment progress bar: 6 dp apart, 3 dp tall, the passed and the current one in blue. */
@Composable
fun SubieStepProgress(stepsTotal: Int, current: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(stepsTotal.coerceAtLeast(1)) { index ->
            Box(
                Modifier
                    .weight(1f)
                    .height(3.dp)
                    .clip(SubieShapes.checkbox())
                    .background(if (index < current) SubieColors.AccentBlue else SubieColors.AccentBlueTrack),
            )
        }
    }
}

/** The recording row: the red 8 dp dot and the log's file name in monospace. */
@Composable
fun SubieRecordingRow(fileName: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(SubieShapes.chip())
            .background(SubieColors.SurfaceCard)
            .padding(horizontal = SubieSpacing.CardPaddingHorizontal, vertical = SubieSpacing.CardPaddingCompact),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(SubieColors.AccentRed))
        Spacer(Modifier.width(10.dp))
        Text(fileName, style = SubieTextStyles.Mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The dashboard as the reference shows it, on the demo car's numbers, for the previews and the in-app demo. */
@Composable
fun SubieDashboardDemo(modifier: Modifier = Modifier) {
    SubieDashboardScreen(
        title = "DASHBOARD",
        connection = SubieConnection("SUBARU WRX STI '18", "CAN-ID 0x2F1", "30 Hz"),
        gauges = listOf(
            SubieGaugeValue("BOOST", "0.94", "bar", fraction = 0.62f),
            SubieGaugeValue("OIL TEMP", "92", "°C", fraction = 0.55f, color = SubieColors.AccentAmberLight),
        ),
        metrics = listOf(
            SubieMetric("WHEEL POWER", "247", "PS", footer = "+8 PS vs last pull"),
            SubieMetric("AIR / FUEL", "12.8", "AFR"),
            SubieMetric("OIL PRESSURE", "4.2", "bar", footer = "in range"),
            SubieMetric("INTAKE AIR", "31", "°C"),
            SubieMetric("KNOCK", "0.0", "dB", footer = "Good pull"),
            SubieMetric("TURBO DWELL", "84", "%", footer = "watch", footerColor = SubieColors.AccentAmberLight),
        ),
        sparklineTitle = "IGNITION TOTAL TIMING",
        sparklineData = listOf(8f, 9f, 10f, 11f, 12f, 11f, 10f, 9f, 12f, 14f, 15f, 14f),
        sparklineCursorFraction = 0.35f,
        compactGauges = listOf(
            SubieCompactGauge("WGDC", "71", "%", fraction = 0.71f),
            SubieCompactGauge("FUEL P", "3.8", "bar", fraction = 0.54f),
            SubieCompactGauge("MIX", "12.8", "AFR", fraction = 0.48f),
            SubieCompactGauge("VOLT", "13.9", "V", fraction = 0.69f),
        ),
        barMetrics = listOf(
            SubieBarMetric("FUEL LEVEL", "42", "L", fraction = 0.58f),
            SubieBarMetric("TYRE PRESSURE", "2.4", "bar", fraction = 0.72f, markerFraction = 0.55f),
        ),
        modifier = modifier,
    )
}

@Preview(name = "TestUI dashboard", showBackground = true, backgroundColor = 0xFF080B10, widthDp = 380, heightDp = 760)
@Composable
private fun PreviewSubieDashboard() {
    SubieDashboardDemo()
}

@Preview(name = "Pull wizard header", showBackground = true, backgroundColor = 0xFF080B10, widthDp = 360, heightDp = 120)
@Composable
private fun PreviewSubieWizard() {
    Column(
        Modifier.fillMaxWidth().background(SubieColors.Background).padding(SubieSpacing.ScreenPaddingHorizontal),
        Arrangement.spacedBy(SubieSpacing.SectionGap),
    ) {
        SubieWizardHeader("FULL-THROTTLE PULL", step = 2, stepsTotal = 3)
        SubieRecordingRow("log_20261224_1443.csv")
    }
}

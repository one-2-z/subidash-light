package com.o2z.subidash.light.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Music
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.SkipBack
import com.composables.icons.lucide.SkipForward
import com.o2z.subidash.light.data.DistanceUnits
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.ssm.EcuSnapshot

/** EXPERIMENTAL (0.57-ui.6): what a tachometer/speedometer slot shows: the dial itself, or one of these widgets. */
@Composable
fun DialSlot(slot: String, side: String, arc: (@Composable () -> Unit)? = null, dial: @Composable (Modifier, String) -> Unit) {
    val kind = slot.ifEmpty { side }
    when (kind) {
        "player" -> SideMiniPlayer(Modifier.fillMaxSize())
        "navmap" -> NavMapCard("Карта в приборе", Modifier.fillMaxSize())
        "arc" -> if (arc != null) arc() else dial(Modifier.fillMaxSize(), side)
        else -> dial(Modifier.fillMaxSize(), kind)
    }
}

/** EXPERIMENTAL (0.57-ui.8): what a dial slot shows, on a long press; full-width choices, the chosen one lit. */
@Composable
fun DialSlotSheet(which: String, onClose: () -> Unit) {
    val side = if (which == "tach") "Слева" else "Справа"
    var sel by remember { mutableStateOf(Repo.settings.dialSlot(which).ifEmpty { which }) }
    CarSheet(onClose, 420.dp, head = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("$side: что показать", 18.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Chip("Готово", true, onClose)
        }
        Spacer(Modifier.height(10.dp))
    }) {
        listOf("tach" to "Тахометр", "speedo" to "Спидометр", "player" to "Плеер", "navmap" to "Карта", "arc" to "Арка").forEach { (id, label) ->
            Chip(label, sel == id, { Repo.settings.setDialSlot(which, id); sel = id }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
        }
    }
}

/** EXPERIMENTAL (0.57-ui.8): soft edges: the picture fades out into the card at all four sides (alpha ramps, no blur API). */
private fun Modifier.feathered(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val ramp = arrayOf(0f to Color.Transparent, 0.12f to Color.Black, 0.88f to Color.Black, 1f to Color.Transparent)
        drawRect(Brush.horizontalGradient(colorStops = ramp), blendMode = BlendMode.DstIn)
        drawRect(Brush.verticalGradient(colorStops = ramp), blendMode = BlendMode.DstIn)
    }

/** EXPERIMENTAL (0.57-ui.6): a compact player for a dial slot: a round cover, a marquee title, three controls. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SideMiniPlayer(m: Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val now = MiniPlayerState.shared.track
    fun openMedia() { Repo.openScreen.value = System.nanoTime() to "Media" }
    Column(m.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            // EXPERIMENTAL (0.57-ui.9): the cover fills the widget's whole free area
            val cover = minOf(maxWidth, maxHeight)
            Box(Modifier.fillMaxSize().feathered().tapClickable(onClick = ::openMedia), contentAlignment = Alignment.Center) {
                val art = now?.art
                if (art != null) Image(remember(art) { art.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Box(Modifier.fillMaxSize().background(C.CardHi), contentAlignment = Alignment.Center) {
                    Icon(Lucide.Music, "", tint = C.Sub, modifier = Modifier.size(cover * 0.4f))
                }
            }
        }
        // EXPERIMENTAL (0.57-ui.10): the track and its artist, as on the Media screen; each runs as a marquee when it is long
        T(
            if (now == null) "Ничего не играет" else com.o2z.subidash.light.data.I18n.raw(now.title),
            12.sp, C.Text, FontWeight.Medium, maxLines = 1,
            modifier = Modifier.fillMaxWidth().basicMarquee(),
        )
        if (now != null && now.artist.isNotBlank()) T(
            com.o2z.subidash.light.data.I18n.raw(now.artist),
            11.sp, C.Sub, maxLines = 1,
            modifier = Modifier.fillMaxWidth().basicMarquee(),
        )
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            SideBtn(Lucide.SkipBack, now != null) { now?.let { miniStep(ctx, it, false) } }
            SidePlayBtn(now) { if (now == null) openMedia() else miniPress(ctx, scope, now) }
            SideBtn(Lucide.SkipForward, now != null) { now?.let { miniStep(ctx, it, true) } }
        }
    }
}

@Composable
private fun SideBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(28.dp).clip(CircleShape).tapClickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, "", tint = if (enabled) C.Text else C.Sub.copy(alpha = 0.4f), modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun SidePlayBtn(now: com.o2z.subidash.light.service.NowPlaying?, onClick: () -> Unit) {
    val playing = now?.playing == true
    Box(Modifier.size(32.dp).clip(CircleShape).background(C.activeFill(C.Violet)).tapClickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(if (playing && now?.source != "fm") Lucide.Pause else Lucide.Play, "",
            tint = C.activeText(C.OnAccent), modifier = Modifier.size(15.dp))
    }
}

/**
 * EXPERIMENTAL (0.57-ui.6): the «арка» in the middle of the home block: the tacho arc of the panels (ticks, labels,
 * the coolant/fuel side tracks with their labels, consumption and distance below), drawn with no plate and rounded
 * ends, in this build's own colours instead of a panel look.
 */
@Composable
fun ArcCentre(live: State<EcuSnapshot>) {
    val e = live
    val engine = Repo.engineProfile.collectAsStateWithLifecycle()
    val trip = Repo.trip.collectAsStateWithLifecycle()
    val top = engine.value.rpmTop
    val red = engine.value.rpmRedFrom
    val rpmShare = remember(top) { androidx.compose.runtime.derivedStateOf { ((e.value.rpm ?: 0) / top).coerceIn(0f, 1f) } }
    val rpm = rememberSmooth(rpmShare, 1f) { e.value.rpm != null }
    val speed = rememberDigits { speedDigitsArc(e.value.speedKmh) }
    val cons = rememberDigits { trip.value.instPer100?.let { "%.1f".format(DistanceUnits.consumption(it)) } ?: "—" }
    val km = rememberDigits { trip.value.trip?.distanceKm?.let { "%.1f".format(DistanceUnits.distance(it)) } ?: "—" }
    val tank = GaugeMath.shownTank(Repo.settings.tankL, Repo.demoOn.collectAsStateWithLifecycle().value)
    val warnCol = C.Orange
    val coolRule = Warn.of("coolant")
    val track = C.Track
    val sub = C.Sub
    val text = C.Ink
    val accent1 = C.Violet
    val accent2 = C.Blue
    val red1 = C.Red
    PanelCanvas(Modifier.fillMaxSize(), null, top, red, tank, warnCol, track, sub, text, accent1, accent2, red1) { pen ->
        val w = size.width
        val h = size.height
        val at = GaugeLayout.tacho(w, h, density)
        val rr = at.r
        val cx = at.cx
        val cy = at.cy
        val start = 160f
        val sw = 220f
        val redShare = red?.let { (it / top).coerceIn(0f, 1f) }
        val tl = Offset(cx - rr, cy - rr)
        val sz = Size(rr * 2, rr * 2)
        val arcW = rr * 0.12f
        val arcS = Stroke(arcW, cap = StrokeCap.Round)
        val brush = Brush.linearGradient(listOf(accent1, accent2), Offset(cx - rr, cy), Offset(cx + rr, cy))
        val side = rr * 1.22f
        val sTl = Offset(cx - side, cy - side)
        val sSz = Size(side * 2, side * 2)
        val sideS = Stroke(rr * 0.05f, cap = StrokeCap.Round)
        val halfSide = 28f
        val unit = tr(DistanceUnits.speedUnit)
        val perUnit = tr(DistanceUnits.consumptionUnit)
        val kmUnit = tr(DistanceUnits.distanceUnit)
        fun pt(deg: Float, r: Float) = Offset(cx + r * kotlin.math.cos(rad(deg)), cy + r * kotlin.math.sin(rad(deg)))
        PanelDraw(static = {
            with(pen) {
                drawArc(track, start, sw, false, tl, sz, style = arcS)
                if (redShare != null) drawArc(red1.copy(alpha = 0.4f), start + sw * redShare, sw * (1f - redShare), false, tl, sz, style = arcS)
                val thousands = (top / 1000f).toInt()
                val every = if (at.detail) 1 else 2
                for (k in 0..thousands) {
                    val s = k * 1000f / top
                    val deg = start + sw * s
                    val inRed = redShare != null && s >= redShare
                    val col = if (inRed) red1 else sub
                    drawLine(col, pt(deg, rr - arcW * 0.6f), pt(deg, rr - arcW * 1.3f), rr * 0.018f)
                    if (k % every == 0) {
                        val p = pt(deg, rr - arcW * 2.1f)
                        put(k.toString(), p.x, p.y, rr * 0.13f, col, bold)
                    }
                }
                // coolant left, fuel right: tracks and their ends, rounded like the main arc
                drawArc(track, 180f - halfSide, halfSide * 2, false, sTl, sSz, style = sideS)
                drawArc(track, -halfSide, halfSide * 2, false, sTl, sSz, style = sideS)
                if (at.detail) {
                    val cold = pt(180f - halfSide, side + rr * 0.1f)
                    val hot = pt(180f + halfSide, side + rr * 0.1f)
                    put(GaugeMath.COOLANT_COLD.toInt().toString(), cold.x, cold.y, rr * 0.09f, sub)
                    put(GaugeMath.COOLANT_HOT.toInt().toString(), hot.x, hot.y, rr * 0.09f, sub)
                    val e0 = pt(halfSide, side + rr * 0.1f)
                    val e1 = pt(-halfSide, side + rr * 0.1f)
                    put("E", e0.x, e0.y, rr * 0.09f, sub)
                    put("F", e1.x, e1.y, rr * 0.09f, sub)
                    put(perUnit, cx - rr * 0.62f, at.caption, rr * 0.09f, sub)
                    put(kmUnit, cx + rr * 0.62f, at.caption, rr * 0.09f, sub)
                }
            }
        }, live = {
            with(pen) {
                val s = rpm.value.floatValue
                val hot = redShare != null && s >= redShare
                if (e.value.rpm != null && s > 0.003f) {
                    if (redShare != null && s > redShare) {
                        drawArc(brush, start, sw * redShare, false, tl, sz, style = arcS)
                        drawArc(red1, start + sw * redShare, sw * (s - redShare), false, tl, sz, style = arcS)
                    } else drawArc(brush, start, sw * s, false, tl, sz, style = arcS)
                    drawLine(if (hot) red1 else accent1, pt(start + sw * s, rr - arcW * 0.7f), pt(start + sw * s, rr + arcW * 0.7f), rr * 0.022f)
                }
                val liveE = e.value
                GaugeMath.coolantShare(liveE.coolantC)?.let { c ->
                    val col = if (coolRule.hits(liveE.coolantC?.toFloat())) warnCol else accent2
                    if (c > 0.01f) drawArc(col, 180f - halfSide, halfSide * 2 * c, false, sTl, sSz, style = sideS)
                }
                val t = trip.value
                GaugeMath.fuelShare(t.fuelLeftL, tank)?.let { f ->
                    val col = if (Warn.of("range").hits(t.rangeKm?.toFloat())) warnCol else C.Green
                    if (f > 0.01f) drawArc(col, halfSide, -halfSide * 2 * f, false, sTl, sSz, style = sideS)
                }
                put(speed.value, cx, cy - rr * 0.1f, rr * 0.56f, text, light)
                put(unit, cx, cy + rr * 0.2f, rr * 0.11f, sub)
                put(cons.value, cx - rr * 0.62f, at.values, rr * 0.17f, text)
                put(km.value, cx + rr * 0.62f, at.values, rr * 0.17f, text)
            }
        })
    }
}

private fun speedDigitsArc(kmh: Int?): String = kmh?.let { DistanceUnits.speed(it).toString() } ?: "—"

/** Long press on the player: what the middle of the home block shows; full-width choices, the chosen one lit. */
@Composable
fun CentreChooser(onClose: () -> Unit) {
    var sel by remember { mutableStateOf(Repo.settings.clusterCentre) }
    CarSheet(onClose, 420.dp, head = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("Центр экрана", 18.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Chip("Готово", true, onClose)
        }
        Spacer(Modifier.height(10.dp))
    }) {
        listOf("player" to "Плеер", "arc" to "Арка", "map" to "Карта").forEach { (id, label) ->
            Chip(label, sel == id, { Repo.settings.clusterCentre = id; sel = id }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
        }
        T("Арка заменяет плеер. Тахометр слева и спидометр справа можно заменить плеером или картой (долгое нажатие на прибор).", 12.sp, C.Sub)
    }
}

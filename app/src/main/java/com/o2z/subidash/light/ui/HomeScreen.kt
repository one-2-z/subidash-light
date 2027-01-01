package com.o2z.subidash.light.ui

import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.remember
import com.composables.icons.lucide.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.data.MORE_VALUES
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.lhNow
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Names and icons of the home cards, for the settings list. */
/** The home cards' names, with the SensorBox outputs' widgets set up now. */
val HomeTileInfo: Map<String, Pair<String, androidx.compose.ui.graphics.vector.ImageVector>> get() = (HomeTileBase + outWidgetNames())
    .let { m -> if (!com.o2z.subidash.light.data.DistanceUnits.miles) m else m.mapValues { (_, v) -> com.o2z.subidash.light.data.DistanceUnits.label(v.first) to v.second } }
    // the night road only for another make
    .let { if (com.o2z.subidash.light.data.CarKind.other.value) it else it - com.o2z.subidash.light.data.HomeLayout.ROAD }

private val HomeTileBase: Map<String, Pair<String, androidx.compose.ui.graphics.vector.ImageVector>> = linkedMapOf(
    "coolant" to ("Темп. ОЖ" to Lucide.Thermometer),
    "intake" to ("Темп. впуска" to Lucide.ThermometerSnowflake),
    "battery" to ("Напряжение" to Lucide.BatteryCharging),
    "throttle" to ("Дроссель" to Lucide.Disc),
    "maf" to ("MAF" to Lucide.Wind),
    "afr" to ("AFR" to Lucide.Flame),
    "afcorr" to ("Коррекция A/F" to Lucide.SlidersHorizontal),
    "aflearn" to ("Обучение A/F" to Lucide.Brain),
    "timing" to ("УОЗ" to Lucide.Zap),
    "knock" to ("Откат по детонации" to Lucide.AudioWaveform),
    "inj" to ("Впрыск" to Lucide.Syringe),
    "wgdc" to ("Wastegate" to Lucide.Tornado),
    "fuel" to ("Расход, л/ч" to Lucide.Fuel),
    "boost" to ("Наддув" to Lucide.Fan),
    "gps" to ("GPS" to Lucide.Satellite),
    "pedal" to ("Педаль газа" to Lucide.ChevronsUp),
    "avcs" to ("AVCS" to Lucide.Timer),
    "map" to ("Абс. давление" to Lucide.Gauge),
    "atm" to ("Атм. давление" to Lucide.Cloudy),
    "alt" to ("Генератор" to Lucide.Activity),
    "atf" to ("Темп. ATF" to Lucide.ThermometerSun),
    "per100" to ("Расход, л/100" to Lucide.Fuel),
    "range" to ("Запас хода" to Lucide.Milestone),
    "tach" to ("Тахометр" to Lucide.Gauge),
    "speedo" to ("Спидометр" to Lucide.Gauge),
    "minimap" to ("Мини-карта" to Lucide.Map),
    com.o2z.subidash.light.data.HomeLayout.ROAD to ("Ночная дорога" to Lucide.Route),
) + ExtraCards + MORE_VALUES.mapNotNull { id -> Metrics.of(id, emptyList())?.let { id to (it.title to it.icon) } }

/** MORE_VALUES only uses these five sources. Custom sensor cards keep their own full context. */
internal fun homeMetricState(
    live: State<com.o2z.subidash.light.ssm.EcuSnapshot>, tcu: State<com.o2z.subidash.light.ssm.TcuSnapshot?>,
    trip: State<com.o2z.subidash.light.data.TripState>, gps: State<com.o2z.subidash.light.data.GpsFix?>,
    guard: State<com.o2z.subidash.light.service.GuardState>,
): State<MetricCtx> = androidx.compose.runtime.derivedStateOf {
    MetricCtx(live.value, tcu.value, trip.value, gps.value, guard.value, emptyMap())
}

@Composable
fun HomeScreen() {
    // the live data goes down as State objects and each card reads only its own number (see [pick]): a new reading
    // recomposes the cards whose number changed, not the whole screen with all its cards on every tick
    val live = Repo.live.collectAsStateWithLifecycle()
    val gps = Repo.gps.collectAsStateWithLifecycle()
    val trip = Repo.trip.collectAsStateWithLifecycle()
    val tcu = Repo.tcu.collectAsStateWithLifecycle()
    val saved by Repo.homeTiles.collectAsStateWithLifecycle()
    val clusterSize by Repo.clusterSize.collectAsStateWithLifecycle()
    val car = LocalCar.current
    // another make with no turbo known: the layout without boost until something is saved (see HomeLayout.forCar)
    val carTurbo by Repo.carTurbo.collectAsStateWithLifecycle()
    val otherObd by com.o2z.subidash.light.data.CarKind.other.collectAsStateWithLifecycle()
    val obd by Repo.obdMode.collectAsStateWithLifecycle()
    val layout = remember(saved, car.small, carTurbo, otherObd, obd) { com.o2z.subidash.light.data.HomeLayout.effective(saved, car.small) }
    // the night road is another make's card: on a Subaru it waits, switched off, in a layout saved with it
    val clusterW = com.o2z.subidash.light.data.HomeLayout.clusterWeight(clusterSize)
    // the player is in the block between the dials: not a second time as a card of the grid
    val cards = remember(layout, otherObd, clusterW) {
        com.o2z.subidash.light.data.HomeLayout.parse(layout).map {
            if ((it.id == com.o2z.subidash.light.data.HomeLayout.ROAD && !otherObd) || (it.id == "player" && clusterW > 0f)) it.copy(on = false) else it
        }
    }
    // Share the existing collectors across the grid and free layout. Read this state only inside metricSlot.
    val metrics = if (cards.any { it.on && it.id in MORE_VALUES }) {
        val guard = Repo.guard.collectAsStateWithLifecycle()
        remember(live, tcu, trip, gps, guard) { homeMetricState(live, tcu, trip, gps, guard) }
    } else null
    val columns = remember(cards, car.small) { com.o2z.subidash.light.data.HomeLayout.columnsFor(cards, car.small) }
    val rows = remember(cards, columns) { com.o2z.subidash.light.data.HomeLayout.rows(cards, columns) }
    // a tachometer / speedometer added as its own card leaves the block
    val tachCard = cards.any { it.id == "tach" && it.on }
    val speedoCard = cards.any { it.id == "speedo" && it.on }

    // long press on any card (or the pencil on the block) switches to editing right here
    var edit by remember { mutableStateOf(false) }
    val longPress = Modifier.onLongPressBuzz { edit = true }
    androidx.activity.compose.BackHandler(enabled = edit) { edit = false }

    var tip by remember { mutableStateOf(!Repo.settings.homeTipSeen) }
    PresetUndoBar(com.o2z.subidash.light.data.HomeLayout.board.key)
    if (com.o2z.subidash.light.data.HomeLayout.board.isFree(layout)) {
        // free layout: the player, the tachometer and the speedometer are cards like the others, anything can
        // go anywhere and over anything; the area keeps its size with the edit bar or the tip over it
        val header: (@Composable () -> Unit)? = when {
            edit -> ({ HomeEditBar { edit = false } })
            tip -> ({ HomeTip { tip = false; Repo.settings.homeTipSeen = true } })
            else -> null
        }
        FreeFrame(header, Modifier.fillMaxSize(), editing = edit) { m ->
            FreeArea(
                HomeEdit, com.o2z.subidash.light.data.HomeLayout.parse(layout).filter { it.on && it.id in HomeTileInfo },
                edit, HomeTileInfo, modifier = m, longPress = longPress,
            ) { t, mm -> HomeTile(t.id, t.style, live, trip, gps, tcu, metrics, mm) }
        }
        return
    }
    // a card's name, its number and the bar with some room
    val cardHeight = car.label.lineDp() + car.value.lineDp() + 34.dp
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // a short screen with several rows of cards (1024×600): the block gives up some of its height, down to 0.55
        // of the size picked in the settings, so the cards keep their name and number at full size; a roomy screen keeps it
        val rowsRoom = maxHeight - 12.dp * rows.size
        // EXPERIMENTAL (0.59-ui.5): «Макс.» gives the dials the top of the screen: the block takes at least 75% of the height
    val clusterShare = if (clusterW > 0f && rows.isNotEmpty()) {
        val fit = ((rowsRoom / cardHeight - rows.size) / clusterW).coerceIn(0.55f, 1f)
        if (clusterSize == 3) maxOf(fit, 0.75f) else fit
    } else 1f
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (edit) HomeEditBar { edit = false }
            else if (tip) HomeTip { tip = false; Repo.settings.homeTipSeen = true }
            if (clusterW > 0f) HomeCluster(live, tachCard, speedoCard, edit, { edit = true },
                Modifier.weight(clusterW * clusterShare).fillMaxWidth().then(longPress))
            // the block with the dials and the player first, then a row of cards a frame
            rows.forEachIndexed { rowAt, row ->
                val rowOn = rememberLater(rowAt + 1)
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (rowOn) row.forEach { t ->
                        // keyed by the card: one moved along its row keeps its state (the open edit menu goes with it)
                        androidx.compose.runtime.key(t.id) {
                            Box(Modifier.weight(t.width).fillMaxHeight().then(longPress)) {
                                HomeTile(t.id, t.style, live, trip, gps, tcu, metrics, Modifier.fillMaxSize())
                                // the block holds the player in the grid, so it is not offered here (as in the edit bar)
                                if (edit) TileEditOverlay(HomeEdit, t, HomeTileInfo[t.id]?.first ?: "", names = HomeTileInfo - "player")
                            }
                        }
                    }
                    // EXPERIMENTAL (0.57-ui.1): no filler spacer - with fewer cards the row's weights alone
                    // stretch them to the full width instead of leaving a gap where a removed card was
                }
            }
            if (clusterW == 0f && rows.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    T(if (edit) "Добавьте виджеты кнопкой «Добавить виджет»" else "Виджетов нет: нажмите и удерживайте здесь, чтобы настроить", car.secondary, C.Sub,
                        modifier = longPress)
                }
            }
        }
    }
}

/**
 * [f] of the state's current value, read so that only a change of the result recomposes the caller: a card with the
 * coolant temperature is left alone while the rpm changes several times a second.
 */
@Composable
internal fun <S, R> State<S>.pick(f: (S) -> R): R = slot(f = f).value

/** The same as a State, to hand down: then not even the caller recomposes, only what reads it. */
@Composable
internal fun <S, R> State<S>.slot(key: Any? = null, f: (S) -> R): State<R> =
    remember(this, key) { androidx.compose.runtime.derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) { f(value) } }

/** The "cluster": tachometer, the player, speedometer. */
@Composable
private fun HomeCluster(
    live: State<com.o2z.subidash.light.ssm.EcuSnapshot>, tachCard: Boolean, speedoCard: Boolean, edit: Boolean, onEdit: () -> Unit,
    modifier: Modifier,
) {
    val styles by Repo.dialStyles.collectAsStateWithLifecycle()
    val tick by Repo.plateTick.collectAsStateWithLifecycle()
    var playerPick by remember { mutableStateOf(false) }
    Panel(modifier, padding = 0.dp) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            // dials as big as the block is tall, but never wider than ~27 % each; the player gets the room between
            // EXPERIMENTAL (0.59-ui.4): the dials grow only in «Макс.» (cluster size 3): the wider cap and the bigger block
            val maxMode = Repo.settings.clusterSize == 3
            val d = minOf(maxHeight - 20.dp, (maxWidth - 28.dp) * (if (maxMode) 0.40f else 0.27f))
            val gap = 14.dp
            // the room a dial leaves on its side; a dial that is a card of its own leaves it to the player
            val left = if (tachCard) gap else gap + d + gap
            val right = if (speedoCard) gap else gap + d + gap
            // EXPERIMENTAL (0.57-ui.6): long press on the player picks what the middle shows: the player or the arc
            val centre = Repo.settings.clusterCentre
            Box(Modifier.fillMaxSize().padding(start = left, end = right, top = 12.dp, bottom = 12.dp)
                .pointerInput(Unit) { detectTapGestures(onLongPress = { playerPick = true }) }) {
                when (centre) {
                    "arc" -> ArcCentre(live)
                    "map" -> NavMapCard("Карта в центре", Modifier.fillMaxSize())
                    else -> PlayerBody(null)
                }
            }
            if (playerPick) CentreChooser { playerPick = false }
            // long press on a gauge: pick its design (NFS Underground style custom gauges)
            var slotPick by remember { mutableStateOf<String?>(null) }
            val tachSlot by remember { derivedStateOf { tick; Repo.settings.dialSlot("tach") } }
            val speedoSlot by remember { derivedStateOf { tick; Repo.settings.dialSlot("speedo") } }
            if (!tachCard) Box(Modifier.align(Alignment.CenterStart).padding(start = gap).size(d)
                .pointerInput(Unit) { detectTapGestures(onLongPress = { slotPick = "tach" }) }) {
                DialSlot(tachSlot, "tach", arc = { ArcCentre(live) }) { m, k -> LiveDial(live, k == "tach", if (k == "tach") styles.first else styles.second, m) }
            }
            if (!speedoCard) Box(Modifier.align(Alignment.CenterEnd).padding(end = gap).size(d)
                .pointerInput(Unit) { detectTapGestures(onLongPress = { slotPick = "speedo" }) }) {
                DialSlot(speedoSlot, "speedo", arc = { ArcCentre(live) }) { m, k -> LiveDial(live, k == "tach", if (k == "tach") styles.first else styles.second, m) }
            }
            slotPick?.let { DialSlotSheet(it) { slotPick = null } }
            // the pencil stays small in the corner; the area that takes the tap round it is 48 dp
            if (!edit) Box(
                Modifier.align(Alignment.TopEnd).padding(1.dp).size(48.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onEdit),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(C.Card.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                    Icon(Lucide.Pencil, "Настроить главный экран", tint = C.Sub, modifier = Modifier.size(16.dp))
                }
            }
            else Box(Modifier.matchParentSize().border(2.dp, C.Purple, Rounded))
        }
    }
}

/** The tachometer ([tach]) or the speedometer in the design [style], reading only its own value. */
@Composable
private fun LiveDial(live: State<com.o2z.subidash.light.ssm.EcuSnapshot>, tach: Boolean, style: String, modifier: Modifier) {
    // the same design object while the id (and the theme) stays: the dial keeps its drawn face for it
    val st = remember(style, C.theme) { dialStyle(style) }
    val engine by Repo.engineProfile.collectAsStateWithLifecycle()
    if (tach) {
        val rpm = live.slot { it.rpm?.toFloat() }
        val range = tripRangeState("rpm", rpm)
        Dial(rpm, engine.rpmTop, 1000f, 1000f, "об/мин", "x1000", redFrom = engine.rpmRedFrom, modifier, st, range = { range.value })
    } else {
        val speed = live.slot { it.speedKmh?.toFloat()?.let { v -> com.o2z.subidash.light.data.DistanceUnits.speed(v) } }
        val range = tripRangeState("speed", speed)
        Dial(speed, com.o2z.subidash.light.data.DistanceUnits.top(com.o2z.subidash.light.data.DistanceUnits.Kind.SPEED, 200f), com.o2z.subidash.light.data.DistanceUnits.speedStep(), 1f, com.o2z.subidash.light.data.DistanceUnits.speedUnit, null, redFrom = null, modifier, st, range = { range.value }, minMark = false)
    }
}

@Composable
private fun HomeTile(
    id: String, st: String, live: State<com.o2z.subidash.light.ssm.EcuSnapshot>, trip: State<com.o2z.subidash.light.data.TripState>,
    gps: State<com.o2z.subidash.light.data.GpsFix?>, tcu: State<com.o2z.subidash.light.ssm.TcuSnapshot?>, metrics: State<MetricCtx>?, modifier: Modifier,
) {
    if (id.startsWith("outw_")) { OutputWidget(id, modifier); return }
    val (title, icon) = HomeTileInfo[id] ?: return
    if (id in ExtraCards) { renderExtraCard(id, "home.$id", modifier, st); return }
    when (id) {
        "minimap" -> MiniMapCard(st, modifier) { HomeEdit.setStyle("minimap", it) }
        com.o2z.subidash.light.data.HomeLayout.ROAD -> NightRoadCard(live, trip, modifier)
        "tach", "speedo" -> {
            val styles by Repo.dialStyles.collectAsStateWithLifecycle()
            androidx.compose.foundation.layout.BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
                val d = minOf(maxWidth, maxHeight)
                // "" = the design picked for this gauge in the 3D block
                LiveDial(live, id == "tach", st.ifEmpty { if (id == "tach") styles.first else styles.second }, Modifier.size(d))
            }
        }
        "coolant" -> BarCard(st, "home.$id", icon, title, live.slot { it.coolantC?.toFloat() }, 40f, 110f, "°C", "%.0f", modifier, rule = Warn.of("coolant"))
        "intake" -> BarCard(st, "home.$id", icon, title, live.slot { it.intakeC?.toFloat() }, -20f, 70f, "°C", "%.0f", modifier, rule = Warn.of("intake"))
        "battery" -> BarCard(st, "home.$id", icon, title, live.slot { it.batteryV }, 10f, 15f, "В", "%.1f", modifier, rule = Warn.of("battery"))
        "throttle" -> BarCard(st, "home.$id", icon, title, live.slot { it.throttlePct }, 0f, 100f, "%", "%.0f", modifier)
        "maf" -> BarCard(st, "home.$id", icon, title, live.slot { it.mafGs }, 0f, mafTop, "г/с", "%.1f", modifier)
        "afr" -> {
            // a constant 14.7 from an ECU with no A/F sensor is no reading; 11.1–11.3 on boost is the stock sensor's floor
            val reading = Repo.guard.collectAsStateWithLifecycle().pick { it.afrReading }
            val noWb = reading == com.o2z.subidash.light.service.AfrReading.NO_SENSOR
            val scale = com.o2z.subidash.light.data.MixtureDisplay.front
            val afr = live.slot(noWb to scale) {
                when {
                    noWb && !it.alternateAfr && it.lambda == 1f -> null
                    scale == com.o2z.subidash.light.data.MixtureUnit.LAMBDA -> it.lambda.takeUnless { _ -> it.alternateAfr }
                    else -> it.afr
                }
            }
            val floor = live.pick { e -> !e.alternateAfr && e.afr?.let { it in 11.1f..11.35f } == true && (e.gaugeKpa ?: 0f) > 30f }
            BarCard(st, "home.$id", icon, scale.symbol, afr, scale.min, scale.max, "", scale.format, modifier, empty = if (noWb) "нет ШДК" else "—",
                extra = when {
                    reading == com.o2z.subidash.light.service.AfrReading.FUEL_CUT -> "Отсечка топлива"
                    reading == com.o2z.subidash.light.service.AfrReading.WARMING -> "Возможен прогрев датчика"
                    floor -> "предел штатного датчика, смесь может быть богаче"
                    else -> null
                })
        }
        "afcorr" -> BarCard(st, "home.$id", icon, title, live.slot { it.afCorrPct }, -25f, 25f, "%", "%+.1f", modifier, rule = Warn.of("afcorr"))
        "aflearn" -> BarCard(st, "home.$id", icon, title, live.slot { it.afLearnPct }, -25f, 25f, "%", "%+.1f", modifier, rule = Warn.of("aflearn"))
        "timing" -> BarCard(st, "home.$id", icon, title, live.slot { it.timingDeg }, -10f, 50f, "°", "%.1f", modifier)
        "knock" -> BarCard(st, "home.$id", icon, "Детонация", live.slot { it.knockDeg }, -10f, 2f, "°", "%.1f", modifier, rule = Warn.of("knock"))
        "inj" -> BarCard(st, "home.$id", icon, title, live.slot { it.injPwMs }, 0f, 20f, "мс", "%.2f", modifier)
        "wgdc" -> BarCard(st, "home.$id", icon, title, live.slot { it.wastegatePct }, 0f, 100f, "%", "%.0f", modifier)
        "fuel" -> BarCard(st, "home.$id", icon, "Расход", trip.slot { it.lhNow?.toFloat() }, 0f, 40f, "л/ч", "%.1f", modifier)
        "boost" -> BarCard(st, "home.$id", icon, title, live.slot { it.boostBar }, 0f, boostTop, "бар", "%.2f", modifier)
        "gps" -> BarCard(st, "home.$id", icon, title, gps.slot { g -> g?.measuredSpeedKmh?.let { com.o2z.subidash.light.data.DistanceUnits.speed(it) } }, 0f, com.o2z.subidash.light.data.DistanceUnits.top(com.o2z.subidash.light.data.DistanceUnits.Kind.SPEED, 200f), com.o2z.subidash.light.data.DistanceUnits.speedUnit, "%.0f", modifier,
            extra = gps.pick { g -> g?.let { "спутников ${it.satellites}, ±${it.accuracyM.toInt()} м" } }
                ?: Repo.gpsStatus.collectAsStateWithLifecycle().value.ifEmpty { "нет сигнала" })
        "pedal" -> BarCard(st, "home.$id", icon, title, live.slot { it.pedalPct }, 0f, 100f, "%", "%.0f", modifier)
        "avcs" -> BarCard(st, "home.$id", icon, live.pick { it.avcsTitle }, live.slot { it.avcsDeg }, -10f, 50f, "°", "%.0f", modifier)
        "map" -> BarCard(st, "home.$id", icon, title, live.slot { it.mapKpa }, 20f, 220f, "кПа", "%.0f", modifier)
        "atm" -> BarCard(st, "home.$id", icon, title, live.slot { it.atmKpa }, 70f, 105f, "кПа", "%.0f", modifier)
        "alt" -> BarCard(st, "home.$id", icon, title, live.slot { it.altDutyPct }, 0f, 100f, "%", "%.0f", modifier)
        "atf" -> BarCard(st, "home.$id", icon, title, tcu.slot { it?.atfC?.toFloat() }, 0f, 130f, "°C", "%.0f", modifier, rule = Warn.of("atf"))
        "per100" -> BarCard(st, "home.$id", icon, "Расход", trip.slot { t -> com.o2z.subidash.light.data.DistanceUnits.consumption(t.instPer100)?.toFloat() }, 0f, com.o2z.subidash.light.data.DistanceUnits.top(com.o2z.subidash.light.data.DistanceUnits.Kind.CONSUMPTION, 30f), com.o2z.subidash.light.data.DistanceUnits.consumptionUnit, "%.1f", modifier)
        "range" -> BarCard(st, "home.$id", icon, title, trip.slot { t -> com.o2z.subidash.light.data.DistanceUnits.distance(t.rangeKm)?.toFloat() }, 0f, com.o2z.subidash.light.data.DistanceUnits.top(com.o2z.subidash.light.data.DistanceUnits.Kind.DISTANCE, 800f), com.o2z.subidash.light.data.DistanceUnits.distanceUnit, "%.0f", modifier, rule = Warn.ofShown("range", com.o2z.subidash.light.data.DistanceUnits.Kind.DISTANCE))
        else -> {
            val ind = Metrics.of(id, emptyList()) ?: return
            val v = metricSlot(metrics ?: return, id) { ind.read(it) }
            BarCard(st, "home.$id", icon, title, v, ind.min, ind.max, ind.unit, ind.format, modifier,
                rule = ind.warnRule)
        }
    }
}

@Composable
private fun BarCard(
    style: String, info: String, icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, value: State<Float?>, min: Float, max: Float, unit: String, format: String, modifier: Modifier,
    rule: WarnRule = WarnRule(), extra: String? = null, empty: String = "—",
) {
    // from the reading itself, as it comes: the number goes at its own pace, the warning does not wait for it
    val warn by remember(value, rule) { androidx.compose.runtime.derivedStateOf { rule.hits(value.value) } }
    if (style.isNotEmpty()) {
        NeedleCard(CardValue(icon, title, null, min, max, unit, format, info, rule.above, live = value, warnRule = rule,
            note = extra ?: empty.takeIf { it != "—" }), dialStyle(style), modifier.fillMaxHeight())
        return
    }
    val color: Brush = if (warn) Brush.horizontalGradient(listOf(C.Orange, C.Red)) else C.Accent
    // the widest number of the scale sets the font size, so «99 → 100» does not make the number jump in size
    val widest = remember(format, min, max) { listOf(format.format(min), format.format(max)).maxBy { it.length } }
    val text by rememberDigits { value.value?.let { format.format(it) } ?: empty }
    val noUnit by remember(value, empty) { androidx.compose.runtime.derivedStateOf { value.value == null && empty != "—" } }
    val frac = remember(value, min, max) { androidx.compose.runtime.derivedStateOf { value.value?.let { ((it - min) / (max - min)).coerceIn(0f, 1f) } } }
    val rangeNow = if (extra == null) tripRangeState(info.substringAfter('.'), value) else null
    fun barRange(r: Pair<Float, Float>) = ((r.first - min) / (max - min)).coerceIn(0f, 1f) to ((r.second - min) / (max - min)).coerceIn(0f, 1f)
    val car = LocalCar.current
    val fullTitle = car.label.lineDp()
    val fullValue = car.value.lineDp()
    val rangeMax = car.secondary.value
    val valueSp = car.value.value
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxHeight()) {
        // one continuous scale from a low card (a saved four rows on 1024×600) to one with room for the tokens, with no
        // step at a threshold: a low card gives its padding, title and bar less room and the number more
        val low = ((maxHeight - 56.dp) / (fullTitle + fullValue + 42.dp - 56.dp)).coerceIn(0f, 1f)
        val tall = ((maxHeight - fullTitle - fullValue - 42.dp) / 60.dp).coerceIn(0f, 1f)
        val pad = 6.dp + 6.dp * low
        val titleH = minOf(fullTitle, 16.dp + (fullTitle - 16.dp) * low)
        val gap = 2.dp + 4.dp * low
        // EXPERIMENTAL (0.57-ui.4): the bar is half as thick again
        val barH = (4.dp + 2.dp * low) * 1.5f
        val marks = 4.dp + 2.dp * low
        // the min/max lines: the value row's height is known from the card's (title, gap, bar), with no second
        // measuring pass; a low card gets them smaller and fading out below 9 sp instead of vanishing at once
        val rowH = maxHeight - pad * 2 - titleH - gap - barH - marks
        val rangeSp = minOf(rangeMax, with(androidx.compose.ui.platform.LocalDensity.current) { (rowH / 2.7f).toSp().value })
        if (maxWidth > maxHeight * 2.4f) {
            // a wide low card (five columns on 1920×720, a card over two cells): the number takes the whole height
            // under the title, the min/max and the bar go beside it, instead of a long thin bar under a small number
            Panel(Modifier.fillMaxSize(), padding = pad, warn = warn) {
                CardTitle(icon, title, info, titleH, warn)
                val range = rangeNow?.value
                // EXPERIMENTAL (0.57-ui.5): the bar stands to the right of the number, close to it; min/max above the bar
                Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FitValue(
                        text, if (noUnit) "" else unit, 60f,
                        Modifier.weight(0.9f).fillMaxHeight(), if (warn) C.Warn else C.Ink, widest = widest, everyMs = 0L,
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1.5f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
                        if (extra != null) FitText(extra, car.secondary, Modifier.fillMaxWidth(), C.Sub)
                        if (range != null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            MinMaxLine(Lucide.ArrowUp, format.format(range.second), MaxMarkColor, rangeSp)
                            MinMaxLine(Lucide.ArrowDown, format.format(range.first), MinMarkColor, rangeSp)
                        }
                        Spacer(Modifier.height(gap))
                        RangeBar(frac, range?.let(::barRange), color, Modifier.fillMaxWidth(), barH, marks)
                    }
                }
            }
            return@BoxWithConstraints
        }
        Panel(Modifier.fillMaxSize(), padding = pad, warn = warn) {
            CardTitle(icon, title, info, titleH, warn)
            // taller cards (fewer of them on the screen) get bigger numbers
            val range = rangeNow?.value
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FitValue(
                    text, if (noUnit) "" else unit, valueSp + 8f * tall, Modifier.weight(1f).fillMaxHeight(),
                    if (warn) C.Warn else C.Ink, widest = widest, everyMs = 0L,
                )
                if (range != null) {
                    // the trip's highest over its lowest (as in BtSSM), in the colours of their marks on the bar; as big
                    // as the row lets two lines be: on a 2K screen (Teyes CC3 2K) or with a bigger font they were cut off
                    val sp = rangeSp
                    if (sp >= 7f) Column(
                        Modifier.graphicsLayer { alpha = ((sp - 7f) / 2f).coerceIn(0f, 1f) },
                        horizontalAlignment = Alignment.End,
                    ) {
                        MinMaxLine(Lucide.ArrowUp, format.format(range.second), MaxMarkColor, sp)
                        MinMaxLine(Lucide.ArrowDown, format.format(range.first), MinMarkColor, sp)
                    }
                }
            }
            if (extra != null) FitText(extra, car.secondary, Modifier.fillMaxWidth(), C.Sub)
            Spacer(Modifier.height(gap))
            // EXPERIMENTAL (0.57-ui.5): the bar is the card's full inner width again, so it stretches with the card
            RangeBar(frac, range?.let(::barRange), color, Modifier.fillMaxWidth(), barH, marks)
        }
    }
}

@Composable
private fun MinMaxLine(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color, sp: Float) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size((sp - 1).dp))
        Spacer(Modifier.width(2.dp))
        T(text, sp.sp, color, FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * The trip's min and max of a home card (null if the feature is off or nothing is counted yet); [value] is included.
 * Changes only with a new min or max, so the numbers and marks that read it aren't touched by every reading.
 */
@Composable
fun tripRangeState(key: String, value: State<Float?>): State<Pair<Float, Float>?> {
    val on = Repo.settings.feature("minmax")
    val trip = Repo.extrema.collectAsStateWithLifecycle().value
    val all = trip.ranges.collectAsStateWithLifecycle()
    return remember(trip, key, value, on) {
        androidx.compose.runtime.derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
            if (!on) null else all.value[key]?.let { kept ->
                // kept in metric, like all that is kept; the value beside it is as shown
                val (lo, hi) = if (key == "afr") com.o2z.subidash.light.data.MixtureDisplay.front.range(kept)
                else com.o2z.subidash.light.data.DistanceUnits.kindOfMetric(key)?.let { k ->
                    com.o2z.subidash.light.data.DistanceUnits.shownRange(k, kept.first, kept.second)
                } ?: kept
                val v = value.value
                minOf(lo, v ?: lo) to maxOf(hi, v ?: hi)
            }
        }
    }
}

/**
 * A bar with the trip's range lit up between its min and max marks, like the telltale needles of a gauge.
 * [fraction] null = no reading: an empty track, not the stub that would read as a value at the bottom of the scale.
 */
@Composable
private fun RangeBar(
    fraction: State<Float?>, range: Pair<Float, Float>?, brush: Brush, modifier: Modifier, height: androidx.compose.ui.unit.Dp,
    /** How far the min/max marks reach past the bar, top and bottom together. */
    marks: androidx.compose.ui.unit.Dp = 6.dp,
) {
    val reading = remember(fraction) { androidx.compose.runtime.derivedStateOf { (fraction.value ?: 0f).coerceIn(0f, 1f) } }
    val anim = rememberSmooth(reading, 1f) { fraction.value != null }
    androidx.compose.foundation.Canvas(modifier.height(height + marks)) {
        anim.quantum = 0.5f / size.width.coerceAtLeast(1f)
        val h = height.toPx()
        val top = (size.height - h) / 2
        val rad = androidx.compose.ui.geometry.CornerRadius(h / 2, h / 2)
        drawRoundRect(C.Border, androidx.compose.ui.geometry.Offset(0f, top), androidx.compose.ui.geometry.Size(size.width, h), rad)
        if (range != null) {
            val x0 = range.first * size.width
            val x1 = range.second * size.width
            drawRoundRect(C.Hair.copy(alpha = 0.16f), androidx.compose.ui.geometry.Offset(x0, top),
                androidx.compose.ui.geometry.Size((x1 - x0).coerceAtLeast(h), h), rad)
        }
        if (fraction.value != null) drawRoundRect(brush, androidx.compose.ui.geometry.Offset(0f, top), androidx.compose.ui.geometry.Size((anim.value.floatValue.coerceIn(0f, 1f) * size.width).coerceAtLeast(h * 0.5f), h), rad)
        if (range != null) {
            val w = 3.dp.toPx()
            for ((f, col) in listOf(range.first to MinMarkColor, range.second to MaxMarkColor)) {
                val x = (f * size.width).coerceIn(w / 2, size.width - w / 2)
                drawRoundRect(col, androidx.compose.ui.geometry.Offset(x - w / 2, 0f), androidx.compose.ui.geometry.Size(w, size.height),
                    androidx.compose.ui.geometry.CornerRadius(w / 2, w / 2))
            }
        }
    }
}

/** Shown once: the screen and the bottom bar are the driver's to arrange, and how. */
@Composable
private fun HomeTip(onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(Rounded).background(C.Purple.copy(alpha = 0.18f))
            .border(1.dp, C.Purple, Rounded).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Lucide.Lightbulb, null, tint = C.Violet, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        T("Экран настраивается: нажмите и удерживайте любой виджет — можно убрать лишнее, добавить нужное, сделать " +
            "крупнее или выбрать «Просто». Нижняя панель тоже: удерживайте её, чтобы выбрать показатели.", LocalCar.current.secondary,
            modifier = Modifier.weight(1f), maxLines = 3)
        Spacer(Modifier.width(10.dp))
        Chip("Понятно", true, onClose)
    }
}

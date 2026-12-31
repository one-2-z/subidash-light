package com.o2z.subidash.light.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.CircleGauge
import com.composables.icons.lucide.Crosshair
import com.composables.icons.lucide.Fan
import com.composables.icons.lucide.Flame
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mountain
import com.composables.icons.lucide.Timer
import com.composables.icons.lucide.TrendingUp
import com.composables.icons.lucide.Wrench
import com.composables.icons.lucide.Disc3
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Navigation
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.service.Maintenance
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Cards of the engine guard, performance and sensors, usable on the home and "Динамика" boards. */
val ExtraCards: Map<String, Pair<String, ImageVector>> = linkedMapOf(
    "defi" to ("Спорт-дисплей" to Lucide.Gauge),
    "navcluster" to ("Приборка с картой" to Lucide.Navigation),
    "gmeter" to ("G-метр" to Lucide.Crosshair),
    "iam" to ("IAM и детонация" to Lucide.Flame),
    "btarget" to ("Наддув: цель / факт" to Lucide.Fan),
    "peaks" to ("Пики поездки" to Lucide.TrendingUp),
    "turbo" to ("Турбина и масло" to Lucide.Activity),
    "service" to ("Ближайшее ТО" to Lucide.Wrench),
) + (1..6).associate { "s$it" to ("Датчик $it" to Lucide.ListChecks) } + GaugePanelCards + WidgetCards

/** The card for [id] from [ExtraCards], or false if [id] is not one of them. [style]: the card's own settings, if it has any. */
@Composable
fun ExtraCard(id: String, info: String, m: Modifier, style: String = ""): Boolean {
    when (id) {
        "defi" -> SportDisplayCard(info, m, style)
        "navcluster" -> NavClusterCard(info, m, style)
        "gmeter" -> GMeterCard(info, m)
        "iam" -> IamCard(info, m)
        "btarget" -> BoostTargetCard(info, m)
        "peaks" -> PeaksCard(info, m)
        "turbo" -> TurboCard(info, m)
        "service" -> ServiceCard(info, m)
        in GaugePanelCards -> GaugePanel(id, m)
        "navmap" -> NavMapCard(info, m)
        "player" -> PlayerCard(info, m)
        "gearsel" -> GearSelectorCard(info, m)
        else -> {
            val k = id.removePrefix("s").toIntOrNull()
            if (!id.startsWith("s") || k == null) return false
            SensorSlotCard(k, info, m)
        }
    }
    return true
}

@Composable
private fun Card(m: Modifier, icon: ImageVector, title: String, info: String, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    Panel(m, padding = 10.dp) {
        CardTitle(icon, title, info)
        Box(Modifier.fillMaxWidth().weight(1f)) { content() }
    }
}

private fun sevColor(level: Int) = when (level) { 0 -> C.Green; 1 -> C.Orange; else -> C.Red }

@Composable
fun GMeterCard(info: String, m: Modifier, big: Boolean = false) {
    val motion = Repo.motion.collectAsStateWithLifecycle()
    val latDot = rememberSmooth(motion.slot { (it.latG ?: 0f).coerceIn(-1.2f, 1.2f) }, 2.4f)
    val lonDot = rememberSmooth(motion.slot { (it.lonG ?: 0f).coerceIn(-1.2f, 1.2f) }, 2.4f)
    val latText by rememberDigits { motion.value.latG?.let { "%.2f".format(abs(it)) } ?: "—" }
    val lonText by rememberDigits { motion.value.lonG?.let { "%.2f".format(abs(it)) } ?: "—" }
    val speedingUp by motion.slot { (it.lonG ?: 0f) >= 0f }
    val peaks by motion.slot { "макс: бок %.2f · разгон %.2f · тормоз %.2f".format(it.maxLat, it.maxAccel, it.maxBrake) }
    val source by motion.slot { it.source }
    Card(m, Lucide.Crosshair, "G-метр", info) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true).padding(4.dp)) {
                val r = size.minDimension / 2
                val c = Offset(size.width / 2, size.height / 2)
                for (g in listOf(0.5f, 1f)) drawCircle(C.Border, r * g, c, style = Stroke(1.5f))
                drawLine(C.Border, Offset(c.x - r, c.y), Offset(c.x + r, c.y), 1f)
                drawLine(C.Border, Offset(c.x, c.y - r), Offset(c.x, c.y + r), 1f)
                val lat = latDot.value.floatValue
                val lon = lonDot.value.floatValue
                // up = speeding up (the body pushes back, but drivers read it as "forward"), right = right turn
                val p = Offset(c.x + lat * r, c.y - lon * r)
                drawCircle(C.Violet.copy(alpha = 0.25f), r * 0.16f, p)
                drawCircle(C.Violet, r * 0.08f, p)
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                FitText("бок $latText g", if (big) LocalCar.current.label else LocalCar.current.secondary, Modifier.fillMaxWidth())
                FitText(if (speedingUp) "разгон $lonText g" else "тормоз $lonText g", if (big) LocalCar.current.label else LocalCar.current.secondary, Modifier.fillMaxWidth())
                FitText(peaks, LocalCar.current.secondary, Modifier.fillMaxWidth(), C.Sub, maxLines = 2)
                FitText(source, LocalCar.current.secondary, Modifier.fillMaxWidth(), C.Sub)
            }
        }
    }
}

@Composable
fun IamCard(info: String, m: Modifier) {
    val g by Repo.guard.collectAsStateWithLifecycle()
    Card(m, Lucide.Flame, "IAM и детонация", info) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            val iam = g.iam
            val learned = g.learnedDeg
            if (iam == null && learned != null) {
                // no IAM address for this ROM: the ECU's own learned timing tells the same story, in degrees
                FitValue("%.1f".format(learned), "° обуч. УОЗ", LocalCar.current.value.value, Modifier.fillMaxWidth().weight(1f), widest = "-8.8")
                val kc = Repo.live.collectAsStateWithLifecycle().value.knockDeg
                FitText("Обученный угол: падает, когда мотор ловит детонацию, после сброса ЭБУ обучается заново" +
                    (kc?.let { " · коррекция сейчас %.1f°".format(it) } ?: ""), LocalCar.current.secondary, Modifier.fillMaxWidth(), C.Sub, maxLines = 3)
            } else {
                val lvl = when { iam == null -> 0; iam >= 0.95f -> 0; iam >= 0.75f -> 1; else -> 2 }
                FitValue(iam?.let { com.o2z.subidash.light.data.IamScale.text(it) } ?: "—", com.o2z.subidash.light.data.IamScale.label,
                    LocalCar.current.value.value, Modifier.fillMaxWidth().weight(1f), sevColor(lvl), widest = "88.88")
                FitText(listOfNotNull(
                    g.fbkc?.let { "FBKC %.1f°".format(it) }, g.flkc?.let { "FLKC %.1f°".format(it) },
                ).joinToString(" · ").ifEmpty {
                    if (iam == null) "IAM нет в определениях этой прошивки: пришлите ROM ID из Настроек, поищем адрес" else ""
                }, LocalCar.current.secondary, Modifier.fillMaxWidth(), C.Sub, maxLines = 2)
            }
        }
    }
}

@Composable
fun BoostTargetCard(info: String, m: Modifier) {
    val g by Repo.guard.collectAsStateWithLifecycle()
    val e by Repo.live.collectAsStateWithLifecycle()
    Card(m, Lucide.Fan, "Наддув: цель / факт", info) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            val fact = e.boostBar
            val target = g.targetBoostKpa?.let { maxOf(0f, it) / 100f }
            val top = maxOf(1.4f, boostTop, (target ?: 0f) + 0.1f)
            Bar("цель", target, top, C.Blue)
            Bar("факт", fact, top, if (target != null && fact != null && fact > target + 0.15f) C.Red else C.Green)
            if (target == null) FitText("цели нет в определениях этой прошивки", LocalCar.current.secondary, Modifier.fillMaxWidth(), C.Sub)
        }
    }
}

@Composable
private fun Bar(label: String, v: Float?, max: Float, col: Color, fmt: String = " %.2f") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        T(label, LocalCar.current.secondary, C.Sub, modifier = Modifier.width(LocalCar.current.secondary.asDp() * 2.4f), maxLines = 1)
        Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(C.CardHi)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(((v ?: 0f) / max).coerceIn(0f, 1f)).background(col))
        }
        T(v?.let { fmt.format(it) } ?: " —", LocalCar.current.secondary, modifier = Modifier.width(LocalCar.current.secondary.asDp() * 2.8f), maxLines = 1)
    }
}

@Composable
fun PeaksCard(info: String, m: Modifier) {
    val p by Repo.peaks.collectAsStateWithLifecycle()
    val tcu by Repo.tcu.collectAsStateWithLifecycle()
    Panel(m, padding = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { CardTitle(Lucide.TrendingUp, "Пики поездки", info) }
            T("сброс", LocalCar.current.secondary, C.Sub, maxLines = 1, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(C.CardHi)
                .clickable { Repo.peaks.value = com.o2z.subidash.light.service.Peaks() }.padding(horizontal = 8.dp, vertical = 3.dp))
        }
        val rows = listOfNotNull(
            p.boostBar?.let { "наддув" to "%.2f бар".format(it) },
            p.mafGs?.let { "MAF" to "%.0f г/с".format(it) },
            p.loadGRev?.let { "нагрузка" to "%.2f г/об".format(it) },
            p.rpm?.let { "обороты" to "$it" },
            p.speedKmh?.let { "скорость" to com.o2z.subidash.light.data.DistanceUnits.speedText(it) },
            p.intakeC?.let { "впуск" to "$it°" },
            p.coolantC?.let { "ОЖ" to "$it°" },
            (p.atfC ?: tcu?.atfC)?.takeIf { p.atfC != null }?.let { "ATF" to "$it°" },
            p.knockDeg?.takeIf { it != 0f }?.let { "детонация" to "%.1f°".format(it) },
            p.leanAfrUnderBoost?.let { "AFR под наддувом" to "%.1f".format(it) },
        )
        Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.SpaceEvenly) {
            if (rows.isEmpty()) T("—", LocalCar.current.secondary, C.Sub)
            rows.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth()) {
                    pair.forEach { (k, v) ->
                        // the value whole, the name with what is left, and room before the next pair
                        Row(Modifier.weight(1f).padding(end = 10.dp)) {
                            FitText("$k ", LocalCar.current.secondary, Modifier.weight(1f, fill = false), C.Sub)
                            FitText(v, LocalCar.current.secondary, Modifier.weight(1f, fill = false), weight = FontWeight.SemiBold)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun TurboCard(info: String, m: Modifier) {
    val g by Repo.guard.collectAsStateWithLifecycle()
    Card(m, Lucide.Activity, "Турбина и масло", info) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
            if (g.turbo) {
                Bar("жар", g.heat, 100f, if (g.heat > 60) C.Red else if (g.heat > 30) C.Orange else C.Green, " %.0f")
                FitText(when {
                    g.cooldownSec > 0 -> "подождите ${g.cooldownSec} с перед выключением"
                    g.heat > 12f -> "после остановки — ~${g.heat.toInt()} с на холостых"
                    else -> "можно глушить"
                }, LocalCar.current.secondary, Modifier.fillMaxWidth(), if (g.heat > 12f) C.Orange else C.Green)
            }
            FitText("масло ${g.oilC?.let { "${it.roundToInt()}°" } ?: "—"}${if (g.oilEstimated && g.oilC != null) " (оценка)" else ""}" +
                if (g.cold) " · не выше 3000 об/мин" else "", LocalCar.current.secondary, Modifier.fillMaxWidth(), if (g.cold) C.Orange else C.Text, maxLines = 2)
        }
    }
}

@Composable
fun ServiceCard(info: String, m: Modifier) {
    val version by Repo.maintenanceVersion.collectAsStateWithLifecycle()
    val data by Repo.dataVersion.collectAsStateWithLifecycle()
    // The odometer comes from the trips table; refresh on IO when trips or the plan change.
    val odoState = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Double?>(null) }
    androidx.compose.runtime.LaunchedEffect(version, data) {
        odoState.value = try { Maintenance.odometerOnIo() }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { null }
    }
    val odo = odoState.value
    val items = androidx.compose.runtime.remember(version) { Maintenance.items() }
    val now = System.currentTimeMillis()
    val next = items.filter { it.on }.maxByOrNull { it.used(odo, now) ?: -1f }
    Card(m, Lucide.Wrench, "Ближайшее ТО", info) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            if (odo == null || next?.used(odo, now) == null) {
                FitText("Введите пробег и даты в «Мониторинг» → «ТО»", LocalCar.current.secondary, Modifier.fillMaxWidth(), C.Sub, maxLines = 3)
            } else {
                val km = next.kmLeft(odo)?.roundToInt()
                val days = next.daysLeft(now)
                FitText(next.name, LocalCar.current.secondary, Modifier.fillMaxWidth(), maxLines = 2)
                FitText(listOfNotNull(km?.let { if (it < 0) "просрочено ${com.o2z.subidash.light.data.DistanceUnits.distanceText(-it.toDouble())}" else "через ${com.o2z.subidash.light.data.DistanceUnits.distanceText(it.toDouble())}" },
                    next.hoursLeft(Maintenance.hours())?.roundToInt()?.let { if (it < 0) "просрочено ${-it} м·ч" else "$it м·ч" },
                    days?.let { if (it < 0) "${-it} дн. назад" else "$it дн." }).joinToString(" · "), LocalCar.current.secondary, Modifier.fillMaxWidth(),
                    if (next.due(odo, now)) C.Orange else C.Sub)
            }
        }
    }
}

@Composable
private fun SensorCaption(row: SensorRow, reading: SensorReading) {
    FitText(reading.caption(row.source), 12.sp, Modifier.fillMaxWidth(),
        if (reading.issue == null) C.Sub else C.Orange, maxLines = 2,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

@Composable
fun SensorSlotCard(k: Int, info: String, m: Modifier) {
    val avail by Repo.rrAvailable.collectAsStateWithLifecycle()
    val catalog by Repo.rrCatalog.collectAsStateWithLifecycle()
    val rows = androidx.compose.runtime.remember(avail, catalog) { sensorRows(avail, catalog) }
    Repo.watchVersion.collectAsStateWithLifecycle().value
    Repo.slotVersion.collectAsStateWithLifecycle().value
    val chosen = Repo.settings.slot(k)
    val row = when {
        chosen.isEmpty() -> rows.asSequence().filter { it.param.id in Repo.settings.watchIds }.elementAtOrNull(k - 1)
        chosen.startsWith("rr:") -> rows.firstOrNull { it.param.id == chosen.removePrefix("rr:") }
        else -> null
    }
    val reading = row?.let {
        val id = it.param.id
        val polled by Repo.rrPolled.collectAsStateWithLifecycle()
        val values by Repo.rrValues.collectAsStateWithLifecycle()
        val conflicts by Repo.rrTrustConflicts.collectAsStateWithLifecycle()
        Repo.rrAgeTick.collectAsStateWithLifecycle().value
        Repo.live.collectAsStateWithLifecycle().value.timeMs
        it.reading(polled.filter { p -> p.id == id }, values[id], id in conflicts)
    }
    if (chosen.isNotEmpty()) {
        val ind = Metrics.of(chosen, avail)
        val v by metricSlot(rememberMetricCtx(), chosen to ind) { ind?.read(it) }
        Card(m, ind?.icon ?: Lucide.ListChecks, ind?.title ?: chosen.removePrefix("rr:"), info) {
            if (ind == null) FitText("Параметр появится, когда приложение подключится к машине", LocalCar.current.secondary, Modifier.fillMaxWidth(), C.Sub, maxLines = 3)
            else {
                val shown = v.takeIf { row == null || reading?.value != null }
                Column(Modifier.fillMaxSize()) {
                    FitValue(ind.text(shown), ind.unit, LocalCar.current.value.value, Modifier.fillMaxWidth().weight(1f), if (ind.warn(shown)) C.Orange else C.Ink, widest = "888.8")
                    if (row != null && reading != null) SensorCaption(row, reading)
                }
            }
        }
        return
    }
    val p = row?.param
    Card(m, Lucide.ListChecks, p?.name ?: "Датчик $k", info) {
        if (row == null || p == null || reading == null) FitText("Выберите показатель кнопкой со списком в режиме редактирования (долгое нажатие) " +
            "или отметьте параметр на экране «Датчики» — $k-й по списку появится здесь", LocalCar.current.secondary, Modifier.fillMaxSize(), C.Sub, maxLines = 4)
        else Column(Modifier.fillMaxSize()) {
            FitValue(row.displayText(reading.value), row.displayUnit, LocalCar.current.value.value, Modifier.fillMaxWidth().weight(1f), widest = "888.8")
            SensorCaption(row, reading)
        }
    }
}

/** Pick what the «Датчик [k]» card shows: any value of the app or a parameter ticked on «Датчики». */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SlotPicker(k: Int, onClose: () -> Unit) {
    val groups = rememberIndicatorGroups()
    Repo.slotVersion.collectAsStateWithLifecycle().value
    val chosen = Repo.settings.slot(k)
    CarDialog(onClose, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(760.dp).heightIn(max = minOf(560f, canvasScreen().screenHeightDp * 0.94f).dp).clip(RoundedCornerShape(16.dp)).background(C.Sheet)
                .border(1.dp, C.Border, RoundedCornerShape(16.dp)).padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                T("Датчик $k: что показывать", 18.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Chip("По списку «Датчики»", chosen.isEmpty(), { Repo.settings.setSlot(k, "") })
                Spacer(Modifier.width(8.dp))
                Chip("Готово", true, onClose)
            }
            Spacer(Modifier.height(8.dp))
            Column(Modifier.cueScroll()) {
                groups.forEach { (group, list) ->
                    T(group, 12.sp, C.Sub, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        list.forEach { ind -> Chip(ind.title, ind.id == chosen, { Repo.settings.setSlot(k, ind.id) }, ind.icon) }
                    }
                }
            }
        }
    }
}

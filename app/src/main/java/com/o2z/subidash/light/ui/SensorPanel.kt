package com.o2z.subidash.light.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.service.ruleKey
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

@Composable
internal fun SensorPanel(
    modifier: Modifier, full: Boolean, expand: (Boolean) -> Unit,
    rows: List<SensorRow>, readings: Map<String, SensorReading>, extrema: SensorExtrema,
    canPrioritize: Boolean, priorities: Set<String>, hasCatalog: Boolean,
) {
    val settings = Repo.settings
    val session by Repo.rrSession.collectAsStateWithLifecycle()
    val vin by Repo.vin.collectAsStateWithLifecycle()
    val revision by settings.sensorRules.revision.collectAsStateWithLifecycle()
    val rules = remember(session, vin, revision) { settings.sensorRules.forCar(session, vin) }
    var editing by remember(rules) { mutableStateOf<SensorRow?>(null) }
    editing?.takeIf { it in rows }?.let { row ->
        SensorRuleDialog(row, rules, change = { rule ->
            if (session == Repo.rrSession.value && vin == Repo.vin.value)
                settings.sensorRules.change(rules, row.param.ruleKey(), rule)
            editing = null
        }, close = { editing = null })
    }
    var tiles by remember { mutableStateOf(settings.sensorTiles) }
    val key = sensorZoomKey(tiles, full)
    var zoom by remember(key) { mutableFloatStateOf(sensorZoom(settings.sensorZoom(key))) }
    fun select(next: Boolean) {
        if (next == tiles) {
            zoom = 1f
            settings.setSensorZoom(key, zoom)
        } else {
            settings.sensorTiles = next
            tiles = next
        }
    }
    val list = rememberLazyListState()
    Panel(modifier, padding = 8.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip("Таблица", !tiles, { select(false) })
                Chip("Плитки", tiles, { select(true) })
                Chip(com.o2z.subidash.light.data.MixtureDisplay.selected.symbol, false, {
                    settings.mixtureLambda = !settings.mixtureLambda
                }, Lucide.ArrowLeftRight)
                if (zoom != 1f) Chip("${(zoom * 100).roundToInt()} %", false, { select(tiles) })
                ExtremaButton(com.o2z.subidash.light.data.ExtremaGroup.TABLE)
                InnovateButton()
            }
            IconTap(if (full) Lucide.Minimize2 else Lucide.Maximize2,
                if (full) "Свернуть панель" else "Весь экран", { expand(!full) })
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().pointerInput(key) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var changed = false
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.count { it.pressed } >= 2) {
                        val factor = event.calculateZoom()
                        if (factor.isFinite() && factor > 0f && factor != 1f) {
                            zoom = sensorZoom(zoom * factor)
                            changed = true
                        }
                        event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
                if (changed) settings.setSensorZoom(key, zoom)
            }
        }) {
            val floor = LocalCar.current.secondary.value
            val fontScale = LocalDensity.current.fontScale
            val layout = sensorLayout(maxWidth.value, maxHeight.value, rows.size, tiles, zoom, floor, fontScale)
            val lines = remember(rows, layout.columns) { rows.chunked(layout.columns) }
            LazyColumn(Modifier.fillMaxSize().scrollCue(list), state = list) {
                if (rows.isEmpty()) item {
                    T("Отметьте параметры слева. Они опрашиваются отдельным запросом и попадают в CSV-лог. " +
                        "На K-Line каждый параметр добавляет к циклу опроса примерно 15 мс, так что выбирайте нужное.", 13.sp, C.Sub)
                }
                if (!tiles && !layout.stacked && rows.isNotEmpty()) item {
                    Row(Modifier.fillMaxWidth()) {
                        FitText("Параметр", floor.sp, Modifier.weight(2.6f), C.Sub)
                        FitText("Мин", floor.sp, Modifier.weight(1f), C.Sub)
                        FitText("Сейчас", floor.sp, Modifier.weight(1.4f), C.Sub)
                        FitText("Макс", floor.sp, Modifier.weight(1f), C.Sub)
                        FitText("Ед.", floor.sp, Modifier.weight(1f), C.Sub)
                    }
                }
                items(lines, key = { it.first().key }) { line ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        line.forEach { row ->
                            val reading = readings[row.key] ?: SensorReading(issue = ReadingIssue.MISSING)
                            val priority = canPrioritize && reading.polled && row.param.target != 2
                            SensorCell(Modifier.weight(1f), row, reading, extrema, tiles, layout,
                                if (priority) row.param.id in priorities else null,
                                row.param.ruleKey() in rules.rules) { editing = row }
                        }
                        repeat(layout.columns - line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                item {
                    T("Два пальца меняют размер. Повторный выбор вида возвращает авторазмер.", 11.sp, C.Sub)
                    if (hasCatalog) T("Определения параметров: RomRaider (romraider.com), версия 370.", 10.sp, C.Sub)
                }
            }
        }
    }
}

@Composable
private fun SensorCell(
    modifier: Modifier, row: SensorRow, reading: SensorReading, extrema: SensorExtrema,
    tiles: Boolean, layout: SensorLayout, priority: Boolean?, hasRule: Boolean, edit: () -> Unit,
) {
    val p = row.param
    val low = extrema.mins[row.key]
    val high = extrema.maxs[row.key]
    val label = LocalCar.current.secondary
    val number = layout.numberSp.sp
    val caption: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            row.mixture?.let { T(it.role, 11.sp, C.Violet) }
            T(p.sensorTitle, 14.sp, weight = FontWeight.Medium)
            row.definition?.let { T(it.label, 11.sp, if (it.caution) C.Orange else C.Sub) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T(reading.caption(row.source), 11.sp, if (reading.issue == null) C.Sub else C.Orange,
                    modifier = Modifier.weight(1f))
                if (row.param.externalSource == null &&
                    (row.definition == SensorDefinition.EXACT || row.definition == SensorDefinition.GENERAL)) {
                    IconTap(Lucide.Bell, "Предупреждение датчика", edit, tint = if (hasRule) C.Violet else C.Sub,
                        enabled = hasRule || (reading.polled && reading.issue != ReadingIssue.AMBIGUOUS))
                }
                if (priority != null) Chip(if (priority) "Чаще" else "Обычно", priority, {
                    val settings = Repo.settings
                    settings.priorityIds = if (priority) settings.priorityIds - p.id else settings.priorityIds + p.id
                })
            }
        }
    }
    val padded = modifier.padding(vertical = layout.padding.dp)
    val now = row.displayText(reading.value)
    val unit = row.displayUnit
    if (tiles) {
        Column(padded.clip(RoundedCornerShape(10.dp)).background(C.CardHi).padding(8.dp)) {
            caption(Modifier.fillMaxWidth())
            FitText("$now $unit", number, Modifier.fillMaxWidth(), C.Text, FontWeight.Bold, maxLines = 2)
            val position = rangePosition(reading.value, low, high)
            Box(Modifier.fillMaxWidth().height(5.dp).background(C.Border)) {
                if (position != null) Box(Modifier.fillMaxHeight().fillMaxWidth(position).background(C.Violet))
            }
            Row(Modifier.fillMaxWidth()) {
                FitText("↓ " + row.displayText(low), label, Modifier.weight(1f), C.Sub)
                FitText("↑ " + row.displayText(high), label, Modifier.weight(1f), C.Sub)
            }
        }
    } else if (layout.stacked) {
        Column(padded) {
            caption(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FitText("↓ " + row.displayText(low), label, Modifier.weight(1f), C.Sub)
                FitText("$now $unit", number, Modifier.weight(1.7f), C.Text, FontWeight.SemiBold, maxLines = 2)
                FitText("↑ " + row.displayText(high), label, Modifier.weight(1f), C.Sub)
            }
        }
    } else Row(padded, verticalAlignment = Alignment.CenterVertically) {
        caption(Modifier.weight(2.6f))
        FitText(row.displayText(low), label, Modifier.weight(1f), C.Sub)
        FitText(now, number, Modifier.weight(1.4f), C.Text, FontWeight.SemiBold)
        FitText(row.displayText(high), label, Modifier.weight(1f), C.Sub)
        FitText(unit, label, Modifier.weight(1f), C.Sub, maxLines = 2)
    }
}

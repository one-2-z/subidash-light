package com.o2z.subidash.light.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.rom.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.Locale

internal data class ShownPulls(val date: String?, val layer: PullLayer)

internal fun pullDegrees(cell: PullCell) = String.format(Locale.US, "%.2f°", cell.deepest.degrees)

@Composable
internal fun PullPeriodSheet(
    axes: RomKnock?, doc: RomDocument, dirty: Boolean, active: ShownPulls?,
    dismiss: () -> Unit, select: (ShownPulls?) -> Unit,
) {
    val app = LocalContext.current.applicationContext
    val selected = doc.selected
    val binding = remember(doc) {
        selected?.let { RomBinding(it.internalId, doc.image.hash, it.hash) }
    }
    var periods by remember { mutableStateOf<List<PullPeriod>?>(null) }
    var failure by remember { mutableStateOf(false) }
    var requested by remember { mutableStateOf<PullPeriod?>(null) }
    LaunchedEffect(doc, axes, dirty) {
        if (axes == null || binding == null || dirty) return@LaunchedEffect
        try {
            periods = withContext(Dispatchers.IO) {
                FirmwarePulls.read(app.getExternalFilesDir(null), Repo.knock.value)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failure = true
        }
    }
    LaunchedEffect(requested) {
        val period = requested ?: return@LaunchedEffect
        if (axes != null && binding != null && !dirty) {
            val layer = withContext(Dispatchers.Default) { axes.map(binding, period.events, period.manual) }
            select(ShownPulls(period.date, layer))
        }
    }
    CarSheet(dismiss, 520.dp, scroll = true) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T("Откаты на карте", 18.sp, weight = FontWeight.Bold)
            T(I18n.raw("${doc.image.name} · SHA-256 ${doc.image.hash.take(16)}"), 14.sp, C.Violet)
            val list = periods
            when {
                axes == null || binding == null -> T("Нужны числовые оси оборотов и нагрузки в г/об.")
                dirty -> T("Для привязки событий откройте сохранённую версию без правок.")
                failure -> T("Не удалось прочитать журнал откатов", 14.sp, C.Red)
                list == null || requested != null -> T("Чтение…")
                list.isEmpty() -> T("Нет подходящих данных", 15.sp, C.Sub)
                else -> {
                    if (list.any { it.manual })
                        T("Без хеша ROM версия не подтверждена. Выберите только период, когда использовался этот файл.", 14.sp, C.Orange)
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(list) { period ->
                            val source = period.date?.let { "knock.csv · $it" } ?: tr("За поездку")
                            val mode = if (period.manual) tr("Сопоставить вручную") else tr("По хешу ROM")
                            val count = period.events.size
                            Panel(Modifier.fillMaxWidth().clickable { requested = period }, padding = 12.dp) {
                                T(I18n.raw("$source · ×$count"), 15.sp, weight = FontWeight.Medium)
                                T(I18n.raw(mode), 13.sp, if (period.manual) C.Orange else C.Green)
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (active != null) Chip("Убрать слой", false, { select(null) })
                Chip("Закрыть", false, dismiss)
            }
        }
    }
}

@Composable
internal fun PullLegend(shown: ShownPulls, selected: Int?, hide: () -> Unit) {
    val layer = shown.layer
    val cell = selected?.let { layer.cells[it] }
    var details by remember(shown, selected) { mutableStateOf(false) }
    val period = shown.date ?: tr("За поездку")
    val mapped = if (layer.mapped == 0) tr("Нет подходящих данных") else "${tr("На карте")} ${layer.mapped}"
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable { details = true }) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                T(I18n.raw("$mapped · ${tr("Исключено")} ${layer.excluded}"), 14.sp, C.Text, FontWeight.Medium)
                T("● > −3°", 13.sp, C.Orange)
                T("● ≤ −3°", 13.sp, C.Red)
            }
            val label = if (layer.manual) tr("Версия не подтверждена") else tr("По хешу ROM")
            val detail = cell?.let { " · ×${it.count} · ${pullDegrees(it)}" }.orEmpty()
            T(I18n.raw("$period · $label$detail"), 13.sp, if (layer.manual) C.Orange else C.Sub)
        }
        Chip("Сводка", false, { details = true })
        Chip("×", false, hide)
    }
    if (details) CarSheet({ details = false }, 480.dp, scroll = true) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T("Откаты на карте", 18.sp, weight = FontWeight.Bold)
            T(I18n.raw("$period · $mapped"), 15.sp, C.Violet)
            T(I18n.raw("${tr("Вне осей")} ${layer.outside} · ${tr("Пропуски и толчки")} ${layer.incomplete}"), 14.sp)
            T(I18n.raw("${tr("Другая привязка")} ${layer.incompatible}"), 14.sp)
            T("Число событий и самый глубокий откат показаны в ближайшей ячейке.", 14.sp, C.Sub)
            val focus = if (selected == null) layer.cells.values.minByOrNull { it.deepest.degrees!! } else cell
            if (focus == null) T("Нет подходящих данных", 14.sp, C.Sub)
            else Panel(Modifier.fillMaxWidth(), padding = 12.dp) {
                T(if (selected == null) "Самый глубокий откат" else "Выбранная ячейка", 15.sp, weight = FontWeight.Bold)
                val e = focus.deepest
                val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(e.time))
                T(I18n.raw("×${focus.count} · ${pullDegrees(focus)} · $date"), 15.sp, C.Orange)
                T(I18n.raw("${e.rpm!!.toInt()} rpm · ${e.load} g/rev · ${e.source ?: tr("Источник неизвестен")}"), 14.sp)
                val boost = e.boostKpa?.let { "$it kPa" } ?: tr("Нет данных")
                val afr = e.afr?.toString() ?: tr("Нет данных")
                T(I18n.raw("${tr("Наддув / разрежение")} · $boost"), 14.sp)
                T(I18n.raw("AFR · $afr"), 14.sp)
            }
            Chip("Закрыть", false, { details = false })
        }
    }
}

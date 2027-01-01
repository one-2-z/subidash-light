package com.o2z.subidash.light.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.service.LogDirs
import com.o2z.subidash.light.data.KnockEvent
import com.o2z.subidash.light.service.runSuspendCatching
import com.o2z.subidash.light.ssm.RomRaider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.Locale

private fun seconds(value: Double) = String.format(Locale.ROOT, "%.3f", value)

internal fun LogCellScale.tint(value: Float, range: FloatArray?): Color {
    if (!value.isFinite()) return Color.Transparent
    return when (this) {
        LogCellScale.NEUTRAL -> Color.Transparent
        LogCellScale.IAM_ONE, LogCellScale.IAM_SIXTEEN -> {
            val ratio = if (this == LogCellScale.IAM_SIXTEEN) value / 16f else value
            if (ratio !in 0f..1f) Color.Transparent else iamColor(ratio.toDouble()).copy(alpha = 0.32f)
        }
        LogCellScale.PULL -> when {
            value <= KnockEvent.DEEP_DEG -> C.Red.copy(alpha = 0.45f)
            value < 0f -> C.Orange.copy(alpha = 0.28f)
            else -> Color.Transparent
        }
        LogCellScale.RELATIVE -> if (range != null && range[2] > range[0])
            lerp(C.Blue, C.Orange, ((value - range[0]) / (range[2] - range[0])).coerceIn(0f, 1f)).copy(alpha = 0.23f)
        else Color.Transparent
    }
}

@Composable
internal fun LogTable(
    data: LogData, picked: List<String>, rows: IntRange, cursor: Int?,
    select: (List<String>) -> Unit, seek: (Int) -> Unit,
) {
    var dialog by remember { mutableStateOf(false) }
    if (dialog) SeriesDialog(data.series, picked, null, { key ->
        select(if (key in picked) picked - key else picked + key)
    }) { dialog = false }
    val columns = remember(data, picked) {
        val byKey = data.series.associateBy { it.key }
        picked.mapNotNull(byKey::get)
    }
    val scales = remember(data, columns) { columns.map(data::tableScale) }
    val journal = data.knockDates != null
    var hideLow by remember(data) { mutableStateOf(false) }
    val load = remember(data) { data.series.find { it.key == "load_g_rev" }?.v }
    fun lowLoad(row: Int) = KnockEvent.isLowLoad(load?.get(row))
    val filtered = remember(data, rows, hideLow) {
        if (journal && hideLow) rows.filterNot(::lowLoad) else null
    }
    val size = filtered?.size ?: (rows.last - rows.first + 1).coerceAtLeast(0)
    val summary = remember(columns, rows, journal) {
        if (journal) emptyList() else columns.map { stats(it.v, rows.first, rows.last + 1) }
    }
    val list = rememberLazyListState()
    LaunchedEffect(rows, hideLow) {
        val target = cursor ?: rows.first
        if (size > 0) list.scrollToItem((filtered?.indexOf(target) ?: (target - rows.first)).coerceIn(0, size - 1))
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Chip("Столбцы", false, { dialog = true })
            if (journal) {
                if (load != null) Chip("Скрыть ниже 0,45 г/об", hideLow, { hideLow = !hideLow })
            } else {
                T("Мин", 14.sp, C.Blue)
                T("Среднее", 14.sp, C.Sub)
                T("Макс", 14.sp, C.Orange)
                if (data.hasTime && !rows.isEmpty()) FitText(seconds(data.t[rows.first]) + " – " + seconds(data.t[rows.last]) + " " +
                    com.o2z.subidash.light.data.tr("с"), 13.sp, Modifier.weight(1f), C.Sub)
            }
        }
        if (data.knockSources != null && remember(data) { "FBKC*" in data.knockSources }) {
            T("FBKC* — сигнал из определения родственной прошивки.", 13.sp, C.Sub)
        }
        if (rows.isEmpty()) { T("На участке нет записей.", 14.sp, C.Sub); return@Column }
        if (columns.isEmpty()) { T("Выберите столбцы таблицы.", 14.sp, C.Sub); return@Column }
        if (size == 0) { T("Все откаты скрыты фильтром.", 14.sp, C.Sub); return@Column }
        val timeWidth = if (journal) 190.dp else 144.dp
        val width = timeWidth + 245.dp * columns.size + if (data.knockSources != null) 208.dp else 0.dp
        Column(Modifier.weight(1f).horizontalScroll(rememberScrollState()).width(width)) {
            Row(Modifier.fillMaxWidth().background(C.CardHi).padding(vertical = 6.dp)) {
                T(if (journal) "Дата и время" else if (data.hasTime) "Время, с" else "Строка №", 14.sp, C.Sub, modifier = Modifier.width(timeWidth))
                if (data.knockSources != null) T("Источник", 14.sp, C.Sub, modifier = Modifier.width(208.dp))
                columns.forEachIndexed { i, s ->
                    Column(Modifier.width(245.dp).padding(horizontal = 4.dp)) {
                        FitText(s.title + if (s.unit.isEmpty()) "" else " · " + s.unit, 14.sp, Modifier.fillMaxWidth())
                        if (!journal) Row {
                            summary[i].forEachIndexed { n, value ->
                                FitText(logNumber(value), 12.sp, Modifier.weight(1f), when (n) {
                                    0 -> C.Blue
                                    2 -> C.Orange
                                    else -> C.Sub
                                })
                            }
                        }
                    }
                }
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f).scrollCue(list), state = list) {
                items(size) { offset ->
                    val row = filtered?.get(offset) ?: (rows.first + offset)
                    Row(Modifier.fillMaxWidth().background(if (row == cursor) C.Violet.copy(alpha = 0.22f) else Color.Transparent)
                        .clickable { seek(row) }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.width(timeWidth)) {
                            T(data.knockDates?.get(row) ?: if (data.hasTime) seconds(data.t[row]) else (data.firstRow + row + 1).toString(),
                                14.sp, if (row == cursor) C.Text else C.Sub)
                            if (journal && lowLoad(row)) T("малая нагрузка", 12.sp, C.Orange)
                        }
                        data.knockSources?.let { T(it[row].ifBlank { "—" }, 14.sp, modifier = Modifier.width(208.dp)) }
                        columns.forEachIndexed { i, s ->
                            val value = s.v[row]
                            val tint = scales[i].tint(value, summary.getOrNull(i))
                            T(logNumber(value), 15.sp, modifier = Modifier.width(245.dp).background(tint).padding(8.dp))
                        }
                    }
                }
            }
        }
    }
}

/** A document provider can be slow. Stop between blocks and remove the private copy on every exit. */
internal suspend fun <T> readImportedCsv(cacheDir: File, open: () -> InputStream, read: (File) -> T): T {
    val context = currentCoroutineContext()
    context.ensureActive()
    val tmp = File.createTempFile("compare-", ".csv", cacheDir)
    try {
        open().use { input ->
            tmp.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    context.ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    context.ensureActive()
                    output.write(buffer, 0, n)
                }
            }
        }
        context.ensureActive()
        return read(tmp)
    } finally {
        tmp.delete()
    }
}

@Composable
internal fun CompareLogs(primary: File, a: LogData, start: Double, end: Double, close: () -> Unit) {
    val context = LocalContext.current
    var local by remember { mutableStateOf<File?>(null) }
    var imported by remember { mutableStateOf<android.net.Uri?>(null) }
    var second by remember { mutableStateOf<LogData?>(null) }
    var label by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var noClock by remember { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { local = null; imported = uri }
    }
    LaunchedEffect(local, imported) {
        val file = local
        val uri = imported
        if (file == null && uri == null) return@LaunchedEffect
        error = false
        failure = null
        noClock = false
        runSuspendCatching {
            withContext(Dispatchers.IO) {
                val defs = RomRaider.load(context).associateBy { it.id }
                if (file != null) file.name to indexLog(file, context = coroutineContext).readWhole(defs, coroutineContext)
                else {
                    val source = requireNotNull(uri)
                    val name = context.contentResolver.query(source, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                        null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "CSV"
                    name to readImportedCsv(context.cacheDir, {
                        requireNotNull(context.contentResolver.openInputStream(source))
                    }) { tmp ->
                        indexLog(tmp, context = coroutineContext).readWhole(defs, coroutineContext)
                    }
                }
            }
        }.onSuccess { (name, loaded) ->
            label = name
            noClock = !loaded.hasTime
            second = loaded.takeIf { it.series.isNotEmpty() && it.hasTime }
            error = second == null
        }.onFailure {
            error = true
            failure = com.o2z.subidash.light.data.Failure.text(it, "Не удалось открыть файл")
        }
    }
    val b = second
    if (b == null) {
        val files by produceState(emptyList<File>(), primary) {
            value = withContext(Dispatchers.IO) {
                LogDirs.csvFiles(LogDirs.root(context)).filter { it != primary }.sortedByDescending { it.lastModified() }
            }
        }
        Column(Modifier.fillMaxSize()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip("Назад", false, close)
                Chip("Открыть CSV…", false, { runCatching {
                    open.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream"))
                }.onFailure { error = true } })
                T(when {
                    noClock -> "В этом файле нет однозначного времени."
                    error -> failure ?: "Не удалось открыть файл"
                    local != null || imported != null -> "читаю…"
                    else -> "Выберите второй лог"
                }, 14.sp, if (error) C.Orange else C.Sub)
            }
            LazyColumn {
                items(files) { file ->
                    T(file.parentFile?.name.orEmpty() + " / " + file.name, 15.sp, modifier = Modifier.fillMaxWidth()
                        .clickable { imported = null; local = file }.padding(12.dp))
                }
            }
        }
        return
    }
    val available = remember(a, b) {
        a.series.filter { x -> comparableUnit(x.unit) && b.series.any { it.unit == x.unit } }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Другой лог", false, { local = null; imported = null; second = null })
            T("A · " + primary.name, 13.sp, C.Blue)
            T("B · " + label, 13.sp, C.Orange)
        }
        if (available.isEmpty()) {
            T("Нет столбцов с совместимыми единицами.", 14.sp, C.Sub)
            return@Column
        }
        var left by remember(b) { mutableStateOf(available.first()) }
        val candidates = remember(b, left) { b.series.filter { it.unit == left.unit } }
        var right by remember(b, left) { mutableStateOf(matchingSeries(left, candidates)) }
        var choosing by remember { mutableStateOf(0) }
        var rpm by remember { mutableStateOf(false) }
        var offsetMs by remember { mutableStateOf(0L) }
        if (choosing != 0) {
            val options = if (choosing == 1) available else candidates
            val selected = if (choosing == 1) left else right
            CarAlertDialog(
                onDismissRequest = { choosing = 0 }, textScrolls = false,
                title = { T(if (choosing == 1) primary.name else label, 16.sp) },
                text = { LazyColumn {
                    items(options) { s ->
                        T(com.o2z.subidash.light.data.tr(s.title) + " · " + com.o2z.subidash.light.data.tr(s.unit), 15.sp, if (s == selected) C.Violet else C.Text,
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (choosing == 1) left = s else right = s
                                choosing = 0
                            }.padding(12.dp))
                    }
                } },
                confirmButton = { TextButton({ choosing = 0 }) { T("Готово", 14.sp, C.Violet) } },
                containerColor = C.Card, titleContentColor = C.Text, textContentColor = C.Text,
            )
        }
        val selectedB = right
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            @Composable fun RowScope.signal(label: String, color: Color, pick: Int) {
                FitText(label, 15.sp, Modifier.weight(1f).background(C.CardHi, Rounded)
                    .clickable { choosing = pick }.padding(horizontal = 8.dp, vertical = 14.dp), color)
            }
            signal("A · " + com.o2z.subidash.light.data.tr(left.title), C.Blue, 1)
            signal(selectedB?.let { "B · " + com.o2z.subidash.light.data.tr(it.title) }
                ?: com.o2z.subidash.light.data.tr("Выбрать B"), C.Orange, 2)
            Chip(if (rpm) "По оборотам" else "По времени", rpm, { rpm = !rpm },
                enabled = a.engineRpm != null && b.engineRpm != null)
        }
        if (selectedB == null) {
            T("Выберите показатель B для сравнения.", 14.sp, C.Sub)
            return@Column
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            T("B − A, " + com.o2z.subidash.light.data.tr("с"), 13.sp, C.Sub)
            Chip("−1", false, { offsetMs -= 1000 })
            Chip("−0.1", false, { offsetMs -= 100 })
            Chip("B " + seconds(offsetMs / 1000.0), false, { offsetMs = 0 })
            Chip("+0.1", false, { offsetMs += 100 })
            Chip("+1", false, { offsetMs += 1000 })
        }
        ComparisonPlot(a, b, left, selectedB, start, end, offsetMs / 1000.0, rpm)
    }
}

/** Manual offset selects the second time slice. RPM is not monotonic, so show observations without connecting passes. */
@Composable
private fun ColumnScope.ComparisonPlot(
    a: LogData, b: LogData, left: LogSeries, right: LogSeries, start: Double, end: Double, offset: Double, rpm: Boolean,
) {
    val sliceA = logWindow(a.t, start, end)
    val sliceB = logWindow(b.t, start + offset, end + offset)
    val rpmA = a.engineRpm
    val rpmB = b.engineRpm
    val range = remember(left, right, sliceA, sliceB, rpm) {
        var lo = Float.POSITIVE_INFINITY
        var hi = Float.NEGATIVE_INFINITY
        var minRpm = Float.POSITIVE_INFINITY
        var maxRpm = Float.NEGATIVE_INFINITY
        fun include(s: LogSeries, rows: IntRange, revs: FloatArray?): Boolean {
            var any = false
            for (i in rows) {
                val value = s.v[i]
                if (!value.isFinite()) continue
                if (rpm) {
                    val x = revs?.get(i)?.takeIf { it.isFinite() } ?: continue
                    minRpm = minOf(minRpm, x)
                    maxRpm = maxOf(maxRpm, x)
                }
                lo = minOf(lo, value)
                hi = maxOf(hi, value)
                any = true
            }
            return any
        }
        if (include(left, sliceA, rpmA) && include(right, sliceB, rpmB))
            axis(floatArrayOf(lo, 0f, hi)) to (minRpm to maxOf(maxRpm, minRpm + 1f))
        else null
    }
    if (range == null) {
        T("На участке нет данных для сравнения.", 14.sp, C.Sub)
        return
    }
    val (lo, hi) = range.first
    val (minRpm, maxRpm) = range.second
    Canvas(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp)) {
        val gutter = 50.dp.toPx()
        drawScale(lo, hi, gutter)
        inset(left = gutter, top = 0f, right = 4f, bottom = 0f) {
            fun plot(d: LogData, s: LogSeries, rows: IntRange, shift: Double, color: Color, grid: Boolean) {
                if (!rpm) {
                    drawSeries(d, s, rows.first, rows.last + 1, start + shift, end + shift, lo, hi, color, false, grid)
                    return
                }
                val revs = d.engineRpm ?: return
                for (i in rows) {
                    if (!revs[i].isFinite() || !s.v[i].isFinite()) continue
                    val x = (revs[i] - minRpm) / (maxRpm - minRpm) * size.width
                    val y = (hi - s.v[i]) / (hi - lo) * size.height
                    drawCircle(color, 2.5f, Offset(x, y), alpha = 0.7f)
                }
            }
            plot(a, left, sliceA, 0.0, C.Blue, true)
            plot(b, right, sliceB, offset, C.Orange, false)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        T(left.unit, 13.sp, C.Sub)
        T(if (rpm) logNumber(minRpm) else seconds(start), 13.sp)
        T(if (rpm) "об/мин" else "Время, с", 13.sp, C.Sub)
        T(if (rpm) logNumber(maxRpm) else seconds(end), 13.sp)
    }
}

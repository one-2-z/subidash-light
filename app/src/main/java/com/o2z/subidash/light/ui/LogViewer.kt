package com.o2z.subidash.light.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.composables.icons.lucide.*
import com.o2z.subidash.light.data.Failure
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.service.EventJournal
import com.o2z.subidash.light.service.runSuspendCatching
import com.o2z.subidash.light.service.CsvSnapshot
import com.o2z.subidash.light.service.LogColumns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** One numeric column of a CSV log; NaN where the cell was empty. */
internal class LogSeries(val key: String, val title: String, val unit: String, val group: String, val v: FloatArray,
    val externalName: String? = null) {
    val engineSpeed get() = unit == "об/мин" && (key == "rpm" ||
        title.lowercase(Locale.ROOT) in setOf("rpm", "engine speed", "engine rpm", "обороты", "обороты двигателя", "частота вращения двигателя"))
}

/**
 * A CSV log read back: [t] seconds from the first line, [startMs] the wall clock of the first line if known;
 * [sep] the file's separator and [timeCol] its time column (to cut a piece of the file out the same way).
 */
internal class LogData(val t: DoubleArray, val startMs: Long?, val series: List<LogSeries>, val sep: Char = ',', val timeCol: Int = 0,
    val knockSources: List<String>? = null, private val csvHeader: List<String> = emptyList(),
    private val csvRows: List<String>? = null, val gearbox: String? = null,
    val knockDates: List<String>? = null,
    /** Known continuous frames in one native file. Missing for imports and event journals. */
    val continuity: LogContinuity? = null, val firstRow: Int = 0) {

    fun csvWindow(rows: IntRange): CsvSnapshot? {
        if (!hasTime || csvRows == null || rows.isEmpty()) return null
        return CsvSnapshot(t[rows.first], t[rows.last], csvHeader, csvRows.slice(rows))
    }

    // The looser "own" heuristic also matches ordinary CSVs with a bare "time,iam" header.
    private val nativeIam = (csvHeader.firstOrNull() == LogColumns.TIME && csvHeader.lastOrNull() == LogColumns.EPOCH_MS) ||
        (csvHeader.firstOrNull() == "time" && csvHeader.lastOrNull() == LogColumns.T_MS)
    fun tableScale(column: LogSeries) = column.tableScale(nativeIam)
    val mapping = LogMapping(series)
    val hasTime get() = timeCol >= 0
    val engineRpm = mapping["rpm"]?.v
    val duration get() = if (t.isEmpty()) 0.0 else t.last() - t.first()
}

internal val logColors get() = listOf(C.Blue, C.Orange, C.Green, C.Violet,
    Color(0xFF19BCD1), Color(0xFFEC6396), Color(0xFFE4BA36), Color(0xFF9AAAF8))

/** Read a complete timeline, including rows beyond the old viewer limit. */
internal fun readLog(f: File, rr: Map<String, com.o2z.subidash.light.ssm.RrParam> = emptyMap(),
    reportFromRow: Int? = null): LogData = indexLog(f, reportFromRow).readWhole(rr)

private fun groupIcon(g: String): ImageVector = when (g) {
    "Двигатель" -> Lucide.Gauge
    "Топливо" -> Lucide.Fuel
    "Зажигание и детонация" -> Lucide.Zap
    "Наддув" -> Lucide.Fan
    "GPS" -> Lucide.Satellite
    "Перегрузки" -> Lucide.Crosshair
    "АКПП" -> Lucide.Cog
    "Уровень топлива" -> Lucide.Droplets
    "Датчики ЭБУ" -> Lucide.ListChecks
    "Покой" -> Lucide.Moon
    "Пуск" -> Lucide.Zap
    "Генератор" -> Lucide.BatteryCharging
    else -> Lucide.Activity
}

internal fun csvRange(start: Double, end: Double, count: Int): String =
    "%.3f – %.3f %s · %d".format(Locale.ROOT, start, end, com.o2z.subidash.light.data.tr("с"), count)

private fun clock(s: Double): String {
    val x = s.toLong().coerceAtLeast(0)
    return if (x >= 3600) "%d:%02d:%02d".format(x / 3600, x / 60 % 60, x % 60) else "%d:%02d".format(x / 60, x % 60)
}

internal fun logNumber(v: Float): String = when {
    v.isNaN() -> "—"
    kotlin.math.abs(v) >= 100 -> "%.0f".format(v)
    kotlin.math.abs(v) >= 10 -> "%.1f".format(v)
    else -> "%.2f".format(v)
}

/** "512 Б", "41 КБ", "3.2 МБ". */
fun fileSize(b: Long): String = when {
    b < 1024 -> "$b Б"
    b < 1024 * 1024 -> "${b / 1024} КБ"
    else -> "%.1f МБ".format(b / 1048576.0)
}

/** Hands the file to another app (Telegram, mail, Drive…) through a copy in the shared cache folder. */
private suspend fun shareLog(ctx: Context, file: File) {
    runSuspendCatching {
        shareLogCopy(file, { ctx.cacheDir }, { copy ->
            FileProvider.getUriForFile(ctx, ctx.packageName + ".files", copy, file.name)
        }) { uri ->
            val send = Intent(Intent.ACTION_SEND).setType("text/csv")
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(Intent.createChooser(send, tr("Отправить лог")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }.onFailure {
        val message = "Не удалось отправить: ${Failure.text(it)}"
        android.widget.Toast.makeText(ctx, tr(message), android.widget.Toast.LENGTH_LONG).show()
    }
}

private val LOG_NAME = Regex("""^(\d{4})-(\d{2})-(\d{2})_(\d{2})-(\d{2})(?:-\d{2})?(.*)\.csv$""")

/** A drive's log as the list shows it: «17.11.2026 16:00» for «2026-11-17_16-00-15.csv»; any other file keeps its name. */
fun logLabel(name: String): String {
    val m = LOG_NAME.matchEntire(name) ?: return name
    val (y, mo, d, h, mi, suffix) = m.destructured
    val rest = if (com.o2z.subidash.light.service.LogDirs.isEpisode(name))
        suffix.replace("_episode", com.o2z.subidash.light.data.tr("Эпизод")).replace('_', ' ')
    else suffix
    return "$d.$mo.$y $h:$mi" + rest.trim('_', '-', ' ').let { if (it.isEmpty()) "" else " · $it" }
}

/**
 * Saves or shares the file, and (with [onDeleted]) deletes it after a confirmation.
 */
@Composable
fun LogFileActions(
    file: File, small: Boolean = false, scope: CoroutineScope = rememberCoroutineScope(),
    onDeleted: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val current by com.o2z.subidash.light.data.Repo.logFile.collectAsStateWithLifecycle()
    val episode by com.o2z.subidash.light.data.Repo.episodeFile.collectAsStateWithLifecycle()
    val writing = file.name == current || file.name == episode
    var ask by remember(file) { mutableStateOf(false) }
    val busy = LogExports.busy(file)
    fun export(share: Boolean) {
        scope.launch {
            LogExports.run(file) {
                if (share) shareLog(ctx, file)
                else saveLog(ctx, file.name) { copyLog(file, it) }
            }
        }
    }
    if (small) {
        IconTap(Lucide.Download, "Скачать", side = 72.dp, onClick = { export(false) }, tint = C.Text, enabled = !busy)
        IconTap(Lucide.Share2, "Поделиться", side = 72.dp, onClick = { export(true) }, tint = C.Text, enabled = !busy)
        if (onDeleted != null) IconTap(Lucide.Trash2, "Удалить", side = 72.dp, onClick = { ask = true }, tint = C.Red, enabled = !writing && !busy)
    } else {
        Chip("Скачать", false, { export(false) }, Lucide.Download, enabled = !busy)
        Spacer(Modifier.width(6.dp))
        Chip("Поделиться", false, { export(true) }, Lucide.Share2, enabled = !busy)
        Spacer(Modifier.width(6.dp))
        if (onDeleted != null && !writing) {
            Spacer(Modifier.width(6.dp))
            Chip("Удалить", false, { ask = true }, Lucide.Trash2, enabled = !busy)
        }
    }
    if (ask && !writing && !busy) CarAlertDialog(
        onDismissRequest = { ask = false },
        containerColor = C.Card, titleContentColor = C.Text, textContentColor = C.Text,
        icon = { Icon(Lucide.Trash2, null, tint = C.Red, modifier = Modifier.size(26.dp)) },
        title = { T("Удалить лог?", 19.sp, weight = FontWeight.SemiBold) },
        text = {
            T("${file.name} (${fileSize(file.length())}) будет удалён с магнитолы. Это нельзя отменить." +
                if (file.name.startsWith("battery")) " Журнал на экране «АКБ» останется, новый файл начнётся с первой записи." else "", 14.sp)
        },
        confirmButton = {
            androidx.compose.material3.TextButton({
                ask = false
                scope.launch {
                    LogExports.run(file) {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                EventJournal.forFile(file)?.delete(file) ?: file.delete()
                            }.getOrDefault(false)
                        }
                        android.widget.Toast.makeText(ctx, tr(if (ok) "Удалено: ${file.name}" else "Не удалось удалить"), android.widget.Toast.LENGTH_SHORT).show()
                        if (ok) onDeleted?.invoke()
                    }
                }
            }) { Text("Удалить", color = C.Red) }
        },
        dismissButton = { androidx.compose.material3.TextButton({ ask = false }) { Text("Отмена", color = C.Sub) } },
    )
}

private fun requireDownloadAccess(ctx: Context) {
    if (android.os.Build.VERSION.SDK_INT < 29) {
        val perm = android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (ctx.checkSelfPermission(perm) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            (ctx as? android.app.Activity)?.requestPermissions(arrayOf(perm), 41)
            error("разрешите доступ к памяти и нажмите ещё раз")
        }
    }
}

/** The stream becomes visible in Downloads only once the CSV is complete. */
private suspend fun copyLogToDownloads(ctx: Context, name: String, write: suspend (OutputStream) -> Unit) {
    if (android.os.Build.VERSION.SDK_INT >= 29) {
        val resolver = ctx.contentResolver
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
            put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/csv")
            put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/SubiDash Light")
            put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException(CSV_CREATE_ERROR)
        writePendingLog(
            open = { resolver.openOutputStream(uri) },
            publish = {
                val ready = android.content.ContentValues().apply { put(android.provider.MediaStore.Downloads.IS_PENDING, 0) }
                if (resolver.update(uri, ready, null, null) != 1) throw IOException(CSV_CREATE_ERROR)
            },
            discard = { resolver.delete(uri, null, null) },
            write = write,
        )
    } else {
        @Suppress("DEPRECATION")
        val downloads = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
        writeLegacyLog(File(File(downloads, "SubiDash Light"), name), write)
    }
}

private suspend fun saveLog(ctx: Context, name: String, write: suspend (OutputStream) -> Unit) {
    val result = runSuspendCatching {
        requireDownloadAccess(ctx)
        withContext(Dispatchers.IO) { copyLogToDownloads(ctx, name, write) }
    }
    val msg = result.fold({ "Сохранено: Загрузки/SubiDash Light/$name" }, {
        com.o2z.subidash.light.ssm.SsmTrace.log("log save: $it")
        "Не удалось сохранить: ${Failure.text(it)}"
    })
    android.widget.Toast.makeText(ctx, tr(msg), android.widget.Toast.LENGTH_LONG).show()
}

/**
 * The log viewer of the «Лог» screen: up to four parameters on stacked charts over the time of the drive, a
 * cursor that shows the values at one moment (drag over the charts), and an overview strip of the whole file to
 * move the zoomed window.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun LogViewer(file: File, firstRow: Int = 0, onPick: ((CsvSnapshot) -> Unit)? = null, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val report = onPick != null
    var index by remember(file, firstRow, report) { mutableStateOf<LogIndex?>(null) }
    var page by remember(file, firstRow, report) { mutableIntStateOf(0) }
    // Drop the old arrays, zoom and cursor before loading a different range.
    androidx.compose.runtime.key(file, firstRow, report, page) {
        var data by remember { mutableStateOf<LogData?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(Unit) {
            com.o2z.subidash.light.service.runSuspendCatching {
                withContext(Dispatchers.IO) {
                    val source = index ?: indexLog(file, firstRow.takeIf { report }, context = coroutineContext)
                    val defs = com.o2z.subidash.light.ssm.RomRaider.load(ctx).associateBy { it.id }
                    source to source.readPage(page, defs, coroutineContext)
                }
            }.onSuccess { (source, loaded) ->
                index = source
                data = loaded
            }.onFailure {
                com.o2z.subidash.light.ssm.SsmTrace.log("log read: $it")
                error = com.o2z.subidash.light.data.Failure.text(it, "файл испорчен")
            }
        }
        LogViewerPage(file, data, error, index, page, { page = it }, onPick, onClose)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun LogViewerPage(
    file: File, data: LogData?, error: String?, index: LogIndex?, page: Int, navigate: (Int) -> Unit,
    onPick: ((CsvSnapshot) -> Unit)?, onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val saving = LogExports.busy(file)
    val car = LocalCar.current
    val limit = ((canvasScreen().screenHeightDp - 260) / if (car.small) 155 else 90).coerceIn(2, 8)
    var table by remember(file) { mutableStateOf(file.name.equals("knock.csv", ignoreCase = true)) }
    var compare by remember(file) { mutableStateOf(false) }
    var review by remember(file) { mutableStateOf(false) }
    fun back() {
        when {
            review -> review = false
            compare -> compare = false
            else -> onClose()
        }
    }
    androidx.activity.compose.BackHandler { back() }
    var tableColumns by remember(file) { mutableStateOf<List<String>?>(null) }
    var picked by remember(file) { mutableStateOf(listOf<String>()) }
    // the window shown: centre and width as fractions of the whole file
    var zoom by remember(file) { mutableFloatStateOf(1f) }
    var centre by remember(file) { mutableFloatStateOf(0.5f) }
    var cursor by remember(file) { mutableFloatStateOf(0.5f) } // 0…1 across the window
    // all picked lines on one tall chart (each in its own scale), and a value scale over the whole file
    var together by remember { mutableStateOf(false) }
    var wholeScale by remember { mutableStateOf(false) }
    val d = data
    val timed = d?.hasTime == true && d.series.isNotEmpty()
    // The chart, table, scissors and report all use this same closed time interval.
    val total = d?.duration?.takeIf { it > 0.0 } ?: 1.0
    val half = 0.5f / zoom
    val c = centre.coerceIn(half, 1f - half)
    val start = d?.t?.firstOrNull() ?: 0.0
    val w0 = start + (c - half) * total
    val w1 = start + (c + half) * total
    var focused by remember(file, w0, w1) { mutableStateOf<Int?>(null) }
    val rows = if (d == null) IntRange.EMPTY else logWindow(d.t, w0, w1)
    LaunchedEffect(d, limit) {
        if (d != null && picked.isEmpty()) {
            val pref = listOf("rpm", "speed_kmh", "boost_kpa", "coolant_c", "resting", "crank", "charging", "atf_c")
            picked = (pref.filter { k -> d.series.any { it.key == k } } + d.series.map { it.key }).distinct().take(minOf(3, limit))
        } else picked = picked.take(limit)
    }

    Column(Modifier.fillMaxSize()) {
        // Keep all nine file and interval controls within a 7-inch display.
        Row(Modifier.fillMaxWidth().clip(Rounded).panelFill().border(1.dp, C.Border, Rounded)
            .padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).clickable { back() }, contentAlignment = Alignment.Center) {
                Icon(Lucide.ArrowLeft, null, tint = C.Text, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(6.dp))
            Icon(Lucide.FileSpreadsheet, null, tint = C.Violet, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                T(file.name, 15.sp, weight = FontWeight.SemiBold, maxLines = 1)
                val info = d?.let {
                    val startLabel = it.startMs?.let { ms -> SimpleDateFormat("d MMM, HH:mm", Locale.forLanguageTag(if (com.o2z.subidash.light.data.I18n.english) "en" else "ru")).format(Date(ms + (start * 1000).toLong())) + " · " } ?: ""
                    if (!it.hasTime) com.o2z.subidash.light.data.tr("Нет однозначного времени. Показаны строки.")
                    else "$startLabel${clock(it.duration)} · ${it.t.size} строк · ${fileSize(requireNotNull(index).length)}"
                } ?: (error?.let { "не удалось прочитать: $it" } ?: "читаю…")
                val detail = when {
                    onPick == null || d == null || !timed -> info
                    zoom == 1f -> "Увеличьте график для выбора участка."
                    rows.isEmpty() -> "На участке нет записей."
                    else -> csvRange(d.t[rows.first], d.t[rows.last], rows.last - rows.first + 1)
                }
                T(detail, 12.sp, C.Sub, maxLines = 1)
            }
            IconTap(if (table) Lucide.ChartLine else Lucide.Table, com.o2z.subidash.light.data.tr(if (table) "Графики" else "Таблица"),
                { review = false; compare = false; table = !table }, side = 72.dp, tint = C.Text, enabled = timed)
            if (onPick == null) IconTap(Lucide.Layers, com.o2z.subidash.light.data.tr("Сравнить"), { review = false; compare = !compare }, side = 72.dp, tint = C.Violet, enabled = timed)
            IconTap(Lucide.ZoomOut, com.o2z.subidash.light.data.tr("Уменьшить"), { zoom = (zoom / 2f).coerceAtLeast(1f) }, side = 72.dp, tint = C.Text, enabled = zoom > 1f)
            IconTap(Lucide.ZoomIn, com.o2z.subidash.light.data.tr("Увеличить"), { centre = windowAt(centre, zoom, cursor); zoom = (zoom * 2f).coerceAtMost(256f); cursor = 0.5f }, side = 72.dp, tint = C.Text, enabled = timed && zoom < 256f)
            IconTap(Lucide.Maximize2, com.o2z.subidash.light.data.tr("Весь график"), { zoom = 1f; centre = 0.5f }, side = 72.dp, tint = C.Text, enabled = zoom > 1f)
            val canSelect = timed && zoom > 1f && !rows.isEmpty()
            if (onPick != null) {
                Chip("В отчёт", false, { d?.csvWindow(rows)?.let(onPick) }, enabled = canSelect)
            } else {
                IconTap(Lucide.Scissors, com.o2z.subidash.light.data.tr("Сохранить показанный отрезок"), {
                    if (d != null && index != null && !saving) {
                        scope.launch {
                            LogExports.run(file) { saveWindow(ctx, index, index.pages[page], d, rows) }
                        }
                    }
                }, side = 72.dp, tint = C.Text, enabled = canSelect && !saving)
                Spacer(Modifier.width(6.dp))
                LogFileActions(file, small = true, onDeleted = onClose)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (index != null && index.pages.size > 1) {
            val part = index.pages[page]
            val last = index.pages.lastIndex
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("«", false, { navigate(0) }, enabled = page > 0 && !saving)
                Chip("‹", false, { navigate(page - 1) }, enabled = page > 0 && !saving)
                FitText("Строки ${part.first + 1}–${part.first + part.count} / ${index.endRow}",
                    14.sp, Modifier.weight(1f), C.Sub)
                Chip("›", false, { navigate(page + 1) }, enabled = page < last && !saving)
                Chip("»", false, { navigate(last) }, enabled = page < last && !saving)
            }
        }
        if (d == null) return@Column
        if (d.series.isEmpty()) { T("В файле нет данных.", 14.sp, C.Sub); return@Column }

        // the window shown and the moment under the cursor, for the charts and the map
        val n = d.t.size
        val i0 = rows.first
        val i1 = rows.last + 1
        val at = w0 + cursor * (w1 - w0)
        val ic = logCursor(d.t, rows, at, focused)
        if (review) {
            LogReviewScreen(d, rows, onPick != null && zoom > 1f, { review = false }) { event ->
                picked = event.keys.take(limit)
                cursor = logPosition(d.t, event.row, w0, w1)
                focused = event.row
                review = false
            }
            return@Column
        }
        if (compare) {
            CompareLogs(file, d, w0, w1) { compare = false }
            return@Column
        }
        if (table || !d.hasTime) {
            val defaultColumns = if (d.knockDates != null) d.series.map { it.key } else picked
            LogTable(d, tableColumns ?: defaultColumns, rows, if (d.hasTime) ic else null, { tableColumns = it }) { i ->
                focused = i
                cursor = logPosition(d.t, i, w0, w1)
            }
            return@Column
        }
        // a log with GPS: where the car was, the dot follows the cursor
        val track = remember(d) {
            val la = d.series.firstOrNull { it.key == "gps_lat" }
            val lo = d.series.firstOrNull { it.key == "gps_lon" }
            if (la == null || lo == null) null
            else Track(DoubleArray(n) { la.v[it].toDouble() }, DoubleArray(n) { lo.v[it].toDouble() }).takeIf { it.any }
        }

        var pickAll by remember(file) { mutableStateOf(false) }
        fun toggle(key: String) {
            val i = picked.indexOf(key)
            picked = if (i >= 0) picked - key else (picked + key).takeLast(limit)
        }
        if (pickAll) SeriesDialog(d.series, picked, limit, ::toggle) { pickAll = false }

        Row(Modifier.fillMaxSize()) {
            // on a 600-high screen the 250 dp map left the parameters a strip of two rows: it gives way on low screens
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.width(if (LocalCar.current.small) 310.dp else 300.dp).fillMaxHeight()) {
            val mapHeight = (maxHeight * 0.42f).coerceIn(150.dp, 250.dp)
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (track != null) Panel(Modifier.fillMaxWidth().height(mapHeight), padding = 8.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Lucide.Map, null, tint = C.Violet, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        T("Траектория", 13.sp, C.Sub, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        T("нажмите на точку", 11.sp, C.Sub)
                    }
                    // a tap (or a finger moved) on the track puts the charts' cursor at that moment
                    fun seek(size: androidx.compose.ui.unit.IntSize, p: Offset) {
                        val fit = TrackFit.of(listOf(track), null, size.width.toFloat(), size.height.toFloat()) ?: return
                        val i = fit.nearest(track, p) ?: return
                        val t = d.t[i]
                        // a moment outside the zoomed window: the window moves to it
                        val cc = ((t - d.t.first()) / total).toFloat().coerceIn(half, 1f - half)
                        if (t < w0 || t > w1) centre = cc
                        val a = if (t < w0 || t > w1) d.t.first() + (cc - half) * total else w0
                        val b = if (t < w0 || t > w1) d.t.first() + (cc + half) * total else w1
                        focused = null
                        cursor = ((t - a) / (b - a)).toFloat().coerceIn(0f, 1f)
                    }
                    Canvas(
                        Modifier.fillMaxWidth().weight(1f)
                            .pointerInput(track, zoom, centre) { detectTapGestures { p -> seek(size, p) } }
                            .pointerInput(track, zoom, centre) { detectDragGestures { ch, _ -> seek(size, ch.position) } },
                    ) {
                        drawTracks(listOf(TrackLine(track, C.Violet, 3.5f, hi = if (zoom > 1f) i0 until i1 else null, mark = ic, start = true, finish = true)))
                    }
                }
                // parameters to show
                Panel(Modifier.fillMaxWidth().weight(1f), padding = 12.dp) {
                    // a driver did not notice the list scrolls: the whole list opens wide on a tap, a bar and «ещё ниже» mark the rest
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Chip("Разбор", false, { review = true })
                            T("${picked.size} / $limit", 12.sp, if (picked.size >= limit) C.Orange else C.Sub)
                        }
                        Chip("Все ${d.series.size}", false, { pickAll = true }, Lucide.LayoutGrid)
                    }
                    Spacer(Modifier.height(8.dp))
                    val list = rememberScrollState()
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        Column(Modifier.fillMaxSize().cueScroll(null, list), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SeriesGroups(d.series, picked, ::toggle)
                        }
                        // gone at the end of the list, so it never hides the last chips
                        if (list.canScrollForward) MoreBelow(Modifier.align(Alignment.BottomCenter)) {
                            scope.launch { list.animateScrollTo(list.value + (list.viewportSize * 0.7f).toInt()) }
                        }
                    }
                }
            }
            }
            Spacer(Modifier.width(12.dp))
            Panel(Modifier.weight(1f).fillMaxHeight(), padding = 12.dp) {
                val shown = remember(d, picked) { picked.mapNotNull { k -> d.series.firstOrNull { it.key == k } } }

                // the moment under the cursor
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.Clock, null, tint = C.Sub, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    // the time of the record the values below are from
                    val moment = ic?.let { d.t[it] } ?: at
                    val wall = d.startMs?.let { "  ·  " + SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(it + (moment * 1000).toLong())) } ?: ""
                    T("${clock(moment)}$wall", 13.sp, C.Text, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    if (!LocalCar.current.small) T(if (zoom > 1f) "показано ${clock(w1 - w0)} из ${clock(total)}" else "палец: курсор, два пальца: масштаб", 12.sp, C.Sub, maxLines = 1)
                    Spacer(Modifier.width(8.dp))
                    if (shown.size > 1) { Chip("Вместе", together, { together = !together }, Lucide.Layers); Spacer(Modifier.width(6.dp)) }
                    Chip(if (LocalCar.current.small) "Весь лог" else "Шкала по всему логу", wholeScale, { wholeScale = !wholeScale }, Lucide.MoveVertical)
                }
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier.weight(1f).fillMaxWidth()
                        .pointerInput(file) {
                            // the plot starts after the lane padding and the value scale
                            val left = (LANE_PAD + GUTTER).toPx(); val right = LANE_PAD.toPx()
                            fun frac(x: Float) = ((x - left) / (size.width - left - right)).coerceIn(0f, 1f)
                            // one finger moves the cursor; two fingers zoom about the point between them and move the window
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                focused = null
                                cursor = frac(down.position.x)
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val pressed = ev.changes.filter { it.pressed }
                                    if (pressed.isEmpty()) break
                                    if (pressed.size >= 2) {
                                        val z = ev.calculateZoom()
                                        val pan = ev.calculatePan()
                                        val fx = frac(ev.calculateCentroid(useCurrent = true).x)
                                        val oldW = 1f / zoom
                                        val start = centre.coerceIn(oldW / 2, 1f - oldW / 2) - oldW / 2
                                        val p = start + fx * oldW
                                        val nz = (zoom * z).coerceIn(1f, 256f)
                                        val nw = 1f / nz
                                        val ns = p - fx * nw - pan.x / (size.width - left - right) * nw
                                        zoom = nz
                                        centre = (ns + nw / 2).coerceIn(nw / 2, 1f - nw / 2)
                                    } else cursor = frac(pressed[0].position.x)
                                    ev.changes.forEach { it.consume() }
                                }
                            }
                        },
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (shown.isEmpty()) T("Выберите параметры слева.", 14.sp, C.Sub)
                    if (together && shown.size > 1) {
                        OverlayLane(d, shown, picked, i0, i1, w0, w1, ic, cursor, wholeScale, n)
                        TimeAxis(w0, w1, d.startMs)
                        return@Column
                    }
                    shown.forEachIndexed { idx, s ->
                        val color = logColors[picked.indexOf(s.key)]
                        val stats = remember(s, i0, i1) { stats(s.v, i0, i1) }
                        val scaleStats = if (wholeScale) remember(s) { stats(s.v, 0, n) } else stats
                        val line = remember(s, color, scaleStats) { PlotLine(s, color, axis(scaleStats)) }
                        // the sample nearest to the cursor (the battery journal has one every few minutes)
                        val k = ic?.takeIf { s.v[it].isFinite() }
                        Column(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.CardHi)
                            .padding(horizontal = LANE_PAD, vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(9.dp).clip(CircleShape).background(color))
                                Spacer(Modifier.width(6.dp))
                                T(s.title, 13.sp, C.Sub, modifier = Modifier.weight(1f), maxLines = 1)
                                T(k?.let { logNumber(s.v[it]) } ?: "—", 16.sp, color, weight = FontWeight.Bold)
                                if (s.unit.isNotEmpty()) { Spacer(Modifier.width(3.dp)); T(s.unit, 11.sp, C.Sub) }
                                Spacer(Modifier.width(12.dp))
                                T("мин ${logNumber(stats[0])} · ср ${logNumber(stats[1])} · макс ${logNumber(stats[2])}", 11.sp, C.Sub)
                            }
                            PlotCanvas(Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp),
                                d, listOf(line), i0, i1, w0, w1, ic, cursor, fillFirst = idx == 0)
                        }
                    }
                    if (shown.isNotEmpty()) TimeAxis(w0, w1, d.startMs)
                }
                // the whole file, with the zoomed window marked; tap or drag to move it
                Spacer(Modifier.height(8.dp))
                val first = shown.firstOrNull() ?: d.series.first()
                val overview = remember(d, first, total) {
                    val (lo, hi) = axis(stats(first.v, 0, n))
                    Modifier.recordedPlot {
                        drawSeries(d, first, 0, n, start, start + total, lo, hi, C.Gray, fill = false)
                    }
                }
                Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp)).background(C.Card)
                    .border(1.dp, C.Border, RoundedCornerShape(8.dp))
                    .pointerInput(file) { detectTapGestures { p -> centre = (p.x / size.width).coerceIn(0f, 1f) } }
                    .pointerInput(file) { detectDragGestures { ch, _ -> centre = (ch.position.x / size.width).coerceIn(0f, 1f) } }) {
                    Canvas(Modifier.fillMaxSize().padding(vertical = 4.dp).then(overview)) {
                        if (zoom > 1f) {
                            val l = (c - half) * size.width
                            drawRect(C.Violet.copy(alpha = 0.22f), Offset(l, -4f), Size(size.width / zoom, size.height + 8f))
                            drawRect(C.Violet, Offset(l, -4f), Size(size.width / zoom, size.height + 8f), style = Stroke(2f))
                        }
                    }
                    val hm = SimpleDateFormat("HH:mm", Locale.US)
                    T(d.startMs?.let { hm.format(Date(it + (start * 1000).toLong())) } ?: clock(start), 10.sp, C.Sub,
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 2.dp))
                    T(d.startMs?.let { hm.format(Date(it + ((start + total) * 1000).toLong())) } ?: clock(start + total), 10.sp, C.Sub,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 2.dp))
                }
            }
        }
    }
}

/** The display list belongs to this canvas. A size/density change or an observed palette change rebuilds it. */
private fun Modifier.recordedPlot(paint: DrawScope.() -> Unit) = drawWithCache {
    val layer = obtainGraphicsLayer().apply { record { paint() } }
    onDrawBehind { drawLayer(layer) }
}

private data class PlotLine(val series: LogSeries, val color: Color, val range: Pair<Float, Float>)

/** Only the dashed line and markers move. Markers use the original row, never a two-pixel bucket. */
@Composable
private fun PlotCanvas(
    modifier: Modifier, d: LogData, lines: List<PlotLine>, i0: Int, i1: Int, w0: Double, w1: Double,
    ic: Int?, cursor: Float, fillFirst: Boolean,
) {
    val curves = remember(d, lines, i0, i1, w0, w1, fillFirst) {
        Modifier.recordedPlot {
            val gutter = GUTTER.toPx()
            val (lo, hi) = lines.first().range
            drawScale(lo, hi, gutter)
            inset(left = gutter, top = 0f, right = 0f, bottom = 0f) {
                lines.forEachIndexed { idx, (s, color, range) ->
                    drawSeries(d, s, i0, i1, w0, w1, range.first, range.second, color,
                        fill = fillFirst && idx == 0, grid = idx == 0)
                }
            }
        }
    }
    Canvas(modifier.then(curves)) {
        inset(left = GUTTER.toPx(), top = 0f, right = 0f, bottom = 0f) {
            val x = cursor * size.width
            drawLine(C.Text.copy(alpha = 0.7f), Offset(x, 0f), Offset(x, size.height), 1.5f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)))
            if (ic != null) {
                val px = ((d.t[ic] - w0) / (w1 - w0) * size.width).toFloat()
                for ((s, color, range) in lines) {
                    val v = s.v[ic]
                    if (!v.isFinite() || range.first.isNaN()) continue
                    val py = size.height - (v - range.first) / (range.second - range.first) * size.height
                    drawCircle(C.Ink, 6.5f, Offset(px, py))
                    drawCircle(color, 4.5f, Offset(px, py))
                }
            }
        }
    }
}

/**
 * The picked lines on one tall chart, each in its own scale (boost, throttle and knock side by side read easier than
 * four lanes of 100 px on a 600-high screen); the scale on the left is the first line's, in its colour.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.OverlayLane(
    d: LogData, shown: List<LogSeries>, picked: List<String>, i0: Int, i1: Int, w0: Double, w1: Double,
    ic: Int?, cursor: Float, wholeScale: Boolean, n: Int,
) {
    val from = if (wholeScale) 0 else i0
    val to = if (wholeScale) n else i1
    val colors = logColors
    val lanes = remember(shown, picked, colors, from, to) {
        shown.map { s -> PlotLine(s, colors[picked.indexOf(s.key)], axis(stats(s.v, from, to))) }
    }
    Column(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.CardHi)
        .padding(horizontal = LANE_PAD, vertical = 6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            lanes.forEach { (s, color, _) ->
                val k = ic?.takeIf { s.v[it].isFinite() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(color))
                    Spacer(Modifier.width(6.dp))
                    T(s.title, 13.sp, C.Sub, maxLines = 1)
                    Spacer(Modifier.width(6.dp))
                    T(k?.let { logNumber(s.v[it]) } ?: "—", 16.sp, color, weight = FontWeight.Bold)
                    if (s.unit.isNotEmpty()) { Spacer(Modifier.width(3.dp)); T(s.unit, 11.sp, C.Sub) }
                }
            }
        }
        PlotCanvas(Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp),
            d, lanes, i0, i1, w0, w1, ic, cursor, fillFirst = true)
    }
}

/**
 * Saves the rows in [window] as a file of their own with the same header, in
 * «Загрузки/SubiDash Light»: half a minute of a pull is easier to send than the whole drive.
 */
private suspend fun saveWindow(ctx: Context, index: LogIndex, page: LogPage, d: LogData, window: IntRange) {
    val a = clock(d.t[window.first]).replace(':', '-')
    val b = clock(d.t[window.last]).replace(':', '-')
    val name = "${index.file.nameWithoutExtension}_${a}_$b.csv"
    saveLog(ctx, name) { stream ->
        val writer = stream.bufferedWriter()
        index.writeWindow(page, window, writer, currentCoroutineContext())
        writer.flush()
    }
}

private val LANE_PAD = 10.dp
private val GUTTER = 40.dp

/**
 * The value range drawn: the samples' min…max with some room above and below (a value that never moved gets ±5 %),
 * widened so the three grid lines fall on round numbers (steps of 1, 2, 2.5 or 5 times a power of ten).
 */
internal fun axis(st: FloatArray): Pair<Float, Float> {
    val lo = st[0]; val hi = st[2]
    if (!lo.isFinite() || !hi.isFinite()) return Float.NaN to Float.NaN
    val pad = if (hi - lo < 1e-6f) maxOf(kotlin.math.abs(hi) * 0.05f, 0.5f) else (hi - lo) * 0.1f
    return niceRange(lo - pad, hi + pad)
}

/** [a]…[b] widened to four equal steps of a round size: the grid at the quarters reads 0, 50, 100… not 13.7. */
internal fun niceRange(a: Float, b: Float): Pair<Float, Float> {
    if (!(b > a) || a.isInfinite() || b.isInfinite()) return a to b
    var step = niceStep((b - a) / 4.0)
    repeat(4) {
        val lo = Math.floor(a / step) * step
        if (lo + 4 * step >= b) return lo.toFloat() to (lo + 4 * step).toFloat()
        step = niceStep(step * 1.01)
    }
    return a to b
}

/** The smallest of 1, 2, 2.5, 5 × 10ⁿ not below [x]. */
internal fun niceStep(x: Double): Double {
    val p = Math.pow(10.0, Math.floor(Math.log10(x)))
    return listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it * p >= x * 0.999999 } * p
}

/** Three values on the left of a lane, at the top, middle and bottom grid lines. */
internal fun DrawScope.drawScale(lo: Float, hi: Float, gutter: Float) {
    if (lo.isNaN()) return
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(200, 0x8E, 0x95, 0xAB); textSize = 10.dp.toPx(); textAlign = android.graphics.Paint.Align.RIGHT
    }
    val h = size.height
    for ((frac, v) in listOf(0.25f to hi - (hi - lo) * 0.25f, 0.5f to (lo + hi) / 2, 0.75f to lo + (hi - lo) * 0.25f)) {
        val label = logNumber(v).let { s -> if ('.' in s) s.trimEnd('0').trimEnd('.') else s }.let { if (it == "-0") "0" else it }
        drawContext.canvas.nativeCanvas.drawText(label, gutter - 6.dp.toPx(), h * frac + 4.dp.toPx(), paint)
    }
}

/** Times under the charts: clock time when the file has it, else time from the start. */
@Composable
private fun TimeAxis(w0: Double, w1: Double, startMs: Long?) {
    val fmt = SimpleDateFormat(if (w1 - w0 < 600) "HH:mm:ss" else "HH:mm", Locale.US)
    Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        val left = (LANE_PAD + GUTTER).toPx(); val right = LANE_PAD.toPx()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(200, 0x8E, 0x95, 0xAB); textSize = 10.dp.toPx()
        }
        for (k in 0..4) {
            val tt = w0 + (w1 - w0) * k / 4
            val label = startMs?.let { fmt.format(Date(it + (tt * 1000).toLong())) } ?: clock(tt)
            paint.textAlign = when (k) { 0 -> android.graphics.Paint.Align.LEFT; 4 -> android.graphics.Paint.Align.RIGHT; else -> android.graphics.Paint.Align.CENTER }
            drawContext.canvas.nativeCanvas.drawText(com.o2z.subidash.light.data.tr(label), left + (size.width - left - right) * k / 4, size.height - 2.dp.toPx(), paint)
        }
    }
}

/** Where the cursor is in the whole file (0…1): the zoomed-in window is centred there. */
private fun windowAt(centre: Float, zoom: Float, cursor: Float): Float {
    val half = 0.5f / zoom
    val c = centre.coerceIn(half, 1f - half)
    return c - half + cursor * 2 * half
}

/** One line per two pixels (the low and high of the samples there), broken where the log has a gap. */
internal fun DrawScope.drawSeries(
    data: LogData, series: LogSeries, i0: Int, i1: Int, w0: Double, w1: Double,
    min: Float, max: Float, color: Color, fill: Boolean, grid: Boolean = true,
) {
    val w = size.width; val h = size.height
    if (grid) for (k in 1..3) drawLine(C.Border.copy(alpha = 0.5f), Offset(0f, h * k / 4), Offset(w, h * k / 4), 1f)
    if (min.isNaN()) return
    val span = (max - min).takeIf { it > 0f } ?: 1f
    fun y(x: Float) = h - (x - min) / span * h
    val path = Path()
    var interrupted = false
    var pointCount = 0
    var firstX = 0f
    var lastX = 0f
    var lastY = 0f
    fun endSegment() {
        if (pointCount == 1) drawCircle(color, 3.5f, Offset(lastX, lastY))
        pointCount = 0
    }
    data.forEachPlotBucket(series, i0, i1, w0, w1, w) { x, lo, hi, start ->
        if (start) {
            if (pointCount > 0) {
                endSegment()
                interrupted = true
            }
            path.moveTo(x, y(lo))
            firstX = x
        } else path.lineTo(x, y(lo))
        lastX = x
        lastY = y(hi)
        if (hi != lo) path.lineTo(x, lastY)
        pointCount += if (hi == lo) 1 else 2
    }
    endSegment()
    if (fill && !interrupted && firstX < lastX) {
        val area = Path().apply { addPath(path); lineTo(lastX, h); lineTo(firstX, h); close() }
        drawPath(area, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(color.copy(alpha = 0.25f), Color.Transparent)))
    }
    drawPath(path, color, style = Stroke(2.5f))
}

/** The log's parameters by group, a chip each; a picked one in the colour of its chart. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SeriesGroups(series: List<LogSeries>, picked: List<String>, onToggle: (String) -> Unit) {
    series.groupBy { it.group }.forEach { (g, list) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(groupIcon(g), null, tint = C.Violet, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            T(g, 13.sp, C.Sub, weight = FontWeight.Medium)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            list.forEach { s ->
                val i = picked.indexOf(s.key)
                SeriesChip(s.title, if (i >= 0) logColors[i % logColors.size] else null) { onToggle(s.key) }
            }
        }
    }
}

/** All the parameters on the width of the screen, where most logs fit without scrolling. */
@Composable
internal fun SeriesDialog(series: List<LogSeries>, picked: List<String>, limit: Int?, onToggle: (String) -> Unit, onClose: () -> Unit) {
    CarAlertDialog(
        onDismissRequest = onClose, textScrolls = false,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.ChartLine, null, tint = C.Violet, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
                T("Параметры", 20.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                T("${picked.size} / ${limit ?: series.size}", 13.sp, if (picked.size == limit) C.Orange else C.Sub)
            }
        },
        text = {
            Column(Modifier.cueScroll(C.Card), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T(if (limit != null) "При достижении лимита новый график заменит первый." else "Выберите столбцы таблицы.", 13.sp, C.Sub)
                SeriesGroups(series, picked, onToggle)
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClose) { T("Готово", 14.sp, C.Violet) } },
        containerColor = C.Card, titleContentColor = C.Text, textContentColor = C.Text,
    )
}

/** A button over the bottom of a list that has more below: a tap scrolls on. */
@Composable
private fun MoreBelow(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = CircleShape
    Row(
        modifier.padding(bottom = 2.dp).heightIn(min = LocalMinTap.current).clip(shape).background(C.Card)
            .border(1.dp, C.Violet, shape).tapClickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        T("ещё ниже", 13.sp, C.Text, FontWeight.Medium)
        Spacer(Modifier.width(6.dp))
        Icon(Lucide.ChevronsDown, null, tint = C.Violet, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SeriesChip(text: String, color: Color?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        // a finger's target on a car screen: 48 dp high at least (it was about 30)
        Modifier.heightIn(min = LocalMinTap.current).clip(shape).background(if (color != null) color.copy(alpha = 0.18f) else C.CardHi)
            .border(1.dp, color ?: C.Border, shape).tapClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (color != null) { Box(Modifier.size(8.dp).clip(CircleShape).background(color)); Spacer(Modifier.width(6.dp)) }
        T(text, 13.sp, if (color != null) C.Text else C.Sub)
    }
}

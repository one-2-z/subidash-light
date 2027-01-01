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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.o2z.subidash.light.service.CsvLogger
import com.o2z.subidash.light.service.CsvSnapshot
import com.o2z.subidash.light.service.LogColumns
import com.o2z.subidash.light.data.CsvRead
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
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
    val continuity: LogContinuity? = null) {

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

private val UNITS = listOf(
    "_kmh" to com.o2z.subidash.light.data.DistanceUnits.STORED_SPEED, "_c" to "°C", "_v" to "В", "_pct" to "%", "_kpa" to "кПа", "_deg" to "°", "_gs" to "г/с",
    "_bar" to "бар", "_g_rev" to "г/об", "_ms" to "мс", "_lh" to "л/ч", "_m" to "м", "_g" to "g", "_grev" to "г/об", "_ohm" to "Ом", "_rpm" to "об/мин",
)

internal val logColors get() = listOf(C.Blue, C.Orange, C.Green, C.Violet,
    Color(0xFF19BCD1), Color(0xFFEC6396), Color(0xFFE4BA36), Color(0xFF9AAAF8))

/** The rows of a log under its header: blank and one-cell lines dropped (the same rule when a piece is cut out). */
private fun logRows(lines: List<String>, sep: Char, firstRow: Int, raw: MutableList<String>?): List<List<String>> = buildList {
    var index = 0
    for (i in 1 until lines.size) {
        val cells = CsvRead.split(lines[i], sep)
        if (cells.size < 2 || index++ < firstRow) continue
        add(cells)
        raw?.add(lines[i])
    }
}

/**
 * Reads a log the app wrote (or battery.csv), or a CSV from elsewhere: the time column, then the numeric ones
 * become charts. Another program's file may use ; or tabs, a decimal comma, units in brackets and clock times.
 */
internal fun readLog(f: File, rr: Map<String, com.o2z.subidash.light.ssm.RrParam> = emptyMap(),
    reportFromRow: Int? = null): LogData {
    // the «# ROM ID: …» lines at the top of the app's own logs are no part of the table
    var inHeader = true
    var keptLines = 0
    val boundaries = mutableSetOf<Int>()
    var gearbox: String? = null
    val lines = f.bufferedReader().use { r ->
        r.lineSequence().map { it.removePrefix("\uFEFF") }.filter { line ->
            if (line.isBlank()) return@filter false
            if (com.o2z.subidash.light.service.LogDirs.isComment(line)) {
                if (!inHeader) boundaries.add(keptLines - 1 - (reportFromRow ?: 0))
                if (inHeader && line.startsWith("# Gearbox: ")) {
                    gearbox = line.substringAfter("# Gearbox: ").trim().takeIf { it == "at" || it == "mt" }
                }
                false
            } else {
                inHeader = false
                keptLines++
                true
            }
        }.take(400_000).toList()
    }
    if (lines.size < 2) return LogData(DoubleArray(0), null, emptyList())
    val sep = com.o2z.subidash.light.data.CsvRead.separator(lines[0].removePrefix("\uFEFF"))
    val head = com.o2z.subidash.light.data.CsvRead.split(lines[0].removePrefix("\uFEFF"), sep)
    // Only the report picker retains source lines, in exactly the same order as the plotted samples.
    val rawRows = reportFromRow?.let { ArrayList<String>() }
    val rows = logRows(lines, sep, reportFromRow ?: 0, rawRows)
    // Current logs start with elapsed milliseconds. Older ones end with that clock and start with wall time.
    val current = head.first() == LogColumns.TIME && head.last() == LogColumns.EPOCH_MS
    if (rawRows != null) require(current && sep == ',')
    val legacy = head.first() == "time" && head.last() == LogColumns.T_MS
    val tc = when {
        current -> 0
        legacy -> head.lastIndex
        else -> CsvRead.timeColumn(head)
    }
    val known = LogColumns.all.associateBy { it.key }
    val own = sep == ',' && (current || legacy || tc == 0 &&
        head.first() in setOf("time", "datetime", "epoch_ms", "t_ms") && head.drop(1).any { it in known && it != "rpm" })
    val ms = if (tc < 0) longArrayOf() else CsvRead.times(rows.map { it.getOrElse(tc) { "" } },
        if (current) "t_ms" else head[tc])
    var validTime = tc >= 0 && ms.size == rows.size
    var midnight = 0L
    for (i in 1 until ms.size) {
        val raw = ms[i]
        if (ms[i - 1] - (raw + midnight) > 43_200_000L && raw in 0 until 86_400_000L &&
            CsvRead.clockMs(rows[i].getOrNull(tc).orEmpty()) != null) midnight += 86_400_000L
        ms[i] = raw + midnight
        if (ms[i] < ms[i - 1]) validTime = false
    }
    // the wall clock: epoch ms in the first column, else (ms from the start there) the start in the file name
    val epoch = if (legacy) 0 else head.indexOf(LogColumns.EPOCH_MS)
    val wall = rows.firstOrNull()?.getOrNull(epoch)?.toLongOrNull()?.takeIf { it > 1_000_000_000_000L }
        ?: (if (legacy) rows.firstOrNull()?.firstOrNull()?.let { CsvRead.dateMs(it) } else null)
        ?: ms.firstOrNull()?.takeIf { it > 1_000_000_000_000L } ?: ms.firstOrNull()?.let { first ->
        Regex("\\d{4}-\\d{2}-\\d{2}[_ ]\\d{2}-\\d{2}-\\d{2}").find(f.name)?.value
            ?.let { runCatching { SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).parse(it.replace(' ', '_'))?.time }.getOrNull() }
            ?.let { it + first }
    }
    val t0 = ms.firstOrNull() ?: 0L
    val t = DoubleArray(rows.size) { if (validTime) (ms[it] - t0) / 1000.0 else it.toDouble() }
    val journal = head.take(5) == listOf("time", "duration_s", "max_pull_deg", "rpm", "load_g_rev")
    val source = head.indexOf("knock_source").takeIf { it >= 0 && "max_pull_deg" in head }
    fun result(list: List<LogSeries>) = LogData(t, wall.takeIf { validTime }, list, sep, if (validTime) tc else -1,
        source?.let { c -> rows.map { row -> row.getOrNull(c).orEmpty() } }, head, rawRows, gearbox.takeIf { own },
        if (journal) rows.map { it.first() } else null,
        if (current && validTime) LogContinuity(head, rows, ms, boundaries) else null)
    // battery.csv: a type per line (resting / crank / charging) — the voltage and the further numbers of each type
    val ti = head.indexOf("type"); val vi = head.indexOf("volts")
    if (ti >= 0 && vi >= 0) {
        fun col(name: String) = head.indexOf(name)
        fun series(key: String, title: String, unit: String, group: String, type: String, c: Int, k: Float = 1f): LogSeries? {
            if (c < 0) return null
            val v = FloatArray(rows.size) { i -> if (rows[i].getOrNull(ti) == type) rows[i].getOrNull(c)?.toFloatOrNull()?.times(k) ?: Float.NaN else Float.NaN }
            return if (v.all { it.isNaN() }) null else LogSeries(key, title, unit, group, v)
        }
        val list = listOfNotNull(
            series("resting", "Напряжение покоя", "В", "Покой", "resting", vi),
            series("parked", "Стояла перед замером", "ч", "Покой", "resting", col("parked_h")),
            series("soc", "Заряд по покою", "%", "Покой", "resting", col("soc_pct")),
            series("crank", "Минимум при пуске", "В", "Пуск", "crank", vi),
            series("crank_s", "Крутил стартер", "с", "Пуск", "crank", col("extra"), 0.001f),
            series("recovery", "До 13.2 В после пуска", "с", "Пуск", "crank", col("recovery_s")),
            series("crank_rpm", "Обороты прокрутки", "об/мин", "Пуск", "crank", col("crank_rpm")),
            series("crank_t", "Темп. впуска при пуске", "°C", "Пуск", "crank", col("intake_c")),
            series("charging", "Заряд, среднее", "В", "Генератор", "charging", vi),
            series("idle_v", "На холостых", "В", "Генератор", "charging", col("idle_v")),
            series("rev_v", "На 1800–3500 об/мин", "В", "Генератор", "charging", col("rev_v")),
            series("min_v", "Минимум за поездку", "В", "Генератор", "charging", col("min_v")),
            series("max_v", "Максимум за поездку", "В", "Генератор", "charging", col("max_v")),
            series("duty", "Загрузка генератора", "%", "Генератор", "charging", col("extra")),
        )
        return result(list)
    }
    if (!own && !journal) {
        // a file from another program: every numeric column but the time, the unit from its header
        val list = head.indices.filter { it != tc }.mapNotNull { c ->
            val v = FloatArray(rows.size) { com.o2z.subidash.light.data.CsvRead.number(rows[it].getOrElse(c) { "" }, sep) }
            if (v.all { it.isNaN() }) return@mapNotNull null
            val (name, unit) = CsvRead.nameAndUnit(head[c])
            val declared = if (name.equals("rpm", true) && unit.isEmpty()) "rpm" else unit
            val normalized = normalizeLogValues(declared, v)
            val title = name.ifEmpty { "#${c + 1}" }
            val distinct = if (head.count { it == head[c] } > 1) "$title #${c + 1}" else title
            LogSeries("c$c ${head[c]}", distinct, normalized, "Из файла", v, name)
        }
        return result(list)
    }
    val keys = head.map { it.trim() }.toSet()
    val series = (1 until head.size).mapNotNull { c ->
        // a RomRaider parameter that repeats a regular column (older logs wrote both): shown once, under the regular name
        val param = Regex("^([PE]\\d+) ").find(head[c].trim())?.groupValues?.get(1)?.let { rr[it] }
        if (param != null && LogColumns.twinOf(param) in keys) return@mapNotNull null
        // the second clock at the end (the wall clock, or ms from the start in 0.9-beta21's logs) is no chart
        if (head[c].trim() == LogColumns.EPOCH_MS || head[c].trim() == LogColumns.T_MS) return@mapNotNull null
        val v = FloatArray(rows.size) { CsvRead.number(rows[it].getOrNull(c).orEmpty(), sep) }
        if (v.all { it.isNaN() }) return@mapNotNull null
        val key = head[c].trim()
        val col = known[key]
        val unit = when (key) {
            "rpm" -> "об/мин"
            "afr" -> "AFR"
            else -> UNITS.firstOrNull { key.endsWith(it.first) }?.second ?: ""
        }
        when {
            key == "duration_s" -> LogSeries(key, "Длительность", "с", "Зажигание и детонация", v)
            key == "max_pull_deg" -> LogSeries(key, "Откат по детонации", "°", "Зажигание и детонация", v)
            key == "load_g_rev" -> LogSeries(key, "Нагрузка", "г/об", "Двигатель", v)
            col != null -> LogSeries(key, col.title.substringBefore(","), normalizeLogValues(unit, v), col.group, v)
            param != null -> {
                // An imported definition can use a different conversion from the one used at recording time.
                val written = key.removePrefix("${param.id} ${param.nameEn.replace(',', ' ')} ").takeIf { it != key }
                val display = written?.let { normalizeLogValues(it, v) }.orEmpty()
                LogSeries(key, if (display.isEmpty()) key else param.name, display,
                    if (param.target == 2) "Датчики АКПП" else "Датчики ЭБУ", v)
            }
            Regex("^[PE]\\d+ ").containsMatchIn(key) -> LogSeries(key, key.substringAfter(' '), "", "Датчики ЭБУ", v)
            else -> LogSeries(key, key, "", "Прочее", v)
        }
    }
    return result(series)
}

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
private fun shareLog(ctx: Context, f: File) {
    runCatching {
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        val copy = File(dir, f.name).also { f.copyTo(it, overwrite = true) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", copy)
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/csv")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Отправить лог")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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

private const val CSV_FLUSH_ERROR = "Не удалось записать последние строки лога. Проверьте свободное место и доступ к папке."

/**
 * Saves or shares the file, and (with [onDeleted]) deletes it after a confirmation.
 */
@Composable
fun LogFileActions(file: File, small: Boolean = false, onDeleted: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val current by com.o2z.subidash.light.data.Repo.logFile.collectAsStateWithLifecycle()
    val episode by com.o2z.subidash.light.data.Repo.episodeFile.collectAsStateWithLifecycle()
    val writing = file.name == current || file.name == episode
    var ask by remember(file) { mutableStateOf(false) }
    fun export(action: (Context, File) -> Unit) {
        if (CsvLogger.flushOpen(file)) action(ctx, file)
        else com.o2z.subidash.light.service.Toasts.show(CSV_FLUSH_ERROR)
    }
    if (small) {
        IconTap(Lucide.Download, "Скачать", side = 72.dp, onClick = { export(::saveLog) }, tint = C.Text)
        IconTap(Lucide.Share2, "Поделиться", side = 72.dp, onClick = { export(::shareLog) }, tint = C.Text)
        if (onDeleted != null) IconTap(Lucide.Trash2, "Удалить", side = 72.dp, onClick = { ask = true }, tint = C.Text, enabled = !writing)
    } else {
        Chip("Скачать", false, { export(::saveLog) }, Lucide.Download)
        Spacer(Modifier.width(6.dp))
        Chip("Поделиться", false, { export(::shareLog) }, Lucide.Share2)
        Spacer(Modifier.width(6.dp))
        if (onDeleted != null && !writing) {
            Spacer(Modifier.width(6.dp))
            Chip("Удалить", false, { ask = true }, Lucide.Trash2)
        }
    }
    if (ask) CarAlertDialog(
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
                val ok = file.delete()
                android.widget.Toast.makeText(ctx, com.o2z.subidash.light.data.tr(if (ok) "Удалено: ${file.name}" else "Не удалось удалить"), android.widget.Toast.LENGTH_SHORT).show()
                if (ok) onDeleted?.invoke()
            }) { Text("Удалить", color = C.Red) }
        },
        dismissButton = { androidx.compose.material3.TextButton({ ask = false }) { Text("Отмена", color = C.Sub) } },
    )
}

/** Copies the log into the public Downloads folder, where a file manager or a USB cable finds it. */
private fun saveLog(ctx: Context, f: File) {
    val msg = runCatching {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, f.name)
                put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/csv")
                put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/SubiDash Light")
            }
            val uri = ctx.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("нет доступа")
            (ctx.contentResolver.openOutputStream(uri) ?: throw java.io.IOException("Не удалось создать файл CSV"))
                .use { out -> f.inputStream().use { it.copyTo(out) } }
        } else {
            val perm = android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            if (ctx.checkSelfPermission(perm) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                (ctx as? android.app.Activity)?.requestPermissions(arrayOf(perm), 41)
                error("разрешите доступ к памяти и нажмите ещё раз")
            }
            @Suppress("DEPRECATION")
            val dir = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "SubiDash Light").apply { mkdirs() }
            f.copyTo(File(dir, f.name), overwrite = true)
        }
        "Сохранено: Загрузки/SubiDash Light/${f.name}"
    }.getOrElse { com.o2z.subidash.light.ssm.SsmTrace.log("log save: $it"); "Не удалось сохранить: ${com.o2z.subidash.light.data.Failure.text(it)}" }
    android.widget.Toast.makeText(ctx, com.o2z.subidash.light.data.tr(msg), android.widget.Toast.LENGTH_LONG).show()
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
    var data by remember(file, firstRow, onPick != null) { mutableStateOf<LogData?>(null) }
    var error by remember(file) { mutableStateOf<String?>(null) }
    LaunchedEffect(file, firstRow, onPick != null) {
        com.o2z.subidash.light.service.runSuspendCatching {
            withContext(Dispatchers.IO) {
                if (!CsvLogger.flushOpen(file)) throw java.io.IOException(CSV_FLUSH_ERROR)
                readLog(file, com.o2z.subidash.light.ssm.RomRaider.load(ctx).associateBy { it.id },
                    reportFromRow = firstRow.takeIf { onPick != null })
            }
        }
            .onSuccess { data = it }.onFailure { com.o2z.subidash.light.ssm.SsmTrace.log("log read: $it"); error = com.o2z.subidash.light.data.Failure.text(it, "файл испорчен") }
    }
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
                    val start = it.startMs?.let { ms -> SimpleDateFormat("d MMM, HH:mm", Locale.forLanguageTag(if (com.o2z.subidash.light.data.I18n.english) "en" else "ru")).format(Date(ms)) + " · " } ?: ""
                    if (!it.hasTime) com.o2z.subidash.light.data.tr("Нет однозначного времени. Показаны строки.")
                    else "$start${clock(it.duration)} · ${it.t.size} строк · ${fileSize(file.length())}"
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
                    d?.let { saveWindow(ctx, file, it, rows) }
                }, side = 72.dp, tint = C.Text, enabled = canSelect)
                Spacer(Modifier.width(6.dp))
                LogFileActions(file, small = true, onDeleted = onClose)
            }
        }
        Spacer(Modifier.height(10.dp))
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
                    val scope = rememberCoroutineScope()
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
                val shown = picked.mapNotNull { k -> d.series.firstOrNull { it.key == k } }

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
                        val (lo, hi) = axis(scaleStats)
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
                            Canvas(Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp)) {
                                val g = GUTTER.toPx()
                                drawScale(lo, hi, g)
                                inset(left = g, top = 0f, right = 0f, bottom = 0f) {
                                    drawSeries(d, s, i0, i1, w0, w1, lo, hi, color, fill = idx == 0)
                                    val x = cursor * size.width
                                    drawLine(C.Text.copy(alpha = 0.7f), Offset(x, 0f), Offset(x, size.height), 1.5f,
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)))
                                    if (k != null && !lo.isNaN()) {
                                        val px = ((d.t[k] - w0) / (w1 - w0) * size.width).toFloat()
                                        val py = size.height - (s.v[k] - lo) / (hi - lo) * size.height
                                        drawCircle(C.Ink, 6.5f, Offset(px, py))
                                        drawCircle(color, 4.5f, Offset(px, py))
                                    }
                                }
                            }
                        }
                    }
                    if (shown.isNotEmpty()) TimeAxis(w0, w1, d.startMs)
                }
                // the whole file, with the zoomed window marked; tap or drag to move it
                Spacer(Modifier.height(8.dp))
                val first = shown.firstOrNull() ?: d.series.first()
                val all = remember(first) { stats(first.v, 0, n) }
                Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp)).background(C.Card)
                    .border(1.dp, C.Border, RoundedCornerShape(8.dp))
                    .pointerInput(file) { detectTapGestures { p -> centre = (p.x / size.width).coerceIn(0f, 1f) } }
                    .pointerInput(file) { detectDragGestures { ch, _ -> centre = (ch.position.x / size.width).coerceIn(0f, 1f) } }) {
                    Canvas(Modifier.fillMaxSize().padding(vertical = 4.dp)) {
                        val (alo, ahi) = axis(all)
                        drawSeries(d, first, 0, n, d.t.first(), d.t.first() + total, alo, ahi, C.Gray, fill = false)
                        if (zoom > 1f) {
                            val l = (c - half) * size.width
                            drawRect(C.Violet.copy(alpha = 0.22f), Offset(l, -4f), Size(size.width / zoom, size.height + 8f))
                            drawRect(C.Violet, Offset(l, -4f), Size(size.width / zoom, size.height + 8f), style = Stroke(2f))
                        }
                    }
                    val hm = SimpleDateFormat("HH:mm", Locale.US)
                    T(d.startMs?.let { hm.format(Date(it)) } ?: clock(0.0), 10.sp, C.Sub,
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 2.dp))
                    T(d.startMs?.let { hm.format(Date(it + (total * 1000).toLong())) } ?: clock(total), 10.sp, C.Sub,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 2.dp))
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
    val lanes = shown.map { s ->
        val color = logColors[picked.indexOf(s.key)]
        val st = stats(s.v, if (wholeScale) 0 else i0, if (wholeScale) n else i1)
        Triple(s, color, axis(st))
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
        Canvas(Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp)) {
            val g = GUTTER.toPx()
            val (lo0, hi0) = lanes.first().third
            drawScale(lo0, hi0, g)
            inset(left = g, top = 0f, right = 0f, bottom = 0f) {
                lanes.forEachIndexed { idx, (s, color, range) ->
                    drawSeries(d, s, i0, i1, w0, w1, range.first, range.second, color, fill = idx == 0, grid = idx == 0)
                }
                val x = cursor * size.width
                drawLine(C.Text.copy(alpha = 0.7f), Offset(x, 0f), Offset(x, size.height), 1.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)))
                lanes.forEach { (s, color, range) ->
                    val k = ic?.takeIf { s.v[it].isFinite() } ?: return@forEach
                    if (range.first.isNaN()) return@forEach
                    val px = ((d.t[k] - w0) / (w1 - w0) * size.width).toFloat()
                    val py = size.height - (s.v[k] - range.first) / (range.second - range.first) * size.height
                    drawCircle(C.Ink, 6.5f, Offset(px, py))
                    drawCircle(color, 4.5f, Offset(px, py))
                }
            }
        }
    }
}

/**
 * Saves the rows in [window] as a file of their own with the same header, in
 * «Загрузки/SubiDash Light»: half a minute of a pull is easier to send than the whole drive.
 */
private fun saveWindow(ctx: Context, f: File, d: LogData, window: IntRange) {
    val name = runCatching {
        val preface = mutableListOf<String>()
        val lines = f.bufferedReader().use { r ->
            var header = true
            r.lineSequence().filter { it.isNotBlank() }.filter {
                val comment = com.o2z.subidash.light.service.LogDirs.isComment(it)
                if (comment && header) preface.add(it)
                if (!comment) header = false
                !comment
            }.take(400_000).toList()
        }
        val rows = lines.drop(1).filter { CsvRead.split(it, d.sep).size >= 2 }
        require(!window.isEmpty() && window.last < rows.size)
        val i0 = window.first
        val i1 = window.last + 1
        val a = clock(d.t.getOrElse(i0) { 0.0 }).replace(':', '-'); val b = clock(d.t.getOrElse(i1 - 1) { 0.0 }).replace(':', '-')
        val out = File(File(ctx.cacheDir, "share").apply { mkdirs() }, "${f.nameWithoutExtension}_${a}_$b.csv")
        out.bufferedWriter().use { w ->
            for (p in preface) { w.write(p); w.newLine() }
            w.write(lines[0]); w.newLine()
            for (i in i0 until i1) { w.write(rows[i]); w.newLine() }
        }
        saveLog(ctx, out)
        out.delete()
    }.onFailure { com.o2z.subidash.light.ssm.SsmTrace.log("log window save: $it") }
    if (name.isFailure) {
        val failure = name.exceptionOrNull() ?: IllegalStateException("Не удалось сохранить файл")
        android.widget.Toast.makeText(ctx, com.o2z.subidash.light.data.tr("Не удалось сохранить: ${com.o2z.subidash.light.data.Failure.text(failure)}"), android.widget.Toast.LENGTH_LONG).show()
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
    val t = data.t
    val v = series.v
    val sparse = data.continuity != null && scheduledChannel(series.key)
    val w = size.width; val h = size.height
    if (grid) for (k in 1..3) drawLine(C.Border.copy(alpha = 0.5f), Offset(0f, h * k / 4), Offset(w, h * k / 4), 1f)
    if (min.isNaN()) return
    val span = (max - min).takeIf { it > 0f } ?: 1f
    fun y(x: Float) = h - (x - min) / span * h
    val path = Path()
    var started = false
    var interrupted = false
    var pointCount = 0
    var bucket = -1; var lo = 0f; var hi = 0f; var previous = -1
    var firstX = 0f; var lastX = 0f
    fun flush() {
        if (bucket < 0) return
        val x = bucket * 2f
        if (!started) { path.moveTo(x, y(lo)); started = true; firstX = x } else path.lineTo(x, y(lo))
        if (hi != lo) path.lineTo(x, y(hi))
        lastX = x
        pointCount += if (hi == lo) 1 else 2
    }
    fun endSegment() {
        flush()
        if (pointCount == 1) drawCircle(color, 3.5f, Offset(lastX, y(lo)))
        pointCount = 0
        bucket = -1
        started = false
    }
    for (i in i0 until i1) {
        val x = v[i]
        if (!x.isFinite()) continue
        if (previous >= 0 && !data.connectSamples(previous, i, sparse)) {
            endSegment()
            interrupted = true
        }
        previous = i
        val b = (((t[i] - w0) / (w1 - w0)) * w / 2).toInt()
        if (b != bucket) { flush(); bucket = b; lo = x; hi = x } else { if (x < lo) lo = x; if (x > hi) hi = x }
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

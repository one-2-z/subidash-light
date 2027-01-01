package com.o2z.subidash.light.ui

import com.o2z.subidash.light.data.CsvRead
import com.o2z.subidash.light.service.LogColumns
import com.o2z.subidash.light.ssm.RrParam
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

private val UNITS = listOf(
    "_kmh" to com.o2z.subidash.light.data.DistanceUnits.STORED_SPEED, "_c" to "°C", "_v" to "В", "_pct" to "%", "_kpa" to "кПа", "_deg" to "°", "_gs" to "г/с",
    "_bar" to "бар", "_g_rev" to "г/об", "_ms" to "мс", "_lh" to "л/ч", "_m" to "м", "_g" to "g", "_grev" to "г/об", "_ohm" to "Ом", "_rpm" to "об/мин",
)

/** The comparison view needs one complete timeline. Never quietly compare only a prefix. */
internal fun LogIndex.readWhole(
    rr: Map<String, RrParam>, context: CoroutineContext = EmptyCoroutineContext,
): LogData {
    if (pages.size > 1) throw IOException(CSV_TOO_LARGE)
    return readPage(0, rr, context)
}

/** Allocate the final numeric arrays once. Empty and non-numeric columns never need a buffer. */
internal fun LogIndex.readPage(
    number: Int, rr: Map<String, RrParam> = emptyMap(), context: CoroutineContext = EmptyCoroutineContext,
): LogData {
    if (pages.isEmpty()) return LogData(DoubleArray(0), null, emptyList())
    val page = pages[number]
    val size = page.count
    val current = head.first() == LogColumns.TIME && head.last() == LogColumns.EPOCH_MS
    if (report) require(current && sep == ',')
    val legacy = head.first() == "time" && head.last() == LogColumns.T_MS
    val tc = when {
        current -> 0
        legacy -> head.lastIndex
        else -> CsvRead.timeColumn(head)
    }
    val known = LogColumns.all.associateBy { it.key }
    val own = sep == ',' && (current || legacy || tc == 0 &&
        head.first() in setOf("time", "datetime", "epoch_ms", "t_ms") && head.drop(1).any { it in known && it != "rpm" })
    val journal = head.take(5) == listOf("time", "duration_s", "max_pull_deg", "rpm", "load_g_rev")
    val source = head.indexOf("knock_source").takeIf { it >= 0 && "max_pull_deg" in head }
    val sources = source?.let { ArrayList<String>(size) }
    val dates = if (journal) ArrayList<String>(size) else null
    // A report must still contain the viewed samples if the recording changes or disappears.
    val rawRows = if (report) ArrayList<String>(size) else null
    val epoch = if (legacy) 0 else head.indexOf(LogColumns.EPOCH_MS)
    val rpm = head.indexOf("rpm")
    val stamps = if (current) LongArray(size) else null
    val breaks = BooleanArray(stamps?.size ?: 0)
    val missing = BooleanArray(breaks.size)
    val times = if (tc < 0) null else CsvRead.TimeColumn(if (current) "t_ms" else head[tc], size, rollover = true)
    var firstWall: Long? = null

    val ti = head.indexOf("type")
    val vi = head.indexOf("volts")
    val battery = if (ti >= 0 && vi >= 0) batteryColumns(head, vi) else null
    val keys = head.map { it.trim() }.toSet()
    val paramId = Regex("^([PE]\\d+) ")
    val params = head.map { name -> paramId.find(name.trim())?.groupValues?.get(1)?.let { rr[it] } }
    val plotted = head.indices.filter { c ->
        // Skip the second clock and any RomRaider twins already shown under the standard key.
        if (!own && !journal) c != tc
        else c != 0 && head[c].trim() != LogColumns.EPOCH_MS && head[c].trim() != LogColumns.T_MS &&
            params[c]?.let { LogColumns.twinOf(it) in keys } != true
    }.toIntArray()
    val columns = arrayOfNulls<FloatArray>(head.size)
    readRows(page, context) { i, line, boundary ->
        val cells = CsvRead.split(line, sep)
        rawRows?.add(line)
        dates?.add(cells.first())
        if (source != null) sources?.add(cells.getOrNull(source).orEmpty())
        times?.put(i, cells.getOrNull(tc).orEmpty())
        if (i == 0) {
            firstWall = cells.getOrNull(epoch)?.toLongOrNull()?.takeIf { it > 1_000_000_000_000L }
                ?: if (legacy) CsvRead.dateMs(cells.first()) else null
        }
        if (stamps != null) {
            val stamp = cells.getOrNull(head.lastIndex)?.toLongOrNull()
            stamps[i] = stamp ?: Long.MIN_VALUE
            breaks[i] = boundary
            missing[i] = stamp == null || (rpm >= 0 && cells.getOrNull(rpm)?.toFloatOrNull()?.isFinite() != true)
        }
        if (battery != null) {
            val type = cells.getOrNull(ti)
            for (b in battery) {
                if (b.type != type) continue
                val x = cells.getOrNull(b.column)?.toFloatOrNull() ?: continue
                if (!x.isNaN()) b.values(size)[i] = x * b.factor
            }
        } else {
            for (c in plotted) {
                val value = CsvRead.number(cells.getOrNull(c).orEmpty(), sep)
                if (value.isNaN()) continue
                val v = columns[c] ?: FloatArray(size) { Float.NaN }.also { columns[c] = it }
                v[i] = value
            }
        }
    }

    val ms = times?.millis() ?: longArrayOf()
    val validTime = ms.size == size && (1 until size).all { ms[it] >= ms[it - 1] }
    val wall = firstWall ?: ms.firstOrNull()?.takeIf { it > 1_000_000_000_000L } ?: ms.firstOrNull()?.let { first ->
        Regex("\\d{4}-\\d{2}-\\d{2}[_ ]\\d{2}-\\d{2}-\\d{2}").find(file.name)?.value
            ?.let { runCatching { SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).parse(it.replace(' ', '_'))?.time }.getOrNull() }
            ?.let { it + first }
    }
    // Native page timestamps, reports and comparison offsets share the same trip origin.
    val first = ms.firstOrNull() ?: 0L
    val t0 = originMs?.takeIf { it <= first } ?: first
    val t = DoubleArray(size) { if (validTime) (ms[it] - t0) / 1000.0 else it.toDouble() }
    fun result(list: List<LogSeries>) = LogData(t, wall?.minus(first - t0)?.takeIf { validTime }, list, sep, if (validTime) tc else -1,
        sources, head, rawRows, gearbox.takeIf { own }, dates,
        if (stamps != null && validTime) LogContinuity(ms, stamps, breaks, missing) else null, page.first)
    if (battery != null) return result(battery.mapNotNull { it.series })
    if (!own && !journal) {
        // a file from another program: every numeric column but the time, the unit from its header
        val list = head.indices.filter { it != tc }.mapNotNull { c ->
            val v = columns[c] ?: return@mapNotNull null
            val (name, unit) = CsvRead.nameAndUnit(head[c])
            val declared = if (name.equals("rpm", true) && unit.isEmpty()) "rpm" else unit
            val normalized = normalizeLogValues(declared, v)
            val title = name.ifEmpty { "#${c + 1}" }
            val distinct = if (head.count { it == head[c] } > 1) "$title #${c + 1}" else title
            LogSeries("c$c ${head[c]}", distinct, normalized, "Из файла", v, name)
        }
        return result(list)
    }
    val series = (1 until head.size).mapNotNull { c ->
        val param = params[c]
        val v = columns[c] ?: return@mapNotNull null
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

/** One battery voltage field yields several series, distinguished by the row type. */
private class BatteryColumn(
    val type: String, val column: Int, val factor: Float, val create: (FloatArray) -> LogSeries,
) {
    var series: LogSeries? = null
    fun values(size: Int) = series?.v ?: FloatArray(size) { Float.NaN }.also { series = create(it) }
}

private fun batteryColumns(head: List<String>, vi: Int): List<BatteryColumn> = buildList {
    fun col(name: String) = head.indexOf(name)
    fun add(key: String, title: String, unit: String, group: String, type: String, c: Int, k: Float = 1f) {
        if (c >= 0) add(BatteryColumn(type, c, k) { LogSeries(key, title, unit, group, it) })
    }
    add("resting", "Напряжение покоя", "В", "Покой", "resting", vi)
    add("parked", "Стояла перед замером", "ч", "Покой", "resting", col("parked_h"))
    add("soc", "Заряд по покою", "%", "Покой", "resting", col("soc_pct"))
    add("crank", "Минимум при пуске", "В", "Пуск", "crank", vi)
    add("crank_s", "Крутил стартер", "с", "Пуск", "crank", col("extra"), 0.001f)
    add("recovery", "До 13.2 В после пуска", "с", "Пуск", "crank", col("recovery_s"))
    add("crank_rpm", "Обороты прокрутки", "об/мин", "Пуск", "crank", col("crank_rpm"))
    add("crank_t", "Темп. впуска при пуске", "°C", "Пуск", "crank", col("intake_c"))
    add("charging", "Заряд, среднее", "В", "Генератор", "charging", vi)
    add("idle_v", "На холостых", "В", "Генератор", "charging", col("idle_v"))
    add("rev_v", "На 1800–3500 об/мин", "В", "Генератор", "charging", col("rev_v"))
    add("min_v", "Минимум за поездку", "В", "Генератор", "charging", col("min_v"))
    add("max_v", "Максимум за поездку", "В", "Генератор", "charging", col("max_v"))
    add("duty", "Загрузка генератора", "%", "Генератор", "charging", col("extra"))

}

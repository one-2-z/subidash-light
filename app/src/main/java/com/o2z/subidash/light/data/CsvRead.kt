package com.o2z.subidash.light.data

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Reading a CSV log written by something else (a laptop logger, a spreadsheet, another app): the separator, quotes,
 * a decimal comma, the unit in the header and the many ways a time column is written. The app's own logs read the
 * same as before: comma, epoch ms or "yyyy-MM-dd HH:mm:ss" in the first column.
 */
object CsvRead {
    /** The separator of [header]: the most frequent of ; tab , outside quotes (a comma wins a tie: our own logs). */
    fun separator(header: String): Char {
        val counts = HashMap<Char, Int>()
        var quoted = false
        for (c in header) {
            if (c == '"') quoted = !quoted
            else if (!quoted && (c == ',' || c == ';' || c == '\t')) counts[c] = (counts[c] ?: 0) + 1
        }
        val best = counts.maxByOrNull { it.value } ?: return ','
        return if ((counts[','] ?: 0) == best.value) ',' else best.key
    }

    /** One line split at [sep]; "a, b" in quotes stays one cell and "" inside is a quote. Cells are trimmed. */
    fun split(line: String, sep: Char): List<String> {
        if ('"' !in line) return line.split(sep).map { it.trim() }
        val out = ArrayList<String>()
        val b = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> { b.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == sep && !quoted -> { out += b.toString().trim(); b.setLength(0) }
                else -> b.append(c)
            }
            i++
        }
        out += b.toString().trim()
        return out
    }

    /** A number in a cell: "12.5", "12,5" (where the separator is not a comma), "1 234,5"; NaN for anything else. */
    fun number(cell: String, sep: Char): Float {
        if (cell.isEmpty()) return Float.NaN
        cell.toFloatOrNull()?.let { return if (it.isFinite()) it else Float.NaN }
        var s = cell.replace(" ", "").replace("\u00a0", "")
        if (sep != ',' && s.count { it == ',' } == 1 && '.' !in s) s = s.replace(',', '.')
        return s.toFloatOrNull()?.takeIf { it.isFinite() } ?: Float.NaN
    }

    /** A header cell and the unit in it: "Boost (psi)", "Boost [psi]", "Boost {psi}", "Boost · psi". */
    fun nameAndUnit(cell: String): Pair<String, String> {
        val h = cell.trim()
        Regex("^(.*?)\\s*[(\\[{]([^()\\[\\]{}]{1,12})[)\\]}]\\s*$").find(h)?.let { return it.groupValues[1].trim() to it.groupValues[2].trim() }
        Regex("^(.*?)\\s*·\\s*(\\S{1,12})$").find(h)?.let { return it.groupValues[1].trim() to it.groupValues[2].trim() }
        return h to ""
    }

    private val TIME_NAMES = setOf("time", "timestamp", "время", "t", "sec", "seconds", "ms", "msec", "millis",
        "datetime", "date time", "дата и время", "epoch_ms", "t_ms", "time_ms", "elapsed time", "time (elapsed)",
        "time, ms", "time, s", "время, мс", "время, с", "время мс", "time ms", "time s", "время с")
    private val MS = setOf("ms", "мс", "msec", "milliseconds", "миллисекунды")
    private val SECONDS = setOf("s", "с", "sec", "seconds", "сек", "сек.")

    /** An unknown or ambiguous clock leaves the log available by row, never by a sensor's values. */
    fun timeColumn(header: List<String>): Int {
        val clocks = header.indices.filter { i ->
            val (name, unit) = nameAndUnit(header[i].lowercase(Locale.ROOT))
            name in TIME_NAMES && (unit.isEmpty() || unit in MS || unit in SECONDS || unit.startsWith("hh:mm:ss"))
        }
        return clocks.singleOrNull() ?: -1
    }

    private val CLOCK = Regex("^(?:(\\d{1,3}):)?(\\d{1,2}):(\\d{1,2}(?:[.,]\\d+)?)$")
    private val DATE = Regex("^(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2}):(\\d{2})(?:[.,](\\d{1,3})\\d*)?(Z|[+-]\\d{2}:?\\d{2})?$")

    /**
     * The time of each row in ms. Epoch ms (over 1e12) stay as they are, dates become epoch ms (local time unless the
     * cell says the zone), "h:mm:ss.SSS" and "mm:ss" become ms of the day, plain numbers are ms when the column says so
     * ("ms" in the name or the unit) or steps between rows are 20 or more, else seconds. If any cell is invalid the table can still show the original rows without inventing times.
     */
    fun times(cells: List<String>, header: String): LongArray {
        val times = TimeColumn(header, cells.size)
        cells.forEachIndexed { i, cell -> times.put(i, cell) }
        return times.millis()
    }

    /** Keep only primitive values while determining the scale of an ambiguous numeric clock. */
    internal class TimeColumn(private val header: String, size: Int, private val rollover: Boolean = false) {
        private val values = DoubleArray(size)
        private var numeric = false
        private var valid = true
        private var midnight = 0L

        fun put(i: Int, cell: String) {
            if (!valid) return
            val raw = cell.trim().trim('"')
            val number = raw.replace(',', '.').toDoubleOrNull()?.takeIf(Double::isFinite)
            if (i == 0) numeric = number != null
            if (numeric) {
                if (number == null) valid = false else values[i] = number
                return
            }
            val clock = clockMs(raw)
            val stamp = clock ?: dateMs(raw)
            if (stamp == null) {
                valid = false
                return
            }
            if (rollover && i > 0 && clock != null && clock in 0 until 86_400_000L &&
                values[i - 1] - (clock + midnight) > 43_200_000L) midnight += 86_400_000L
            values[i] = (stamp + midnight).toDouble()
        }

        fun millis(): LongArray {
            if (!valid || values.isEmpty()) return longArrayOf()
            val (name, unit) = nameAndUnit(header)
            val n = name.lowercase(Locale.ROOT)
            val u = unit.lowercase(Locale.ROOT)
            val avgStep = if (values.size > 1) (values.last() - values.first()) / values.lastIndex else 0.0
            val ms = !numeric || n.endsWith("ms") || n.endsWith("мс") || n == "millis" || n == "msec" || u in MS ||
                (u.isEmpty() && !n.startsWith("sec") && !n.endsWith(" s") && !n.endsWith(" с") &&
                    (values.first() > 1e12 || avgStep >= 20 && values.all { it == Math.floor(it) }))
            return LongArray(values.size) { i ->
                val v = values[i] * if (ms) 1.0 else 1000.0
                if (v !in -1e15..1e15) return longArrayOf()
                Math.round(v)
            }
        }
    }

    /** "1:02:03.5", "02:03", "12:34:56,789" → ms; null when the cell is no clock. */
    fun clockMs(s: String): Long? {
        val m = CLOCK.find(s) ?: return null
        val h = m.groupValues[1].toLongOrNull() ?: 0L
        val min = m.groupValues[2].toLong()
        val sec = m.groupValues[3].replace(',', '.').toDouble()
        if (min >= 60 && m.groupValues[1].isNotEmpty() || sec >= 60) return null
        return h * 3_600_000 + min * 60_000 + Math.round(sec * 1000)
    }

    /** "2026-11-15 10:01:02", "2026-11-15T10:01:02.123Z", "…+06:00" → epoch ms; null when the cell is no date. */
    fun dateMs(s: String, zone: TimeZone = TimeZone.getDefault()): Long? {
        val m = DATE.find(s) ?: return null
        val g = m.groupValues
        val f = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        f.isLenient = false
        f.timeZone = when {
            g[8].isEmpty() -> zone
            g[8] == "Z" -> TimeZone.getTimeZone("UTC")
            else -> TimeZone.getTimeZone("GMT" + g[8].let { if (':' in it) it else it.substring(0, 3) + ":" + it.substring(3) })
        }
        val base = runCatching { f.parse("${g[1]}-${g[2]}-${g[3]} ${g[4]}:${g[5]}:${g[6]}")?.time }.getOrNull() ?: return null
        val frac = g[7].takeIf { it.isNotEmpty() }?.padEnd(3, '0')?.toLong() ?: 0L
        return base + frac
    }

    /** The unit a chart shows for a header unit written the English way ("C", "kPa", "km/h"…), else as written. */
    fun unitRu(u: String): String = when (u.lowercase(Locale.ROOT)) {
        "c", "°c", "degc", "deg c" -> "°C"
        "v", "volt", "volts" -> "В"
        "kpa" -> "кПа"
        "km/h", "kmh", "kph" -> "км/ч"
        "rpm", "1/min" -> "об/мин"
        "g/s" -> "г/с"
        "ms" -> "мс"
        "s", "sec" -> "с"
        "l/h" -> "л/ч"
        "deg", "°" -> "°"
        else -> u
    }
}

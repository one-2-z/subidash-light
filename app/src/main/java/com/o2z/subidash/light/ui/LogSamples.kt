package com.o2z.subidash.light.ui

import com.o2z.subidash.light.data.CsvRead
import com.o2z.subidash.light.data.DistanceUnits
import java.util.Locale
import kotlin.math.abs

/** The array belongs to the viewer. Only convert a scale explicitly identified by the file. */
internal fun normalizeLogValues(unit: String, values: FloatArray): String {
    fun convert(to: String, transform: (Float) -> Float): String {
        for (i in values.indices) {
            if (values[i].isFinite()) values[i] = transform(values[i]).takeIf { it.isFinite() } ?: Float.NaN
        }
        return to
    }
    return when (val u = CsvRead.unitRu(unit.trim().lowercase(Locale.ROOT))) {
        "°f", "f", "degf", "deg f" -> convert("°C") { (it - 32f) / 1.8f }
        "бар", "bar" -> convert("кПа") { it * 100f }
        "mbar", "hpa" -> convert("кПа") { it / 10f }
        "psi" -> convert("кПа") { it * 6.894757f }
        "мм рт. ст.", "mmhg" -> convert("кПа") { it * 0.13332237f }
        "mph", "миль/ч" -> convert(DistanceUnits.speedUnit) { DistanceUnits.speed(it * DistanceUnits.KM_IN_MILE).toFloat() }
        DistanceUnits.STORED_SPEED -> convert(DistanceUnits.speedUnit) { DistanceUnits.speed(it) }
        "rev/min", "r/min", "об/мин", "об/мин." -> "об/мин"
        "g/rev", "grams/rev", "g/r", "г/об" -> "г/об"
        "msec" -> "мс"
        "degrees", "degree", "град", "град." -> "°"
        "г/с" -> "г/с"
        "л/ч", "l/hr", "lph" -> "л/ч"
        "lambda" -> "λ"
        "afr" -> "AFR"
        "°с" -> "°C"
        "кпа" -> "кПа"
        "в" -> "В"
        "°C", "В", "кПа", "мс", "с", "°" -> u
        else -> unit
    }
}

internal fun lowerBound(t: DoubleArray, x: Double, afterEqual: Boolean = false): Int {
    var lo = 0
    var hi = t.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (t[mid] < x || afterEqual && t[mid] == x) lo = mid + 1 else hi = mid
    }
    return lo
}

/** Closed interval in seconds, half-open index range. Keeps all equal timestamps on both edges. */
internal fun logWindow(t: DoubleArray, start: Double, end: Double): IntRange =
    lowerBound(t, start - 1e-9) until lowerBound(t, end + 1e-9, afterEqual = true)

internal const val LOG_GAP_SECONDS = 5.0

/** All columns use the same actual record. Missing samples and long pauses stay empty. */
internal fun cursorRow(t: DoubleArray, at: Double, rows: IntRange): Int? {
    if (rows.isEmpty()) return null
    val next = lowerBound(t, at).coerceIn(rows.first, rows.last)
    if (next > rows.first && t[next] - t[next - 1] > LOG_GAP_SECONDS && at > t[next - 1] && at < t[next]) return null
    val best = if (next > rows.first && abs(t[next - 1] - at) <= abs(t[next] - at)) next - 1 else next
    return best.takeIf { abs(t[it] - at) <= 2.5 }
}


/** Retain the sample index as two events can share one timestamp. The window stays fixed for the report. */
internal fun logCursor(t: DoubleArray, rows: IntRange, at: Double, focused: Int?): Int? =
    focused?.takeIf { it in rows } ?: cursorRow(t, at, rows)

internal fun logPosition(t: DoubleArray, row: Int, left: Double, right: Double): Float =
    if (right > left) ((t[row] - left) / (right - left)).toFloat().coerceIn(0f, 1f) else 0f

/** A gap starts a new segment even when both sides fall in the same pair of pixels. */
internal inline fun LogData.forEachPlotBucket(
    series: LogSeries, i0: Int, i1: Int, w0: Double, w1: Double, width: Float,
    emit: (x: Float, low: Float, high: Float, start: Boolean) -> Unit,
) {
    val sparse = continuity != null && scheduledChannel(series.key)
    var previous = -1
    var bucket = -1
    var low = 0f
    var high = 0f
    var start = true
    for (i in i0 until i1) {
        val value = series.v[i]
        if (!value.isFinite()) continue
        val gap = previous >= 0 && !connectSamples(previous, i, sparse)
        val next = (((t[i] - w0) / (w1 - w0)) * width / 2).toInt()
        if (gap || next != bucket) {
            if (bucket >= 0) emit(bucket * 2f, low, high, start)
            start = previous < 0 || gap
            bucket = next
            low = value
            high = value
        } else {
            if (value < low) low = value
            if (value > high) high = value
        }
        previous = i
    }
    if (bucket >= 0) emit(bucket * 2f, low, high, start)
}

/** min, mean, max of the numbers in [i0, i1). */
internal fun stats(v: FloatArray, i0: Int, i1: Int): FloatArray {
    var mn = Float.POSITIVE_INFINITY; var mx = Float.NEGATIVE_INFINITY; var sum = 0.0; var k = 0
    for (i in i0 until i1.coerceAtMost(v.size)) {
        val x = v[i]
        if (!x.isFinite()) continue
        if (x < mn) mn = x
        if (x > mx) mx = x
        sum += x; k++
    }
    return if (k == 0) floatArrayOf(Float.NaN, Float.NaN, Float.NaN) else floatArrayOf(mn, (sum / k).toFloat(), mx)
}

internal fun comparableUnit(unit: String): Boolean = unit in setOf(
    "°C", "кПа", "В", DistanceUnits.STORED_SPEED, "миль/ч", "об/мин", "г/об", "г/с", "мс", "с", "л/ч",
    "°", "%", "AFR", "λ", "g", "м", "Ом",
)

/** Identical units only establish scale. Different signals always require a deliberate selection. */
internal fun matchingSeries(left: LogSeries, candidates: List<LogSeries>): LogSeries? =
    candidates.singleOrNull { it.unit == left.unit && it.title.equals(left.title, ignoreCase = true) }
        ?: if (left.engineSpeed) candidates.singleOrNull { it.engineSpeed } else null
/** Only the drawing path may span planned omissions. A time column alone does not identify an SSM log. */
private val rotatingKeys = setOf(
    "coolant_c", "intake_c", "battery_v", "avcs_deg", "alt_duty_pct", "af_corr_pct", "af_learn_pct",
    "wgdc_pct", "fuel_sensor_v", "fuel_sensor_ohm", "oil_c", "oil_estimated", "iam", "fbkc_deg", "flkc_deg",
    "target_boost_kpa", "boost_error_kpa", "gear", "atf_c", "turbine_rpm", "lockup_pct", "converter_slip_pct",
    "transfer_pct", "front_wheel_kmh", "rear_wheel_kmh", "gps_speed_kmh", "gps_alt_m", "gps_lat", "gps_lon",
)
private val watchedKey = Regex("^[PE][0-9]+ ")
internal fun scheduledChannel(key: String) = key in rotatingKeys || watchedKey.containsMatchIn(key)

internal class LogContinuity(
    ms: LongArray, epoch: LongArray, private val broken: BooleanArray, private val missing: BooleanArray,
) {
    init {
        for (i in 1 until ms.size) {
            val prev = epoch[i - 1]
            val stamp = epoch[i]
            if (prev != Long.MIN_VALUE && stamp != Long.MIN_VALUE &&
                (stamp < prev || abs((stamp - prev) - (ms[i] - ms[i - 1])) > 250)) broken[i] = true
        }
    }

    fun breakBefore(row: Int) = broken[row]

    fun uninterrupted(t: DoubleArray, from: Int, to: Int): Boolean {
        if (missing[from]) return false
        for (i in from + 1..to) {
            if (broken[i] || missing[i] || t[i] <= t[i - 1] || t[i] - t[i - 1] > 1.0) return false
        }
        return true
    }
}

internal fun LogData.connectSamples(from: Int, to: Int, sparse: Boolean): Boolean {
    if (knockDates != null) return false
    val dt = t[to] - t[from]
    if (to == from + 1) return dt in 0.0..LOG_GAP_SECONDS && continuity?.breakBefore(to) != true
    return sparse && dt > 0.0 && dt <= 2.5 && continuity?.uninterrupted(t, from, to) == true
}

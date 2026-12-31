package com.o2z.subidash.light.ui

import com.o2z.subidash.light.data.DistanceUnits

internal data class LogSummary(
    val elapsed: Double, val recorded: Double,
    val km: Double?, val litres: Double?, val per100: Double?,
    val speedSeconds: Double, val fuelSeconds: Double, val pairedSeconds: Double,
)

internal enum class ReviewBlock { CLOCK, EMPTY, RPM, SHORT }

internal data class LogReview(
    val summary: LogSummary?, val block: ReviewBlock?,
    val events: List<LogEvent> = emptyList(), val missing: List<CheckTopic> = emptyList(),
    val clear: List<CheckTopic> = emptyList(),
)

/** The chart's unit is frozen when the file is opened. The current display settings may have changed. */
internal class LogChannels(data: LogData) {
    private val columns = data.mapping
    operator fun get(key: String): LogSeries? = columns[key]

    private val speed = get("speed_kmh")
    private val factor = if (speed?.unit == "миль/ч") DistanceUnits.KM_IN_MILE else 1.0
    fun speed(i: Int): Double? = speed.sample(i)?.takeIf { it >= 0 }?.times(factor)
}

internal fun LogSeries?.sample(i: Int): Float? = this?.v?.getOrNull(i)?.takeIf { it.isFinite() }

/** Integrate adjacent pairs only. A blank cell invalidates both adjacent intervals for that signal.
 * Consumption uses its own matched distance and volume, including real stops and fuel cut. */
internal fun reviewLog(data: LogData, rows: IntRange): LogReview {
    if (!data.hasTime) return LogReview(null, ReviewBlock.CLOCK)
    val t = data.t
    if (rows.isEmpty() || rows.first !in t.indices || rows.last !in t.indices) return LogReview(null, ReviewBlock.EMPTY)
    val channels = LogChannels(data)
    val rpm = channels["rpm"]
    val fuel = channels["fuel_lh"]
    var rpmCount = 0
    var recorded = 0.0
    var speedSeconds = 0.0
    var fuelSeconds = 0.0
    var pairedSeconds = 0.0
    var km = 0.0
    var litres = 0.0
    var pairedKm = 0.0
    var pairedLitres = 0.0
    var lastSpeed: Double? = null
    var lastFuel: Float? = null
    for (i in rows) {
        if (rpm.sample(i) != null) rpmCount++
        val speed = channels.speed(i)
        val rate = fuel.sample(i)?.takeIf { it >= 0 }
        val dt = if (i == rows.first) 0.0 else t[i] - t[i - 1]
        if (dt > 0 && dt <= LOG_GAP_SECONDS + 1e-9) {
            recorded += dt
            val distance = if (speed != null && lastSpeed != null) (speed + lastSpeed) * dt / 7200 else null
            val volume = if (rate != null && lastFuel != null) (rate.toDouble() + lastFuel) * dt / 7200 else null
            if (distance != null) {
                speedSeconds += dt
                km += distance
            }
            if (volume != null) {
                fuelSeconds += dt
                litres += volume
            }
            if (distance != null && volume != null) {
                pairedSeconds += dt
                pairedKm += distance
                pairedLitres += volume
            }
        }
        lastSpeed = speed
        lastFuel = rate
    }
    val summary = LogSummary(t[rows.last] - t[rows.first], recorded, km.takeIf { speedSeconds > 0 },
        litres.takeIf { fuelSeconds > 0 }, if (pairedKm > 0) pairedLitres * 100 / pairedKm else null,
        speedSeconds, fuelSeconds, pairedSeconds)
    val block = when {
        rpmCount == 0 -> ReviewBlock.RPM
        rpmCount < 30 || recorded < 60 - 1e-9 -> ReviewBlock.SHORT
        else -> null
    }
    return if (block == null) channels.checks(data, rows, summary) else LogReview(summary, block)
}

package com.o2z.subidash.light.ui

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.round
import kotlin.math.sqrt

/** The arithmetic of the panels; the drawing is in GaugePanels.kt. Angles: 0 = 3 o'clock, clockwise. */
object GaugeMath {
    /** Coolant needle's scale ends («C» and «H»), as on a car's own gauge. */
    const val COOLANT_COLD = 40f
    const val COOLANT_HOT = 130f

    /** The double-needle dial: fuel over the top from E to F, coolant under the bottom from C to H. */
    const val FUEL_E_DEG = 205f
    const val FUEL_SWEEP = 130f
    const val COOL_C_DEG = 155f
    const val COOL_SWEEP = -130f

    /** Below this force the G-radar lights no sector: an engine shaking or a slight slope has no direction. */
    const val RADAR_MIN_G = 0.06f

    /** The tilt panel's scale ends, degrees. */
    const val TILT_LIMIT = 40f

    const val PSI_PER_BAR = 14.5038f

    /** The tank a fuel needle goes by: the demo's own when none is set, as its fuel is counted from that. */
    fun shownTank(tankL: Double, demo: Boolean): Double = if (tankL > 0.0) tankL else if (demo) 60.0 else 0.0

    fun share(v: Float, min: Float, max: Float): Float {
        if (max <= min || v.isNaN()) return 0f
        return ((v - min) / (max - min)).coerceIn(0f, 1f)
    }

    /** The share of the tank left, null without a tank size or a known level. */
    fun fuelShare(leftL: Double?, tankL: Double): Float? =
        if (leftL == null || tankL <= 0.0) null else (leftL / tankL).toFloat().coerceIn(0f, 1f)

    fun coolantShare(c: Int?): Float? = c?.let { share(it.toFloat(), COOLANT_COLD, COOLANT_HOT) }

    // ---- G-force ----

    /** The G dot, in shares of the circle's radius (x right, y down), at most on its edge. [full] is the g at the edge. Up = speeding up, as on the G-meter. */
    fun gDot(lat: Float, lon: Float, full: Float): Pair<Float, Float> {
        val x = lat / full
        val y = -lon / full
        val d = sqrt(x * x + y * y)
        return if (d > 1f) (x / d) to (y / d) else x to y
    }

    /** The sector of [n] (0 from straight up, clockwise) the force points into; null while it is too small to say. */
    fun radarSector(lat: Float, lon: Float, n: Int): Int? {
        if (sqrt(lat * lat + lon * lon) < RADAR_MIN_G) return null
        val a = atan2(lat.toDouble(), lon.toDouble())
        val turn = (a / (2 * PI) + 1.0 + 0.5 / n) % 1.0
        return (turn * n).toInt().coerceIn(0, n - 1)
    }

    /** How many of [rings] rings the force fills: at least one when it has a direction, all at [full]. */
    fun radarRings(g: Float, rings: Int, full: Float): Int = ceil(g / full * rings).toInt().coerceIn(1, rings)

    /** The accelerometer's data counts only with the sensor, its zero set, the feature on. Elsewhere it isn't offered. */
    fun motionOffered(hasSensor: Boolean, calibrated: Boolean, featureOn: Boolean): Boolean = hasSensor && calibrated && featureOn

    // ---- boost ----

    /** The boost dial's scale in bar: vacuum to -1, the top a whole bar over what the app expects of this car, at least 2. */
    fun boostScale(top: Float): Pair<Float, Float> = -1f to ceil(top.coerceAtLeast(2f))

    /** PSI marks for a boost scale: from 0 up every 5, nothing under zero: below it is vacuum. */
    fun psiMarks(maxBar: Float): List<Int> = (0..(maxBar * PSI_PER_BAR).toInt() step 5).toList()

    // ---- the spokes ----

    /** The angles of [n] spokes round the speed, evenly from upper left; the same six places as long as there are six. */
    fun spokeDeg(i: Int, n: Int): Float = if (n <= 0) 0f else 240f + 360f * i / n

}

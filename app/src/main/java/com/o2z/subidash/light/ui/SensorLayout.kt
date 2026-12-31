package com.o2z.subidash.light.ui

import kotlin.math.ceil

internal fun sensorZoomKey(tiles: Boolean, full: Boolean) =
    "sensorZoom_" + (if (tiles) "tiles" else "table") + (if (full) "_full" else "_split")

internal fun sensorZoom(value: Float): Float = if (value.isFinite()) value.coerceIn(0.65f, 2.5f) else 1f

internal data class SensorLayout(
    val columns: Int,
    val stacked: Boolean,
    val padding: Float,
    val numberSp: Float,
)

/** Sizes in dp except the font in sp. Reserve title, definition and source even on a short screen.
 * The list measures the real, wrapping rows and scrolls if they need more space. */
internal fun sensorLayout(
    width: Float, height: Float, count: Int, tiles: Boolean, zoom: Float, floorSp: Float, fontScale: Float,
): SensorLayout {
    val scale = sensorZoom(zoom)
    val line = 1.3f * fontScale
    val floor = floorSp * line
    val ideal = floorSp * (if (tiles) 2.1f else 1.45f)
    val wideAt = floorSp * 38f * fontScale
    val stacked = !tiles && width < wideAt * maxOf(1f, scale)
    fun columnsAt(factor: Float) = if (tiles) (width / (floorSp * 15 * fontScale * factor))
        .toInt().coerceIn(1, maxOf(1, count)) else 1
    // Always zoom from the automatic layout. Reflow must not shrink the font during a pinch out.
    val columns = columnsAt(scale)
    val rows = ceil(count.coerceAtLeast(1).toFloat() / columnsAt(1f))
    val room = height / rows
    val labels = when {
        tiles -> floor * 4 + 10f
        width < wideAt -> floor * 3
        else -> floor * 2
    }
    val pad = ((room - labels - ideal * line) / 2).coerceIn(2f, 10f)
    val auto = ((room - labels - pad * 2) / line).coerceIn(floorSp, ideal)
    return SensorLayout(columns, stacked, pad, (auto * scale).coerceAtLeast(floorSp))
}

internal fun rangePosition(value: Double?, min: Double?, max: Double?): Float? {
    if (min == null || max == null || value == null || !value.isFinite() ||
        !min.isFinite() || !max.isFinite() || max <= min) return null
    return ((value - min) / (max - min)).toFloat().coerceIn(0f, 1f)
}

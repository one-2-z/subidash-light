package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.RrParam

/** Actual observed increase in the trailing minute, never extrapolated from a short sample. */
data class RoughnessReading(
    val cylinder: Int, val at: Long, val durationMs: Long, val increase: Int?, val percent: Double?,
) {
    fun fresh(now: Long) = now - at in 0L..5000L
}

/** Standard SSM Roughness Monitor counters. No extra requests, inferred wraps or conversion into DTCs. */
internal class RoughnessMonitor {
    private data class Point(val at: Long, val count: Int, val cycles: Double, val segment: Long)
    private var session: EcuInit? = null
    private var selected: List<RrParam>? = null
    private var channels = emptyMap<Int, String>()
    private val windows = mutableMapOf<Int, ArrayDeque<Point>>()
    private var last = 0L
    private var rpmBefore: Int? = null
    private var segment = 0L
    private var cycles = 0.0

    fun reset() {
        windows.clear()
        last = 0
        rpmBefore = null
        segment = 0
        cycles = 0.0
    }

    fun process(init: EcuInit?, polled: List<RrParam>, frame: FrameReadings?): List<RoughnessReading> {
        if (session !== init || selected !== polled) {
            val next = if (init == null) emptyMap() else supported(init, polled)
            if (session !== init || channels != next) reset()
            session = init
            selected = polled
            channels = next
        }
        if (frame == null || channels.isEmpty()) {
            if (last != 0L) reset()
            return emptyList()
        }
        val now = frame.engine.sampleElapsedMs
        val rpm = frame.engine.rpm
        if (now <= 0 || rpm != null && rpm <= 400) {
            reset()
            return emptyList()
        }
        if (now <= last) return readings()
        if (now - last > 5000L) reset()
        val previous = rpmBefore
        // Each cylinder of a four-stroke engine has one firing opportunity every two revolutions.
        // Require continuous measured RPM across the entire counter interval, including both ends.
        if (previous != null && rpm != null && now - last <= 2000L) {
            cycles += (previous.toDouble() + rpm) * (now - last) / 240_000.0
        } else segment++
        rpmBefore = rpm
        last = now
        for ((cylinder, id) in channels) {
            val points = windows.getOrPut(cylinder) { ArrayDeque() }
            if (points.isNotEmpty() && now - points.last().at > 5000L) points.clear()
            val value = frame.ecu[id] ?: continue
            if (value !in 0.0..255.0 || value % 1.0 != 0.0) {
                points.clear()
                continue
            }
            if (points.isNotEmpty() && value < points.last().count) points.clear()
            while (points.isNotEmpty() && now - points.first().at > 60_000L) points.removeFirst()
            points.addLast(Point(now, value.toInt(), cycles, segment))
        }
        return readings()
    }

    private fun readings() = windows.mapNotNull { (cylinder, points) ->
        val first = points.firstOrNull() ?: return@mapNotNull null
        val end = points.last()
        val duration = end.at - first.at
        val increase = (end.count - first.count).takeIf { duration > 0 }
        val firings = end.cycles - first.cycles
        val percent = if (increase != null && duration >= 55_000L && first.segment == end.segment &&
            firings > 0 && increase <= firings) increase * 100.0 / firings else null
        RoughnessReading(cylinder, end.at, duration, increase, percent)
    }

    companion object {
        // Bundled romraider_ssm.json, init byte 55 bits 7..2. Check the original init, before overrides.
        private val ids = listOf("P63", "P64", "P69", "P70", "P151", "P152")
        private val addresses = listOf(206, 207, 216, 217, 239, 248)
        internal fun supported(init: EcuInit, polled: List<RrParam>): Map<Int, String> = buildMap {
            for ((i, id) in ids.withIndex()) {
                if (!init.supports(55, 7 - i)) continue
                val p = polled.singleOrNull { it.id == id } ?: continue
                if (p.kind != RrParam.Kind.STD || p.target != 1 || p.externalSource != null ||
                    p.nameEn != "Roughness Monitor Cylinder #${i + 1}" || p.units != "misfire count" ||
                    p.addr != addresses[i] || p.len != 1 || p.bit != -1 || p.more.isNotEmpty() ||
                    p.storage.isNotEmpty() || p.capByte != 55 || p.capBit != 7 - i || p.deps.isNotEmpty()) continue
                val expr = p.expr ?: continue
                if ((0..255).all { expr.eval(it.toDouble()) { _, _ -> null } == it.toDouble() }) put(i + 1, id)
            }
        }
    }
}

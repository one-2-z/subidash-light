package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.TimedRole
import com.o2z.subidash.light.ssm.EcuSnapshot
import kotlin.math.abs

enum class Regulator { UNKNOWN, CONSTANT, MANIFOLD }

internal data class FuelObservation(
    val mode: Regulator = Regulator.UNKNOWN,
    val rail: Float? = null,
    val idle: Float? = null,
    val low: Boolean = false,
)

/** Gauge pressures in bar. Learn only on vacuum so a sag under boost cannot redefine the regulator. */
internal class FuelRegulator {
    private data class Point(val intake: Float, val rail: Float)
    private var source: Any? = null
    private var last = 0L
    private var lastEngine = 0L
    private var anchor: Point? = null
    private var candidate = Regulator.UNKNOWN
    private var mode = Regulator.UNKNOWN
    private var idle: Float? = null
    private var lowSince = 0L
    private var lowPoint: Point? = null
    private var start = 0L
    private var count = 0
    private var first = Point(0f, 0f)
    private var sumIntake = 0f
    private var sumRail = 0f
    private var idleBlock = false

    fun reset() {
        last = 0L
        lastEngine = 0L
        anchor = null
        candidate = Regulator.UNKNOWN
        mode = Regulator.UNKNOWN
        idle = null
        interrupt()
    }

    private fun interrupt() {
        count = 0
        lowSince = 0L
        lowPoint = null
    }

    fun observe(e: EcuSnapshot, sensor: TimedRole?, now: Long): FuelObservation {
        val rpm = e.rpm
        val gauge = e.gaugeKpa
        if (last != 0L && now - last > 2500L || rpm != null && rpm <= 400 ||
            sensor != null && sensor.source != source) reset()
        if (sensor == null || !sensor.paired(e.sampleElapsedMs, now) || sensor.value !in 0.2f..12f ||
            rpm == null || rpm <= 400 || gauge == null || gauge !in -95f..300f) {
            interrupt()
            return FuelObservation()
        }
        source = sensor.source
        if (sensor.at <= last || e.sampleElapsedMs <= lastEngine) return FuelObservation(mode, sensor.value)
        if (sensor.at - last > 1000L) interrupt()
        last = sensor.at
        lastEngine = e.sampleElapsedMs
        val point = Point(gauge / 100f, sensor.value)
        val stable = count > 0 && abs(first.intake - point.intake) <= 0.04f && abs(first.rail - point.rail) <= 0.08f
        if (!stable) {
            first = point
            start = last
            count = 0
            sumIntake = 0f
            sumRail = 0f
            idleBlock = true
        }
        idleBlock = idleBlock && rpm in 600..1100 && gauge < -30f
        count++
        sumIntake += point.intake
        sumRail += point.rail
        if (count >= 3 && last - start >= 1000L) {
            val block = Point(sumIntake / count, sumRail / count)
            if (block.intake <= 0f) learn(block)
            if (idleBlock) {
                val dp = block.rail - block.intake
                idle = idle?.let { 0.8f * it + 0.2f * dp } ?: dp
            }
            count = 0
        }
        val base = idle
        val below = mode == Regulator.MANIFOLD && gauge > 40f && base != null && point.rail - point.intake < base - 0.5f
        val low = lowPoint
        if (!below) lowPoint = null
        else if (low == null || abs(low.intake - point.intake) > 0.05f || abs(low.rail - point.rail) > 0.1f) {
            lowSince = last
            lowPoint = point
        }
        return FuelObservation(mode, point.rail, base, below && last - lowSince >= 2000L)
    }

    private fun learn(point: Point) {
        val ref = anchor
        if (ref == null) {
            anchor = point
            return
        }
        val delta = point.intake - ref.intake
        if (abs(delta) < 0.35f) return
        val rise = point.rail - ref.rail
        val result = when {
            abs(rise) <= 0.08f -> Regulator.CONSTANT
            abs(rise - delta) <= 0.10f -> Regulator.MANIFOLD
            else -> Regulator.UNKNOWN
        }
        mode = if (candidate == result) result else Regulator.UNKNOWN
        candidate = result
    }
}

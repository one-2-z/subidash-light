package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuSnapshot

/** Explanatory labels only. Never replace the measured lambda or infer a cut from lean exhaust alone. */
enum class AfrReading { NORMAL, WARMING, FUEL_CUT, NO_SENSOR }

internal class AfrMonitor {
    private var start: Long? = null
    private var highSince: Long? = null
    private var responded = false
    private var previous = 0L

    fun reset() {
        start = null
        highSince = null
        responded = false
        previous = 0L
    }

    fun read(e: EcuSnapshot, now: Long, noSensor: Boolean): AfrReading {
        if (now < previous || now - previous > 5_000 || (e.rpm ?: 0) <= 400) reset()
        previous = now
        if (noSensor && !e.alternateAfr && e.lambda == 1f) return AfrReading.NO_SENSOR
        val rpm = e.rpm ?: return AfrReading.NORMAL
        if (rpm <= 400) return AfrReading.NORMAL
        if (start == null) start = now
        val throttle = e.throttlePct ?: e.pedalPct
        if (e.injPwMs == 0f && rpm > 1300 && (e.speedKmh ?: 0) > 10 &&
            throttle != null && throttle < 3f && (e.gaugeKpa ?: 0f) <= 0f) {
            highSince = null
            return AfrReading.FUEL_CUT
        }
        if (e.alternateAfr || (e.afCorrPct ?: 0f) != 0f || e.lambda?.let { it in 0.65f..1.2f } == true) responded = true
        val plateau = !responded && now - start!! < 45_000 && (e.coolantC ?: 100) < 50 &&
            (e.afr ?: 0f) >= 20f && rpm < 2000 && (e.speedKmh ?: 100) < 3 &&
            throttle != null && throttle < 20f && (e.injPwMs ?: 0f) > 0f &&
            (e.gaugeKpa ?: 0f) < -10f && (e.loadGRev ?: 0f) < 0.75f
        if (!plateau) highSince = null
        else if (highSince == null) highSince = now
        return if (highSince?.let { now - it >= 1500 } == true) AfrReading.WARMING else AfrReading.NORMAL
    }
}

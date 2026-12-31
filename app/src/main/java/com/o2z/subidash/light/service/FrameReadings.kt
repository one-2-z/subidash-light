package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.GpsFix
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.TcuSnapshot

/** Measurements for one SSM recording row. Cached dashboard values have a separate lifetime. */
data class FrameReadings(
    val engine: EcuSnapshot,
    val ecu: Map<String, Double>,
    val tcu: TcuSnapshot?,
    val transmission: Map<String, Double>,
    val gps: GpsFix?,
    // Independent bus samples can fill CSV columns, never the RPM or load of a diagnostic knock event.
    val recorded: EcuSnapshot = engine,
    val can: Map<String, Double> = emptyMap(),
) {
    fun guardValues(live: GuardState, roles: Map<String, String>): GuardState {
        fun measured(role: String) = roles[role]?.let { it in ecu } == true
        return live.copy(
            iam = live.iam.takeIf { measured("iam") },
            fbkc = live.fbkc.takeIf { measured("fbkc") },
            flkc = live.flkc.takeIf { measured("flkc") },
            targetBoostKpa = live.targetBoostKpa.takeIf { measured("target") },
            oilC = live.oilC.takeIf { if (live.oilEstimated) engine.coolantC != null else measured("oil") },
        )
    }

    /** Keep the trip's fuel calibration, but never associate its last rate with a missing input. */
    fun fuelRate(live: EcuSnapshot, rate: Double?): Double? = rate.takeIf {
        engine.rpm != null && engine.mafGs == live.mafGs && engine.injPwMs == live.injPwMs &&
            engine.lambda == live.lambda && engine.mapKpa == live.mapKpa &&
            (engine.mafGs != null || engine.injPwMs != null || engine.intakeC == live.intakeC)
    }
}

/** Independent polls between two engine frames belong to one row, including after a pause in recording. */
internal class IndependentSamples {
    private var lastTcu: Long? = null
    private var lastFix: Long? = null
    private var lastBusMs = Long.MIN_VALUE

    fun withBus(frame: FrameReadings, now: Long, elapsed: Long): FrameReadings {
        val after = lastBusMs
        lastBusMs = elapsed
        return frame.copy(
            recorded = com.o2z.subidash.light.ssm.CanBroadcast.fill(frame.engine, now, elapsed, after),
            can = com.o2z.subidash.light.data.CanChannels.values(now, elapsedAt = elapsed, afterElapsedMs = after),
        )
    }

    fun takeTcu(value: TcuSnapshot?, now: Long): TcuSnapshot? {
        val sample = EngineGuard.freshTcu(value, now) ?: return null
        val stamp = sample.sampleElapsedMs.takeIf { it > 0 } ?: sample.timeMs
        if (lastTcu == stamp) return null
        lastTcu = stamp
        return sample
    }

    fun takeGps(value: GpsFix?, now: Long): GpsFix? {
        val fix = value?.takeIf { now - it.timeMs in 0L until 3000L && it.timeMs != lastFix } ?: return null
        lastFix = fix.timeMs
        return fix
    }
}

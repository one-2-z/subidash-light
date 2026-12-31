package com.o2z.subidash.light.ui

import com.o2z.subidash.light.data.CanEcu
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.service.ReadingSnapshot
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.LockState
import com.o2z.subidash.light.ssm.ReadingSource
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TcuSnapshot

/** Take one local copy on opening the editor. Preparing the report never polls a controller. */
internal fun captureReportReadings(): ReadingSnapshot {
    val engine = Repo.live.value
    val transmission = Repo.tcu.value
    val available = Repo.rrAvailable.value
    val demo = Repo.demoOn.value || Repo.linkDemo.value
    val frameSource = when {
        demo -> ReadingSource.DEMO
        CanEcu.active -> ReadingSource.LINK_CAN
        Repo.obdMode.value -> ReadingSource.OBD
        available.any { it.externalSource == ReadingSource.MULTITRONICS } -> ReadingSource.MULTITRONICS
        Repo.ecuInit.value != null -> ReadingSource.ECU_SSM
        engine.speedSource == ReadingSource.CAN -> ReadingSource.CAN
        else -> ReadingSource.UNKNOWN
    }
    val polled = Repo.rrPolled.value.groupBy { it.id }
    val rows = sensorRows(available, Repo.rrCatalog.value).filter { it.param.id in polled }
    return reportReadings(
        engine, transmission, frameSource, rows, polled, Repo.rrValues.value, Repo.rrTrustConflicts.value,
        System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime(),
    )
}

internal fun reportReadings(
    engine: EcuSnapshot, transmission: TcuSnapshot?, frameSource: ReadingSource,
    rows: List<SensorRow>, polled: Map<String, List<RrParam>>, values: Map<String, Double>,
    conflicts: Set<String>, capturedAt: Long, elapsed: Long,
): ReadingSnapshot {
    val lines = mutableListOf<String>()
    val demo = frameSource == ReadingSource.DEMO
    fun age(sample: Long, wall: Long): Long? = when {
        sample > 0 && elapsed >= sample -> elapsed - sample
        demo && wall in 1..capturedAt -> capturedAt - wall
        else -> null
    }
    fun freshness(ms: Long?, limit: Long) = when {
        ms == null -> "age unknown"
        ms > limit -> "stale, ${ms} ms"
        else -> "fresh, ${ms} ms"
    }
    fun add(key: String, value: Any?, source: String, timing: String) {
        if (value == null || value is Number && !value.toDouble().isFinite()) return
        lines += "$key=$value  [$source, $timing]"
    }

    // A frame may contain replacements and calculated readings. Only speed has its own source tag.
    val e = engine.withoutOldValues()
    val frameAge = age(e.sampleElapsedMs, e.timeMs)
    val frame = "${frameSource.name} frame"
    fun standard(key: String, value: Number?, vararg addresses: Int, limit: Int = EcuSnapshot.HOT_AGE_MS,
                 source: String = frame) {
        if (value == null) return
        val cached = if (addresses.isEmpty()) 0 else e.ageMs(*addresses)
        val maxAge = maxOf(limit, e.ages?.expectedAgeMs ?: 0)
        add(key, value, source, freshness(frameAge?.plus(cached), maxAge.toLong()))
    }
    with(EcuParams) {
        standard("rpm", e.rpm, RPM_H, RPM_L)
        if (e.speedSource == ReadingSource.CAN) {
            standard("speed_kmh", e.speedKmh, source = "CAN")
        } else {
            standard("speed_kmh", e.speedKmh, SPEED, source = e.speedSource?.name ?: frame)
        }
        standard("coolant_c", e.coolantC, COOLANT, limit = EcuSnapshot.CALM_AGE_MS)
        standard("intake_c", e.intakeC, INTAKE, limit = EcuSnapshot.CALM_AGE_MS)
        standard("battery_v", e.batteryV, BATTERY)
        standard("throttle_pct", e.throttlePct, THROTTLE)
        standard("pedal_pct", e.pedalPct, PEDAL)
        standard("maf_gs", e.mafGs, MAF_H, MAF_L)
        standard("inj_pw_ms", e.injPwMs, INJ_PW)
        standard("timing_deg", e.timingDeg, TIMING)
        standard("knock_deg", e.knockDeg, KNOCK, source = e.knockSource?.let { "$frame / $it" } ?: frame)
        standard("kca_deg", e.kcaDeg, KNOCK)
        standard("map_kpa", e.mapKpa, MAP)
        standard("atm_kpa", e.atmKpa, ATM, limit = EcuSnapshot.MEDIUM_AGE_MS)
        standard("boost_kpa", e.boostKpa, BOOST)
        standard("af_corr_pct", e.afCorrPct, AF_CORR, limit = EcuSnapshot.MEDIUM_AGE_MS)
        standard("af_learn_pct", e.afLearnPct, AF_LEARN, limit = EcuSnapshot.CALM_AGE_MS)
        standard("lambda", e.lambda, AF_SENSOR, source = if (e.alternateAfr) "alternate AFR / $frame" else frame)
        standard("wgdc_pct", e.wastegatePct, WGDC, limit = EcuSnapshot.MEDIUM_AGE_MS)
        standard("avcs_deg", e.avcsDeg, AVCS, limit = EcuSnapshot.MEDIUM_AGE_MS)
        standard("alt_duty_pct", e.altDutyPct, ALT_DUTY, limit = EcuSnapshot.CALM_AGE_MS)
        standard("throttle_motor_pct", e.throttleMotorPct, THROTTLE_MOTOR, limit = EcuSnapshot.MEDIUM_AGE_MS)
        standard("fuel_sensor_v", e.fuelSensorV, FUEL_LEVEL_V, limit = EcuSnapshot.CALM_AGE_MS)
        standard("fuel_sensor_ohm", e.fuelSensorOhm, FUEL_LEVEL_OHM, limit = EcuSnapshot.CALM_AGE_MS)
        standard("fuel_level_pct", e.fuelLevelPct)
        standard("fuel_system", e.fuelSystem)
        standard("fuel_rate_lh", e.fuelRateLh)
        standard("engine_load_pct", e.engineLoadPct)
    }

    transmission?.let { t ->
        val timing = freshness(age(t.sampleElapsedMs, t.timeMs), 2500L)
        val source = if (demo) "DEMO" else "TCU_SSM frame"
        fun tcu(key: String, value: Any?) = add(key, value, source, timing)
        tcu("atf_c", t.atfC)
        tcu("gear", t.gear)
        tcu("range", t.range)
        tcu("turbine_rpm", t.turbineRpm)
        tcu("line_pressure_pct", t.linePressurePct)
        tcu("lockup_pct", t.lockUpPct)
        tcu("transfer_pct", t.transferPct)
        tcu("front_wheel_kmh", t.frontWheelKmh)
        tcu("rear_wheel_kmh", t.rearWheelKmh)
        tcu("brake_clutch_pct", t.brakeClutchPct)
        tcu("fwd_fuse", t.fwdFuse)
        tcu("atf_lamp", t.atfLamp)
        tcu("diag_lamp", t.diagLamp)
        tcu("converter_slip_pct", t.slipPct)
        tcu("lockup_state", t.lock.takeUnless { it == LockState.UNKNOWN })
    }

    // Trust, ambiguous IDs and expiry follow the Sensors screen. External channels may have no timestamp.
    for (row in rows) {
        val p = row.param
        val read = row.reading(polled[p.id].orEmpty(), values[p.id], p.id in conflicts, elapsed)
        val value = read.value ?: continue
        val timing = read.timing?.let { "fresh, ${it.ageMs} ms" } ?: "age unknown"
        val name = p.nameEn.ifBlank { p.name }
        val label = "${p.id} $name (${p.units})".replace(Regex("[\\p{Cntrl}]+"), " ")
        add(label, value, if (demo) "DEMO" else row.source.name, timing)
    }
    return ReadingSnapshot(capturedAt, lines)
}

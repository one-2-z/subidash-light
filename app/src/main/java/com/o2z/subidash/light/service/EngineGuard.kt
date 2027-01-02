package com.o2z.subidash.light.service

import androidx.core.content.edit
import com.o2z.subidash.light.data.CustomParam
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.RrValueAge
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.Iam
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TcuSnapshot
import org.json.JSONArray
import org.json.JSONObject

/** Read just the requested roles at one monotonic instant. A missing frame value must stay missing. */
internal class GuardReadings(
    private val sampled: Map<String, Double>? = null,
    private val values: Map<String, Double> = Repo.rrValues.value,
    private val conflicts: Set<String> = Repo.rrTrustConflicts.value,
    private val nowMs: Long = android.os.SystemClock.elapsedRealtime(),
) {
    operator fun get(id: String): Double? = if (sampled == null) live(id) else sampled[id]

    // The knock guard also needs to know whether feedback is expected on this ROM.
    fun live(id: String): Double? = values[id]?.takeIf { id !in conflicts && RrValueAge.isFresh(id, nowMs) }
}

/** What the engine guard knows now; shown on the «Мониторинг» screen and in cards. */
data class GuardState(
    /** IAM, 0…1 (1 = full timing advance learned); null when this ECU/ROM has no IAM. */
    val iam: Float? = null,
    /** IAM at the start of this drive. */
    val iamStart: Float? = null,
    val afrReading: AfrReading = AfrReading.NORMAL,
    /** Feedback knock correction (now) and fine learning knock correction, degrees (negative = pulled). */
    val fbkc: Float? = null,
    val flkc: Float? = null,
    /**
     * Learned ignition timing, degrees: on the early 2000s ECUs (SG, GD, BE/BH) the standard SSM value that carries
     * what IAM does on the later ones (IAM times the knock advance map). Shown when the ROM has no IAM address.
     */
    val learnedDeg: Float? = null,
    /** Target boost relative to the atmosphere, kPa (from the ROM's extended parameters). */
    val targetBoostKpa: Float? = null,
    /** Oil temperature: read from the ECU, or estimated from the coolant and running time. */
    val oilC: Float? = null,
    val oilEstimated: Boolean = true,
    /**
     * Engine still cold (coolant under 80 °C, where the EJ ends its warm-up enrichment, or a colder thermostat's own
     * line; once warm this drive a dip under it doesn't count, nor does it with the oil warm: see [WarmLatch]).
     */
    val cold: Boolean = false,
    val turbo: Boolean = false,
    /** A turbo car by what the ECU says (ROM, wastegate, boost seen), whether or not the turbo timer is on. */
    val turboCar: Boolean = false,
    /** Turbo heat 0…100 and, at idle after a hard drive, the seconds left before switching off. */
    val heat: Float = 0f,
    val cooldownSec: Int = 0,
    /** Minutes the last cold start took to reach the warm line (80 °C coolant on the stock thermostat). */
    val warmupMin: Float? = null,
    /** The coolant the engine counts as warm from, °C: 80, or lower with a colder thermostat (Warmup.warmC). */
    val warmC: Int = 80,
    val thermostat: String = "",
    val coolantMax: Int? = null,
    val atfMax: Int? = null,
    val roughness: List<RoughnessReading> = emptyList(),
    val regulator: Regulator? = null,
    val oilComparison: OilComparison? = null,
)

/**
 * What a lost link leaves of the guard: the live readings go (the knock corrections, the oil, the boost target), what is
 * kept is what was learned or decided (IAM, the turbo latch, the cool-down).
 */
fun GuardState.afterLinkLoss() = copy(
    roughness = emptyList(), afrReading = AfrReading.NORMAL, fbkc = null, flkc = null,
    learnedDeg = null, targetBoostKpa = null, oilC = null, oilEstimated = true,
    oilComparison = null, regulator = null,
)

/** Highest (and lowest) values since the start of the trip or the last reset. */
data class Peaks(
    val boostBar: Float? = null,
    val rpm: Int? = null,
    val mafGs: Float? = null,
    val loadGRev: Float? = null,
    val speedKmh: Int? = null,
    val intakeC: Int? = null,
    val coolantC: Int? = null,
    val atfC: Int? = null,
    val knockDeg: Float? = null,
    val leanAfrUnderBoost: Float? = null,
    val sinceMs: Long = System.currentTimeMillis(),
)

/**
 * Watches the engine between polls: reads IAM and the knock corrections, estimates the oil temperature, keeps
 * the turbo cool-down, the thermostat (warm-up time) and the peak values.
 * The other warnings (knock, mixture, boost, idle, overheating and coolant rise, ATF) are the [analyzer]'s rules. Warnings go
 * through [Alerts].
 */
class EngineGuard {
    private val roughness = RoughnessMonitor()
    /** The rules from docs/knowledge; fed with every sample and what the guard worked out. */
    var analyzer: Analyzer? = null
    private val romTrust = RomTrust()
    /** For the ROM base lookup (turbo or not by the ECU's ROM ID). */
    var ctx: android.content.Context? = null
    private var romIdSeen: String? = null
    private var romTurbo = false

    private var avail: List<RrParam>? = null
    private var roles = emptyMap<String, RrParam>()
    private var roleIds = emptyMap<String, String>()
    /** Merged frames were left out since the rules last saw a frame: told to them with the next one. */
    /**
     * Another make whose unit has no PID 5C (VW and others keep the oil in their own mode 22 ids): the oil temperature
     * signals of its OBDb set, all asked, the first that answers wins (which id a car has depends on the engine).
     */
    private var oilObdb = emptyList<RrParam>()
    private val oilName = Regex("\\boil temp", RegexOption.IGNORE_CASE)
    private val notOil = Regex("centrifug|transm|gear|start|limit|thresh|correct|exceed|warn|target|specified|switch", RegexOption.IGNORE_CASE)
    private var lastMs = 0L
    private val afrMonitor = AfrMonitor()
    private var engineOnSince = 0L
    private var oilEst: Float? = null
    /** Air flow averaged over the last few minutes, g/s: how hard the engine has been working (heats the oil). */
    private var mafAvg = 0f
    private var heat = 0f
    private var cooldownAnnounced = false
    /** The cool-down countdown is on (see [process]): set at a stop after real work, kept until it runs out. */
    private var cooldownShown = false
    private var turboSeen = false
    /** This run's boost is written to Repo.settings.boostRom. */
    private var romBoostSaved = false
    /** The last count of [com.o2z.subidash.light.data.Repo.boostForget] seen: «Обновить» in the car settings bumps it. */
    private var forgetSeen = Repo.boostForget.value
    private var boostMs = 0L
    private val turboWatch = com.o2z.subidash.light.data.TurboWatch()
    private var turboWatchCar = ""

    /**
     * Another make over OBD-II: what is known of its turbo now (the stored state, moved on by the PIDs the unit lists and
     * by this sample), written under the settings' lock. Any other car: unknown, which the rules read as no turbo.
     */
    private fun otherTurboState(e: EcuSnapshot): com.o2z.subidash.light.data.TurboState {
        val s = Repo.settings
        if (!(com.o2z.subidash.light.data.CarKind.other.value && Repo.obdMode.value && !s.demo)) return com.o2z.subidash.light.data.TurboState.UNKNOWN
        val stored = s.otherTurbo
        if (stored.car != turboWatchCar) {
            // another car in the same process: nothing of the last one's boost stays (turboSeen is also cleared in reset on SSM)
            if (turboWatchCar.isNotEmpty() && stored.car.isNotEmpty()) { turboSeen = false; boostMs = 0L }
            turboWatchCar = stored.car; turboWatch.reset()
        }
        var st = stored.state
        com.o2z.subidash.light.data.turboFromPids(EcuLink.obd?.supported ?: emptySet())?.let { p ->
            if (p == com.o2z.subidash.light.data.TurboState.TURBO) st = p else if (st == com.o2z.subidash.light.data.TurboState.UNKNOWN) st = p
        }
        st = turboWatch.sample(e.timeMs, st, e.rpm, e.mapKpa, e.atmKpa, e.engineLoadPct, e.throttlePct)
        if (st != stored.state) s.updateOtherTurbo { it.with(if (it.state == com.o2z.subidash.light.data.TurboState.TURBO) it.state else st) }
        return st
    }
    private var iamStart: Float? = null
    private var iamLogged = false
    private var coldStartMs = 0L
    private var movingMsSinceCold = 0L
    private var warmupMin: Float? = null
    private var thermostatWarned = false
    /** Warm once this drive: a winter highway's dip under the warm line is no cold engine. */
    private val warmLatch = WarmLatch()
    /** The engine turned at the last sample (and it was in the same session): the next running one is no start. */
    private var wasRunning = false
    private var maintenanceChecked = 0L
    private var features = -1
    private var custom = -1
    private var defs = -1
    private var customRomId: String? = null
    private var pendingHours = 0.0
    private var camSkewMs = 0L

    /** The RomRaider parameters the guard reads, chosen from what this ROM has (first match wins). */
    private fun chooseRoles(list: List<RrParam>, romId: String?) {
        // the driver's own address for a role comes first: it is there because the base had none (or a wrong one);
        // then a role given to a parameter of the driver's own RomRaider file (one under RomRaider's id needs none)
        val own = com.o2z.subidash.light.data.EcuDefs.roles(romId) + com.o2z.subidash.light.data.CustomParams.roles(romId)
        if (customRomId != romId) camSkewMs = 0L
        customRomId = romId
        fun pick(role: String, vararg ids: String) =
            (listOfNotNull(own[role]) + ids).firstNotNullOfOrNull { id -> list.firstOrNull { it.id == id } }
        val knock = Repo.settings.feature("knock")
        roles = listOfNotNull(
            pick("iam", *Iam.ids.toTypedArray())?.takeIf { knock }?.let { "iam" to it },
            pick("fbkc", "E39", "E94", "E102", "E10")?.takeIf { knock }?.let { "fbkc" to it },
            pick("flkc", "P91", "E41", "E95", "E101", "E12")?.takeIf { knock }?.let { "flkc" to it },
            pick("learned", "P29", "P153")?.takeIf { knock }?.let { "learned" to it },
            pick("target", "E36", "E90", "E120", "E6")?.let { "target" to it },
            // the AFR the ECU asks for (Final Fueling Base, else the primary open-loop enrichment): shown beside the
            // measured one when the mixture goes lean on boost; 2–4 bytes more per poll, so a turbo car only
            pick("afrTarget", "E123", "E124", "E115", "E84", "E85", "E74")?.takeIf { Repo.carTurbo.value }?.let { "afrTarget" to it },
            // another car's own oil sensor, if its unit reports the standard PID 5C
            pick("oil", "P122", "OBD_5C")?.let { "oil" to it },
            pick("latG", "P172")?.let { "latG" to it },
            // the exhaust temperature where this ECU lists the sensor (its capability bit): a metric of its own (Metrics.ofParam), one byte more per poll
            pick("egtEcu", *com.o2z.subidash.light.ssm.RomRaider.ECU_EGT.toTypedArray())?.let { "egtEcu" to it },
            // the ROM's own manifold pressure, wider than the standard single byte (0–255 kPa absolute = 1.53 bar of boost)
            pick("mapAbs", "E51", "E129", "E20", "E88", "E98")?.let { "mapAbs" to it },
            pick("mapRel", "E113", "E72")?.let { "mapRel" to it },
            pick("mapRelSea", "E21", "E89")?.let { "mapRelSea" to it },
            pick("yaw", "P171")?.let { "yaw" to it },
            // the radiator fan relays as the ECU switches them (switch bits at 0x65), or its fan duty on later ECUs
            pick("fan1", "S28")?.let { "fan1" to it },
            pick("fan2", "S29")?.let { "fan2" to it },
            pick("fan3", "S27")?.let { "fan3" to it },
            pick("fanPct", "P92")?.let { "fanPct" to it },
            // the A/C compressor signal: the same switch byte as the fan relays, no extra read
            pick("ac", "S26")?.let { "ac" to it },
            // the gear the ECU works out (some ROMs): the spool point and gear slip by gear on a manual
            pick("gearEcu", "E25", "E59")?.let { "gearEcu" to it },
            // Knock Sum per cylinder (SH, 20X ROMs): 16 bytes more per poll, so only when asked for in «Откаты и наддув»
            *(1..4).map { n -> pick("ks$n", "E${164 + n}")?.takeIf { knock && Repo.settings.knockSums }?.let { "ks$n" to it } }.toTypedArray(),
        ).toMap() + actualCamRoles(list) + CustomParam.STAND_IN.mapNotNull { r -> pick(r)?.let { r to it } }
        // «Engine oil temperature» first, then «Oil temperature», then the rest (measured, pulse sensor, calculated…)
        oilObdb = if (roles["oil"] != null) emptyList() else list
            .filter { it.id.startsWith(com.o2z.subidash.light.ssm.Obdb.PREFIX) && it.units == "°C" && oilName.containsMatchIn(it.name) && !notOil.containsMatchIn(it.name) }
            .sortedBy { p -> val n = p.name.trim().lowercase(); if (n == "engine oil temperature") 0 else if (n == "oil temperature") 1 else 2 }
            .take(6)
        roleIds = roles.mapValues { it.value.id }
        Repo.internalWatch.value = (roleIds.values + oilObdb.map { it.id }).toSet()
    }

    fun role(name: String): RrParam? = roles[name]

    /**
     * Left and right camshafts of the same kind sit at the same angle on a warm idle. One of them 12° or more off
     * for 15 s (a few degrees apart is normal; Zombie47's case: exhausts 63.5° and 81.9°): the timing belt has jumped a tooth on that side (about 15–20° on EJ20X), or its AVCS valve is stuck. A
     * value outside −60…120° is a wrong address, not a cam.
     */
    private fun camCheck(inL: Float?, inR: Float?, exL: Float?, exR: Float?, e: EcuSnapshot, dt: Float) {
        fun ok(x: Float?) = x != null && !x.isNaN() && x in -60f..120f
        val idle = (e.rpm ?: 0) in 550..1200 && (e.speedKmh ?: 0) == 0 && (e.coolantC ?: 0) >= 75
        val intake = inL?.takeIf(::ok)?.let { left -> inR?.takeIf(::ok)?.let { right -> left to right } }
        val exhaust = exL?.takeIf(::ok)?.let { left -> exR?.takeIf(::ok)?.let { right -> left to right } }
        val skewIn = intake?.let { kotlin.math.abs(it.first - it.second) } ?: 0f
        val skewEx = exhaust?.let { kotlin.math.abs(it.first - it.second) } ?: 0f
        camSkewMs = if (idle && maxOf(skewIn, skewEx) >= 12f) camSkewMs + (dt * 1000).toLong() else 0L
        if (camSkewMs < 15_000L) return
        val (kind, pair) = if (skewEx >= skewIn) "выпускные" to exhaust else "впускные" to intake
        val (l, r) = pair ?: return
        Alerts.raise("camSkew", "Левый и правый $kind распредвалы стоят по-разному: %.0f° и %.0f°. Так бывает, когда ремень ГРМ перескочил на зуб или не работает клапан AVCS одной стороны. Проверьте метки ГРМ"
            .format(l, r), Alerts.Level.WARN, 6 * 3600_000L)
    }

    /**
     * [e] with the manifold pressure from the ROM's direct parameter when it has one (4-byte float or 2-byte): the
     * standard address is one byte, 0–255 kPa absolute, so above ~1.53 bar of boost it sticks at 255. And the knock
     * correction from the FBKC when that pulls deeper than the standard byte. The standard byte stays the reference
     * ([com.o2z.subidash.light.data.romMapAgrees]): a unit that doesn't serve the parameter's address is left with its byte.
     */
    fun withDirectMap(e: EcuSnapshot, sampled: Map<String, Double>? = null): EcuSnapshot {
        val rr = GuardReadings(sampled)
        fun v(role: String) = roles[role]?.let { rr[it.id] }?.toFloat()
        fun direct(x: Float) = x in 10f..450f && com.o2z.subidash.light.data.romMapAgrees(e.mapKpa, x)
        val abs = v("mapAbs")?.takeIf { direct(it) }
            ?: v("mapRel")?.let { r -> e.atmKpa?.let { it + r } }?.takeIf { direct(it) }
            ?: v("mapRelSea")?.let { it + 101.325f }?.takeIf { direct(it) }
        if (sampled == null) mapLimit(e, abs != null)
        // the live pull comes from the FBKC when there is one: the standard byte 0x22 is the knock correction advance
        // (with the base advance in it), so it hides a pull on some ROMs (a 16-bit 572 keeps it at 0) and shows one
        // from the learned FLKC alone on others
        val fbkc = v("fbkc")?.takeIf { it in -16f..2f }
        // plus the learned FLKC, as up to 0.9-beta32: a pull the ECU keeps holding is a pull too, and the FLKC alarms
        // fired while the widget sat at 0 (kubek19, Forester XT)
        val flkc = trustedFlkc(v("flkc"), roles["flkc"]?.desc)
        // A missing live correction cannot be recovered by the standard advance byte.
        val awaitingFeedback = sampled != null && fbkc == null && roles["fbkc"]?.let {
            it.id !in sampled && rr.live(it.id) != null && !it.desc.startsWith(com.o2z.subidash.light.ssm.RomRaider.SIBLING_NOTE)
        } == true
        val p23 = e.knockDeg.takeUnless { awaitingFeedback }
        val knockSample = pullSample(p23, fbkc, roles["fbkc"]?.desc?.startsWith(com.o2z.subidash.light.ssm.RomRaider.SIBLING_NOTE) != true, flkc)
        val knock = knockSample.degrees
        // the driver's own values for what the ECU doesn't give or gives wrong (old JECS units); a reading out of
        // range is a wrong address or formula and leaves the ECU's value
        val afr = v("afr")?.takeIf { it in 6f..25f }
            // a wideband on the SensorBox stands in for the ECU's own only where it has none (or sends a constant 14.7)
            ?: (if (sampled == null) com.o2z.subidash.light.data.SensorBox.role("afr") else null)?.takeIf { (e.lambda == null || RulesHost.noWideband.value) && it in 6f..25f }
        val map = abs ?: e.mapKpa
        // with the engine stopped the manifold sits at the atmosphere: the best stand-in for a missing barometer
        if (sampled == null && (e.rpm ?: 0) < 100 && map != null && map in ATM_OK) stillMapKpa = map
        val rawAtm = v("atm") ?: e.atmKpa
        val atm = if (sampled == null) atmOf(rawAtm, stillMapKpa, Repo.gps.value?.altitudeM)
            else rawAtm?.takeIf { it in ATM_OK }
        val out = e.copy(
            mapKpa = map,
            knockDeg = knock,
            knockSource = knockSample.source,
            learnedPullOnly = learnedPullOnly(p23, fbkc, flkc),
            mafGs = v("maf")?.takeIf { it in 0f..600f } ?: e.mafGs,
            intakeC = v("iat")?.takeIf { it in -40f..150f }?.let { kotlin.math.round(it).toInt() } ?: e.intakeC,
            coolantC = v("coolant")?.takeIf { it in -40f..150f }?.let { kotlin.math.round(it).toInt() } ?: e.coolantC,
            throttlePct = v("throttle")?.takeIf { it in 0f..100f } ?: e.throttlePct,
            injPwMs = v("injPw")?.takeIf { it in 0f..50f } ?: e.injPwMs,
            timingDeg = v("timing")?.takeIf { it in -30f..70f } ?: e.timingDeg,
            atmKpa = atm,
            lambda = afr?.let { it / 14.7f } ?: e.lambda,
            alternateAfr = afr != null,
        )
        return if (out == e) e else out
    }

    /** The manifold pressure last seen with the engine stopped, kPa: the atmosphere where the ECU's barometer is missing. */
    private var stillMapKpa: Float? = null

    /** Since when the standard MAP byte sits at its top (0 = it doesn't). */
    private var mapTopMs = 0L

    /**
     * The standard manifold pressure is one byte, 0–255 kPa absolute (SSM 0x0D, OBD-II PID 0B): held at 255 for a
     * second with no wider parameter to take instead, the boost above ~1.5 bar is not seen, and the driver is told
     * once in a while that the peaks shown are the byte's limit, not the turbo's.
     */
    private fun mapLimit(e: EcuSnapshot, direct: Boolean) {
        // a sports ECU's MAP on the CAN is two bytes: 255 kPa is a real reading there
        if (!mapAtLimit(e.mapKpa, direct || com.o2z.subidash.light.data.CanEcu.active)) { mapTopMs = 0L; return }
        if (mapTopMs == 0L) mapTopMs = e.timeMs
        if (e.timeMs - mapTopMs < 1000L) return
        Alerts.raise("mapLimit", "Давление во впуске упёрлось в 255 кПа: это предел стандартного параметра (один байт), наддув выше " +
            "примерно 1,5 бар он не показывает, и пик наддува занижен. Если ЭБУ отдаёт прямой параметр давления (у Subaru E51, E20, E88, E98), " +
            "приложение возьмёт его само", Alerts.Level.INFO, 12 * 3600_000L, speak = false)
    }

    /** Role → the parameter id read for it (IAM, FBKC…), for the log: those already have a column of their own. */
    fun roleIds(): Map<String, String> = roleIds

    private var oilHistory: OilHistory? = null

    private fun oilComparison(engine: EcuSnapshot, frame: FrameReadings?, elapsed: Long): OilComparison? {
        val context = ctx ?: return null
        val sensors = com.o2z.subidash.light.data.SensorBox
        val p = sensors.timedRole("oilP")
        if (p == null && oilHistory == null) return null
        val temp = roles["oil"]?.let { param ->
            frame?.ecu?.get(param.id)?.let {
                com.o2z.subidash.light.data.TimedRole.of("oil", it.toFloat(), param.unitsRu, engine.sampleElapsedMs, param.ruleKey())
            }
        } ?: sensors.timedRole("oil")
        RulesHost.profile(context)
        val code = RulesHost.oilEngine
        val rom = Repo.ecuInit.value?.romId
        val car = if (p != null && temp != null && code != null && !rom.isNullOrBlank())
            OilHistory.Profile(Repo.vin.value, rom, code, p.source, temp.source) else null
        val history = oilHistory ?: run {
            if (car == null) return null
            val prefs = context.getSharedPreferences("oil_pressure", android.content.Context.MODE_PRIVATE)
            OilHistory({ key -> prefs.getFloat(key, Float.NaN) },
                { key, bar -> prefs.edit { putFloat(key, bar) } }).also { oilHistory = it }
        }
        return history.observe(car, engine, p, temp, elapsed)
    }

    private val regulator = FuelRegulator()
    private var pressureSession = -1L

    private fun fuelPressure(engine: EcuSnapshot, elapsed: Long): FuelObservation {
        val session = Repo.rrSession.value
        if (pressureSession != session) {
            regulator.reset()
            oilHistory?.reset()
            pressureSession = session
        }
        val result = regulator.observe(engine, com.o2z.subidash.light.data.SensorBox.timedRole("fuelP"), elapsed)
        val base = result.idle
        val dp = com.o2z.subidash.light.data.Derived.fuelDiffBar(result.rail, engine.gaugeKpa)
        if (result.low && dp != null && base != null)
            Alerts.raise("fuelDp", "Под наддувом перепад давления топлива снизился до %.1f бар с %.1f на холостых. Проверьте показания датчика и топливную систему"
                .format(dp, base), Alerts.Level.WARN, 10 * 60_000L,
                extra = mapOf(AlertSnapshot.Field.FUEL_DIFF to dp, AlertSnapshot.Field.FUEL_IDLE to base))
        return result
    }

    /** The SensorBox inputs the rules read, by their roles (fuel rail in bar whatever the sensor's unit). */
    private fun boxInput(fuel: FuelObservation): BoxInput {
        val box = com.o2z.subidash.light.data.SensorBox
        // the box or an own CAN channel with that role (SensorBox.role), pressures in bar whatever the unit
        return BoxInput(fuel.rail, box.roleBar("oilP"), box.role("iatIn"), box.role("iatOut"), box.role("pumpV"), fuel.mode)
    }

    private var oilPLowSince = 0L
    private var oilPZeroSince = 0L

    /** Oil pressure and exhaust gas from the SensorBox, when they are wired: the warnings the EJ itself can't give. */
    private fun boxAlarms(now: Long, running: Boolean, rpm: Int, oil: Float?) {
        val p = com.o2z.subidash.light.data.SensorBox.roleBar("oilP")
        if (p != null && running && engineOnSince > 0 && now - engineOnSince > 5000) {
            oilPZeroSince = if (p < 0.4f) oilPZeroSince.takeIf { it > 0 } ?: now else 0L
            // the factory minimum on oil at 80°: 98 kPa at 800 rpm, 294 kPa at 5000 (FSM), on a line between
            val min = oilMinimumBar(rpm)
            val low = (oil ?: 0f) >= 70f && p < min * 0.85f
            oilPLowSince = if (low) oilPLowSince.takeIf { it > 0 } ?: now else 0L
            if (oilPZeroSince > 0 && now - oilPZeroSince > 1500)
                Alerts.raise("oilPress", "Давления масла почти нет: остановитесь и заглушите мотор", Alerts.Level.DANGER, 60_000L,
                    extra = mapOf(AlertSnapshot.Field.OIL to p))
            else if (oilPLowSince > 0 && now - oilPLowSince > 5000)
                Alerts.raise("oilPress", "Давление масла %.1f бар, ниже нормы для %d оборотов: проверьте уровень масла".format(p, rpm),
                    Alerts.Level.WARN, 10 * 60_000L, extra = mapOf(AlertSnapshot.Field.OIL to p))
        } else { oilPLowSince = 0L; oilPZeroSince = 0L }
        val egt = com.o2z.subidash.light.data.SensorBox.role("egt")
        val egtMax = com.o2z.subidash.light.data.SensorBox.slots.value.firstOrNull { it.role == "egt" }?.warnAbove ?: 900f
        if (egt != null && egt > egtMax) Alerts.raise("egt", "Выхлоп ${egt.toInt()} градусов: сбавьте нагрузку", Alerts.Level.WARN, 2 * 60_000L,
            extra = mapOf(AlertSnapshot.Field.EGT to egt))
    }

    /**
     * Forget everything learned from the samples so far: called when the demo is switched on or off, so its made-up
     * boost doesn't make an NA car a turbo (and its injectors 380 cc), its heat doesn't keep the turbo timer going.
     */
    fun reset() {
        oilEst = null; mafAvg = 0f; heat = 0f; cooldownAnnounced = false; turboSeen = false; boostMs = 0L
        iamStart = null; iamLogged = false; coldStartMs = 0L; movingMsSinceCold = 0L; warmupMin = null
        thermostatWarned = false; engineOnSince = 0L; lastMs = 0L; romIdSeen = null
        warmLatch.reset(); wasRunning = false
        camSkewMs = 0L
        romTrust.clear()
        Repo.rrTrustConflicts.value = emptySet()
        afrMonitor.reset()
        roughness.reset()
        regulator.reset()
        oilHistory = null
        analyzer?.reset()
    }

    fun newTrip(now: Long) {
        roughness.reset()
        regulator.reset()
        oilHistory?.reset()
        Repo.extrema.value = com.o2z.subidash.light.data.TripExtrema(now)
        iamStart = null
        iamLogged = false
    }

    fun process(e: EcuSnapshot, t: TcuSnapshot?, now: Long, frame: FrameReadings? = null) {
        val list = Repo.rrAvailable.value
        val romId = Repo.ecuInit.value?.romId?.uppercase()
        if (list !== avail || features != Repo.featureVersion.value || custom != Repo.customVersion.value ||
            defs != Repo.defsVersion.value || customRomId != romId) {
            avail = list; features = Repo.featureVersion.value; custom = Repo.customVersion.value; defs = Repo.defsVersion.value
            chooseRoles(list, romId)
        }
        val s = Repo.settings
        val fKnock = s.feature("knock"); val fTurbo = s.feature("turbo")
        val fCool = s.feature("cooling"); val fService = s.feature("service")
        // A long pause in the samples is a key-off: the ECU just goes dark and no sample with the engine stopped comes, so
        // the oil estimate and the warm-up clock of the last drive must not carry over to a cold start (owner's SG,
        // 2026-11-18: 87° of oil after a long stand, falling slowly towards the cold coolant).
        if (newSession(lastMs, now)) { oilEst = null; engineOnSince = 0L; coldStartMs = 0L; movingMsSinceCold = 0L; wasRunning = false }
        val dt = if (lastMs == 0L) 0f else ((now - lastMs) / 1000f).coerceIn(0f, 2f)
        lastMs = now
        val rpm = e.rpm ?: 0
        val running = rpm > 400
        // engine hours: counted in memory, saved once a minute (flash wear)
        if (running && !s.demo) {
            pendingHours += dt / 3600.0
            if (pendingHours > 1.0 / 60) { s.engineHours += pendingHours; pendingHours = 0.0 }
        }
        if (!running) { engineOnSince = 0L; oilEst = null }
        else if (engineOnSince == 0L) engineOnSince = now
        // 'now' is wall time for the trip and IAM log. RR read ages use elapsedRealtime.
        val rr = GuardReadings()
        fun v(role: String) = roles[role]?.let { rr[it.id] }?.toFloat()

        // --- IAM and knock corrections
        // a role read from a borrowed or user-typed address can be junk: keep only values that make sense for it
        val iam = v("iam")?.let { iamOf(it, roles["iam"]?.units.orEmpty()) }
        if (iam != null && running && fKnock) {
            if (iamStart == null) iamStart = iam
            if (!iamLogged) { iamLogged = true; if (!s.demo) logIam(now, iam) }
        }
        camCheck(v("camInL"), v("camInR"), v("camExL"), v("camExR"), e, dt)

        val fbkc = v("fbkc")?.takeIf { it in -16f..2f }
        val flkc = trustedFlkc(v("flkc"), roles["flkc"]?.desc)
        val target = targetBoost(e, rr)

        // --- turbo heat and cool-down
        val gauge = e.gaugeKpa ?: 0f
        // turbo only after real boost: above 0.15 bar, below 2.5 bar (a junk 0xFF reads +127 kPa), held for 2 s
        boostMs = if (gauge in 15f..250f && (e.rpm ?: 0) > 1500) boostMs + (dt * 1000).toLong() else 0L
        if (boostMs > 2000 && !turboSeen) {
            // kept: on an engine without a turbo this line says which reading made it one
            com.o2z.subidash.light.ssm.SsmTrace.log("turbo by boost seen: ${gauge.toInt()} kPa over the atmosphere, atm ${e.atmKpa?.toInt()}, ${e.rpm} rpm, ROM ${Repo.ecuInit.value?.romId}", keep = true)
        }
        if (boostMs > 2000) turboSeen = true
        // another make: its ECU doesn't say, the PIDs it lists and the boost it really makes do (see OtherTurbo)
        val otherState = otherTurboState(e)
        // «Обновить» in the car settings forgot the remembered boost: the latch with it, and romTurbo is counted again
        if (forgetSeen != Repo.boostForget.value) {
            forgetSeen = Repo.boostForget.value
            turboSeen = false; boostMs = 0L; romIdSeen = null
        }
        // turbo by what the ECU says (its ROM ID, a wastegate it reports, boost seen), not by the name typed in the settings
        val init = Repo.ecuInit.value
        if (init?.romId != romIdSeen) {
            romIdSeen = init?.romId
            romBoostSaved = false
            romTurbo = init != null && com.o2z.subidash.light.ssm.EngineId.turbo(ctx, init, com.o2z.subidash.light.ssm.EngineId.rememberedBoost(ctx, init))
        }
        val sport = com.o2z.subidash.light.data.CanEcu.active
        if (sport && turboSeen && !s.linkTurbo) s.linkTurbo = true
        // real boost reaches the cards too, not only the guard. Another make over OBD-II has its own way (OtherTurbo, applied
        // at the next connection); the demo's boost is no car's
        val obdOther = com.o2z.subidash.light.data.CarKind.other.value && Repo.obdMode.value
        if (turboSeen && !s.demo && !obdOther) {
            if (!Repo.carTurbo.value) {
                s.carTurbo = true
                val tiles = s.homeTiles
                val back = com.o2z.subidash.light.data.HomeLayout.tilesAfterBoost(tiles)
                if (back != tiles) s.homeTiles = back
            }
            if (init != null && !romBoostSaved) { romBoostSaved = true; if (s.boostRom != init.romId) s.boostRom = init.romId }
        }
        // a real boost reading is a turbo in any state: turboSeen stays in, so no TurboState suppresses a boost warning that exists.
        val turboCar = turboSeen || romTurbo || s.demo || (sport && s.linkTurbo) || otherState == com.o2z.subidash.light.data.TurboState.TURBO
        val turbo = fTurbo && turboCar
        val speed = e.speedKmh ?: 0
        val idle = running && rpm < 1300 && speed < 3
        heat = when {
            !running -> (heat - dt * 1.2f).coerceAtLeast(0f)
            turboSeen && gauge in 10f..250f -> heat + dt * (gauge / 40f + if (rpm > 4000) 0.6f else 0.2f) * 2.5f
            idle -> heat - dt * 1.1f
            else -> heat - dt * 0.25f
        }.coerceIn(0f, 100f)
        // the countdown (a big card over the screen) and the voice only after real work, ≈15 s at 0.5 bar or a long
        // pull: from heat 12 one overtake before a traffic light put «не глушите» up at every stop. Once up, it counts
        // down to 12 as before
        if (!(turbo && idle)) cooldownShown = false else if (heat > 60f) cooldownShown = true
        val cooldown = if (cooldownShown && heat > 12f) heat.toInt() else 0
        if (turbo && idle && heat > 60f && !cooldownAnnounced) {
            cooldownAnnounced = true
            Alerts.raise("turbo", "Турбина горячая: дайте мотору поработать на холостых около ${heat.toInt()} секунд перед выключением", Alerts.Level.INFO, 5 * 60_000L,
                banner = false) // the countdown is on screen already
        }
        // the same moment the countdown ends (heat 12): spoken only, the header pill turns green «можно глушить»
        if (cooldownAnnounced && heat <= 12f) {
            cooldownAnnounced = false
            Alerts.clear("turbo")
            if (idle) Alerts.raise("turboOk", "Турбина остыла, можно глушить", Alerts.Level.INFO, 5 * 60_000L, banner = false)
        }
        if (!idle && heat > 60f) cooldownAnnounced = false

        // --- oil temperature and cold engine
        val c = e.coolantC
        // a real sensor: the ECU's own (FA/FB, another car's OBD PID 5C) or one on the SensorBox or a CAN channel
        val oilEcu = v("oil") ?: oilObdb.firstNotNullOfOrNull { rr[it.id] }?.toFloat() ?: com.o2z.subidash.light.data.SensorBox.role("oil")
        e.mafGs?.let { m -> mafAvg += (m - mafAvg) * (dt / 180f).coerceAtMost(1f) }
        // the estimate is the EJ's (its gap over the coolant, its warm-up): another car shows the oil only from a sensor
        val estimate = !com.o2z.subidash.light.data.CarKind.other.value
        if (!estimate) oilEst = null
        val oil = oilEcu ?: if (running && c != null && estimate) {
            // Most EJs have no oil temperature sensor: estimated. The oil lags the coolant by several minutes after a
            // cold start, and once warm it runs hotter than the coolant, the more so the harder the engine works
            // (a stock STI cruising at 105 km/h: oil ~106° at 90–95° coolant; the turbo is cooled by the oil too).
            // owners with a real gauge see the oil at least ~10° over the coolant once warm (drive2 feedback, 2026-10):
            // the gap starts there and grows with the load
            val warmth = ((c - 55) / 20f).coerceIn(0f, 1f) // no gap while the thermostat is still shut
            val gap = (if (turboCar) 10f + 0.3f * mafAvg else 8f + 0.25f * mafAvg).coerceAtMost(35f) * warmth
            val target = c + gap
            val o = oilEst ?: (c - 5f)
            // the driver's correction only on what is shown and judged: the estimate itself keeps its own course
            oilEstimate((o + (target - o) * (dt / 300f).coerceAtMost(1f)).also { oilEst = it }, s.oilCorrection)
        } else null
        // warm by the coolant, as the ECU sees it: every EJ ends its warm-up enrichment at 80° (a colder thermostat: a few
        // degrees under its stamp). Once warm this drive, the radiator's dip under it on a winter highway is no cold
        // engine, and the oil at 75° by a sensor (80° by the estimate, with the coolant near the line) is warm too
        val thermo = s.carMods.thermostat
        val warmC = Warmup.warmC(thermo)
        val cold = warmLatch.cold(running, c, oil, oilEcu == null, warmC, engineStart = running && !wasRunning)
        wasRunning = running
        boxAlarms(now, running, rpm, oil)
        val currentEngine = frame?.engine ?: e.thisFrame()
        val elapsed = android.os.SystemClock.elapsedRealtime()
        val fuel = fuelPressure(currentEngine, elapsed)
        val oilCompared = oilComparison(currentEngine, frame, elapsed)

        // --- thermostat: warm-up time from a cold start
        if (running && c != null) {
            if (coldStartMs == 0L && c < 45 && engineOnSince != 0L && now - engineOnSince < 120_000L) {
                coldStartMs = now; movingMsSinceCold = 0L; thermostatWarned = false
            }
            if (coldStartMs != 0L) {
                if (speed > 30) movingMsSinceCold += (dt * 1000).toLong()
                if (c >= warmC) {
                    warmupMin = (now - coldStartMs) / 60_000f
                    coldStartMs = 0L
                } else if (fCool && movingMsSinceCold > 20 * 60_000L && c < Warmup.stuckOpenC(thermo) && !thermostatWarned) {
                    thermostatWarned = true
                    Alerts.raise("thermostat", "Мотор не прогревается: 20 минут в движении, а ОЖ всего $c°. Похоже, термостат открыт", Alerts.Level.WARN, 6 * 3600_000L)
                }
            }
        } else if (!running) coldStartMs = 0L

        val atf = t?.atfC
        // the transmission's sample only while fresh: a TCU that stopped answering must not feed a gear frozen at 3
        val tFresh = freshTcu(t, now)
        // a rule failing must not cost the guard's own update below
        runCatching {
            fun measured(role: String) = frame == null || roles[role]?.id?.let { it in frame.ecu } == true
            val confirmed = analyzer?.process(RuleInput(e, tFresh, now, knockFrame = frame?.engine, iam = if (fKnock) iam else null,
                fbkc = fbkc.takeIf { fKnock && measured("fbkc") }, flkc = flkc.takeIf { fKnock && measured("flkc") },
                iamInitial = romIam.initial, iamBoostCut = romIam.boostCut, oilC = oil, turbo = turboCar, targetBoostKpa = target, sportEcu = sport, box = boxInput(fuel), cold = cold,
                targetAfr = roles["afrTarget"]?.let { p -> v("afrTarget")?.let { afrOf(it, p.units) } }, mods = s.carMods,
                boostNormCar = if (otherState == com.o2z.subidash.light.data.TurboState.TURBO) s.otherTurbo.car else null,
                fanLow = v("fan1")?.let { it >= 0.5f }, fan = listOf("fan1", "fan2", "fan3").mapNotNull { v(it) }.takeIf { it.isNotEmpty() }?.any { it >= 0.5f } ?: v("fanPct")?.let { it > 5f },
                ac = v("ac")?.let { it >= 0.5f }, knockSums = (1..4).map { v("ks$it") ?: return@map null }.takeIf { l -> l.all { it != null } }?.filterNotNull(),
                ecuGear = v("gearEcu")?.toInt(), automatic = s.gearbox != "mt", displacementL = ctx?.let { RulesHost.displacement(it) },
                profile = ctx?.let { RulesHost.profile(it) } ?: com.o2z.subidash.light.ssm.EngineProfiles.GENERIC,
                tripPer100 = Repo.trip.value.trip?.takeIf { it.distanceKm >= 20.0 }?.let { (it.fuelL * 100 / it.distanceKm).toFloat() }))
            if (confirmed != null && tFresh != null && Repo.tcu.compareAndSet(tFresh, confirmed)) {
                Repo.tcuHistory.replaceLast(tFresh, confirmed)
            }
        }.onFailure { com.o2z.subidash.light.ssm.SsmTrace.log("analyzer: $it") }

        // --- maintenance reminder once a day when driving off
        if (fService && running && now - maintenanceChecked > 24 * 3600_000L) {
            maintenanceChecked = now
            Maintenance.dueText()?.let { Alerts.raise("service", it, Alerts.Level.INFO, 24 * 3600_000L) }
        }

        val g = Repo.guard.value
        val afrReading = afrMonitor.read(e, now, RulesHost.noWideband.value)
        Repo.guard.value = GuardState(
            afrReading = afrReading,
            roughness = roughness.process(Repo.ecuInitRaw.value, Repo.rrPolled.value, frame),
            regulator = fuel.mode.takeIf { fuel.rail != null || com.o2z.subidash.light.data.SensorBox.hasRole("fuelP") },
            iam = iam, iamStart = iamStart, fbkc = fbkc, flkc = flkc, targetBoostKpa = target,
            learnedDeg = v("learned")?.takeIf { it in -20f..30f },
            oilComparison = oilCompared,
            oilC = oil, oilEstimated = oilEcu == null, cold = cold, turbo = turbo, turboCar = turboCar, heat = heat, cooldownSec = cooldown,
            warmupMin = warmupMin ?: g.warmupMin, warmC = warmC,
            thermostat = when {
                coldStartMs != 0L -> "прогрев: ${(now - coldStartMs) / 60_000} мин, ОЖ ${c ?: "—"}°"
                warmupMin != null -> "последний прогрев до %d°: %.0f мин".format(warmC, warmupMin)
                else -> ""
            },
            coolantMax = maxOf(g.coolantMax ?: Int.MIN_VALUE, c ?: Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE },
            atfMax = maxOf(g.atfMax ?: Int.MIN_VALUE, atf ?: Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE },
        )
        Repo.extrema.value.include(peakSample(e, t, afrReading), cardValues(e, t))
    }

    /** Run trust checks against the unmodified standard SSM sample, before extended values can replace it. */
    fun observeRomTrust(standard: EcuSnapshot, nowMs: Long) {
        val conflicts = romTrust.observe(
            romId = Repo.ecuInit.value?.romId.orEmpty(),
            params = Repo.rrPolled.value,
            provenance = Repo.rrProvenance.value,
            values = Repo.rrValues.value,
            e = standard,
            nowMs = nowMs,
            ssmId = Repo.ecuInit.value?.ssmId.orEmpty(),
        )
        if (Repo.rrTrustConflicts.value != conflicts) Repo.rrTrustConflicts.value = conflicts
    }

    /**
     * What of this ROM's own values moves with the pedal and is asked every round of a cable that takes one address per
     * request, not in turn with the rest (see SlowPoll): IAM, knock correction, manifold pressure and AFR target.
     */
    fun pedalRoles(): List<RrParam> = listOfNotNull(roles["iam"], roles["fbkc"], fastMap(roles), roles["afrTarget"]).distinct()

    /** Min / max of every home card value over the trip (like BtSSM), only while the engine runs. */
    private fun cardValues(e: EcuSnapshot, t: TcuSnapshot?): Map<String, Float?> {
        if ((e.rpm ?: 0) < 400) return emptyMap()
        val trip = Repo.trip.value
        return mapOf(
            "coolant" to e.coolantC?.toFloat(), "intake" to e.intakeC?.toFloat(), "battery" to e.batteryV,
            "throttle" to e.throttlePct, "maf" to e.mafGs, "afr" to e.afr, "afcorr" to e.afCorrPct, "aflearn" to e.afLearnPct,
            "timing" to e.timingDeg, "knock" to e.knockDeg, "inj" to e.injPwMs, "wgdc" to e.wastegatePct, "boost" to e.boostBar,
            "pedal" to e.pedalPct, "avcs" to e.avcsDeg, "map" to e.mapKpa, "atm" to e.atmKpa, "alt" to e.altDutyPct,
            "atf" to t?.atfC?.toFloat(), "fuel" to trip.instLh.toFloat(), "per100" to trip.instPer100?.toFloat(),
            "gps" to Repo.gps.value?.speedKmh, "load" to e.loadGRev,
            "rpm" to e.rpm?.toFloat(), "speed" to e.speedKmh?.toFloat(),
        )
    }

    companion object {
        /** Only unambiguous actual angles from this ROM may trigger a left/right timing warning. */
        internal fun actualCamRoles(list: List<RrParam>): Map<String, RrParam> =
            list.mapNotNull { p ->
                val role = p.actualCamRole ?: return@mapNotNull null
                if (p.desc.startsWith(RomRaider.SIBLING_NOTE) || list.count { it.id == p.id } != 1) null else role to p
            }.groupBy({ it.first }, { it.second }).mapNotNull { (role, rows) ->
                rows.singleOrNull()?.let { role to it }
            }.toMap()

        /** What a barometer on the ground can read, kPa (sea level storms to about 4 km up). */
        val ATM_OK = 60f..110f

        /** Oil from this temperature is warm: the engine is not called cold even if the coolant is a degree or two under 80. */
        const val OIL_WARM_C = 75f

        /**
         * The atmosphere for the boost. Some cars read nonsense here (Tribe: emissions parts removed, 150 kPa), and the
         * boost then sat at 0 for good. A reading out of range is replaced with the manifold seen with the engine
         * stopped, then with the GPS altitude, then with sea level.
         */
        fun atmOf(raw: Float?, stillMap: Float?, altM: Double?): Float? {
            // no barometer at all: the boost then comes from the ECU's own relative pressure, as before
            if (raw == null) return null
            if (raw in ATM_OK) return raw
            stillMap?.takeIf { it in ATM_OK }?.let { return it }
            altM?.takeIf { it in -400.0..5000.0 }?.let { return (101.325 * Math.pow(1 - 2.25577e-5 * it, 5.25588)).toFloat() }
            return 101.3f
        }

        internal fun freshTcu(t: TcuSnapshot?, now: Long) = t?.takeIf { now - it.timeMs in 0L..2500L }

        /** The direct pressure [withDirectMap] takes over the MAP byte: read it as fresh as the byte, or its old value freezes the boost. */
        fun <T> fastMap(roles: Map<String, T>): T? = roles["mapAbs"] ?: roles["mapRel"] ?: roles["mapRelSea"]

        internal fun trustedFlkc(value: Float?, description: String?): Float? =
            value?.takeIf { it in -16f..2f && description?.startsWith(com.o2z.subidash.light.ssm.RomRaider.SIBLING_NOTE) != true }

        /** Keep a measured recovery separate from the absent live channel, without inventing a P23 reading. */
        internal fun learnedPullOnly(p23: Float?, fbkc: Float?, flkc: Float?): Boolean? =
            if (fbkc == null && (p23 ?: 0f) >= 0f && flkc != null) flkc < 0f else null

        /** P23 can include FLKC already. Only the ROM's own FBKC is independent of the learned correction. */
        fun livePull(p23: Float?, fbkc: Float?, own: Boolean, flkc: Float? = null): Float? =
            pullSample(p23, fbkc, own, flkc).degrees

        internal data class PullSample(val degrees: Float?, val source: String?)

        internal fun pullSample(p23: Float?, fbkc: Float?, own: Boolean, flkc: Float?): PullSample {
            if (own && fbkc != null) {
                val learned = minOf(flkc ?: 0f, 0f)
                val source = when {
                    learned == 0f -> "FBKC"
                    fbkc == 0f -> "FLKC"
                    else -> "FBKC+FLKC"
                }
                return PullSample((fbkc + learned).coerceAtMost(0f), source)
            }
            // P23 can include FLKC already. Never add the two, even if they tie.
            val borrowed = fbkc != null && fbkc < (p23 ?: 0f)
            val live = if (borrowed) fbkc else p23
            if (flkc != null && flkc < minOf(live ?: 0f, 0f)) return PullSample(flkc, "FLKC")
            return PullSample(live, when {
                borrowed -> "FBKC*"
                p23 != null -> "P23"
                else -> null
            })
        }

        /**
         * Target boost relative to the atmosphere, whatever units this ROM's definition uses. Null when it can't be
         * trusted: an address borrowed from a sibling ROM (it may read a constant 0, which is about -100 kPa here), or a
         * value no boost control asks for.
         */
        fun targetKpa(raw: Float, units: String, atmKpa: Float, sibling: Boolean): Float? {
            if (sibling) return null
            val u = units.lowercase()
            val k = when { "bar" in u -> 100f; "psi" in u -> 6.895f; "mmhg" in u -> 0.1333f; else -> 1f }
            val kpa = when {
                "sea level" in u -> raw * k + 101.3f - atmKpa
                "relative" in u -> raw * k
                else -> raw * k - atmKpa
            }
            return kpa.takeIf { it in -50f..300f }
        }

        /**
         * AFR from a fueling parameter read in its [units]: RomRaider gives "estimated AFR", "lambda" or the
         * "fuel-air equivalence ratio" (1 / lambda). Null outside what any map asks for (a wrong address).
         */
        fun afrOf(v: Float, units: String): Float? {
            val u = units.lowercase()
            val afr = when {
                "equivalence" in u -> if (v > 0f) 14.7f / v else return null
                "lambda" in u -> v * 14.7f
                else -> v
            }
            return afr.takeIf { it in 8f..20f }
        }

        /** The estimated oil temperature with the driver's correction («Поправка оценки масла», -15..+15 °C); real sensors never get it. */
        fun oilEstimate(estC: Float, correctionC: Int): Float = estC + correctionC.coerceIn(-15, 15)

        /** The standard MAP byte at its top (255 kPa absolute) with no wider parameter in its place. */
        fun mapAtLimit(mapKpa: Float?, direct: Boolean) = !direct && mapKpa != null && mapKpa >= 254.5f

        /** Whether to read the ROM's IAM constants: skipped after [FAILS] failed connections, until [RETRY_MS] have passed; a clock set back tries again. */
        fun shouldReadRomIam(failures: Int, lastTryMs: Long, nowMs: Long): Boolean =
            failures < FAILS || nowMs < lastTryMs || nowMs - lastTryMs >= RETRY_MS

        private const val FAILS = 3
        private const val RETRY_MS = 30L * 24 * 3600_000L

        /** No sample for this long: the engine was off in between (an ECU that stops answering mid-drive is back well before). */
        const val SESSION_GAP_MS = 60_000L

        /** Whether the sample at [nowMs] starts a new engine session after the one at [lastMs]: a long pause or a clock set back. */
        fun newSession(lastMs: Long, nowMs: Long): Boolean =
            lastMs != 0L && (nowMs - lastMs > SESSION_GAP_MS || nowMs < lastMs)

        /**
         * IAM 0…1 from the value read in the parameter's [units]: RomRaider's "raw ecu value" (E1 and the 1-byte
         * ones: the ECU's 0…16) over 16, a "multiplier" (P90, E31) as it is, a percentage over 100. A driver's own
         * definition with other units: by the size of the value, as before. Null when it is no IAM at all.
         */
        fun iamOf(v: Float, units: String): Float? =
            Iam.multiplier(v.toDouble(), units).takeIf { it in 0.0..1.0 }?.toFloat()
    }

    private fun targetBoost(e: EcuSnapshot, rr: GuardReadings): Float? {
        val p = roles["target"] ?: return null
        val raw = rr[p.id]?.toFloat() ?: return null
        return targetKpa(raw, p.units, e.atmKpa ?: 101.3f, p.desc.startsWith(com.o2z.subidash.light.ssm.RomRaider.SIBLING_NOTE))
    }

    private fun peakSample(e: EcuSnapshot, t: TcuSnapshot?, afrReading: AfrReading) = Peaks(
        boostBar = e.boostBar, rpm = e.rpm, mafGs = e.mafGs, loadGRev = e.loadGRev, speedKmh = e.speedKmh,
        intakeC = e.intakeC, coolantC = e.coolantC, atfC = t?.atfC, knockDeg = e.knockDeg,
        leanAfrUnderBoost = e.afr?.takeIf { afrReading == AfrReading.NORMAL && (e.gaugeKpa ?: 0f) > 30f && e.injPwMs != 0f },
        sinceMs = e.timeMs,
    )

    /**
     * The ROM's own IAM constants, read once per connection (see EcuService.readRomIam); null = not read or not sane,
     * the rules then use their typical values. [initial] is where IAM starts after a reset and suppresses the low-IAM
     * alarms, so only a k/16 value of 0.4…0.8 counts; [boostCut] the IAM below which the ECU limits boost.
     */
    data class RomIam(val initial: Float? = null, val boostCut: Float? = null, val restore: Float? = null, val step: Float? = null) {
        fun checked() = copy(
            initial = initial?.takeIf { it in 0.4f..0.8f && kotlin.math.abs(it * 16f - kotlin.math.round(it * 16f)) < 0.01f },
            boostCut = boostCut?.takeIf { it in 0.3f..0.95f },
        )
    }

    @Volatile var romIam = RomIam()

    /** One IAM reading per drive, with the date: shows after which refill it went down. */
    private fun logIam(now: Long, iam: Float) {
        val s = Repo.settings
        val arr = runCatching { JSONArray(s.iamLog) }.getOrDefault(JSONArray())
        val last = if (arr.length() > 0) arr.getJSONObject(arr.length() - 1) else null
        if (last != null && kotlin.math.abs(last.getDouble("v") - iam) < 0.01 && now - last.getLong("t") < 7 * 24 * 3600_000L) return
        arr.put(JSONObject().put("t", now).put("v", iam.toDouble()))
        while (arr.length() > 60) arr.remove(0)
        s.iamLog = arr.toString()
    }
}

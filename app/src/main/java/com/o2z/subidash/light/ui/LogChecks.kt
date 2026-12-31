package com.o2z.subidash.light.ui

import com.o2z.subidash.light.service.KNOCK_WARN_DEG
import com.o2z.subidash.light.service.Warmup
import kotlin.math.abs

internal enum class CheckTopic { TRIMS, FLOW, BOOST, KNOCK, MISFIRE, INJECTORS, HEAT, ATF, CHARGE }
internal enum class LogRule(val topic: CheckTopic, val priority: Int = 1) {
    TRIM(CheckTopic.TRIMS), FLOW(CheckTopic.FLOW), LEAN(CheckTopic.BOOST, 2),
    FBKC(CheckTopic.KNOCK, 2), FLKC(CheckTopic.KNOCK), IAM(CheckTopic.KNOCK),
    COUNT(CheckTopic.MISFIRE), DUTY(CheckTopic.INJECTORS, 2), HOT(CheckTopic.HEAT, 2),
    COLD(CheckTopic.HEAT), ATF(CheckTopic.ATF, 2), HIGH(CheckTopic.CHARGE), LOW(CheckTopic.CHARGE)
}

internal data class LogEvent(
    val rule: LogRule, val row: Int, val value: Double, val sustained: Boolean,
    val keys: List<String>, val cylinder: Int? = null,
) {
    val topic get() = rule.topic
}

/** Keep one representative sample per rule. Never extend a run past a missing sample or a pause. */
private class Hold(
    val rule: LogRule, val seconds: Double, vararg channels: LogSeries?,
) {
    private val keys = channels.filterNotNull().map { it.key }.distinct()
    private var start = -1
    private var observed = -1
    private var peak = -1
    private var peakValue = 0.0
    private var peakScore = Double.NEGATIVE_INFINITY
    private var best = Double.NEGATIVE_INFINITY
    private var direction = 0
    var event: LogEvent? = null
    var enough = false

    fun feed(t: DoubleArray, i: Int, restart: Boolean, value: Double?, score: Double, sign: Int = 1) {
        if (restart || value == null) observed = -1
        if (restart || value == null || score < 0 || direction != sign) start = -1
        if (value == null) return
        if (observed < 0) observed = i
        if (t[i] - t[observed] >= seconds) enough = true
        if (score < 0) return
        if (start < 0) {
            start = i
            direction = sign
            peakScore = Double.NEGATIVE_INFINITY
        }
        if (score > peakScore) {
            peak = i
            peakValue = value
            peakScore = score
        }
        val sustained = t[i] - t[start] >= seconds
        val old = event
        if (old == null || sustained && !old.sustained || sustained == old.sustained && peakScore > best) {
            best = peakScore
            event = LogEvent(rule, peak, peakValue, sustained, keys)
        }
    }
}

/** Compare time-weighted trims at low and higher air flow within the same engine run. */
private class FlowBand {
    var duration = 0.0
    var row = -1
    private var sum = 0.0
    private var last: Double? = null
    fun add(i: Int, dt: Double, value: Double?) {
        val previous = last
        if (previous != null && value != null && dt > 0) {
            duration += dt
            sum += (previous + value) * dt / 2
            if (row < 0) row = i
        }
        last = value
    }
    val mean get() = sum / duration
}

private class Counter(private val number: Int, private val column: LogSeries, private val rpm: LogSeries?) {
    private var last: Int? = null
    private var firstRise = -1
    var enough = false
    var event: LogEvent? = null
    fun feed(t: DoubleArray, i: Int, eligible: Boolean) {
        val value = column.sample(i)?.takeIf { eligible && it >= 0 && it % 1f == 0f }?.toInt()
        val previous = last
        last = value
        if (previous == null || value == null || value < previous) {
            firstRise = -1
            return
        }
        if (t[i] <= t[i - 1]) return
        enough = true
        if (value == previous) return
        if (firstRise < 0 || t[i] - t[firstRise] > 60) firstRise = i
        val repeated = i != firstRise
        if (event == null || repeated && event?.sustained == false) {
            event = LogEvent(LogRule.COUNT, i, value.toDouble(), repeated, listOfNotNull(column.key, rpm?.key), number)
        }
    }
}

/** Only file columns and file metadata. No live controller, learned values or current vehicle settings. */
internal fun LogChannels.checks(data: LogData, rows: IntRange, summary: LogSummary): LogReview {
    val t = data.t
    val rpm = get("rpm")
    val coolant = get("coolant_c")
    val speed = get("speed_kmh")
    val thr = get("throttle_pct")
    val maf = get("maf_gs")
    val corr = get("af_corr_pct")
    val learn = get("af_learn_pct")
    val inj = get("inj_pw_ms")
    val pressure = get("boost_kpa") ?: get("boost_bar")
    val load = get("load_grev") ?: get("load_g_rev")
    val afr = get("afr")
    val fbkc = get("fbkc_deg") ?: get("knock_deg")
    val flkc = get("flkc_deg")
    val iam = get("iam")
    val injectors = get("inj_duty_pct")
    val atf = get("atf_c").takeUnless { data.gearbox == "mt" }
    val battery = get("battery_v")
    val counters = (1..6).mapNotNull { n -> get("misfire_c$n")?.let { Counter(n, it, rpm) } }

    val trims = Hold(LogRule.TRIM, 60.0, corr, learn, maf, thr, speed, coolant, rpm)
    val lean = Hold(LogRule.LEAN, 1.0, afr, pressure, thr, rpm)
    val knock = Hold(LogRule.FBKC, 0.5, fbkc, rpm, load, pressure, thr)
    val learned = Hold(LogRule.FLKC, 0.5, flkc, rpm, load, pressure, thr)
    val drop = Hold(LogRule.IAM, 1.0, iam, rpm, fbkc, flkc)
    val duty = Hold(LogRule.DUTY, 1.0, injectors, rpm)
    val hot = Hold(LogRule.HOT, 30.0, coolant, rpm)
    val box = Hold(LogRule.ATF, 60.0, atf, rpm)
    val high = Hold(LogRule.HIGH, 30.0, battery, rpm)
    val low = Hold(LogRule.LOW, 30.0, battery, rpm)
    val holds = listOf(trims, lean, knock, learned, drop, duty, hot, box, high, low)
    var small = FlowBand()
    var large = FlowBand()
    var flow: LogEvent? = null
    var compared = false
    var cold: LogEvent? = null
    var coldStart = false
    var moving = 0.0
    var wasMoving = false
    var start = -1
    var startedWarm = false
    var baseline: Float? = null
    val warmC = Warmup.rulesWarmC(null)
    // Even the coldest supported thermostat would be above this lower bound.
    val minimumC = Warmup.stuckOpenC(Warmup.CHOICES.filterNotNull().minOrNull())
    for (i in rows) {
        val dt = if (i > rows.first) t[i] - t[i - 1] else 0.0
        val r = rpm.sample(i) ?: Float.NaN
        val on = r >= 400
        val c = coolant.sample(i)?.takeIf { it in -40f..149f }
        val reset = start < 0 || !on || dt > LOG_GAP_SECONDS + 1e-9
        if (reset) {
            start = if (on) i else -1
            startedWarm = c != null && c >= warmC
            baseline = null
            coldStart = on && c != null && c < 45
            moving = 0.0
            wasMoving = false
            if (small.row >= 0 || large.row >= 0 || on) {
                small = FlowBand()
                large = FlowBand()
            }
        }
        val run = if (on) t[i] - t[start] else 0.0
        val warm = on && c != null && c >= warmC && (startedWarm || run >= 300)
        val v = speed(i)
        val throttle = thr.sample(i)?.takeIf { it in 0f..100f }
        val air = maf.sample(i)
        val pw = inj.sample(i)
        val correction = corr.sample(i)
        val learning = learn.sample(i)
        val trim = if (warm && v != null && throttle != null && throttle < 60 && air != null && air in 0f..<50f &&
            (inj == null || pw != null && pw > 0.5f) && !(throttle < 1 && r > 1300 && v > 10) &&
            correction != null && learning != null) correction.toDouble() + learning else null
        trims.feed(t, i, reset, trim, abs(trim ?: 0.0) - 15, if (trim != null && trim < 0) -1 else 1)
        small.add(i, if (reset) 0.0 else dt, trim?.takeIf { air!! < 10 })
        large.add(i, if (reset) 0.0 else dt, trim?.takeIf { air!! >= 25 })
        if (small.duration >= 30 && large.duration >= 30) {
            compared = true
            if (flow == null && small.mean >= 10 && small.mean - large.mean >= 4) {
                flow = LogEvent(LogRule.FLOW, small.row, small.mean, true, listOfNotNull(maf?.key, corr?.key, learn?.key))
            }
        }

        val boost = pressure.sample(i)
        val pull = warm && r >= 1500 && boost != null && boost > 50 && throttle != null && throttle >= 90
        // A flat lambda of one can be the ECU placeholder on cars without a wideband.
        val measured = afr.sample(i)?.let { if (afr?.unit == "λ") it * 14.7f else it }
        val a = measured?.takeIf { pull && it in 7f..25f && abs(it - 14.7f) > 0.001f }?.toDouble()
        lean.feed(t, i, reset || dt > 1.5, a, if (a != null && a > 14.7 * 0.85) a else -1.0)

        val g = load.sample(i)
        val loaded = (boost != null && boost > 20) || (if (g != null) g >= 0.75f else throttle != null && throttle >= 40)
        val underLoad = warm && r >= 1500 && loaded && (inj == null || pw != null && pw > 0)
        val f = fbkc.sample(i)?.takeIf { underLoad }?.toDouble()
        val l = flkc.sample(i)?.takeIf { underLoad }?.toDouble()
        knock.feed(t, i, reset, f, KNOCK_WARN_DEG - (f ?: 0.0))
        learned.feed(t, i, reset, l, (-1.4f).toDouble() - (l ?: 0.0))
        val multiplier = iam.sample(i)?.takeIf { warm && run >= 30 && it in 0f..1f }
        if (multiplier == null) baseline = null else if (baseline == null) baseline = multiplier
        drop.feed(t, i, reset, multiplier?.toDouble(), if (multiplier == null) -1.0 else (baseline!! - multiplier).toDouble() + 1e-7 - 0.1)
        for (counter in counters) counter.feed(t, i, run >= 30 && c != null && c >= 40)

        val percent = injectors.sample(i)?.takeIf { on && it >= 0 }?.toDouble()
        duty.feed(t, i, reset, percent, (percent ?: 0.0) - 85)
        val temp = c?.takeIf { on }?.toDouble()
        hot.feed(t, i, reset, temp, (temp ?: 0.0) - 102)
        if (c == null || c >= minimumC || v == null) coldStart = false
        if (coldStart && v != null && v > 30 && c != null) {
            if (wasMoving) moving += dt
            if (moving >= 1200 && cold == null) cold = LogEvent(LogRule.COLD, i, c.toDouble(), true,
                listOfNotNull(coolant?.key, speed?.key, rpm?.key))
        }
        wasMoving = v != null && v > 30
        val oil = atf.sample(i)?.takeIf { on && it > -45 && it < 150 }?.toDouble()
        box.feed(t, i, reset, oil, (oil ?: 0.0) - 110)
        val volts = battery.sample(i)?.takeIf { run >= 60 && r >= 1500 && it in 6f..20f }?.toDouble()
        low.feed(t, i, reset, volts, if (volts != null && volts < 13) 13 - volts else -1.0)
        high.feed(t, i, reset, volts, if (volts != null && volts > 15) volts - 15 else -1.0)
    }
    val events = (holds.filter { it.rule.topic != CheckTopic.CHARGE || it.enough }.mapNotNull { it.event } + counters.mapNotNull { it.event } + listOfNotNull(flow, cold))
        .sortedWith(compareByDescending<LogEvent> { it.sustained }.thenByDescending { it.rule.priority }.thenBy { it.row })
    val evaluated = holds.filter { it.enough }.map { it.rule.topic }.toMutableSet()
    if (compared) evaluated += CheckTopic.FLOW
    if (counters.any { it.enough }) evaluated += CheckTopic.MISFIRE
    val flagged = events.map { it.topic }.toSet()
    return LogReview(summary, null, events, CheckTopic.entries - flagged - evaluated, (evaluated - flagged).toList())
}

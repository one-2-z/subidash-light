package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.DtcHistory
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.RrValueAge
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TelemetrySource
import com.o2z.subidash.light.ui.ruleMessage
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Thresholds and direction always refer to the original measurement, before display conversions. */
internal data class SensorRule(
    val above: Boolean, val limit: Double, val release: Double, val seconds: Int, val runningOnly: Boolean,
) {
    val valid get() = limit.isFinite() && release.isFinite() && seconds in 0..3600 &&
        (if (above) release < limit else release > limit)
}

// Bind only to stock, unambiguous SSM definitions. The same id can occur on both units.
internal fun RrParam.ruleKey() = "$target:$id:$addr:$len:$bit:$storage:${more.joinToString(",")}:$units"

internal class SensorHold(val rule: SensorRule) {
    private var last = 0L
    private var since = 0L
    private var active = false

    /** Loss breaks a pending hold. A latched alarm still needs a measured return before it can fire again. */
    fun lost() { since = 0L }

    fun engine(rpm: Int?): Boolean {
        if (!rule.runningOnly || (rpm != null && rpm > 400)) return true
        if (rpm != null) active = false
        lost()
        return false
    }

    fun observe(at: Long, value: Double, rpm: Int?): Boolean {
        if (at <= 0 || !value.isFinite()) { lost(); return false }
        if (at <= last) return false
        if (at - last > FRESH_MS) lost()
        last = at
        if (!engine(rpm)) return false
        if (active) {
            if (if (rule.above) value <= rule.release else value >= rule.release) active = false
            return false
        }
        if (if (rule.above) value <= rule.limit else value >= rule.limit) {
            lost()
            return false
        }
        if (since == 0L) since = at
        if (at - since < rule.seconds * 1000L) return false
        active = true
        since = 0L
        return true
    }

    companion object { const val FRESH_MS = 2500L }
}

internal class SensorRuleSet(val persistent: Boolean, val rules: Map<String, SensorRule>, val owner: Any = Any())

/** A car without a reliable VIN owns rules only for this connection. Never persist the VIN with a rule. */
internal class SensorRuleStore(
    private val load: (String) -> String?,
    private val save: (String, String) -> Unit,
) {
    private var session = Long.MIN_VALUE
    private var vehicle = ""
    private var key: String? = null
    private var current = SensorRuleSet(false, emptyMap())
    val revision = MutableStateFlow(0L)

    @Synchronized fun forCar(connection: Long, vin: String): SensorRuleSet {
        if (connection != session || vin != vehicle) {
            session = connection
            vehicle = vin
            key = DtcHistory.carKey(vin)
            current = SensorRuleSet(key != null, decode(key?.let(load)))
        }
        return current
    }

    @Synchronized fun change(expected: SensorRuleSet, id: String, rule: SensorRule?): Boolean {
        if (expected !== current || rule?.valid == false) return false
        val next = if (rule == null) current.rules - id else current.rules + (id to rule)
        key?.let { save(it, encode(next)) }
        current = SensorRuleSet(key != null, next, current.owner)
        revision.value++
        return true
    }

    private fun encode(rules: Map<String, SensorRule>): String {
        val obj = JSONObject()
        for ((id, r) in rules) obj.put(id, JSONArray().put(r.above).put(r.limit).put(r.release).put(r.seconds).put(r.runningOnly))
        return obj.toString()
    }

    private fun decode(json: String?): Map<String, SensorRule> {
        val obj = json?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyMap()
        return buildMap {
            for (id in obj.keys()) {
                val row = obj.optJSONArray(id) ?: continue
                val rule = runCatching {
                    SensorRule(row.getBoolean(0), row.getDouble(1), row.getDouble(2), row.getInt(3), row.getBoolean(4))
                }.getOrNull() ?: continue
                if (rule.valid) put(id, rule)
            }
        }
    }
}

/** The engine frame can spend time in the queue independently of the selected sensor's reply. */
internal fun EcuSnapshot.ruleRpm(now: Long): Int? =
    rpm?.takeIf { sampleElapsedMs > 0 && now - sampleElapsedMs in 0L..SensorHold.FRESH_MS }

internal class SensorRuleMonitor {
    private var book: SensorRuleSet? = null
    private var selected: List<RrParam>? = null
    private var watchVersion = -1
    private var checks = emptyMap<RrParam, SensorHold>()

    fun process(frame: FrameReadings?) {
        if (frame == null || Repo.settings.demo || Repo.linkDemo.value) {
            book = null
            return
        }
        val rules = Repo.settings.sensorRules.forCar(Repo.rrSession.value, Repo.vin.value)
        if (rules.rules.isEmpty()) { book = null; return }
        val params = Repo.rrPolled.value
        val version = Repo.watchVersion.value
        if (book !== rules || selected !== params || watchVersion != version) {
            checks = bindings(rules, params, Repo.settings.watchIds)
            book = rules
            selected = params
            watchVersion = version
        }
        if (checks.isEmpty()) return
        val now = android.os.SystemClock.elapsedRealtime()
        val rpm = frame.engine.ruleRpm(now)
        for ((p, hold) in checks) {
            if (!hold.engine(rpm)) continue
            val source = Repo.rrProvenance.value[if (p.target == 2) "TCU:${p.id}" else "ECU:${p.id}"]?.source
            val timing = RrValueAge.timing(p, now)
            if (source != TelemetrySource.ROMRAIDER_V370 || p.id in Repo.rrTrustConflicts.value ||
                timing == null || timing.stale || timing.ageMs > SensorHold.FRESH_MS) {
                hold.lost()
                continue
            }
            // A rotating poll may skip this channel. Only a new response can advance a hold.
            val measured = (if (p.target == 2) frame.transmission else frame.ecu)[p.id] ?: continue
            if (!hold.observe(now - timing.ageMs, measured, rpm)) continue
            Alerts.raise("sensor:${p.target}:${p.id}", p.ruleMessage(measured, hold.rule), Alerts.Level.WARN, 0L)
        }
    }

    internal fun bindings(rules: SensorRuleSet, params: List<RrParam>, ids: Set<String>): Map<RrParam, SensorHold> =
        params.groupBy { it.id }.mapNotNull { (id, matches) ->
            val p = matches.singleOrNull()?.takeIf { id in ids && it.externalSource == null } ?: return@mapNotNull null
            val rule = rules.rules[p.ruleKey()] ?: return@mapNotNull null
            val previous = checks[p]?.takeIf { book?.owner === rules.owner && it.rule === rule }
            p to (previous ?: SensorHold(rule))
        }.toMap()
}

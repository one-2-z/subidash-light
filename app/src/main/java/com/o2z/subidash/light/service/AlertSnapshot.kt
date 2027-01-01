package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.TcuSnapshot
import org.json.JSONArray
import org.json.JSONObject

/** Fixed numeric fields only. No frame, free text, vehicle identifiers or position are serialized here. */
data class AlertSnapshot(
    val banner: Boolean,
    val sound: Boolean,
    val readings: Map<Field, Reading>,
    val incomplete: Boolean,
) {
    enum class Field(val label: String, val unit: String = "", val decimals: Int = 0) {
        RPM("Обороты двигателя", "об/мин"), SPEED("Скорость"), COOLANT("Температура ОЖ", "°C"),
        VOLTAGE("Напряжение", "В", 2), THROTTLE("Дроссель", "%", 1), MAP("Давление во впуске", "кПа", 1),
        MAF("Расход воздуха", "г/с", 2), LAMBDA("λ", "", 3), CORR("AF Correction", "%", 1),
        LEARN("AF Learning", "%", 1), IAM("IAM", "", 3), FBKC("FBKC", "°", 2), FLKC("FLKC", "°", 2),
        ATF("ATF", "°C"), GEAR("Передача"), TURBINE("Обороты турбины", "об/мин"),
        CONVERTER("Обороты для расчёта ГДТ", "об/мин"), DUTY("Команда блокировки", "%", 1),
        SLIP("Проскальзывание", "%", 1), OIL("Давление масла", "бар", 2), FUEL("Давление топлива", "бар", 2),
        FUEL_DIFF("Перепад давления топлива", "бар", 2), FUEL_IDLE("Перепад на холостом ходу", "бар", 2),
        EGT("Температура выхлопа", "°C"),
    }

    data class Reading(val value: Float, val ageMs: Long?)

    fun json(): JSONObject {
        val samples = JSONObject()
        for ((field, reading) in readings) {
            samples.put(field.name, JSONObject().put("value", reading.value.toDouble()).put("ms", reading.ageMs))
        }
        return JSONObject().put("banner", banner).put("sound", sound)
            .put("incomplete", incomplete).put("samples", samples)
    }

    companion object {
        fun fromJson(o: JSONObject): AlertSnapshot {
            val samples = o.getJSONObject("samples")
            val values = buildMap {
                for (field in Field.entries) {
                    val sample = samples.optJSONObject(field.name) ?: continue
                    val v = sample.optDouble("value").toFloat().takeIf { it.isFinite() } ?: continue
                    put(field, Reading(v, sample.optLong("ms", -1L).takeIf { it >= 0L }))
                }
            }
            return AlertSnapshot(o.getBoolean("banner"), o.getBoolean("sound"), values,
                o.optBoolean("incomplete", true) || values.size != samples.length() || values.isEmpty())
        }

        /** [now] and both sample timestamps are elapsed realtime. A missing timestamp is never "just now". */
        fun capture(
            now: Long, banner: Boolean, sound: Boolean, e: EcuSnapshot, t: TcuSnapshot?,
            input: RuleInput? = null, extra: Map<Field, Float> = emptyMap(),
        ): AlertSnapshot {
            val samples = linkedMapOf<Field, Reading>()
            fun age(at: Long) = if (at in 1L..now) now - at else null
            fun add(field: Field, value: Number?, ms: Long?) {
                val f = value?.toFloat()?.takeIf { it.isFinite() } ?: return
                samples[field] = Reading(f, ms)
            }
            fun engine(field: Field, value: Number?, vararg addresses: Int) {
                val tracked = e.ages
                val offset = if (tracked == null) 0 else addresses.maxOf { address ->
                    tracked.trackedAge(address)?.takeIf { it >= 0 } ?: Int.MAX_VALUE
                }
                val at = e.sampleElapsedMs
                add(field, value, if (offset == Int.MAX_VALUE || offset >= at) null else age(at - offset))
            }
            engine(Field.RPM, e.rpm, EcuParams.RPM_H, EcuParams.RPM_L)
            engine(Field.SPEED, e.speedKmh, EcuParams.SPEED)
            engine(Field.COOLANT, e.coolantC, EcuParams.COOLANT)
            engine(Field.VOLTAGE, e.batteryV, EcuParams.BATTERY)
            engine(Field.THROTTLE, e.throttlePct, EcuParams.THROTTLE)
            engine(Field.MAP, e.mapKpa, EcuParams.MAP)
            engine(Field.MAF, e.mafGs, EcuParams.MAF_H, EcuParams.MAF_L)
            if (e.alternateAfr) add(Field.LAMBDA, e.lambda, null)
            else engine(Field.LAMBDA, e.lambda, EcuParams.AF_SENSOR)
            engine(Field.CORR, e.afCorrPct, EcuParams.AF_CORR)
            engine(Field.LEARN, e.afLearnPct, EcuParams.AF_LEARN)
            // These roles can come from independently polled devices without per-channel timestamps.
            add(Field.IAM, input?.iam, null)
            add(Field.FBKC, input?.fbkc, null)
            add(Field.FLKC, input?.flkc, null)
            add(Field.FUEL, input?.box?.fuelBar, null)
            add(Field.OIL, input?.box?.oilBar, null)
            for ((field, value) in extra) add(field, value, null)
            if (t != null) {
                val ms = age(t.sampleElapsedMs)
                add(Field.ATF, t.atfC, ms)
                add(Field.GEAR, t.gear, ms)
                add(Field.TURBINE, t.turbineRpm, ms)
                add(Field.DUTY, t.lockUpPct, ms)
                val rpmAge = t.converterAtMs?.let(::age)
                add(Field.CONVERTER, t.converterRpm, rpmAge)
                add(Field.SLIP, t.slipPct, if (ms != null && rpmAge != null) maxOf(ms, rpmAge) else null)
            }
            val partial = Field.RPM !in samples || Field.SPEED !in samples || Field.COOLANT !in samples ||
                samples.values.any { it.ageMs == null || it.ageMs > 2500L }
            return AlertSnapshot(banner, sound, samples, partial)
        }
    }
}

/** Read legacy entries without synthesizing a snapshot from the current vehicle. */
internal object AlertHistory {
    const val LIMIT = 50

    fun encode(events: List<Alerts.Alert>): String {
        val rows = JSONArray()
        for (a in events.take(LIMIT)) {
            rows.put(JSONObject().put("id", a.id).put("text", a.text).put("level", a.level.name)
                .put("time", a.timeMs).put("snapshot", a.snapshot?.json()))
        }
        return rows.toString()
    }

    fun decode(raw: String): List<Alerts.Alert> {
        val rows = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until rows.length()) {
                val o = rows.optJSONObject(i) ?: continue
                val snapshot = runCatching { o.optJSONObject("snapshot")?.let(AlertSnapshot::fromJson) }.getOrNull()
                val event = runCatching {
                    Alerts.Alert(o.getString("id"), o.getString("text"), Alerts.Level.valueOf(o.getString("level")),
                        o.getLong("time"), snapshot)
                }.getOrNull() ?: continue
                add(event)
                if (size == LIMIT) break
            }
        }
    }
}

/** The caller serializes updates together with the history write. */
internal class AlertCooldown {
    private data class Last(val at: Long, val level: Alerts.Level)
    private val shown = mutableMapOf<String, Last>()

    fun accept(id: String, level: Alerts.Level, now: Long, cooldownMs: Long): Boolean {
        val previous = shown[id]
        if (previous != null && level <= previous.level && now - previous.at in 0L until cooldownMs) return false
        shown[id] = Last(now, level)
        return true
    }
}

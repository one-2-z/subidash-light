package com.o2z.subidash.light.ui

import java.util.Locale

/** Match complete labels and dimensions. Do not infer units from extrema or from the current car. */
private class Channel(val key: String, vararg val units: String)
private val names = buildMap<String, Channel> {
    fun add(key: String, units: String, vararg labels: String) {
        val channel = Channel(key, *units.split('|').toTypedArray())
        for (label in labels) put(label, channel)
    }
    add("rpm", "об/мин", "engine speed", "rpm", "engine rpm", "revs", "обороты", "обороты двигателя", "частота вращения двигателя")
    add("speed_kmh", "км/ч|миль/ч", "speed", "vehicle speed", "скорость", "скорость автомобиля")
    add("fuel_lh", "л/ч", "fuel rate", "fuel flow", "fuel consumption", "engine fuel rate", "расход топлива")
    add("coolant_c", "°C", "engine coolant temperature", "coolant temperature", "coolant temp", "coolant temp.",
        "температура ож", "температура охлаждающей жидкости")
    add("battery_v", "В", "battery voltage", "напряжение аккумулятора", "напряжение бортсети")
    add("throttle_pct", "%", "throttle opening angle", "throttle opening", "throttle position", "throttle", "tps",
        "дроссель", "положение дроссельной заслонки")
    add("maf_gs", "г/с", "mass airflow", "mass air flow", "maf", "расход воздуха")
    add("load_grev", "г/об", "engine load", "engine load (calculated)", "нагрузка двигателя")
    add("inj_pw_ms", "мс", "injector pulse width", "injector pulse width #1", "время впрыска")
    add("inj_duty_pct", "%", "injector duty cycle", "injector duty", "injector duty cycle #1", "загрузка форсунок")
    add("af_corr_pct", "%", "a/f correction #1", "a/f correction 1", "af correction #1", "air/fuel correction #1", "stft")
    add("af_learn_pct", "%", "a/f learning #1", "a/f learning 1", "af learning #1", "air/fuel learning #1", "ltft")
    add("boost_kpa", "кПа", "manifold relative pressure", "manifold gauge pressure", "boost", "boost pressure",
        "boost pressure (relative)", "relative pressure", "наддув", "относительное давление")
    add("afr", "AFR|λ", "a/f sensor #1", "a/f sensor 1", "a/f ratio", "air/fuel ratio", "air fuel ratio", "afr",
        "actual afr", "wideband afr", "innovate wideband afr", "lambda", "λ", "шдк")
    add("fbkc_deg", "°", "feedback knock correction", "feedback knock correction (1-byte)*",
        "feedback knock correction (4-byte)*", "feedback knock correction*", "fbkc")
    add("flkc_deg", "°", "fine learning knock correction", "fine learning knock correction*", "fine knock learning", "flkc")
    add("iam", "multiplier|ratio|1", "ignition advance multiplier", "ignition advance multiplier*", "iam")
    add("atf_c", "°C", "atf temperature", "atf temp", "automatic transmission fluid temperature", "температура atf")
    for (n in 1..6) add("misfire_c$n", "misfire count|count", "roughness monitor cylinder #$n", "misfire count cylinder #$n")
}

private val roughness = Regex("P[0-9]+ Roughness Monitor Cylinder #([1-6]) misfire count", RegexOption.IGNORE_CASE)
private val spacing = Regex("[_\\s]+")

/** Keep the plotted keys intact, including the actual file column to open for a finding. */
internal class LogMapping(series: List<LogSeries>) {
    val ambiguous = mutableListOf<String>()
    val incompatible = mutableListOf<String>()
    private val columns = mutableMapOf<String, LogSeries>()

    init {
        val candidates = mutableMapOf<String, MutableList<LogSeries>>()
        for (s in series) {
            val name = s.externalName
            val role = if (name == null) {
                val cylinder = roughness.matchEntire(s.key)?.groupValues?.get(1)
                if (cylinder != null) "misfire_c$cylinder" else s.key
            } else {
                val label = spacing.replace(name.lowercase(Locale.ROOT), " ").trim()
                val channel = names[label] ?: continue
                if (channel.units.none { it.equals(s.unit, ignoreCase = true) }) {
                    incompatible += s.key
                    continue
                }
                channel.key
            }
            candidates.getOrPut(role) { mutableListOf() }.add(s)
        }
        for ((role, options) in candidates) {
            if (options.size == 1) columns[role] = options.single()
            else ambiguous += options.joinToString(" / ") { it.key }
        }
    }
    operator fun get(key: String): LogSeries? = columns[key]
}

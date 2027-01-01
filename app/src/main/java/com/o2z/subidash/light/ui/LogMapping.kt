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

private fun channel(name: String) = names[spacing.replace(name.lowercase(Locale.ROOT), " ").trim()]

/** The table keeps values in the file's units. Never use the current car's display preference or a window maximum. */
internal enum class LogCellScale { RELATIVE, NEUTRAL, IAM_ONE, IAM_SIXTEEN, PULL }

// Extra columns include the original parameter and conversion even if this device has different definitions.
private val rrIam = Regex("""(?:P90|E1|E31|E96|E111) IAM(?: \([14]-byte\))? (.+)""")
private val rrPull = Regex("""(?:E39|E94|E102|E10|P91|E41|E95|E101|E12) (?:Feedback|Fine Learning) Knock Correction(?: \([14]-byte\))? (.+)""")

internal fun LogSeries.tableScale(nativeIam: Boolean): LogCellScale {
    if (externalName == null) {
        when (key) {
            "iam" -> return if (nativeIam) LogCellScale.IAM_ONE else LogCellScale.NEUTRAL
            "fbkc_deg", "flkc_deg", "knock_deg", "max_pull_deg" -> return LogCellScale.PULL
            "E1 IAM raw ecu value" -> return LogCellScale.IAM_SIXTEEN
        }
        rrIam.matchEntire(key)?.let {
            return if (it.groupValues[1] == "multiplier") LogCellScale.IAM_ONE else LogCellScale.NEUTRAL
        }
        rrPull.matchEntire(key)?.let {
            return if (it.groupValues[1] == "degrees") LogCellScale.PULL else LogCellScale.NEUTRAL
        }
    }
    // Mixed CSVs can contain familiar native keys alongside bracketed external headers.
    val (label, dimension) = if (externalName != null) externalName to unit
        else com.o2z.subidash.light.data.CsvRead.nameAndUnit(key)
    return when (channel(label)?.key) {
        "iam" -> when (dimension.lowercase(Locale.ROOT).replace(" ", "").replace('–', '-').replace("..", "-")) {
            "0-1", "multiplier", "ratio", "1" -> LogCellScale.IAM_ONE
            "0-16" -> LogCellScale.IAM_SIXTEEN
            else -> LogCellScale.NEUTRAL
        }
        "fbkc_deg", "flkc_deg" -> if (dimension in setOf("°", "deg", "degrees")) LogCellScale.PULL else LogCellScale.NEUTRAL
        else -> LogCellScale.RELATIVE
    }
}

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
                val channel = channel(name) ?: continue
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

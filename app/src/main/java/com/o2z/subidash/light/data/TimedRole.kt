package com.o2z.subidash.light.data

import kotlin.math.abs

/** A single identified sensor, normalized to bar or degrees Celsius. */
internal data class TimedRole(val value: Float, val at: Long, val source: Any) {
    fun paired(engineAt: Long, now: Long): Boolean =
        at > 0 && engineAt > 0 && now - at in 0..750L && now - engineAt in 0..750L && abs(engineAt - at) <= 300L

    companion object {
        private val celsiusUnits = setOf("°c", "°с", "c", "с")
        private val pressureUnits = setOf("bar", "бар", "кпа", "kpa", "psi", "мпа", "mpa")

        fun of(role: String, raw: Float, unit: String, at: Long, source: Any): TimedRole? {
            if (at <= 0 || !raw.isFinite()) return null
            val u = unit.trim().lowercase()
            val value = when {
                role == "oil" -> raw.takeIf { u in celsiusUnits }
                u in pressureUnits -> Derived.bar(raw, u)
                else -> null
            } ?: return null
            return TimedRole(value, at, source)
        }
    }
}

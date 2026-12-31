package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TelemetryProvenance

internal data class LogVehicle(val session: Long, val rom: String?, val vin: String)
internal data class CsvChoice(val watch: Set<String>, val off: Set<String>)
internal data class CsvLayout(
    val vehicle: LogVehicle,
    val endpoints: Map<String, Pair<String, String>>,
    val gearbox: String,
    val standard: List<String>,
    val extras: List<RrParam>,
    val sources: List<TelemetryProvenance>,
    val definitions: Int,
    val custom: Int,
    val profile: String,
)

/** Keep writing the established header for a short burst of edits. A removed value is blank immediately.
 * Never delay a different vehicle, controller, calibration, definition or telemetry source. */
internal class CsvPlan {
    enum class Action { KEEP, SETTLING, OPEN }
    private var active: CsvLayout? = null
    private var applied: CsvChoice? = null
    private var requested: CsvChoice? = null
    private var quietAt = 0L

    fun next(layout: CsvLayout, choice: CsvChoice, elapsed: Long): Action {
        val old = active
        if (choice != requested) {
            requested = choice
            quietAt = elapsed + 1200
        }
        if (old == layout) {
            // A slow poll may publish the new watch list a few frames after the setting changed.
            if (elapsed >= quietAt) applied = choice
            return Action.KEEP
        }
        val from = applied
        if (old != null && from != null && from != choice && elapsed < quietAt &&
            old.copy(standard = layout.standard, extras = layout.extras, sources = layout.sources) == layout &&
            onlySelection(old, layout, from, choice)) return Action.SETTLING
        active = layout
        applied = choice
        return Action.OPEN
    }

    private fun onlySelection(a: CsvLayout, b: CsvLayout, from: CsvChoice, to: CsvChoice): Boolean {
        val old = a.extras.mapIndexed { i, p -> p.id to (p to a.sources[i]) }.toMap()
        val new = b.extras.mapIndexed { i, p -> p.id to (p to b.sources[i]) }.toMap()
        if (old.keys.intersect(new.keys).any { old[it] != new[it] }) return false
        if (a.standard != b.standard && from.off == to.off) return false
        val changed = (old.keys - new.keys) + (new.keys - old.keys)
        if (changed.isEmpty()) return a.standard != b.standard
        // Enabling a standard column can also remove its duplicate from the extras.
        return changed.all { id -> (id in from.watch) != (id in to.watch) ||
            (from.off != to.off && a.standard != b.standard && LogColumns.twinOf((old[id] ?: new.getValue(id)).first) != null) }
    }
}

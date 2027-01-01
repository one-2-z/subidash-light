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

/** The polling loop reuses one header calculation. Rows, conflict flags and read ages belong to each sample. */
internal class CsvSchemaCache(
    private val endpoints: () -> Map<String, Pair<String, String>>,
    private val source: (RrParam) -> TelemetryProvenance,
) {
    data class Key(
        val vehicle: LogVehicle,
        val choice: CsvChoice,
        val polled: List<RrParam>,
        val roles: Map<String, String>,
        val internal: Set<String>,
        val gearbox: String,
        val definitions: Int,
        val custom: Int,
        val profile: String,
    )

    class Schema(val key: Key, val columns: List<LogColumn>, val layout: CsvLayout)
    private var last: Schema? = null
    private var retained: List<RrParam>? = null
    private var resolved: List<RrParam> = emptyList()

    /** If StateFlow conflated two equal lists, keep the actual catalog rows for this publication.
     * Other transports publish their own lists and must never inherit these definitions. */
    fun published(rows: List<RrParam>, visible: List<RrParam>) {
        clear()
        if (visible !== rows && visible == rows) {
            retained = visible
            resolved = rows
        }
    }

    /** A new ECU/TCU catalog can have the same parameters but different provenance. */
    fun clear() {
        last = null
        retained = null
        resolved = emptyList()
    }

    fun resolve(key: Key): Schema {
        // Provenance is looked up by row identity, even for two identical definitions.
        last?.let { if (it.key.polled === key.polled && it.key == key) return it }
        val columns = LogColumns.enabled(key.choice.off)
        val keys = columns.map { it.key }
        val polled = if (key.polled === retained) resolved else key.polled
        val extras = LogColumns.extras(polled, key.roles, key.internal, key.choice.watch, keys.toSet())
        val layout = CsvLayout(key.vehicle, endpoints(), key.gearbox, keys, extras, extras.map(source),
            key.definitions, key.custom, key.profile)
        return Schema(key, columns, layout).also { last = it }
    }
}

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

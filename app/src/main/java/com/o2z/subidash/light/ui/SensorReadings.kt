package com.o2z.subidash.light.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.RrValueAge
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.ssm.ReadingSource
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TelemetryCatalogEntry
import com.o2z.subidash.light.ssm.TelemetrySource
import java.util.Locale

/** Scope of the definition only. A ROM match says nothing about the measured value. */
internal enum class SensorDefinition(val label: String, val caution: Boolean = false) {
    EXACT("Для этого ROM"),
    XML_EXACT("XML для этого ROM"),
    BORROWED("Из соседнего ROM", true),
    GENERAL("Общее определение"),
    XML_GENERAL("Общий XML"),
    CUSTOM("Свой адрес"),
    CARBERRY("CarBerry 4.2"),
    UNKNOWN("Источник неизвестен", true),
}

internal data class SensorRow(val param: RrParam, val definition: SensorDefinition?, val index: Int) {
    val key get() = "${param.target}:${param.id}:$index"
    val source = param.externalSource ?: when {
        definition == null -> ReadingSource.UNKNOWN
        param.target == 2 -> if (param.addr < 0) ReadingSource.TCU_FORMULA else ReadingSource.TCU_SSM
        param.target == 1 || param.target == 3 -> if (param.addr < 0) ReadingSource.ECU_FORMULA else ReadingSource.ECU_SSM
        else -> ReadingSource.UNKNOWN
    }
}

/** Match before filtering or ticking. IDs may repeat within and across units. */
internal fun sensorRows(available: List<RrParam>, catalog: List<TelemetryCatalogEntry?>): List<SensorRow> =
    available.mapIndexed { index, p ->
        val entry = catalog.getOrNull(index)
        val source = entry?.takeIf { it.definition == p }?.provenance?.source
        val scope = when {
            source == TelemetrySource.ROMRAIDER_SIBLING_FALLBACK || p.desc.startsWith(RomRaider.SIBLING_NOTE) ->
                SensorDefinition.BORROWED
            index >= catalog.size -> null // CAN and other non-SSM lists
            else -> when (source) {
                TelemetrySource.ROMRAIDER_V370 ->
                    if (p.kind == RrParam.Kind.EXT) SensorDefinition.EXACT else SensorDefinition.GENERAL
                TelemetrySource.ROMRAIDER_USER_XML_SCOPED -> SensorDefinition.XML_EXACT
                TelemetrySource.ROMRAIDER_USER_XML ->
                    if (p.kind == RrParam.Kind.EXT) SensorDefinition.XML_EXACT else SensorDefinition.XML_GENERAL
                TelemetrySource.CUSTOM_ECU_RAM -> SensorDefinition.CUSTOM
                TelemetrySource.CARBERRY_42 -> SensorDefinition.CARBERRY
                else -> SensorDefinition.UNKNOWN
            }
        }
        SensorRow(p, scope, index)
    }

internal val ReadingSource.label: String get() = when (this) {
    ReadingSource.ECU_SSM -> "ЭБУ по SSM"
    ReadingSource.TCU_SSM -> "АКПП по SSM"
    ReadingSource.ECU_FORMULA -> "Расчёт по данным ЭБУ"
    ReadingSource.TCU_FORMULA -> "Расчёт по данным АКПП"
    ReadingSource.OBD -> "OBD-II"
    ReadingSource.OBDB -> "OBD-II · OBDb"
    ReadingSource.CAN -> "CAN"
    ReadingSource.LINK_CAN -> "Link CAN"
    ReadingSource.MULTITRONICS -> "Multitronics"
    ReadingSource.DEMO -> "Демо"
    ReadingSource.UNKNOWN -> "Источник неизвестен"
}

internal enum class ReadingIssue(val label: String) {
    NOT_POLLED("Вне опроса"),
    AMBIGUOUS("ID совпадает у нескольких каналов"),
    CONFLICT("Расхождение со штатным датчиком. Показание исключено из расчётов"),
    MISSING("Нет показаний"),
    STALE("Устарело"),
    INVALID("Некорректное показание"),
}

internal data class SensorReading(
    val value: Double? = null,
    val issue: ReadingIssue? = null,
    val timing: RrValueAge.Timing? = null,
) {
    val polled get() = issue != ReadingIssue.NOT_POLLED
    fun caption(source: ReadingSource): String {
        val detail = timing?.label() ?: issue?.let { tr(it.label) }
        return listOfNotNull(tr(source.label), detail).joinToString(" · ")
    }
}

/** A cached ID alone cannot identify a row, especially when the two units share an ID. */
internal fun SensorRow.reading(
    polledWithId: List<RrParam>,
    value: Double?,
    conflict: Boolean,
    nowMs: Long = android.os.SystemClock.elapsedRealtime(),
): SensorReading {
    if (param !in polledWithId) return SensorReading(issue = ReadingIssue.NOT_POLLED)
    if (polledWithId.size > 1) return SensorReading(issue = ReadingIssue.AMBIGUOUS)
    if (conflict) return SensorReading(issue = ReadingIssue.CONFLICT)
    val timed = param.externalSource == null && definition != null
    val timing = if (timed) RrValueAge.timing(param, nowMs) else null
    return when {
        timing?.stale == true -> SensorReading(issue = ReadingIssue.STALE, timing = timing)
        value == null || (timed && timing == null) -> SensorReading(issue = ReadingIssue.MISSING)
        !value.isFinite() -> SensorReading(issue = ReadingIssue.INVALID)
        else -> SensorReading(value, timing = timing)
    }
}

/** Retained for the trip, scoped to the connected car and channel definitions. */
internal class SensorExtrema {
    val mins = mutableStateMapOf<String, Double>()
    val maxs = mutableStateMapOf<String, Double>()
    private var saved by mutableStateOf<Pair<Map<String, Double>, Map<String, Double>>?>(null)
    val canUndo get() = saved != null

    fun include(values: Map<String, Double>) {
        values.forEach { (id, value) ->
            if (value.isFinite()) {
                mins[id] = minOf(mins[id] ?: value, value)
                maxs[id] = maxOf(maxs[id] ?: value, value)
            }
        }
    }

    fun forgetUndo() { saved = null }

    fun reset() {
        if (mins.isEmpty()) return
        saved = mins.toMap() to maxs.toMap()
        mins.clear()
        maxs.clear()
    }

    fun undo() {
        val (beforeMin, beforeMax) = saved ?: return
        include(beforeMin)
        include(beforeMax)
        saved = null
    }
}

private fun RrValueAge.Timing.label(): String {
    val en = I18n.english
    val age = if (ageMs < 1000) {
        "${ageMs} " + if (en) "ms" else "мс"
    } else {
        String.format(Locale.ROOT, "%.1f ", ageMs / 1000.0) + if (en) "s" else "с"
    }
    if (stale) return tr(ReadingIssue.STALE.label) + " · " + age
    val rate = hz?.let { String.format(Locale.ROOT, if (it < 1) "%.2f" else "%.1f", it) } ?: "—"
    return if (en) "$rate Hz · $age ago" else "$rate Гц · $age назад"
}

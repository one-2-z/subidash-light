package com.o2z.subidash.light.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.data.DistanceUnits
import com.o2z.subidash.light.data.MixtureDisplay
import com.o2z.subidash.light.data.MixtureUnit
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.service.SensorRule
import com.o2z.subidash.light.service.SensorRuleSet
import com.o2z.subidash.light.service.ruleKey
import java.math.BigDecimal
import java.math.RoundingMode

/** Freeze the displayed unit for the life of the dialog. Preserve unedited boundaries exactly. */
internal class RuleUnits(val label: String, private val factor: Double = 1.0) {
    fun text(raw: Double?) = raw?.let {
        BigDecimal.valueOf(it).multiply(BigDecimal.valueOf(factor))
            .setScale(8, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }.orEmpty()

    fun raw(text: String, original: Double?): Double? {
        if (original != null && text == this.text(original)) return original
        return text.trim().replace(',', '.').toDoubleOrNull()?.div(factor)?.takeIf { it.isFinite() }
    }
}

internal fun SensorRow.ruleUnits(miles: Boolean, mixtureUnit: MixtureUnit): RuleUnits =
    ruleUnits(param, mixture, miles, mixtureUnit)

private fun ruleUnits(param: RrParam, mixture: MixtureChannel?, miles: Boolean, mixtureUnit: MixtureUnit): RuleUnits {
    mixture?.let { return RuleUnits(mixtureUnit.symbol, mixtureUnit.from(1.0, it.original)) }
    val kind = DistanceUnits.kindOf(param.unitsRu)
    // Consumption in mpg reverses direction and is capped on the gauge. Keep the explicit source unit here.
    if (miles && (kind == DistanceUnits.Kind.SPEED || kind == DistanceUnits.Kind.DISTANCE))
        return RuleUnits(DistanceUnits.unit(kind), 1.0 / DistanceUnits.KM_IN_MILE)
    return RuleUnits(param.unitsRu)
}

/** Use the editor's scale and precision even for integer gauges and reciprocal consumption units. */
internal fun RrParam.ruleMessage(measured: Double, rule: SensorRule): String {
    val unit = ruleUnits(this, cardMixture(this), DistanceUnits.miles, MixtureDisplay.selected)
    val condition = tr(if (rule.above) "Выше порога" else "Ниже порога")
    fun value(raw: Double) = (unit.text(raw) + " " + tr(unit.label)).trimEnd()
    return "${tr(name)} · ${value(measured)} · $condition ${value(rule.limit)}"
}

@Composable
internal fun SensorRuleDialog(
    row: SensorRow, book: SensorRuleSet, change: (SensorRule?) -> Unit, close: () -> Unit,
) {
    val old = book.rules[row.param.ruleKey()]
    val unit = remember(row) { row.ruleUnits(DistanceUnits.miles, MixtureDisplay.selected) }
    var above by remember { mutableStateOf(old?.above ?: true) }
    var limit by remember { mutableStateOf(unit.text(old?.limit)) }
    var back by remember { mutableStateOf(unit.text(old?.release)) }
    var seconds by remember { mutableStateOf((old?.seconds ?: 3).toString()) }
    var running by remember { mutableStateOf(old?.runningOnly ?: true) }
    val start = unit.raw(limit, old?.limit)
    val stop = unit.raw(back, old?.release)
    val delay = seconds.trim().toIntOrNull()
    val next = if (start != null && stop != null && delay != null)
        SensorRule(above, start, stop, delay, running).takeIf { it.valid } else null
    CarAlertDialog(
        onDismissRequest = close,
        title = { T("Предупреждение датчика", 19.sp) },
        confirmButton = { Chip("Сохранить", true, { next?.let(change) }, enabled = next != null) },
        dismissButton = { Chip("Отмена", false, close) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T(row.param.sensorTitle + " · " + row.param.id + " · " + unit.label, 16.sp)
                if (!book.persistent) T("Без VIN правило действует только до отключения.", 13.sp, C.Orange)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Выше порога", above, { above = true })
                    Chip("Ниже порога", !above, { above = false })
                }
                TextFieldDark("Порог срабатывания", limit) { limit = it }
                TextFieldDark("Граница возврата", back) { back = it }
                T(if (above) "Для повторного сигнала значение должно опуститься до границы ниже порога."
                    else "Для повторного сигнала значение должно подняться до границы выше порога.", 13.sp, C.Sub)
                TextFieldDark("Выдержка в секундах (0–3600)", seconds) { seconds = it }
                SwitchRow("Только при работающем двигателе", "Нужны свежие обороты выше 400 об/мин", running) { running = it }
                if (old != null) Chip("Удалить", false, { change(null) })
            }
        },
    )
}

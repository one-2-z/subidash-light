package com.o2z.subidash.light.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.data.DistanceUnits
import com.o2z.subidash.light.data.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private fun CheckTopic.title() = when (this) {
    CheckTopic.TRIMS -> "Коррекции топлива"
    CheckTopic.FLOW -> "Коррекции при малом расходе воздуха"
    CheckTopic.BOOST -> "Смесь под наддувом"
    CheckTopic.KNOCK -> "Откаты и IAM"
    CheckTopic.MISFIRE -> "Счётчики пропусков"
    CheckTopic.INJECTORS -> "Загрузка форсунок"
    CheckTopic.HEAT -> "ОЖ и прогрев"
    CheckTopic.ATF -> "Температура ATF"
    CheckTopic.CHARGE -> "Зарядка"
}

private fun LogRule.condition() = when (this) {
    LogRule.TRIM -> "Сумма коррекций от ±15% на прогретом моторе, порог 60 с"
    LogRule.FLOW -> "При MAF < 10 г/с средняя коррекция ≥ 10% и выше на 4 п. п. или более, чем при MAF ≥ 25 г/с. Обе группы от 30 с."
    LogRule.LEAN -> "λ > 0,85 при наддуве > 50 кПа и дросселе ≥ 90%, порог 1 с"
    LogRule.FBKC -> "Откат ≤ −2° под нагрузкой, порог 0,5 с"
    LogRule.FLKC -> "FLKC ≤ −1,4° под нагрузкой, порог 0,5 с"
    LogRule.IAM -> "Снижение IAM на 0,1 или больше, порог 1 с"
    LogRule.COUNT -> "Рост счётчика цилиндра, повтор в течение 60 с отмечен отдельно"
    LogRule.DUTY -> "Загрузка ≥ 85%, порог 1 с"
    LogRule.HOT -> "ОЖ ≥ 102 °C, порог 30 с"
    LogRule.COLD -> "После холодного пуска ОЖ ниже 58 °C за 20 минут движения. Проверьте прогрев и термостат."
    LogRule.ATF -> "ATF ≥ 110 °C, порог 60 с"
    LogRule.HIGH -> "Выше 15 В от 1500 об/мин, порог 30 с"
    LogRule.LOW -> "Ниже 13 В от 1500 об/мин, порог 30 с"
}

private fun LogEvent.displayValue(): String {
    val number = logNumber(value.toFloat())
    return when (rule) {
        LogRule.TRIM, LogRule.FLOW, LogRule.DUTY -> "$number %"
        LogRule.HOT, LogRule.COLD, LogRule.ATF -> "$number °C"
        LogRule.LEAN -> "$number AFR"
        LogRule.FBKC, LogRule.FLKC -> "$number°"
        LogRule.HIGH, LogRule.LOW -> "$number " + tr("В")
        LogRule.COUNT -> tr("Цилиндр") + " $cylinder · ${value.toInt()}"
        LogRule.IAM -> number
    }
}

private fun seconds(value: Double) = "%.3f".format(Locale.ROOT, value).trimEnd('0').trimEnd('.') + " " + tr("с")

@Composable
private fun SummaryLine(title: String, value: String?, coverage: Double? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        T(title, 14.sp, C.Sub, modifier = Modifier.weight(1f))
        T(value ?: "—", 15.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (coverage != null) T(tr("Охват") + " " + seconds(coverage), 13.sp, C.Sub, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun TripSummary(s: LogSummary) {
    val units = DistanceUnits
    Panel(Modifier.fillMaxWidth(), padding = 12.dp) {
        SummaryLine("Длительность", seconds(s.elapsed))
        SummaryLine("Без пауз", seconds(s.recorded))
        SummaryLine("Путь", s.km?.let { "%.3f ".format(units.distance(it)) + tr(units.distanceUnit) }, s.speedSeconds)
        SummaryLine("Топливо", s.litres?.let { "%.4f ".format(it) + tr("л") }, s.fuelSeconds)
        SummaryLine("Расход", s.per100?.let { "%.1f ".format(units.consumption(it)) + tr(units.consumptionUnitLong) }, s.pairedSeconds)
        T("Расход рассчитан по общим интервалам скорости и подачи топлива. Паузы длиннее 5 с исключены.", 12.sp, C.Sub)
    }
}

@Composable
internal fun LogReviewScreen(data: LogData, rows: IntRange, reporting: Boolean, close: () -> Unit, jump: (LogEvent) -> Unit) {
    var review by remember(data, rows) { mutableStateOf<LogReview?>(null) }
    LaunchedEffect(data, rows) {
        review = withContext(Dispatchers.Default) { reviewLog(data, rows) }
    }
    Column(Modifier.fillMaxSize().cueScroll(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T("Разбор участка", 17.sp, weight = FontWeight.SemiBold)
                if (!rows.isEmpty()) T(csvRange(data.t[rows.first], data.t[rows.last], rows.count()), 13.sp, C.Sub)
            }
            Chip("Графики", false, close)
        }
        val result = review
        if (result == null) {
            T("Проверяю участок…")
            return@Column
        }
        result.summary?.let { TripSummary(it) }
        if (reporting && !rows.isEmpty()) T("Отчёт получит исходные строки выбранного участка.", 13.sp, C.Sub)
        if (data.mapping.ambiguous.isNotEmpty()) {
            T("Неоднозначные каналы исключены", 14.sp, C.Orange)
            T(data.mapping.ambiguous.joinToString(" · "), 13.sp)
        }
        if (data.mapping.incompatible.isNotEmpty()) {
            T("Показания без подходящих единиц исключены", 14.sp, C.Sub)
            T(data.mapping.incompatible.joinToString(" · "), 13.sp)
        }
        result.block?.let {
            T(when (it) {
                ReviewBlock.CLOCK -> "Нет однозначного времени. Показаны строки."
                ReviewBlock.EMPTY -> "На участке нет записей."
                ReviewBlock.RPM -> "На участке нет оборотов двигателя."
                ReviewBlock.SHORT -> "Для проверки нужны 30 отсчётов оборотов и 60 секунд записи без учёта пауз."
            }, 14.sp, C.Sub)
        }
        if (result.events.isNotEmpty()) T("Нажмите на замечание, чтобы открыть графики в точке события.", 13.sp, C.Sub)
        for (event in result.events) {
            val label = if (event.rule == LogRule.COUNT) {
                if (event.sustained) "Повторный рост" else "Один рост"
            } else if (event.sustained) "Устойчивое отклонение" else "Краткое отклонение"
            Panel(Modifier.fillMaxWidth().clickable { jump(event) }, padding = 12.dp) {
                T(tr(event.topic.title()) + " · " + seconds(data.t[event.row]) + " · " + event.displayValue(),
                    16.sp, if (event.sustained) C.Orange else C.Text, FontWeight.SemiBold)
                T(tr(label) + " · " + tr(event.rule.condition()), 14.sp)
                T(event.keys.joinToString(" · "), 13.sp, C.Sub)
            }
        }
        if (result.missing.isNotEmpty()) {
            T("Недостаточно данных или не было нужного режима", 14.sp, C.Sub)
            T(result.missing.joinToString(" · ") { tr(it.title()) })
        }
        if (result.clear.isNotEmpty()) {
            T("Без отклонений в доступных данных", 14.sp, C.Sub)
            T(result.clear.joinToString(" · ") { tr(it.title()) })
        }
    }
}

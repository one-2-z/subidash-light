package com.o2z.subidash.light.ui

import android.os.Build
import com.o2z.subidash.light.BuildConfig
import com.o2z.subidash.light.ssm.ObdPids
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Formats only the DTC/OBD state already held by the screen; building a report never starts another ECU request. */
internal object DtcReport {
    fun format(
        source: String,
        unit: String,
        status: String,
        hits: List<DtcHit>,
        romId: String?,
        ssmId: String?,
        vin: String?,
        includeVin: Boolean,
        diag: DtcRepo.ObdDiag?,
        tests: List<ObdPids.TestResult>?,
        testsStatus: String,
        hints: Map<String, String?> = emptyMap(),
        timestamp: String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date()),
    ): String = buildString {
        appendLine("SubiDash Light ${BuildConfig.VERSION_NAME} — отчёт по ошибкам")
        appendLine("Дата: $timestamp")
        appendLine("Устройство: ${Build.MANUFACTURER} ${Build.MODEL}; Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Источник: $source; блок: $unit")
        appendLine("Статус чтения: $status")
        appendLine("ROM ID: ${romId?.takeIf { it.isNotBlank() } ?: "—"}; SSM ID: ${ssmId?.takeIf { it.isNotBlank() } ?: "—"}")
        appendLine("VIN: ${if (includeVin) vin?.takeIf { it.isNotBlank() } ?: "—" else if (vin.isNullOrBlank()) "—" else "скрыт"}")
        appendLine()
        appendLine("Коды (${hits.size}):")
        if (hits.isEmpty()) appendLine("  Нет кодов в прочитанном результате.")
        hits.forEach { hit ->
            val description = hit.def.descRu.ifBlank { hit.def.desc }.ifBlank { "Без описания" }
            appendLine("- ${hit.def.code}: $description")
            appendLine("  Текущий: ${if (hit.current) "да" else "нет"}; в памяти: ${if (hit.memorized) "да" else "нет"}")
            hints[hit.def.code]?.takeIf { it.isNotBlank() }?.let { appendLine("  Что проверить: $it") }
        }

        if (diag != null) {
            appendLine()
            appendLine("Дополнительная диагностика OBD-II:")
            diag.readiness?.let { r ->
                appendLine("- Готовность: MIL=${if (r.mil) "горит" else "не горит"}; сохранённых кодов=${r.dtcCount}; дизель=${r.diesel}")
                r.monitors.forEach { appendLine("  ${it.name}: ${if (it.ready) "готов" else "не готов"}") }
            }
            diag.freeze?.let { f ->
                appendLine("- Freeze frame: DTC=${f.dtc ?: "—"}")
                f.values.forEach { (name, value) -> appendLine("  $name: $value") }
            }
            diag.info?.let { info ->
                appendLine("- ЭБУ: ${info.ecuName ?: "—"}")
                if (info.calIds.isNotEmpty()) appendLine("  CAL ID: ${info.calIds.joinToString(", ")}")
                if (info.cvns.isNotEmpty()) appendLine("  CVN: ${info.cvns.joinToString(", ")}")
                // VehicleInfo also carries a VIN; it is deliberately not formatted here.
            }
        }

        appendLine()
        appendLine("Результаты бортовых тестов (Mode 06):")
        when {
            tests != null -> if (tests.isEmpty()) appendLine("  Блок не вернул результатов.") else tests.forEach { t ->
                appendLine("- ${t.name}: ${t.value}; пределы ${t.min} … ${t.max}; результат=${when (t.pass) { true -> "норма"; false -> "не прошёл"; null -> "не определён" }}")
            }
            testsStatus.isNotBlank() -> appendLine("  $testsStatus")
            else -> appendLine("  Не запрашивались.")
        }
        appendLine()
        appendLine("Отчёт сформирован из уже прочитанных данных. Новых команд к ЭБУ не отправлялось.")
    }
}

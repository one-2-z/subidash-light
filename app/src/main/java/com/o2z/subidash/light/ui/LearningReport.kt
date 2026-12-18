package com.o2z.subidash.light.ui

import android.os.Build
import com.o2z.subidash.light.BuildConfig
import com.o2z.subidash.light.ssm.LearnedValues
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A text export of the last in-memory/persisted Learning result. This formatter never reads from the ECU. */
internal object LearningReport {
    private fun number(value: Double?): String =
        value?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.2f", it) } ?: "—"

    fun statusFor(result: LearnedValues.Result?): String {
        if (result == null) return ""
        val notes = buildList {
            if (!result.axesError.isNullOrBlank()) add("Оси: ${result.axesError}")
            if (!result.flkcError.isNullOrBlank()) add("FLKC: ${result.flkcError}")
            if (!result.transportError.isNullOrBlank() && result.transportError != result.axesError && result.transportError != result.flkcError) {
                add(result.transportError)
            }
            if (result.flkc == null && result.axesError.isNullOrBlank() && result.flkcError.isNullOrBlank()) {
                add("Таблицу FLKC прочитать не удалось: в определениях нет её сетки для этой прошивки")
            }
            if (result.missed > 0) add("ЭБУ не ответил на часть значений (${result.missed}), они остались пустыми")
        }
        return notes.joinToString(". ")
    }

    fun format(
        result: LearnedValues.Result,
        demo: Boolean = false,
        generatedAt: String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date()),
    ): String = buildString {
        appendLine("SubiDash Light ${BuildConfig.VERSION_NAME} — отчёт обучения ЭБУ")
        appendLine("Сформирован: $generatedAt")
        appendLine("Устройство: ${Build.MANUFACTURER} ${Build.MODEL}; Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Снимок: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(result.timeMs))}")
        appendLine("Режим: ${if (demo) "ДЕМО (пример, не данные автомобиля)" else "последнее прочитанное значение"}")
        appendLine("ROM ID: ${result.romId}; CAL: ${result.cal ?: "—"}")
        appendLine("IAM: ${number(result.iam)}")
        appendLine()

        appendLine("A/F Learning — выученная топливная коррекция, %")
        appendLine("Границы MAF (г/с): ${result.afStarts?.joinToString(", ") { number(it) } ?: "неизвестны"}")
        if (result.afBanks.isEmpty()) appendLine("Таблица A/F отсутствует.")
        result.afBanks.forEachIndexed { index, bank ->
            appendLine("Банк ${index + 1}: ${bank.joinToString(", ") { number(it) }}")
        }
        appendLine()

        appendLine("FLKC — коррекция зажигания по детонации, °")
        if (result.flkc == null) {
            appendLine("Таблица не прочитана.")
        } else {
            appendLine("Границы RPM: ${result.rpmStarts?.joinToString(", ") { number(it) } ?: "неизвестны"}")
            appendLine("Границы нагрузки (г/об): ${result.loadStarts?.joinToString(", ") { number(it) } ?: "неизвестны"}")
            result.flkc.forEachIndexed { index, row ->
                val rpm = result.rpmStarts?.getOrNull(index)?.let(::number) ?: "строка ${index + 1}"
                appendLine("$rpm: ${row.joinToString(", ") { number(it) }}")
            }
        }
        if (!result.axesError.isNullOrBlank()) appendLine("Оси: ${result.axesError}")
        if (!result.flkcError.isNullOrBlank()) appendLine("FLKC: ${result.flkcError}")
        if (!result.transportError.isNullOrBlank() && result.transportError != result.axesError && result.transportError != result.flkcError) {
            appendLine(result.transportError)
        }
        if (result.missed > 0) appendLine("Не получено значений: ${result.missed}")
        appendLine()
        appendLine("Экспорт использует только этот снимок. Новых команд к ЭБУ не отправлялось.")
    }
}

package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.LearnedValues
import com.o2z.subidash.light.ui.LearningReport
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LearningReportTest {
    @Test fun cachedSnapshotIncludesAxesTablesAndPartialReadReasons() {
        val result = LearnedValues.Result(
            romId = "5242164007", cal = "E2TB102L", timeMs = 1234L, iam = 0.75,
            afStarts = listOf(0.0, 4.5, 10.0), afBanks = listOf(listOf(0.1, null), listOf(-0.2, 0.3)),
            rpmStarts = listOf(0.0, 1200.0), loadStarts = listOf(0.0, 0.68),
            flkc = listOf(listOf(0.0, -0.35), listOf(-0.7, 0.0)),
            flkcError = null, missed = 2, axesError = "Оси не прочитаны",
            transportError = "Связь с адаптером прервалась во время чтения; показаны уже полученные значения",
        )
        val report = LearningReport.format(result, generatedAt = "2026-12-18 12:00:00")
        assertTrue(report.contains("ROM ID: 5242164007; CAL: E2TB102L"))
        assertTrue(report.contains("IAM: 0.75"))
        assertTrue(report.contains("Границы MAF (г/с): 0.00, 4.50, 10.00"))
        assertTrue(report.contains("Банк 1: 0.10, —"))
        assertTrue(report.contains("Границы RPM: 0.00, 1200.00"))
        assertTrue(report.contains("0.00: 0.00, -0.35"))
        assertTrue(report.contains("Оси: Оси не прочитаны"))
        assertTrue(report.contains("Связь с адаптером прервалась"))
        assertTrue(report.contains("Не получено значений: 2"))
        assertTrue(LearningReport.statusFor(result).contains("2"))
        assertFalse(report.contains("VIN"))
        assertTrue(report.contains("Нов"))
    }

    @Test fun missingFlkcAndNonFiniteValuesAreRenderedSafely() {
        val result = LearnedValues.Result(
            romId = "TESTROM", cal = null, timeMs = 1L, iam = Double.NaN,
            afStarts = null, afBanks = listOf(listOf(Double.POSITIVE_INFINITY)),
            rpmStarts = null, loadStarts = null, flkc = null,
            flkcError = "FLKC не ответил", missed = 1, axesError = "Оси не ответили",
        )
        val report = LearningReport.format(result)
        assertTrue(report.contains("IAM: —"))
        assertTrue(report.contains("Банк 1: —"))
        assertTrue(report.contains("Таблица не прочитана"))
        assertTrue(report.contains("FLKC: FLKC не ответил"))
        assertFalse(report.contains("NaN"))
        assertFalse(report.contains("Infinity"))
    }

    @Test fun demoSnapshotsAreClearlyMarkedAndExportDoesNotReadTheEcu() {
        val result = LearnedValues.Result(
            romId = "DEMO", cal = null, timeMs = 1L, iam = 1.0,
            afStarts = null, afBanks = emptyList(), rpmStarts = null, loadStarts = null, flkc = null,
        )
        assertTrue(LearningReport.format(result, demo = true).contains("ДЕМО (пример, не данные автомобиля)"))

        val tab = File("src/main/java/com/o2z/subidash/light/ui/LearningTab.kt").readText()
        val builder = tab.substringAfter("fun reportText()").substringBefore("fun saveReport()")
        assertTrue(builder.contains("LearningReport.format"))
        assertFalse(builder.contains("LearnedValues.read"))
        assertTrue(tab.contains("SsmTrace.saveToDownloads(ctx, report, \"learning\")"))
        assertFalse(tab.contains("SsmTrace.log(\"learning: \$it\")"))
    }
}

package com.o2z.subidash.light

import com.o2z.subidash.light.ui.DtcDef
import com.o2z.subidash.light.ui.DtcHit
import com.o2z.subidash.light.ui.DtcRepo
import com.o2z.subidash.light.ui.DtcReport
import com.o2z.subidash.light.ssm.Obd2
import com.o2z.subidash.light.ssm.ObdPids
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DtcReportTest {
    @Test fun cachedDtcSnapshotHasCurrentAndStoredFlagsAndHidesVinByDefault() {
        val vin = "JF1SG5LS59H012345"
        val hit = DtcHit(
            DtcDef("P0131", "O2 sensor low voltage", 0x1234, 0x1235, 2, "Низкое напряжение датчика кислорода"),
            current = true,
            memorized = false,
        )
        val report = DtcReport.format(
            source = "SSM", unit = "Двигатель", status = "Найдено: 1", hits = listOf(hit),
            romId = "7A4C700A", ssmId = "16", vin = vin, includeVin = false,
            diag = null, tests = null, testsStatus = "Не запрашивались", timestamp = "2026-12-18 12:00:00",
        )
        assertTrue(report.contains("P0131: Низкое напряжение датчика кислорода"))
        assertTrue(report.contains("Текущий: да; в памяти: нет"))
        assertTrue(report.contains("ROM ID: 7A4C700A; SSM ID: 16"))
        assertTrue(report.contains("VIN: скрыт"))
        assertFalse(report.contains(vin))
        assertTrue(report.contains("Новых команд к ЭБУ не отправлялось"))
    }

    @Test fun vinIsIncludedOnlyWhenTheUserOptsIn() {
        val vin = "JF1SG5LS59H012345"
        val report = DtcReport.format(
            source = "OBD-II", unit = "Двигатель", status = "Ошибок нет", hits = emptyList(),
            romId = null, ssmId = null, vin = vin, includeVin = true,
            diag = null, tests = null, testsStatus = "Не запрашивались", timestamp = "2026-12-18 12:00:00",
        )
        assertTrue(report.contains("VIN: $vin"))
        assertTrue(report.contains("Нет кодов в прочитанном результате"))
    }

    @Test fun cachedObdDetailsAreIncludedWithoutLeakingVehicleInfoVin() {
        val vin = "JF1SG5LS59H012345"
        val diag = DtcRepo.ObdDiag(
            readiness = ObdPids.Readiness(true, 2, false, listOf(ObdPids.Monitor("Катализатор", false))),
            freeze = Obd2.FreezeFrame("P0131", listOf("Обороты" to "1234", "MAP" to "51 кПа")),
            info = Obd2.VehicleInfo(vin, listOf("CAL-01"), listOf("CVN-01"), "Subaru ECU"),
        )
        val report = DtcReport.format(
            source = "OBD-II", unit = "Двигатель", status = "Найдено: 1", hits = emptyList(),
            romId = null, ssmId = null, vin = null, includeVin = false,
            diag = diag,
            tests = listOf(ObdPids.TestResult("O2 sensor", "0.5 V", "0.1 V", "0.9 V", true)),
            testsStatus = "", timestamp = "2026-12-18 12:00:00",
        )
        assertTrue(report.contains("MIL=горит"))
        assertTrue(report.contains("Катализатор: не готов"))
        assertTrue(report.contains("Freeze frame: DTC=P0131"))
        assertTrue(report.contains("Обороты: 1234"))
        assertTrue(report.contains("CAL ID: CAL-01"))
        assertTrue(report.contains("O2 sensor: 0.5 V"))
        assertFalse(report.contains(vin))
    }

    @Test fun screenInvalidatesOldObdAndMode06StateOnRefreshAndUnitChange() {
        val source = File("src/main/java/com/o2z/subidash/light/ui/DtcScreen.kt").readText()
        val readBlock = source.substringAfter("fun readNow()").substringBefore("fun reportText()")
        for (field in listOf("diag = null", "tests = null", "testsStatus = \"\"", "hits = null")) assertTrue(readBlock.contains(field))
        assertTrue(readBlock.contains("val generation = ++readGeneration"))
        assertTrue(readBlock.contains("if (generation != readGeneration) return@launch"))
        assertTrue(source.contains("LaunchedEffect(link, ecuInit?.romId"))
        val engineSwitch = source.substringAfter("Chip(\"Двигатель\"").substringBefore("Spacer(Modifier.height(12.dp))")
        for (field in listOf("diag = null", "tests = null", "testsStatus = \"\"")) assertTrue(engineSwitch.contains(field))
        assertTrue(engineSwitch.contains("readGeneration++"))
        assertTrue(engineSwitch.contains("enabled = !busy"))
        val tcuSwitch = source.substringAfter("Chip(com.o2z.subidash.light.data.I18n.pick(\"АКПП\", \"Gearbox\")").substringBefore("Spacer(Modifier.height(12.dp))")
        assertTrue(tcuSwitch.contains("readGeneration++"))
        assertTrue(tcuSwitch.contains("enabled = !busy && !obdMode"))
        val mode06 = source.substringAfter("Chip(\"Прочитать\", false,").substringBefore("if (testsStatus.isNotEmpty())")
        assertTrue(mode06.contains("val generation = readGeneration"))
        assertTrue(mode06.contains("if (generation != readGeneration) return@launch"))
        assertTrue(mode06.contains("enabled = !busy && !testsBusy"))
        val reportBuilder = source.substringAfter("fun reportText()").substringBefore("fun saveReport()")
        assertFalse(reportBuilder.contains("DtcRepo.read"))
    }
}

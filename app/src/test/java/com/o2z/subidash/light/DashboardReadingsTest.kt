package com.o2z.subidash.light

import com.o2z.subidash.light.data.DistanceUnits
import com.o2z.subidash.light.data.GpsFix
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.RrValueAge
import com.o2z.subidash.light.data.TripState
import com.o2z.subidash.light.data.afterLinkLoss
import com.o2z.subidash.light.data.instantPer100
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.service.FuelCalc
import com.o2z.subidash.light.service.GuardState
import com.o2z.subidash.light.service.LogColumns
import com.o2z.subidash.light.service.LogRow
import com.o2z.subidash.light.service.RelayEngine
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.ObdPids
import com.o2z.subidash.light.ssm.ReadAges
import com.o2z.subidash.light.ssm.ReadingSource
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ui.InfoTexts
import com.o2z.subidash.light.ui.MetricCtx
import com.o2z.subidash.light.ui.Metrics
import com.o2z.subidash.light.ui.ReadingIssue
import com.o2z.subidash.light.ui.SensorDefinition
import com.o2z.subidash.light.ui.SensorRow
import com.o2z.subidash.light.ui.hourlyNote
import com.o2z.subidash.light.ui.label
import com.o2z.subidash.light.ui.reading
import com.o2z.subidash.light.ui.sensorRows
import com.o2z.subidash.light.ui.speedSourceLabel
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class DashboardReadingsTest {
    companion object {
        private val rear by lazy {
            RomRaider.parseBase(File("src/main/assets/romraider_ssm.json").readText()).first.single { it.id == "P15" }
        }
    }

    @Test fun reportFreezesReadingsWithSourcesAndAgeAtCapture() {
        val values = mutableMapOf(rear.id to 1.25)
        val polled = listOf(rear)
        val rows = listOf(SensorRow(rear, SensorDefinition.GENERAL, 0))
        val engine = EcuSnapshot(rpm = 1950, speedKmh = 0, speedSource = ReadingSource.CAN, sampleElapsedMs = 9900)
        val tcu = com.o2z.subidash.light.ssm.TcuSnapshot(atfC = 72, sampleElapsedMs = 7499)
        try {
            RrValueAge.note(polled, 9800)
            val snapshot = com.o2z.subidash.light.ui.reportReadings(
                engine, tcu, ReadingSource.ECU_SSM, rows, polled.groupBy { it.id }, values, emptySet(), 50000, 10000,
            )
            values[rear.id] = 9.75
            RrValueAge.clear()
            val report = com.o2z.subidash.light.service.ManualReport(emptyList(), "")
            assertEquals("", report.section())
            val text = report.copy(readings = snapshot).section()
            assertTrue(text.contains("rpm=1950  [ECU_SSM frame, fresh, 100 ms]"))
            assertTrue(text.contains("speed_kmh=0  [CAN, fresh, 100 ms]"))
            assertTrue(text.contains("atf_c=72  [TCU_SSM frame, stale, 2501 ms]"))
            assertTrue(text.contains("=1.25  [ECU_SSM, fresh, 200 ms]"))
            assertFalse(text.contains("9.75"))
            assertEquals(4, snapshot.lines.size)
        } finally {
            RrValueAge.clear()
        }
    }

    @Test fun matchingDefinitionDoesNotGuaranteeAFreshReading() {
        val row = SensorRow(rear, SensorDefinition.GENERAL, 0)
        val active = listOf(rear)
        try {
            RrValueAge.clear()
            assertEquals(ReadingSource.ECU_SSM, row.source)
            assertEquals(ReadingIssue.NOT_POLLED, row.reading(emptyList(), 1.0, false, 100).issue)
            assertEquals(ReadingIssue.MISSING, row.reading(active, null, false, 100).issue)
            RrValueAge.note(active, 100)
            assertEquals(0.0, row.reading(active, 0.0, false, 101).value!!, 0.0)
            assertEquals(ReadingIssue.INVALID, row.reading(active, Double.NaN, false, 101).issue)
            val rejected = row.reading(active, 1.0, true, 101)
            assertEquals(ReadingIssue.CONFLICT, rejected.issue)
            assertNull(rejected.value)
            val expired = row.reading(active, 1.0, false, 10_101)
            assertEquals(ReadingIssue.STALE, expired.issue)
            assertNull(expired.value)
            assertEquals(10_001L, expired.timing!!.ageMs)
        } finally {
            RrValueAge.clear()
        }
    }

    @Test fun aSharedIdCannotTransferTheReadingBetweenUnits() {
        val tcu = rear.copy(target = 2)
        val row = SensorRow(tcu, SensorDefinition.GENERAL, 1)
        assertEquals(ReadingSource.TCU_SSM, row.source)
        assertEquals(ReadingSource.TCU_FORMULA, row.copy(param = tcu.copy(addr = -1)).source)
        assertEquals(ReadingIssue.NOT_POLLED, row.reading(listOf(rear), 2.0, false, 100).issue)
        val duplicate = row.reading(listOf(rear, tcu), 2.0, false, 100)
        assertEquals(ReadingIssue.AMBIGUOUS, duplicate.issue)
        assertNull(duplicate.value)
    }

    @Test fun externalFeedsNeedNoSsmClockAndNamesCannotProveOrigin() {
        val obd = ObdPids.EXTRA.first().param()
        val rows = sensorRows(listOf(obd, obd.copy(externalSource = null)), emptyList())
        assertEquals(ReadingSource.OBD, rows[0].source)
        assertEquals(ReadingSource.UNKNOWN, rows[1].source)
        assertEquals(12.0, rows[0].reading(listOf(obd), 12.0, false, 1).value!!, 0.0)
        assertEquals(ReadingIssue.MISSING, rows[0].reading(listOf(obd), null, false, 1).issue)
    }

    @Test fun rearOxygenVoltageAloneNeverSuppliesAfr() {
        val bytes = byteArrayOf(0, 160.toByte())
        val addresses = intArrayOf(0x18, 0x19)
        assertArrayEquals(addresses, rear.addresses)
        assertEquals("V", rear.units)
        val values = RomRaider.decode(listOf(rear), addresses, bytes, listOf(rear))
        assertEquals(0.8, values.getValue("P15"), 0.0001)
        assertNull(EcuParams.decode(addresses, bytes, 1, elapsedNow = 1).afr)
    }

    @Test fun parkedSlowMissingAndMovingHaveDistinctConsumptionDisplays() {
        fun trip(speed: Double?) = TripState(instLh = 1.2, instSpeedKmh = speed, instPer100 = instantPer100(1.2, speed))
        assertEquals("На стоянке", trip(0.0).hourlyNote)
        assertNull(trip(0.0).instPer100)
        assertEquals("Скорость неизвестна", trip(null).hourlyNote)
        assertEquals("Ниже 20 км/ч", trip(19.99).hourlyNote)
        assertEquals(6.0, trip(20.0).instPer100!!, 0.0001)
        assertNull(trip(20.0).hourlyNote)
        assertEquals("Нет показаний", trip(20.0).afterLinkLoss().hourlyNote)
        assertNull(instantPer100(null, 60.0))
        assertEquals(0.0, instantPer100(0.0, 60.0)!!, 0.0)
        assertNull(FuelCalc.measuredLh(EcuSnapshot(), 1.0))
        assertEquals(0.0, FuelCalc.measuredLh(EcuSnapshot(rpm = 2000, injPwMs = 0f), 1.0)!!, 0.0)
    }

    @Test fun zeroSpeedHasASourceWhileMissingAndExpiredSpeedsDoNot() {
        val addr = intArrayOf(EcuParams.SPEED)
        fun sample(age: Int) = EcuParams.decode(addr, byteArrayOf(0), 1, ages = ReadAges(addr, intArrayOf(age)),
            elapsedNow = 1).withoutOldValues()
        assertEquals(ReadingSource.ECU_SSM, sample(0).speedSource)
        assertEquals(0, sample(0).speedKmh)
        assertNull(sample(60_000).speedSource)
        assertEquals("Нет показаний", sample(60_000).speedSourceLabel)
        assertEquals("Источник неизвестен", EcuSnapshot(speedKmh = 0).speedSourceLabel)
        val gps = GpsFix(0f, 0.0, 3f, 10, 1)
        assertEquals(0f, gps.measuredSpeedKmh!!, 0f)
        assertNull(gps.copy(speedKnown = false).measuredSpeedKmh)
    }

    @Test fun displayUnitsDoNotChangeTheSpeedUsedByRulesOrCsv() {
        val saved = Repo.live.value
        val miles = DistanceUnits.miles
        try {
            val e = EcuParams.decode(intArrayOf(EcuParams.SPEED), byteArrayOf(100), 1, elapsedNow = 100)
            Repo.live.value = e
            val ctx = MetricCtx(e, null, TripState(), null, GuardState(), emptyMap())
            val metric = Metrics.of("speed", emptyList())!!
            val column = LogColumns.all.single { it.key == "speed_kmh" }
            for (imperial in listOf(false, true)) {
                DistanceUnits.miles = imperial
                assertEquals(if (imperial) 62.137f else 100f, metric.read(ctx)!!, 0.001f)
                assertEquals(100f, RelayEngine.value("speed", 101)!!, 0f)
                assertEquals("100", column.get(LogRow(e, null, 0.0, null, ctx.guard)))
            }
        } finally {
            Repo.live.value = saved
            DistanceUnits.miles = miles
        }
    }

    @Test fun theNewCaptionsAndHelpHaveEnglishTranslations() {
        I18n.install(File("src/main/assets/i18n/en.tsv").readLines())
        try {
            I18n.english = true
            val help = listOf("home.afr", "home.speed", "home.per100", "Текущий расход")
                .flatMap { InfoTexts.byKey.getValue(it).let { info -> listOf(info.what, info.how) } }
            val labels = ReadingSource.entries.map { it.label } + ReadingIssue.entries.map { it.label } +
                listOf("Ниже 20 км/ч", "На стоянке", "Скорость неизвестна", "Источник скорости", "Поправка пробега по GPS")
            for (ru in labels + help) assertFalse(ru, tr(ru).any { it in 'А'..'я' || it == 'ё' })
        } finally {
            I18n.english = false
            I18n.install(emptyList())
        }
    }
}

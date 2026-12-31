package com.o2z.subidash.light

import com.o2z.subidash.light.data.MixtureDisplay
import com.o2z.subidash.light.data.MixtureUnit
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.TripState
import com.o2z.subidash.light.service.EngineGuard
import com.o2z.subidash.light.service.GuardState
import com.o2z.subidash.light.service.LogColumns
import com.o2z.subidash.light.service.LogRow
import com.o2z.subidash.light.ssm.*
import com.o2z.subidash.light.ui.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class MixtureDisplayTest {
    companion object {
        private val base by lazy { RomRaider.parseBase(File("src/main/assets/romraider_ssm.json").readText()) }
        private val front get() = base.first.single { it.id == "P58" }
        private val target get() = base.second.getValue("2F12044106").single { it.id == "E123" }
    }

    @Test fun bundledChannelsKeepMeasuredAndTargetSeparate() {
        val afr = base.second.values.flatten().first { it.id == "E115" }
        assertEquals(MixtureChannel.FRONT, mixtureChannel(front, SensorDefinition.GENERAL, true))
        assertEquals(MixtureChannel.TARGET_LAMBDA, mixtureChannel(target, SensorDefinition.EXACT, true))
        assertEquals(MixtureChannel.TARGET_AFR, mixtureChannel(afr, SensorDefinition.EXACT, true))
        assertEquals(11.76, MixtureUnit.AFR.from(0.8, MixtureUnit.LAMBDA), 0.00001)
        assertEquals(0.8, MixtureUnit.LAMBDA.from(11.76, MixtureUnit.AFR), 0.00001)
        assertEquals(0.8, MixtureUnit.LAMBDA.from(0.8, MixtureUnit.LAMBDA), 0.0)
        assertEquals("—", MixtureChannel.FRONT.text(null, MixtureUnit.LAMBDA))
        assertEquals("—", MixtureChannel.TARGET_AFR.text(Double.NaN, MixtureUnit.AFR))
    }

    @Test fun noInferenceFromXmlNamesWrongScaleOrOtherHardware() {
        for (scope in listOf(null, SensorDefinition.BORROWED, SensorDefinition.CUSTOM,
            SensorDefinition.XML_EXACT, SensorDefinition.XML_GENERAL, SensorDefinition.UNKNOWN)) {
            assertNull(mixtureChannel(front, scope, true))
            assertNull(mixtureChannel(target, scope, true))
        }
        assertNull(mixtureChannel(base.first.single { it.id == "P15" }, SensorDefinition.GENERAL, true))
        assertNull(mixtureChannel(front.copy(units = "V"), SensorDefinition.GENERAL, true))
        assertNull(mixtureChannel(front.copy(expr = RrExpr.parse("x/100")), SensorDefinition.GENERAL, true))
        assertNull(mixtureChannel(front.copy(target = 2), SensorDefinition.GENERAL, true))
        assertNull(mixtureChannel(front.copy(externalSource = ReadingSource.CAN), SensorDefinition.GENERAL, true))
        assertNull(mixtureChannel(target.copy(units = "fuel-air equivalence ratio"), SensorDefinition.EXACT, true))
        assertNull(mixtureChannel(target, SensorDefinition.EXACT, false))
    }

    @Test fun switchingUnitsAffectsCardsAndExtremaOnlyWhileRomAndSourceMatch() {
        val init = Repo.ecuInit.value
        val catalog = Repo.rrCatalog.value
        val preference = MixtureDisplay.preferLambda
        val rom = "2F12044106"
        try {
            Repo.ecuInit.value = EcuInit("", rom, byteArrayOf())
            MixtureDisplay.identify(rom, null)
            val source = TelemetryProvenance(TelemetrySource.ROMRAIDER_V370)
            val entry = TelemetryCatalogEntry(TelemetryEndpoint.ECU, target, source)
            Repo.rrCatalog.value = listOf(entry)
            val row = sensorRows(listOf(target), listOf(entry)).single()
            val snapshot = EcuSnapshot(timeMs = 1, lambda = 1f)
            val ctx = MetricCtx(snapshot, null, TripState(), null, GuardState(), mapOf(target.id to 0.8))
            val log = LogRow(snapshot, null, null, null, ctx.guard)
            val csv = LogColumns.offered().single { it.key == "afr" }
            for (lambda in listOf(false, true, false)) {
                MixtureDisplay.preferLambda = lambda
                val measured = Metrics.of("afr", emptyList())!!
                val requested = Metrics.ofParam(target)
                assertEquals(if (lambda) 1f else 14.7f, measured.read(ctx)!!, 0.0001f)
                assertEquals(if (lambda) 0.8f else 11.76f, requested.read(ctx)!!, 0.0001f)
                assertEquals(requested.text(requested.read(ctx)), row.displayText(0.8))
                assertEquals(requested.unit, row.displayUnit)
                assertEquals(measured.min, MixtureDisplay.front.range(10f to 20f).first, 0.0001f)
                assertEquals(measured.max, MixtureDisplay.front.range(10f to 20f).second, 0.0001f)
                assertEquals("14.70", csv.get(log))
                assertEquals(11.76f, EngineGuard.afrOf(ctx.rr.getValue(target.id).toFloat(), target.units)!!, 0.0001f)
            }
            MixtureDisplay.preferLambda = true
            MixtureDisplay.sourceChanged(true)
            assertEquals(MixtureUnit.AFR, MixtureDisplay.front)
            MixtureDisplay.sourceChanged(false)
            Repo.rrCatalog.value = listOf(entry, entry)
            assertNull(cardMixture(target))
            Repo.ecuInit.value = EcuInit("", "2F12D04106", byteArrayOf())
            assertNull(row.mixture)
            MixtureDisplay.identify("2F12D04106", null)
            assertFalse(MixtureDisplay.petrol)
            MixtureDisplay.identify(null, null)
            assertFalse(MixtureDisplay.petrol)
        } finally {
            MixtureDisplay.identify(null, null)
            Repo.ecuInit.value = init
            Repo.rrCatalog.value = catalog
            MixtureDisplay.preferLambda = preference
        }
    }

    @Test fun filterAndReadingKeysAreSpecificToControllerAndOccurrence() {
        val ecu = front
        val tcu = front.copy(target = 2)
        val rows = sensorRows(listOf(ecu, tcu, ecu), emptyList())
        assertEquals(3, rows.map { it.key }.distinct().size)
        assertEquals(listOf("all", "ecu", "tcu"), sensorFilters.keys.filter { key ->
            rows.any { it.param.inSensorGroup(key) }
        })
        assertEquals(ReadingIssue.AMBIGUOUS, rows.first().reading(listOf(ecu, tcu), 1.0, false, 1).issue)
    }
}

package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class RoughnessMonitorTest {
    private val monitor = RoughnessMonitor()
    private val init = ecu(0xfc)
    private fun ecu(mask: Int) = EcuInit("test", "test", ByteArray(48).apply { this[47] = mask.toByte() })
    private val ids = listOf("P63", "P64", "P69", "P70", "P151", "P152")
    private val params = definitions.filter { it.id in ids }
    private fun sample(second: Int, value: Double?, rpm: Int? = 1200, other: Double? = null,
                       source: EcuInit = init, selected: List<RrParam> = params): List<RoughnessReading> {
        val readings = buildMap {
            if (value != null) put("P63", value)
            if (other != null) put("P64", other)
        }
        val e = EcuSnapshot(sampleElapsedMs = (second + 1) * 1000L, rpm = rpm)
        return monitor.process(source, selected, FrameReadings(e, readings, null, emptyMap(), null))
    }

    @Test fun bundledUnsignedCountersRequireEachOriginalCapabilityAndConversion() {
        assertEquals(ids, RoughnessMonitor.supported(init, params).values.toList())
        assertTrue(RoughnessMonitor.supported(ecu(0), params).isEmpty())
        assertEquals(mapOf(2 to "P64", 6 to "P152"), RoughnessMonitor.supported(ecu(0x44), params))
        val raw = byteArrayOf(1, 2, 3, 4, 127, -2)
        val decoded = RomRaider.decode(params, intArrayOf(206, 207, 216, 217, 239, 248), raw, params)
        assertEquals(listOf(1.0, 2.0, 3.0, 4.0, 127.0, 254.0), ids.map { decoded[it] })
        val p = params.first()
        for (invalid in listOf(p.copy(units = "count"), p.copy(expr = RrExpr.parse("x/2")),
                p.copy(addr = 1), p.copy(target = 2), p.copy(capBit = 1), p.copy(storage = "int8"))) {
            assertTrue(RoughnessMonitor.supported(init, listOf(invalid)).isEmpty())
        }
    }

    @Test fun rollingMinuteUsesOnlyIncrementsAndFourStrokeCycles() {
        assertNull(sample(0, 12.0).single().increase)
        for (i in 1..59) sample(i, 12.0 + i / 10)
        val r = sample(60, 18.0).single()
        assertEquals(6, r.increase)
        assertEquals(60000L, r.durationMs)
        assertEquals(1.0, r.percent!!, 1e-9)
        assertEquals(r, sample(60, 120.0).single())
        for (i in 61..69) sample(i, 18.0)
        assertEquals(5, sample(70, 18.0).single().increase)
    }

    @Test fun aResetIsLocalAndDoesNotInferAWrap() {
        sample(0, 254.0, other = 2.0)
        val result = sample(1, 0.0, other = 5.0)
        assertNull(result[0].increase)
        assertEquals(3, result[1].increase)
        assertEquals(1, sample(2, 1.0).first().increase)
        assertTrue(sample(8, null).isEmpty())
        assertNull(sample(9, 100.0).single().increase)
    }

    @Test fun rpmHoleKeepsTheCountButHidesTheShareUntilItRollsOut() {
        for (i in 0..59) sample(i, 10.0, rpm = if (i == 20) null else 1200)
        val end = sample(60, 12.0).single()
        assertEquals(2, end.increase)
        assertNull(end.percent)
        for (i in 61..81) sample(i, 12.0)
        // The RPM gap at 20 s has expired, but the two counts at 60 s are still in the window.
        assertEquals(2.0 * 100 / 600, sample(82, 12.0).single().percent!!, 1e-9)
        for (i in 83..119) sample(i, 12.0)
        assertEquals(0.0, sample(120, 12.0).single().percent!!, 1e-9)
    }

    @Test fun integratedSpeedUsesTheWholeWindowAndNoShortExtrapolation() {
        for (i in 0..53) sample(i, 0.0, rpm = 1200 + i * 20)
        assertNull(sample(54, 3.0, rpm = 2280).single().percent)
        for (i in 55..59) sample(i, 3.0, rpm = 1200 + i * 20)
        assertEquals(1.0, sample(60, 9.0, rpm = 2400).single().percent!!, 1e-9)
    }

    @Test fun aStopNewSessionOrRemovedChannelInvalidatesHistory() {
        sample(0, 2.0)
        assertTrue(sample(1, 2.0, rpm = 0).isEmpty())
        assertNull(sample(2, 8.0).single().increase)
        assertNull(sample(3, 10.0, source = ecu(0xfc)).single().increase)
        assertTrue(sample(4, 99.0, selected = emptyList()).isEmpty())
        val r = sample(5, 99.0).single()
        assertNull(r.increase)
        assertTrue(r.fresh(11000L))
        assertFalse(r.fresh(11001L))
        assertTrue(GuardState(roughness = listOf(r)).afterLinkLoss().roughness.isEmpty())
    }

    @Test fun missingInvalidAndSparseCountersNeverTurnIntoZeroOrAFalseRise() {
        assertTrue(sample(0, null).isEmpty())
        for ((i, n) in listOf(-1.0, Double.NaN, 1.5, 256.0).withIndex()) assertTrue(sample(i + 1, n).isEmpty())
        sample(5, 10.0)
        for (i in 6..11) sample(i, null)
        assertNull(sample(12, 30.0).single().increase)
        assertTrue(monitor.process(init, params, null).isEmpty())
        assertNull(sample(13, 40.0).single().increase)
    }

    companion object {
        private val definitions by lazy { RomRaider.parseBase(File("src/main/assets/romraider_ssm.json").readText()).first }
    }
}

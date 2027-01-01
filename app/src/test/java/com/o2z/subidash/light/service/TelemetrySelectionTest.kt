package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.RrValueAge
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.RrDefinitions
import com.o2z.subidash.light.ssm.RrExpr
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TelemetryCatalogEntry
import com.o2z.subidash.light.ssm.TelemetryEndpoint
import com.o2z.subidash.light.ssm.TelemetryEndpointCatalog
import org.junit.Assert.*
import org.junit.Test

class TelemetrySelectionTest {
    private fun param(id: String, addr: Int, expression: String = "x") = RrParam(
        id, RrParam.Kind.EXT, 1, id, id, "", addr, 1, -1, "", "0", "",
        requireNotNull(RrExpr.parse(expression)), emptyList(), emptyMap(),
    )

    @Test fun switchingAddressAndFormulaKeepsEvenIdenticalIdsLocalToTheirEndpoint() {
        fun catalog(target: Int, addr: Int, expression: String): TelemetryEndpointCatalog {
            val endpoint = if (target == 2) TelemetryEndpoint.TCU else TelemetryEndpoint.ECU
            val rows = listOf(param("A", 9), param("A", addr), param("B", -1, expression))
            return TelemetryEndpointCatalog(endpoint, "0123456789", "012345",
                rows.map { TelemetryCatalogEntry(endpoint, it.copy(target = target)) })
        }
        val first = catalog(1, 10, "A*2")
        val edited = catalog(1, 11, "A+3")
        val transmission = catalog(2, 12, "A/2")
        fun check(catalog: TelemetryEndpointCatalog, addr: Int, expected: Double) {
            val (selected, read) = catalog.watchSelection(setOf("B"))
            val watch = TelemetrySelection(catalog.definitions, selected)
            assertEquals(setOf("A"), catalog.duplicateIds)
            assertArrayEquals(intArrayOf(addr), read)
            assertArrayEquals(read, watch.addresses)
            assertEquals(mapOf("B" to expected), watch.definitions.decode(selected, read, byteArrayOf(8)))
            assertTrue(watch.definitions.decode(selected, intArrayOf(9), byteArrayOf(8)).isEmpty())
        }
        check(first, 10, 16.0)
        check(edited, 11, 11.0)
        check(transmission, 12, 4.0)
        check(first, 10, 16.0)
    }

    @Test fun addressOrderAndGroupsIncludeDependenciesReferencesAndNonContiguousBytes() {
        val a = param("A", 350).copy(more = listOf(600), storage = "int16")
        val b = param("B", 222).copy(conversions = mapOf("test" to RrExpr.parse("x*3")!!))
        val c = param("C", -1, "[B:TEST]+A").copy(deps = listOf("A"))
        val d = param("D", 600).copy(bit = 1)
        val all = listOf(a, b, c, d)
        val watch = TelemetrySelection(RrDefinitions.from(all), listOf(d, c, a))
        assertArrayEquals(intArrayOf(600, 350, 222), watch.addresses)
        assertEquals(listOf(listOf(600), listOf(350, 600, 222), listOf(350, 600)), watch.groups.map { it.toList() })
        assertArrayEquals(intArrayOf(350, 600, 222), watch.addressesFor(c))
        assertEquals(listOf(350, 600, 222), watch.addressesOf(listOf(b, c, d)).toList())
        assertEquals(setOf(350, 600), watch.preferred(setOf("A")))
        assertArrayEquals(RomRaider.readList(watch.params, all), watch.addresses)
        val read = intArrayOf(222, 350, 600, 222)
        val raw = byteArrayOf(3, -1, -2, 7)
        assertEquals(mapOf("D" to 1.0, "C" to 19.0, "A" to -2.0), watch.definitions.decode(watch.params, read, raw))
        assertTrue(watch.definitions.decode(watch.params, read, raw.copyOf(2)).isEmpty())
        assertEquals(7.0, watch.definitions.decode(watch.params, read, raw.copyOf(3))["C"])
    }

    @Test fun aLargeCatalogIsIndexedOnceAndNeverCarriesReadingsBetweenFrames() {
        val params = List(12) { param("B$it", -1, "A$it+1") }
        val rows = params + List(288) { param("A$it", it) }
        var visits = 0
        val definitions = RrDefinitions.from(object : AbstractList<RrParam>() {
            override val size get() = rows.size
            override fun get(index: Int) = rows[index].also { visits++ }
        })
        val watch = TelemetrySelection(definitions, params)
        assertEquals(300, visits)
        repeat(20) { frame ->
            val raw = ByteArray(12) { (it + frame).toByte() }
            val decoded = definitions.decode(params, watch.addresses, raw)
            assertEquals((0..11).associate { "B$it" to (it + frame + 1.0) }, decoded)
            assertEquals(RomRaider.decode(params, watch.addresses, raw, rows), decoded)
        }
        assertEquals(300, visits)
    }

    @Test fun incompleteOrNonFiniteValuesCannotRenewAgeOrCountAsAnotherSample() {
        val a = param("TESTA", 1)
        val b = param("TESTB", 2)
        val sum = param("TESTSUM", -1, "TESTA+TESTB")
        val invalid = param("TESTBAD", 1, "x/0")
        val watch = TelemetrySelection(RrDefinitions.from(listOf(a, b)), listOf(a, sum, invalid))
        val ids = watch.params.map { it.id }
        RrValueAge.clear(ids)
        try {
            fun take(at: Long, fresh: Set<Int>, raw: ByteArray = byteArrayOf(2, 3)) =
                watch.decodeFresh(watch.addresses, raw, fresh, at, 200)
            assertEquals(mapOf(a.id to 2.0, sum.id to 5.0), take(1000, setOf(1, 2)))
            assertEquals(mapOf(a.id to 2.0), take(1100, setOf(1)))
            assertTrue(take(1150, setOf(2)).isEmpty())
            assertEquals(mapOf(a.id to 9.0), take(1200, setOf(1, 2), byteArrayOf(9)))
            assertEquals(RrValueAge.Timing(1, 10.0, false), RrValueAge.timing(a, 1201))
            assertEquals(RrValueAge.Timing(201, null, true), RrValueAge.timing(sum, 1201))
            assertNull(RrValueAge.timing(invalid, 1201))
        } finally {
            RrValueAge.clear(ids)
        }
    }

    @Test fun cyclesMissingInputsAndCrankingStillSuppressCalculatedValues() {
        val rpm = param("P8", 5, "x*10")
        val load = param("LOAD", -1, "600/P8").copy(deps = listOf("P8"))
        val params = listOf(load, param("CYCLE", -1, "CYCLE+1"), param("MISSING", -1, "OTHER"))
        val defs = RrDefinitions.from(params + rpm)
        val read = defs.readList(params)
        assertArrayEquals(intArrayOf(5), read)
        assertTrue(defs.decode(params, read, byteArrayOf(29)).isEmpty())
        assertEquals(mapOf("LOAD" to 2.0), defs.decode(params, read, byteArrayOf(30)))
    }

    @Test fun guardChecksTrustAndAgeWithoutSubstitutingCacheForAnAbsentFrameValue() {
        val p = param("TESTFB", 1)
        val values = mapOf(p.id to -2.0, "OTHER" to 5.0)
        try {
            RrValueAge.note(listOf(p), 100, 50)
            val frame = GuardReadings(emptyMap(), values, emptySet(), 150)
            assertNull(frame[p.id])
            assertEquals(-2.0, frame.live(p.id))
            assertEquals(-2.0, GuardReadings(null, values, emptySet(), 150)[p.id])
            assertNull(GuardReadings(null, values, setOf(p.id), 150)[p.id])
            assertNull(GuardReadings(null, values, emptySet(), 151)[p.id])
            assertNull(GuardReadings(null, values, emptySet(), 99)[p.id])
            assertEquals(5.0, GuardReadings(null, values, emptySet(), 151)["OTHER"])
            assertEquals(0.0, GuardReadings(mapOf(p.id to 0.0), values, emptySet(), 150)[p.id])
        } finally {
            RrValueAge.clear(listOf(p.id))
        }
    }
}

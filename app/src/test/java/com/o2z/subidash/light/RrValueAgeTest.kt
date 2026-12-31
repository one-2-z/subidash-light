package com.o2z.subidash.light

import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.RrValueAge
import com.o2z.subidash.light.service.evictTelemetryValues
import com.o2z.subidash.light.ssm.RomRaider
import java.io.File
import com.o2z.subidash.light.ssm.RrExpr
import com.o2z.subidash.light.ssm.RrParam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RrValueAgeTest {
    private fun param(id: String, units: String) = RrParam(
        id = id, kind = RrParam.Kind.EXT, target = 1,
        name = id, nameEn = id, desc = "", addr = 0xFF1000, len = 1, bit = -1,
        units = units, format = "0", storage = "", expr = RrExpr.parse("x"),
        deps = emptyList(), conversions = emptyMap(),
    )

    @Test fun repeatsOfTheCacheDoNotCountAndAStaleSeriesStartsOver() {
        val p = param("TIMED", "kPa")
        try {
            fun read(at: Long) = RrValueAge.note(listOf(p), at)
            read(1_000)
            read(1_000)
            assertEquals(null, RrValueAge.timing(p, 1_001)?.hz)
            read(1_200)
            read(1_500)
            repeat(100) { RrValueAge.fresh(mapOf(p.id to 5.0), 1_900) }
            assertEquals(RrValueAge.Timing(400, 4.0, false), RrValueAge.timing(p, 1_900))
            assertEquals(RrValueAge.Timing(10_001, null, true), RrValueAge.timing(p, 11_501))
            read(12_000)
            assertEquals(null, RrValueAge.timing(p, 12_000)?.hz)
            repeat(32) { read(13_000 + 100L * it) }
            assertEquals(10.0, RrValueAge.timing(p, 16_100)?.hz)
            assertEquals(null, RrValueAge.timing(p.copy(target = 2), 16_100))
            read(100)
            assertEquals(null, RrValueAge.timing(p, 100)?.hz)
            RrValueAge.clear(listOf(p.id))
            assertEquals(null, RrValueAge.timing(p, 101))
        } finally {
            RrValueAge.clear()
        }
    }

    @Test fun aValueExpiresFromItsLastSuccessfulRead() {
        RrValueAge.clear()
        try {
            RrValueAge.note(listOf(param("E1", "kPa")), nowMs = 1_000L)
            assertTrue(RrValueAge.isFresh("E1", nowMs = 11_000L))
            assertFalse(RrValueAge.isFresh("E1", nowMs = 11_001L))
            assertEquals(emptyMap<String, Double>(), RrValueAge.fresh(mapOf("E1" to 22.0), nowMs = 11_001L))
        } finally {
            RrValueAge.clear()
        }
    }

    @Test fun bundledOilTemperatureUsesTheSameHoldAsImportedCelsiusAndHonorsSlowerPolls() {
        val base = RomRaider.parseBase(File("src/main/assets/romraider_ssm.json").readText())
        val oil = base.first.first { it.id == "P122" }
        try {
            RrValueAge.note(listOf(oil), nowMs = 1_000)
            assertTrue(RrValueAge.isFresh(oil.id, 31_000))
            assertFalse(RrValueAge.isFresh(oil.id, 31_001))
            RrValueAge.note(listOf(oil), nowMs = 1_000, expectedAgeMs = 45_000)
            assertTrue(RrValueAge.isFresh(oil.id, 46_000))
            assertFalse(RrValueAge.isFresh(oil.id, 46_001))
        } finally {
            RrValueAge.clear(listOf(oil.id))
        }
    }

    @Test fun evictingAnExpiredDefinitionCannotMakeItsCachedValueVisibleAgain() {
        val dropped = param("TEST_DROP", "kPa")
        val kept = param("TEST_KEEP", "kPa")
        val original = Repo.rrValues.value
        try {
            Repo.rrValues.value = mapOf(dropped.id to 42.0, kept.id to 12.0, "OBD_5C" to 90.0)
            RrValueAge.note(listOf(dropped), nowMs = 1_000)
            RrValueAge.note(listOf(kept), nowMs = 12_000)
            val expected = mapOf(kept.id to 12.0, "OBD_5C" to 90.0)
            assertEquals(expected, RrValueAge.fresh(Repo.rrValues.value, 12_100))
            evictTelemetryValues(listOf(dropped))
            assertEquals(expected, Repo.rrValues.value)
            assertEquals(expected, RrValueAge.fresh(Repo.rrValues.value, 12_100))
            assertEquals(null, RrValueAge.ageMs(dropped.id, 12_100))
            assertEquals(100L, RrValueAge.ageMs(kept.id, 12_100))
        } finally {
            Repo.rrValues.value = original
            RrValueAge.clear(listOf(dropped.id, kept.id))
        }
    }

    @Test fun temperaturesHaveALongerHoldAndUntrackedSourcesKeepTheirOwnPolicy() {
        RrValueAge.clear()
        try {
            RrValueAge.note(listOf(param("E_TEMP", "°C")), nowMs = 1_000L)
            assertTrue(RrValueAge.isFresh("E_TEMP", nowMs = 31_000L))
            assertFalse(RrValueAge.isFresh("E_TEMP", nowMs = 31_001L))
            assertTrue(RrValueAge.isFresh("OBD_COOLANT", nowMs = 90_000L))
        } finally {
            RrValueAge.clear()
        }
    }
}

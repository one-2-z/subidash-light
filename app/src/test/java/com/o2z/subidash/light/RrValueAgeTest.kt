package com.o2z.subidash.light

import com.o2z.subidash.light.data.RrValueAge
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

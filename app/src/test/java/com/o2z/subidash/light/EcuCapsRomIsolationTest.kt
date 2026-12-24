package com.o2z.subidash.light

import com.o2z.subidash.light.data.EcuCaps
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.RrExpr
import com.o2z.subidash.light.ssm.RrParam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EcuCapsRomIsolationTest {
    @Test fun forcedBitsAreReadOnlyFromTheExactRomKey() {
        val json = """{"52421A4007":["8.1","9.3"],"6202154007":["8.2"]}"""

        assertEquals(setOf(8 to 1, 9 to 3), EcuCaps.parseForced(json, "52421a4007"))
        assertEquals(setOf(8 to 2), EcuCaps.parseForced(json, "6202154007"))
        assertTrue(EcuCaps.parseForced(json, "52521A4007").isEmpty())
    }

    @Test fun staleRawInitIsNotPresentedForAnotherOrDisconnectedRom() {
        val old = EcuInit("AA", "52421A4007", byteArrayOf(0))
        val current = EcuInit("AA", "6202154007", byteArrayOf(0))

        assertEquals(null, EcuCaps.rawForLiveRom(current, old))
        assertEquals(null, EcuCaps.rawForLiveRom(null, old))
        assertEquals(old, EcuCaps.rawForLiveRom(old.copy(romId = "52421a4007"), old))
    }

    @Test fun applyingOverridesCopiesCapabilitiesAndIgnoresOutOfRangeBits() {
        val original = EcuInit("AA", "52421A4007", byteArrayOf(0, 0))
        val applied = EcuCaps.apply(original, setOf(8 to 1, 9 to 7, 10 to 0, 8 to 9))

        assertEquals(2, original.capabilities.size)
        assertEquals(0, original.capabilities[0].toInt())
        assertEquals(2, applied.capabilities[0].toInt())
        assertEquals(128, applied.capabilities[1].toInt() and 0xFF)
        assertNotSame(original.capabilities, applied.capabilities)
        assertFalse(original.supports(8, 1))
        assertTrue(applied.supports(8, 1))
    }

    @Test fun hiddenCapabilitiesAreComputedOnlyFromTheSuppliedRomCatalogue() {
        fun p(id: String, target: Int = 1) = RrParam(
            id = id, kind = RrParam.Kind.STD, target = target, name = id, nameEn = id, desc = "", addr = 0x10, len = 1,
            bit = -1, units = "", format = "0", storage = "", expr = RrExpr.parse("x"), deps = emptyList(),
            conversions = emptyMap(), capByte = 8, capBit = 1,
        )
        val init = EcuInit("AA", "52421A4007", byteArrayOf(0))

        val hidden = EcuCaps.hidden(init, listOf(p("CURRENT"), p("BOTH", 3), p("TCU_ONLY", 2)))

        assertEquals(listOf("CURRENT", "BOTH"), hidden.single().names)
        assertEquals(8, hidden.single().byte)
        assertEquals(1, hidden.single().bit)
    }
}

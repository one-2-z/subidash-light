package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.RrExpr
import com.o2z.subidash.light.ssm.RrParam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RomRaiderRomIsolationTest {
    @Test fun bundledExtendedDefinitionsDoNotLeakBetween524And620() {
        val base = RomRaider.parseBase(java.io.File("src/main/assets/romraider_ssm.json").readText())
        val byRom = base.second
        val baseRoms = byRom.keys

        assertTrue(RomRaider.extendedForRom("52421A4007", byRom, baseRoms).isEmpty())
        assertEquals(42, RomRaider.extendedForRom("6202154007", byRom, baseRoms).size)
        assertEquals(42, RomRaider.extendedForRom("52521A4007", byRom, baseRoms).size)
    }

    @Test fun onlyUnknownRomMayBorrowAnIdentifiedSibling() {
        val base = RomRaider.parseBase(java.io.File("src/main/assets/romraider_ssm.json").readText())
        val borrowed = RomRaider.extendedForRom("2A04446405", base.second, base.second.keys)

        assertTrue(borrowed.isNotEmpty())
        assertTrue(borrowed.all { it.desc.contains(RomRaider.SIBLING_NOTE) })
        assertFalse(RomRaider.extendedForRom("2A04446305", base.second, base.second.keys).any { it.desc.contains(RomRaider.SIBLING_NOTE) })
    }

    private fun param(id: String, addr: Int, deps: List<String> = emptyList()) = RrParam(
        id = id, kind = RrParam.Kind.STD, target = 1, name = id, nameEn = id, desc = "", addr = addr, len = 1,
        bit = -1, units = "", format = "0", storage = "", expr = RrExpr.parse(if (deps.isEmpty()) "x" else deps.joinToString("+") { it })!!,
        deps = deps, conversions = emptyMap(),
    )

    @Test fun watchFormulaDependenciesComeOnlyFromTheCurrentRomCatalogue() {
        val currentDependency = param("P12", 0x12)
        val otherRomOnly = param("E51", 0xFF6A30)
        val formula = param("CALC", -1, listOf("P12", "E51"))

        val (watched, addresses) = RomRaider.watchSelection(listOf(formula, currentDependency), setOf("CALC"))

        assertEquals(listOf("CALC"), watched.map { it.id })
        assertEquals(listOf(0x12), addresses.toList())
        assertFalse(addresses.contains(otherRomOnly.addr))
    }

    @Test fun clearingWatchEvictsItsCachedIdsButPreservesUnrelatedValues() {
        val available = listOf(param("P12", 0x12), param("CUSTOM", 0xFFB040))
        val cached = mapOf("P12" to 12.0, "CUSTOM" to 1.0, "OTHER_UNIT" to 99.0)

        assertEquals(mapOf("OTHER_UNIT" to 99.0), RomRaider.evictWatchValues(cached, available))
    }
}

package com.o2z.subidash.light

import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.service.TelemetryCsvMetadata
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.RomRaiderXml
import com.o2z.subidash.light.ssm.RrExpr
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TelemetryCatalogEntry
import com.o2z.subidash.light.ssm.TelemetryEndpoint
import com.o2z.subidash.light.ssm.TelemetryProvenance
import com.o2z.subidash.light.ssm.TelemetrySource
import com.o2z.subidash.light.ui.SensorDefinition
import com.o2z.subidash.light.ui.sensorRows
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

    @Test fun iamUsesOnlyTheExactRomAndKeepsTheDeclaredWidthAndScale() {
        val (std, byRom) = RomRaider.parseBase(java.io.File("src/main/assets/romraider_ssm.json").readText())
        fun available(rom: String, caps: ByteArray = byteArrayOf()) = RomRaider.availableBaseFrom(
            com.o2z.subidash.light.ssm.EcuInit("A00000", rom, caps), false, "stock", std, byRom, byRom.keys,
        )
        val sf = available("1904400505")
        val iam = sf.single { it.id == "JECS_IAM" }
        assertEquals(listOf(0x80224A), iam.addresses.toList())
        fun read(raw: Int) = RomRaider.decode(listOf(iam), iam.addresses, byteArrayOf(raw.toByte()), sf)[iam.id]
        assertEquals(0.5, read(8)!!, 1e-9)
        assertEquals(null, read(255))
        assertFalse(sf.any { it.id == "E1" })
        val advertised = available("1904400505", ByteArray(48).apply { this[47] = 1 })
        assertTrue(advertised.any { it.id == "P90" && it.addr == 0xF9 && it.size == 1 })
        assertFalse(advertised.any { it.id == iam.id })
        assertFalse(available("1904400506").any { it.id == iam.id })
        val e1 = available("1B04400405").single { it.id == "E1" }
        assertEquals(listOf(0x20118), e1.addresses.toList())
        assertEquals("raw ecu value", e1.units)
        assertFalse(available("1B04400F05").any { it.id == "E1" })
        val legacy = available("6202154007").single { it.id == "E31" }
        assertEquals(0xFF2518, legacy.addr)
        assertEquals(4, legacy.size)
        assertEquals("float", legacy.storage)
    }

    @Test fun evidenceStaysWithTheCheckedRomAndDefinitionInTheCsv() {
        val (base, roms) = RomRaider.parseBase(java.io.File("src/main/assets/romraider_ssm.json").readText())
        val checked = setOf("P2", "P4", "P10", "P11", "P30", "P46")
        val std = base.filter { it.id in checked || it.id == "P12" }
        val xml = RomRaiderXml.parse("""
            <parameter id="P2" name="User" rom="6202154007"><address>0x08</address>
            <conversions><conversion units="C" expr="x"/></conversions></parameter>
        """.trimIndent())
        val original = RomRaiderXml.merge(std, roms, emptyList())
        val edited = RomRaiderXml.merge(std, roms, listOf("mine.xml" to xml))
        fun evidence(rom: String, ssm: String = "A21002", merged: RomRaiderXml.Merged = original): Map<String, String> {
            val defs = RomRaider.resolveForRom(merged.all, merged.scopedByRom[rom].orEmpty())
            val rows = RomRaider.availableBaseFrom(
                EcuInit(ssm, rom, ByteArray(6) { -1 }), false, "stock", defs, merged.byRom, roms.keys,
            )
            val sources = RomRaider.provenanceForResolved(
                rows, rows, emptyList(), merged, rom, emptyList(), "370", "", "", "", ssm,
            )
            val comment = TelemetryCsvMetadata.comment(rows, sources, 0, mapOf("ECU" to (rom to ssm)))!!
            val params = org.json.JSONObject(comment.substringAfter(": ")).getJSONArray("parameters")
            return (0 until params.length()).map { params.getJSONObject(it) }
                .filter { it.getString("evidence_level") == "CONFIRMED" }
                .associate {
                    assertEquals(rom, it.getString("evidence_rom_id"))
                    assertTrue(it.getString("source_artifact").isNotBlank())
                    assertTrue(it.getString("evidence_reference").isNotBlank())
                    it.getString("id") to it.getString("evidence_kind")
                }
        }

        assertEquals(mapOf("P12" to "APPLICATION_TEST", "JECS_IAM" to "APPLICATION_TEST"), evidence("1904400505"))
        val replay = checked.associateWith { "REPLAY_TEST" }
        assertEquals(replay, evidence("52421A4007"))
        assertEquals(replay, evidence("6202154007"))
        assertEquals(replay - "P2", evidence("6202154007", merged = edited))
        assertTrue(evidence("6202154007", "A21003").isEmpty())
        assertTrue(evidence("6202154008").isEmpty())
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

    @Test fun mixedRomLabelsAreAvailableBeforeSelectionAndChangeWithTheRom() {
        val donor = "2A04446305"
        val current = "2A04446405"
        val first = param("E1", 0x120).copy(kind = RrParam.Kind.EXT)
        val second = first.copy(id = "E2", addr = 0x124)
        val base = mapOf(donor to listOf(first, second))
        val xml = RomRaiderXml.parse("""
            <ecuparam id="E1" name="Local" target="1"><ecu id="$current"><address>0x200</address></ecu>
            <conversions><conversion units="kPa" expr="x"/></conversions></ecuparam>
        """.trimIndent())
        val merged = RomRaiderXml.merge(emptyList(), base, listOf("local.xml" to xml))
        val file = com.o2z.subidash.light.data.EcuDefs.Loaded(
            com.o2z.subidash.light.data.EcuDefs.Entry("local.xml", "local.xml"), xml, null, sha256 = "test",
        )
        fun rows(rom: String) = RomRaider.extendedForRom(rom, merged.byRom, base.keys).let { available ->
            val sources = RomRaider.provenanceForResolved(
                available, available, emptyList(), merged, rom, listOf(file), "370", "", "", "",
            )
            sensorRows(available, available.zip(sources) { p, origin -> TelemetryCatalogEntry(TelemetryEndpoint.ECU, p, origin) })
        }

        val mixed = rows(current)
        assertEquals(listOf(0x200, 0x124), mixed.map { it.param.addr })
        assertEquals(listOf(SensorDefinition.XML_EXACT, SensorDefinition.BORROWED), mixed.map { it.definition })
        assertTrue(mixed.last().definition!!.caution)
        val exact = rows(donor)
        assertEquals(listOf(SensorDefinition.EXACT, SensorDefinition.EXACT), exact.map { it.definition })
        assertFalse(exact.last().definition!!.caution)

        I18n.install(java.io.File("src/main/assets/i18n/en.tsv").readLines())
        try {
            val labels = listOf(exact.last(), mixed.first(), mixed.last()).map { it.definition!!.label }
            I18n.english = false
            assertEquals(listOf("Для этого ROM", "XML для этого ROM", "Из соседнего ROM"), labels.map(::tr))
            I18n.english = true
            assertEquals(listOf("For this ROM", "XML for this ROM", "Borrowed from a related ROM"), labels.map(::tr))
        } finally {
            I18n.english = false
            I18n.install(emptyList())
        }
    }

    @Test fun missingLineageOrAnotherUnitsRowCannotConfirmAnAddress() {
        val ecu = param("E1", 0x100).copy(kind = RrParam.Kind.EXT)
        val tcu = ecu.copy(target = 2)
        val entry = TelemetryCatalogEntry(TelemetryEndpoint.TCU, tcu, TelemetryProvenance(TelemetrySource.ROMRAIDER_V370))
        val borrowed = ecu.copy(desc = RomRaider.SIBLING_NOTE)
        val can = param("CAN", 0x120)
        val rows = sensorRows(listOf(ecu, borrowed, tcu, can), listOf(entry, null, entry))
        assertEquals(listOf(SensorDefinition.UNKNOWN, SensorDefinition.BORROWED, SensorDefinition.EXACT, null),
            rows.map { it.definition })
    }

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

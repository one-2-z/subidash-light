package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.RrExpr
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.ActiveObdSsm2Catalog
import com.o2z.subidash.light.ssm.TelemetryEndpoint
import com.o2z.subidash.light.ssm.TelemetryEvidence
import com.o2z.subidash.light.ssm.TelemetryEvidenceKind
import com.o2z.subidash.light.ssm.TelemetryEvidenceLevel
import com.o2z.subidash.light.ssm.TelemetryProvenance
import com.o2z.subidash.light.ssm.TelemetrySource
import com.o2z.subidash.light.ssm.UnifiedTelemetryCatalog
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedTelemetryCatalogTest {
    private fun param(id: String, target: Int, addr: Int, expr: String = "x", len: Int = 1) = RrParam(
        id = id,
        kind = RrParam.Kind.STD,
        target = target,
        name = id,
        nameEn = id,
        desc = "",
        addr = addr,
        len = len,
        bit = -1,
        units = "",
        format = "0",
        storage = "",
        expr = RrExpr.parse(expr),
        deps = emptyList(),
        conversions = emptyMap(),
    )

    @Test fun wrapsResolvedDefinitionsWithoutChangingAddressClosureOrDecodeSemantics() {
        val rpm = param("P8", 1, 0x0E, "x/4", len = 2)
        val maf = param("P12", 1, 0x13, "x/100", len = 2)
        val load = param("P200", 1, -1, "P12*60/P8").copy(deps = listOf("P8", "P12"))
        val resolved = listOf(rpm, maf, load)

        val catalog = UnifiedTelemetryCatalog.fromResolvedRomRaider(
            ecuRomId = "52421a4007",
            ecuSsmId = "A21002",
            ecuDefinitions = resolved,
        )

        assertEquals("52421A4007", catalog.ecu.romId)
        assertEquals(listOf("P8", "P12", "P200"), catalog.ecu.entries.map { it.id })
        val addresses = catalog.ecu.readAddressesFor(setOf("P200"))
        assertEquals(listOf(0x0E, 0x0F, 0x13, 0x14), addresses)
        val decoded = RomRaider.decode(listOf(load), addresses.toIntArray(), byteArrayOf(0x2E, 0xE0.toByte(), 0x0B, 0xB8.toByte()), resolved)
        assertEquals(0.6, decoded["P200"]!!, 0.000001)
        assertSame(load, catalog.find(TelemetryEndpoint.ECU, "P200")!!.definition)
        assertNull(catalog.tcu)
    }

    @Test fun catalogWatchSelectionMatchesLegacyResolverByteForByteAndInOrder() {
        val rpm = param("P8", 1, 0x0E, "x/4", len = 2)
        val maf = param("P12", 1, 0x13, "x/100", len = 2)
        val load = param("P200", 1, -1, "P12*60/P8").copy(deps = listOf("P8", "P12"))
        val duplicate = param("P8", 1, 0x40)
        val resolved = listOf(rpm, maf, load, duplicate)
        val selectedIds = setOf("P200", "P8")
        val legacy = RomRaider.watchSelection(resolved, selectedIds)
        val catalog = UnifiedTelemetryCatalog.fromResolvedRomRaider(
            ecuRomId = "52421A4007",
            ecuSsmId = "A21002",
            ecuDefinitions = resolved,
        )

        val migrated = catalog.ecu.watchSelection(selectedIds)
        assertEquals(legacy.first, migrated.first)
        assertArrayEquals(legacy.second, migrated.second)
        assertEquals(listOf(0x0E, 0x0F, 0x40, 0x13, 0x14), migrated.second.toList())

        val tcuSpeed = param("P8", 2, 0x4F, "x/2", len = 2)
        val tcuGear = param("P_GEAR", 2, -1, "P8*2").copy(deps = listOf("P8"))
        val tcuDefinitions = listOf(tcuSpeed, tcuGear)
        val tcuCatalog = UnifiedTelemetryCatalog.fromResolvedRomRaider(
            ecuRomId = "52421A4007",
            ecuSsmId = "A21002",
            ecuDefinitions = resolved,
            tcuRomId = "1234567890",
            tcuSsmId = "B00001",
            tcuDefinitions = tcuDefinitions,
        ).tcu!!
        val tcuLegacy = RomRaider.watchSelection(tcuDefinitions, setOf("P_GEAR"))
        val tcuMigrated = tcuCatalog.watchSelection(setOf("P_GEAR"))
        assertEquals(tcuLegacy.first, tcuMigrated.first)
        assertArrayEquals(tcuLegacy.second, tcuMigrated.second)
        assertEquals(listOf(0x4F, 0x50), tcuMigrated.second.toList())
    }

    @Test fun ecuAndTcuMayReuseAnIdWithoutSharingNamespaces() {
        val ecuP8 = param("P8", 1, 0x0E, "x/4")
        val tcuP8 = param("P8", 2, 0x4F, "x*32")
        val catalog = UnifiedTelemetryCatalog.fromResolvedRomRaider(
            ecuRomId = "52421A4007",
            ecuSsmId = "A21002",
            ecuDefinitions = listOf(ecuP8),
            tcuRomId = "1234567890",
            tcuSsmId = "B00001",
            tcuDefinitions = listOf(tcuP8),
        )

        assertSame(ecuP8, catalog.find(TelemetryEndpoint.ECU, "P8")!!.definition)
        assertSame(tcuP8, catalog.find(TelemetryEndpoint.TCU, "P8")!!.definition)
        assertEquals(0x0E, catalog.find(TelemetryEndpoint.ECU, "P8")!!.readAddresses.single())
        assertEquals(0x4F, catalog.find(TelemetryEndpoint.TCU, "P8")!!.readAddresses.single())
    }

    @Test fun formulaDependenciesNeverResolveAcrossEndpointNamespaces() {
        val ecuLoad = param("P200", 1, -1, "P8*2").copy(deps = listOf("P8"))
        val tcuP8 = param("P8", 2, 0x4F, "x*32")
        val catalog = UnifiedTelemetryCatalog.fromResolvedRomRaider(
            ecuRomId = "52421A4007",
            ecuSsmId = "A21002",
            ecuDefinitions = listOf(ecuLoad),
            tcuRomId = "1234567890",
            tcuSsmId = "B00001",
            tcuDefinitions = listOf(tcuP8),
        )

        assertTrue(catalog.ecu.readAddressesFor(setOf("P200")).isEmpty())
        assertEquals(listOf(0x4F), catalog.tcu!!.readAddressesFor(setOf("P8")))
    }

    @Test fun sharedRomRaiderTargetThreeRemainsOnEngineEndpoint() {
        val shared = param("P_SHARED", 3, 0x22)
        val catalog = UnifiedTelemetryCatalog.fromResolvedRomRaider(
            ecuRomId = "52421A4007",
            ecuSsmId = "A21002",
            ecuDefinitions = listOf(shared),
        )

        assertNotNull(catalog.find(TelemetryEndpoint.ECU, "P_SHARED"))
        assertNull(catalog.find(TelemetryEndpoint.TCU, "P_SHARED"))
    }

    @Test fun provenanceKeepsSourceAndEvidenceStrengthSeparate() {
        val definition = param("P8", 1, 0x0E)
        val provenance = TelemetryProvenance(
            source = TelemetrySource.ROMRAIDER_V370,
            sourceVersion = "370",
            sourceArtifact = "logger_METRIC_EN_v370.xml.gz",
            evidence = TelemetryEvidence(
                level = TelemetryEvidenceLevel.INFERRED,
                kind = TelemetryEvidenceKind.SOURCE_DEFINITION,
                artifact = "RomRaider logger v370 SSM definition",
                reference = "P8 definition",
                note = "Confirms the upstream definition exists, not that this live ECU supports the address or scaling.",
            ),
        )
        val catalog = UnifiedTelemetryCatalog.fromResolvedRomRaider(
            ecuRomId = "52421A4007",
            ecuSsmId = "A21002",
            ecuDefinitions = listOf(definition),
            provenance = { _, _ -> provenance },
        )

        val got = catalog.find(TelemetryEndpoint.ECU, "P8")!!.provenance
        assertEquals(TelemetrySource.ROMRAIDER_V370, got.source)
        assertEquals(TelemetryEvidenceLevel.INFERRED, got.evidence.level)
        assertTrue(got.evidence.note.contains("not that this live ECU supports"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun knownEvidenceMustPointToAnArtifactAndReference() {
        TelemetryEvidence(
            level = TelemetryEvidenceLevel.INFERRED,
            kind = TelemetryEvidenceKind.SOURCE_DEFINITION,
        )
    }

    @Test fun knownTcuIdentityMayHaveAnEmptyResolvedCatalogue() {
        val catalog = UnifiedTelemetryCatalog.fromResolvedRomRaider(
            ecuRomId = "52421A4007",
            ecuSsmId = "A21002",
            ecuDefinitions = emptyList(),
            tcuRomId = "1234567890",
            tcuSsmId = "B00001",
        )

        assertNotNull(catalog.tcu)
        assertTrue(catalog.tcu!!.entries.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesToPlaceTcuDefinitionInEcuCatalogue() {
        UnifiedTelemetryCatalog.fromResolvedRomRaider(
            ecuRomId = "52421A4007",
            ecuSsmId = "A21002",
            ecuDefinitions = listOf(param("T_ATF", 2, 0x56)),
        )
    }

    @Test fun retainsBaseAndCustomIdCollisionsLikeTheExistingResolver() {
        val base = param("P8", 1, 0x0E)
        val custom = param("P8", 1, 0x0F)
        val catalog = UnifiedTelemetryCatalog.fromResolvedRomRaider(
            ecuRomId = "52421A4007",
            ecuSsmId = "A21002",
            ecuDefinitions = listOf(base, custom),
        )

        assertEquals(listOf("P8", "P8"), catalog.ecu.entries.map { it.id })
        assertEquals(setOf("P8"), catalog.ecu.duplicateIds)
        assertSame(custom, catalog.ecu.find("P8")!!.definition)
        assertEquals(listOf(0x0E, 0x0F), catalog.ecu.readAddressesFor(setOf("P8")))
    }

    @Test fun provenanceCanDifferForDuplicateIdOccurrencesWithoutIdBasedCollapsing() {
        val bundled = param("P8", 1, 0x0E)
        val custom = param("P8", 1, 0x0F)
        val catalog = UnifiedTelemetryCatalog.fromResolvedRomRaider(
            ecuRomId = "52421A4007",
            ecuSsmId = "A21002",
            ecuDefinitions = listOf(bundled, custom),
            provenance = { _, row ->
                if (row === bundled) TelemetryProvenance(source = TelemetrySource.ROMRAIDER_V370, sourceArtifact = "assets/romraider_ssm.json")
                else TelemetryProvenance(source = TelemetrySource.CUSTOM_ECU_RAM, sourceArtifact = "custom ECU RAM")
            },
        )

        assertEquals(listOf(TelemetrySource.ROMRAIDER_V370, TelemetrySource.CUSTOM_ECU_RAM), catalog.ecu.entries.map { it.provenance.source })
        assertSame(bundled, catalog.ecu.entries[0].definition)
        assertSame(custom, catalog.ecu.entries[1].definition)
    }

    @Test fun importsActiveObdSsm2MetadataWithoutPromotingItToEndpointPollDefinitions() {
        val activeObd = ActiveObdSsm2Catalog.parse(
            """
            {
              "1": {"title":"Coolant Temperature","alias":"Coolant","exportable":true,"valueType":"temperature","unitLabel":"°C","decimalPrec":0,
                    "SSM2":{"ecuReg":"000008","rsize":1,"bytenr":1,"bitnr":7,"formula":"-40"}},
              "2": {"title":"MAF","alias":"MAF","exportable":true,"valueType":"other","unitLabel":"g/s","decimalPrec":2,
                    "SSM2":{"ecuReg":"000014","rsize":2,"bytenr":2,"bitnr":5,"formula":"/100"}},
              "3": {"title":"A/F Correction #3","alias":"A/F Corr #3","exportable":true,"valueType":"other","unitLabel":"%","decimalPrec":3,
                    "SSM2":{"ecuReg":"0000D0","rsize":1,"bytenr":8,"bitnr":4,"formula":"-64/128*10"}}
            }
            """.trimIndent(),
        )
        val catalog = UnifiedTelemetryCatalog.fromResolvedRomRaider(
            ecuRomId = "52421A4007",
            ecuSsmId = "A21002",
            ecuDefinitions = listOf(
                param("P2", 1, 0x08, "x-40"),
                param("P12", 1, 0x13, "x/100", len = 2),
                param("P65", 1, 0xD0, "(x-128)*100/128", len = 2),
                param("P89", 1, 0xD0, "x*0.078125-5", len = 4),
            ),
            activeObdSsm2 = activeObd,
        )

        assertEquals(3, catalog.activeObdSsm2!!.descriptors.size)
        val coolant = catalog.activeObdSsm2.findByRegister(0x000008)!!
        assertEquals("000008", coolant.ecuRegHex)
        assertEquals("-40", coolant.formula)
        assertEquals("7E0", coolant.captureMatch!!.header)
        assertEquals(226, coolant.captureMatch.sampleCount)
        assertEquals(0x57, coolant.captureMatch.rawMin)
        assertEquals("6202154007", coolant.captureMatch.evidence.romId)
        val maf = catalog.activeObdSsm2.findByRegister(0x000014)!!
        assertEquals(2, maf.rsize)
        assertEquals("/100", maf.formula)
        assertEquals("7E0", maf.captureMatch!!.header)
        assertEquals(1, maf.captureMatch.sampleCount)
        assertEquals(0xF8, maf.captureMatch.rawMin)
        assertNull(catalog.find(TelemetryEndpoint.ECU, "000008"))
        assertEquals(listOf("P2"), catalog.candidateDefinitionsForActiveObdSsm2(1).map { it.id })
        assertEquals(listOf("P12"), catalog.candidateDefinitionsForActiveObdSsm2(2).map { it.id })
        assertEquals(listOf("P65", "P89"), catalog.candidateDefinitionsForActiveObdSsm2(3).map { it.id })
        assertEquals(0, catalog.ecu.readAddressesFor(emptySet()).size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonContiguousActiveObdRecordIndices() {
        ActiveObdSsm2Catalog.parse(
            """{"2":{"title":"x","SSM2":{"ecuReg":"000008","rsize":1,"bytenr":1,"bitnr":1,"formula":"*1"}}}""",
        )
    }

    @Test fun bundledActiveObdAssetMatchesTheRecovered164RowEvidenceSet() {
        val roots = generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }.take(5)
        val asset = roots.map { File(it, "app/src/main/assets/${ActiveObdSsm2Catalog.ASSET_NAME}") }
            .firstOrNull { it.isFile }
            ?: throw AssertionError("Bundled ActiveOBD SSM2 asset was not found from ${System.getProperty("user.dir")}")
        val bytes = asset.readBytes()
        val sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            "%02x".format(it.toInt() and 0xFF)
        }
        assertEquals(ActiveObdSsm2Catalog.ASSET_SHA256, sha256)

        val catalog = ActiveObdSsm2Catalog.parse(String(bytes, StandardCharsets.UTF_8))
        assertEquals(164, catalog.descriptors.size)
        assertEquals(164, catalog.descriptors.map { it.ecuReg }.distinct().size)
        assertEquals(37, catalog.descriptors.map { it.formula }.distinct().size)
        assertEquals(14, catalog.captureMatchedCount)
        assertEquals(151, catalog.descriptors.count { it.exportable })
        assertEquals(13, catalog.descriptors.count { !it.exportable })
        assertEquals(9, catalog.descriptors.count { it.diesel == true })
        assertEquals(155, catalog.descriptors.count { it.diesel == null })
        assertEquals(27, catalog.descriptors.count { it.unitLabel == null })
        assertEquals(17, catalog.descriptors.count { it.unitLabel == "" })
        assertEquals(13, catalog.descriptors.count { it.captureMatch?.header == "7E0" })
        assertEquals(1, catalog.descriptors.count { it.captureMatch?.header == "7E1" })
    }
}

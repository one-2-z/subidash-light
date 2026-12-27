package com.o2z.subidash.light

import com.o2z.subidash.light.data.RrValueAge
import com.o2z.subidash.light.service.RomTrust
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.ReadAges
import com.o2z.subidash.light.ssm.RrExpr
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TelemetryProvenance
import com.o2z.subidash.light.ssm.TelemetrySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RomTrustTest {
    private fun param(id: String, addr: Int) = RrParam(
        id = id, kind = RrParam.Kind.EXT, target = 1,
        name = id, nameEn = id, desc = "", addr = addr, len = 2, bit = -1,
        units = "kPa absolute", format = "0.0", storage = "", expr = RrExpr.parse("x"),
        deps = emptyList(), conversions = emptyMap(),
    )

    private fun provenance(params: List<RrParam>, source: TelemetrySource = TelemetrySource.ROMRAIDER_V370) =
        params.associate { p ->
            "ECU:${p.id}" to TelemetryProvenance(
                source = source,
                sourceVersion = "370",
                sourceArtifact = "assets/romraider_ssm.json",
                sourceSha256 = "romraider-v370-test-sha",
            )
        }

    private fun pairedRun(
        trust: RomTrust,
        params: List<RrParam>,
        source: Map<String, TelemetryProvenance> = provenance(params),
        standardAges: ReadAges? = null,
    ): Set<String> {
        var conflicts = emptySet<String>()
        for (i in 0 until RomTrust.RUN) {
            val now = 10_000L + i * 600L
            val standard = 100f + i * 0.5f
            RrValueAge.note(params, nowMs = now)
            val values = params.associate { p ->
                p.id to if (p.id == "E51") 10.0 else standard.toDouble()
            }
            val sample = EcuSnapshot(
                rpm = 2_000,
                mapKpa = standard,
                ages = standardAges,
            )
            conflicts = trust.observe("6202154007", params, source, values, sample, now)
        }
        return conflicts
    }

    @Test fun onlyTheBadExactRomParameterIsMarkedWhenAnIndependentPeerAgrees() {
        RrValueAge.clear()
        try {
            val params = listOf(param("E51", 0xFF1000), param("E98", 0xFF2000))
            val conflicts = pairedRun(RomTrust(), params)
            assertEquals(setOf("E51"), conflicts)
        } finally {
            RrValueAge.clear()
        }
    }

    @Test fun oneBadParameterCannotCondemnAnUncorroboratedRomCatalogue() {
        RrValueAge.clear()
        try {
            val param = listOf(param("E51", 0xFF1000))
            assertTrue(pairedRun(RomTrust(), param).isEmpty())
        } finally {
            RrValueAge.clear()
        }
    }

    @Test fun userDefinitionsAreNotJudgedByTheBundledRomTrustRules() {
        RrValueAge.clear()
        try {
            val params = listOf(param("E51", 0xFF1000), param("E98", 0xFF2000))
            val conflicts = pairedRun(RomTrust(), params, provenance(params, TelemetrySource.ROMRAIDER_USER_XML))
            assertTrue(conflicts.isEmpty())
        } finally {
            RrValueAge.clear()
        }
    }

    @Test fun duplicateIdsAreNotUsedAsEvidenceBecauseTheLegacyValueMapCannotDisambiguateThem() {
        RrValueAge.clear()
        try {
            val params = listOf(param("E51", 0xFF1000), param("E51", 0xFF1010), param("E98", 0xFF2000))
            assertTrue(pairedRun(RomTrust(), params).isEmpty())
        } finally {
            RrValueAge.clear()
        }
    }

    @Test fun changingSsmProtocolStartsANewEvidenceScope() {
        RrValueAge.clear()
        try {
            val params = listOf(param("E51", 0xFF1000), param("E98", 0xFF2000))
            val trust = RomTrust()
            assertEquals(setOf("E51"), pairedRun(trust, params))
            val now = 40_000L
            RrValueAge.note(params, nowMs = now)
            val conflicts = trust.observe(
                romId = "6202154007", ssmId = "DIFFERENT-SSM",
                params = params, provenance = provenance(params),
                values = mapOf("E51" to 10.0, "E98" to 120.0),
                e = EcuSnapshot(rpm = 2_000, mapKpa = 120f), nowMs = now,
            )
            assertTrue(conflicts.isEmpty())
        } finally {
            RrValueAge.clear()
        }
    }

    @Test fun staleStandardReferenceDoesNotAccumulateMismatchEvidence() {
        RrValueAge.clear()
        try {
            val params = listOf(param("E51", 0xFF1000), param("E98", 0xFF2000))
            val staleMap = ReadAges(
                intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L, EcuParams.MAP),
                intArrayOf(0, 0, RomTrust.STANDARD_AGE_MS + 1),
            )
            assertTrue(pairedRun(RomTrust(), params, standardAges = staleMap).isEmpty())
        } finally {
            RrValueAge.clear()
        }
    }
}

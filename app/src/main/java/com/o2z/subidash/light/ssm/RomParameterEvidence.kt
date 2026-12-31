package com.o2z.subidash.light.ssm

/** Checks for specific resolved ECU definitions. Never used to enable a read or choose a conversion. */
internal object RomParameterEvidence {
    private const val TESTS = "app/src/test/java/com/o2z/subidash/light/"

    val foresterMaf = TelemetryEvidence(
        level = TelemetryEvidenceLevel.CONFIRMED,
        kind = TelemetryEvidenceKind.APPLICATION_TEST,
        artifact = TESTS + "ForesterSfMafTest.kt",
        reference = "loggerAndLoadUseTheSameScaleWithoutChangingTheBaseOrAnOverride",
        romId = EcuParams.SF_MAF_ROM,
        note = "P12 at 0x13-0x14, raw 833 decoded to 3.178 g/s in Light on the JVM.",
    )

    val jecsIam = TelemetryEvidence(
        level = TelemetryEvidenceLevel.CONFIRMED,
        kind = TelemetryEvidenceKind.APPLICATION_TEST,
        artifact = TESTS + "RomRaiderRomIsolationTest.kt",
        reference = "iamUsesOnlyTheExactRomAndKeepsTheDeclaredWidthAndScale",
        romId = Iam.JECS_ROM,
        note = "Single IAM byte at 0x80224A, raw 8 decoded to 0.5 on the JVM. FLKC remains unverified.",
    )

    // Both 7E0 recordings include these single-byte reads. Keep the observed addresses fixed.
    private val registers = mapOf(
        "P2" to 0x08, "P4" to 0x0A, "P10" to 0x11, "P11" to 0x12, "P30" to 0x29, "P46" to 0x3A,
    )
    private val replays = listOf(
        TelemetryEvidence(
            level = TelemetryEvidenceLevel.CONFIRMED,
            kind = TelemetryEvidenceKind.REPLAY_TEST,
            artifact = TESTS + "CapturedSsmDecoderComparisonTest.kt",
            reference = "sharedStandardDecodersMatchTheCapturedSingleByteSamples",
            romId = "6202154007", ssmId = "A21002", transport = "ELM SPP/RFCOMM terminal text",
            note = "7E0 samples from docs/activeobd-ssm2-crosswalk.md agreed in the Light and RomRaider decoders.",
        ),
        TelemetryEvidence(
            level = TelemetryEvidenceLevel.CONFIRMED,
            kind = TelemetryEvidenceKind.REPLAY_TEST,
            artifact = "app/src/test/resources/elm/52421A4007-can-2026-12-05.tsv",
            reference = "ElmCapturedTranscriptTest.capturedAaAndFirstA8SnapshotReplayThroughProductionTransport",
            romId = "52421A4007", ssmId = "A21002", transport = "ELM327 CAN terminal text",
            note = "7E0 A8/E8 byte replay through SsmClient. Physical calibration remains unverified.",
        ),
    ).associateBy { it.romId }

    fun replay(rom: String, ssmId: String, p: RrParam): TelemetryEvidence? {
        val record = replays[rom] ?: return null
        return record.takeIf {
            it.ssmId.equals(ssmId, ignoreCase = true) && p.kind == RrParam.Kind.STD &&
                (p.target == 1 || p.target == 3) && registers[p.id] == p.addr && p.size == 1 &&
                p.more.isEmpty() && p.bit == -1 && p.storage.isEmpty()
        }
    }
}

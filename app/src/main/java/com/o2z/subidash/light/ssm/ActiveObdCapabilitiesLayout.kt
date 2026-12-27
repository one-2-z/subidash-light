package com.o2z.subidash.light.ssm

/** One statically recovered ActiveOBD List<bool> allocation in the capabilities state object. */
data class ActiveObdCapabilityBitset(
    /** Logical field offset in the capabilities state object. */
    val stateOffset: Int,
    /** Byte offset used by the tagged-object store instruction. */
    val storeOffset: Int,
    /** Raw count passed to the helper that allocates count × 32 List<bool> entries. */
    val allocationCount: Int,
    val bitCount: Int,
    /** The binary does not establish the semantic group name for this field. */
    val semanticName: String? = null,
) {
    init {
        require(allocationCount > 0 && bitCount == allocationCount * 32)
        require(storeOffset == stateOffset - 1)
    }
}

/** A byte-oriented state buffer; capacity and semantic role remain unknown. */
data class ActiveObdCapabilityBuffer(
    val stateOffset: Int,
    val allocationSites: List<String>,
    val capacityBytes: Int? = null,
    val semanticName: String? = null,
)

/**
 * Static ActiveOBD 3.8.6 capability memory layout. This is intentionally not a mapping to SubiDash EcuInit flags,
 * ECU/TCU identity, ROM applicability, or any poll filter.
 */
data class ActiveObdCapabilitiesLayout(
    val bitsets: List<ActiveObdCapabilityBitset>,
    val byteBuffers: List<ActiveObdCapabilityBuffer>,
    val provenance: TelemetryProvenance,
) {
    val totalBitCount: Int get() = bitsets.sumOf { it.bitCount }

    init {
        require(bitsets.size == 7)
        require(totalBitCount == 6016)
        require(bitsets.map { it.stateOffset }.distinct().size == bitsets.size)
        require(byteBuffers.map { it.stateOffset }.toSet() == setOf(0x1C, 0x20))
    }

    companion object {
        const val SOURCE_BINARY_SHA256 = "e58f58940b7df5e5c7ae73173f594074272a836444c5f2d4c8eed6782d2fb4bc"
        const val SOURCE_SPEC = "CAPABILITIES_SPEC.md B.1"

        val ACTIVEOBD_386 = ActiveObdCapabilitiesLayout(
            bitsets = listOf(
                ActiveObdCapabilityBitset(stateOffset = 0x24, storeOffset = 0x23, allocationCount = 4, bitCount = 128),
                ActiveObdCapabilityBitset(stateOffset = 0x28, storeOffset = 0x27, allocationCount = 44, bitCount = 1408),
                ActiveObdCapabilityBitset(stateOffset = 0x2C, storeOffset = 0x2B, allocationCount = 44, bitCount = 1408),
                ActiveObdCapabilityBitset(stateOffset = 0x30, storeOffset = 0x2F, allocationCount = 44, bitCount = 1408),
                ActiveObdCapabilityBitset(stateOffset = 0x34, storeOffset = 0x33, allocationCount = 44, bitCount = 1408),
                ActiveObdCapabilityBitset(stateOffset = 0x38, storeOffset = 0x37, allocationCount = 4, bitCount = 128),
                ActiveObdCapabilityBitset(stateOffset = 0x3C, storeOffset = 0x3B, allocationCount = 4, bitCount = 128),
            ),
            byteBuffers = listOf(
                ActiveObdCapabilityBuffer(stateOffset = 0x1C, allocationSites = listOf("0x003FB4A4")),
                ActiveObdCapabilityBuffer(stateOffset = 0x20, allocationSites = listOf("0x003FB618")),
            ),
            provenance = TelemetryProvenance(
                source = TelemetrySource.ACTIVEOBD_386,
                sourceVersion = "3.8.6",
                sourceArtifact = "lib/armeabi-v7a/libapp.so",
                sourceSha256 = SOURCE_BINARY_SHA256,
                evidence = TelemetryEvidence(
                    level = TelemetryEvidenceLevel.CONFIRMED,
                    kind = TelemetryEvidenceKind.STATIC_BINARY,
                    artifact = SOURCE_SPEC,
                    reference = "B.1; producers 0x3F90B8-0x3F9824; consumers 0x3FA2AC, 0x3FA260, 0x3FA510",
                    note = "List<bool> capacities and state offsets are confirmed; group names, endpoint/ROM mapping and buffer capacities remain unknown.",
                ),
            ),
        )
    }
}

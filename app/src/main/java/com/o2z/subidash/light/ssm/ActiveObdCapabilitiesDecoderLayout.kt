package com.o2z.subidash.light.ssm

/** One opaque runtime field handled by ActiveOBD's Iog/Zx decoder closure at 0x003FAD18. */
data class ActiveObdDecoderFieldLayout(
    /** Minified static field symbol referenced by the decoder; its semantic key text is not recovered. */
    val sourceFieldSymbol: String,
    /** Static pA field offset reported by the object-pool listing. */
    val sourceFieldOffset: Int,
    /** Instruction address that loads the static field. */
    val sourceLoadAddress: String,
    /** Immediate byte offset used by the destination-object store instruction (preserved verbatim). */
    val receiverStoreImmediate: Int,
    /** Instruction address that stores the decoded value into the Iog/Zx receiver. */
    val receiverStoreAddress: String,
) {
    init {
        require(sourceFieldSymbol.matches(Regex("_[A-Za-z]+")))
        require(sourceFieldOffset > 0 && receiverStoreImmediate >= 0)
        require(sourceLoadAddress.matches(Regex("0x[0-9A-F]{8}")))
        require(receiverStoreAddress.matches(Regex("0x[0-9A-F]{8}")))
    }
}

/** One of the seven Ky allocations made by the Iog/Zx decoder; element count and meaning are unknown. */
data class ActiveObdDecoderKyGroupLayout(
    val sourceFieldSymbol: String,
    val sourceFieldOffset: Int,
    val allocationCallAddress: String,
    val helperClosureCallAddress: String,
    val receiverStoreImmediate: Int,
    val receiverStoreAddress: String,
) {
    init {
        require(sourceFieldSymbol.matches(Regex("_[A-Za-z]+")))
        require(sourceFieldOffset > 0 && receiverStoreImmediate >= 0)
        require(allocationCallAddress.matches(Regex("0x[0-9A-F]{8}")))
        require(helperClosureCallAddress.matches(Regex("0x[0-9A-F]{8}")))
        require(receiverStoreAddress.matches(Regex("0x[0-9A-F]{8}")))
    }
}

/**
 * Opaque field layout for the separate Iog/Zx decoder object. These 29 fields must not be conflated with the
 * seven JA capability List<bool> allocations: equal-looking offsets belong to different receiver types.
 * No semantic names, serialized key strings, or per-field value types are inferred here.
 */
data class ActiveObdCapabilitiesDecoderLayout(
    val decoderAddress: String,
    val receiverType: String,
    val fields: List<ActiveObdDecoderFieldLayout>,
    val kyGroups: List<ActiveObdDecoderKyGroupLayout>,
    val provenance: TelemetryProvenance,
) {
    init {
        require(decoderAddress == DECODER_ADDRESS)
        require(receiverType == RECEIVER_TYPE)
        require(fields.size == EXPECTED_FIELD_COUNT)
        require(fields.map { it.sourceFieldSymbol }.distinct().size == fields.size)
        require(fields.map { it.sourceFieldOffset }.distinct().size == fields.size)
        require(fields.map { it.receiverStoreImmediate }.distinct().size == fields.size)
        require(kyGroups.size == 7)
        require(kyGroups.map { it.sourceFieldSymbol }.distinct().size == kyGroups.size)
        require(kyGroups.map { it.receiverStoreImmediate }.toSet() == setOf(0x23, 0x27, 0x2B, 0x2F, 0x33, 0x37, 0x3B))
        require(kyGroups.all { group -> fields.any { it.sourceFieldSymbol == group.sourceFieldSymbol && it.sourceFieldOffset == group.sourceFieldOffset } })
    }

    companion object {
        const val DECODER_ADDRESS = "0x003FAD18"
        const val RECEIVER_TYPE = "Iog/Zx"
        const val EXPECTED_FIELD_COUNT = 29
        const val SOURCE_BINARY_SHA256 = "e58f58940b7df5e5c7ae73173f594074272a836444c5f2d4c8eed6782d2fb4bc"
        const val SOURCE_LISTING = "evidence/final_pass/f_0x3fad18.txt"
        const val SOURCE_LISTING_SHA256 = "c3c8760ac39268e269c9f60d32bd3ca0f20fdac08005f9f121e82d25bc25205e"

        val ACTIVEOBD_386 = ActiveObdCapabilitiesDecoderLayout(
            decoderAddress = DECODER_ADDRESS,
            receiverType = RECEIVER_TYPE,
            fields = listOf(
                ActiveObdDecoderFieldLayout("_Lyd", 0x998, "0x003FAD60", 0x03, "0x003FAE2C"),
                ActiveObdDecoderFieldLayout("_wyd", 0x95C, "0x003FAE4C", 0x43, "0x003FAED8"),
                ActiveObdDecoderFieldLayout("_xyd", 0x960, "0x003FAEF8", 0x47, "0x003FAF84"),
                ActiveObdDecoderFieldLayout("_yyd", 0x964, "0x003FAFA4", 0x4B, "0x003FB030"),
                ActiveObdDecoderFieldLayout("_zyd", 0x968, "0x003FB050", 0x4F, "0x003FB0DC"),
                ActiveObdDecoderFieldLayout("_Myd", 0x99C, "0x003FB0FC", 0x53, "0x003FB188"),
                ActiveObdDecoderFieldLayout("_Nyd", 0x9A0, "0x003FB1A8", 0x57, "0x003FB234"),
                ActiveObdDecoderFieldLayout("_Oyd", 0x9A4, "0x003FB254", 0x5B, "0x003FB2E0"),
                ActiveObdDecoderFieldLayout("_Pyd", 0x9A8, "0x003FB300", 0x5F, "0x003FB38C"),
                ActiveObdDecoderFieldLayout("_Ayd", 0x96C, "0x003FB3AC", 0x1B, "0x003FB500"),
                ActiveObdDecoderFieldLayout("_Byd", 0x970, "0x003FB520", 0x1F, "0x003FB674"),
                ActiveObdDecoderFieldLayout("_Cyd", 0x974, "0x003FB694", 0x23, "0x003FB7CC"),
                ActiveObdDecoderFieldLayout("_Dyd", 0x978, "0x003FB7EC", 0x27, "0x003FB924"),
                ActiveObdDecoderFieldLayout("_Eyd", 0x97C, "0x003FB944", 0x2B, "0x003FBA7C"),
                ActiveObdDecoderFieldLayout("_Ryd", 0x9B0, "0x003FBA9C", 0x2F, "0x003FBBD4"),
                ActiveObdDecoderFieldLayout("_Syd", 0x9B4, "0x003FBBF4", 0x33, "0x003FBD2C"),
                ActiveObdDecoderFieldLayout("_Vyd", 0x9C0, "0x003FBD4C", 0x37, "0x003FBE84"),
                ActiveObdDecoderFieldLayout("_Wyd", 0x9C4, "0x003FBEA4", 0x3B, "0x003FBFDC"),
                ActiveObdDecoderFieldLayout("_Fyd", 0x980, "0x003FBFFC", 0x3F, "0x003FC084"),
                ActiveObdDecoderFieldLayout("_Qyd", 0x9AC, "0x003FC0A4", 0x63, "0x003FC164"),
                ActiveObdDecoderFieldLayout("_Yyd", 0x9CC, "0x003FC184", 0x67, "0x003FC244"),
                ActiveObdDecoderFieldLayout("_Zyd", 0x9D0, "0x003FC264", 0x6B, "0x003FC324"),
                ActiveObdDecoderFieldLayout("_Iyd", 0x98C, "0x003FC344", 0x07, "0x003FC3D0"),
                ActiveObdDecoderFieldLayout("_Jyd", 0x990, "0x003FC3F0", 0x0B, "0x003FC47C"),
                ActiveObdDecoderFieldLayout("_Kyd", 0x994, "0x003FC49C", 0x0F, "0x003FC528"),
                ActiveObdDecoderFieldLayout("_Tyd", 0x9B8, "0x003FC548", 0x13, "0x003FC5D4"),
                ActiveObdDecoderFieldLayout("_Uyd", 0x9BC, "0x003FC5F4", 0x17, "0x003FC680"),
                ActiveObdDecoderFieldLayout("_Xyd", 0x9C8, "0x003FC6A0", 0x6F, "0x003FC790"),
                ActiveObdDecoderFieldLayout("_azd", 0x9D4, "0x003FC7B8", 0x73, "0x003FC868"),
            ),
            kyGroups = listOf(
                ActiveObdDecoderKyGroupLayout("_Cyd", 0x974, "0x003FB78C", "0x003FB7B4", 0x23, "0x003FB7CC"),
                ActiveObdDecoderKyGroupLayout("_Dyd", 0x978, "0x003FB8E4", "0x003FB90C", 0x27, "0x003FB924"),
                ActiveObdDecoderKyGroupLayout("_Eyd", 0x97C, "0x003FBA3C", "0x003FBA64", 0x2B, "0x003FBA7C"),
                ActiveObdDecoderKyGroupLayout("_Ryd", 0x9B0, "0x003FBB94", "0x003FBBBC", 0x2F, "0x003FBBD4"),
                ActiveObdDecoderKyGroupLayout("_Syd", 0x9B4, "0x003FBCEC", "0x003FBD14", 0x33, "0x003FBD2C"),
                ActiveObdDecoderKyGroupLayout("_Vyd", 0x9C0, "0x003FBE44", "0x003FBE6C", 0x37, "0x003FBE84"),
                ActiveObdDecoderKyGroupLayout("_Wyd", 0x9C4, "0x003FBF9C", "0x003FBFC4", 0x3B, "0x003FBFDC"),
            ),
            provenance = TelemetryProvenance(
                source = TelemetrySource.ACTIVEOBD_386,
                sourceVersion = "3.8.6",
                sourceArtifact = "lib/armeabi-v7a/libapp.so",
                sourceSha256 = SOURCE_BINARY_SHA256,
                evidence = TelemetryEvidence(
                    level = TelemetryEvidenceLevel.CONFIRMED,
                    kind = TelemetryEvidenceKind.STATIC_BINARY,
                    artifact = SOURCE_LISTING,
                    reference = "closure 0x003FAD18; 29 pA field loads and corresponding Iog/Zx receiver stores",
                    note = "Field symbols, static offsets and store immediates are structural only. Seven additional Ky allocations use 0x005CDBAC and helper closure 0x003FCE34; their element counts and semantics remain unknown. This receiver is separate from the JA capability bitset state.",
                ),
            ),
        )
    }
}

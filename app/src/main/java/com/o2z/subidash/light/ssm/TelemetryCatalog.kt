package com.o2z.subidash.light.ssm

/** The ECU address space and the transmission address space are never interchangeable. */
enum class TelemetryEndpoint { ECU, TCU }

/** Where a definition or runtime rule originated. This is provenance, not a claim of ECU support. */
enum class TelemetrySource {
    UNKNOWN,
    SUBIDASH_STANDARD_SSM,
    ROMRAIDER_V370,
    ROMRAIDER_USER_XML,
    ROMRAIDER_USER_XML_SCOPED,
    ROMRAIDER_SIBLING_FALLBACK,
    CUSTOM_ECU_RAM,
    CARBERRY_42,
    ACTIVEOBD_386,
    OBDB_SIGNAL_SET,
}

/** Strength of one specific claim about a signal; it is deliberately independent of [TelemetrySource]. */
enum class TelemetryEvidenceLevel { CONFIRMED, INFERRED, UNKNOWN }

/** How the evidence was obtained. A replay or source definition does not imply live ECU validation. */
enum class TelemetryEvidenceKind {
    LIVE_CAPTURE,
    REPLAY_TEST,
    APPLICATION_TEST,
    SOURCE_DEFINITION,
    STATIC_BINARY,
    UNKNOWN,
}

/**
 * A compact, auditable evidence pointer. `reference` should identify a line range, byte offset, test, or claim ID;
 * `artifact` should identify the immutable source file/capture. ROM/SSM/transport fields scope vehicle evidence.
 */
data class TelemetryEvidence(
    val level: TelemetryEvidenceLevel = TelemetryEvidenceLevel.UNKNOWN,
    val kind: TelemetryEvidenceKind = TelemetryEvidenceKind.UNKNOWN,
    val artifact: String = "",
    val reference: String = "",
    val romId: String = "",
    val ssmId: String = "",
    val transport: String = "",
    val note: String = "",
) {
    init {
        require(level == TelemetryEvidenceLevel.UNKNOWN || (artifact.isNotBlank() && reference.isNotBlank())) {
            "Known evidence must identify its artifact and reference"
        }
    }
}

/** Source lineage and evidence are separate so a source can be known while its calibration meaning is not. */
data class TelemetryProvenance(
    val source: TelemetrySource = TelemetrySource.UNKNOWN,
    val sourceVersion: String = "",
    val sourceArtifact: String = "",
    val sourceSha256: String = "",
    val evidence: TelemetryEvidence = TelemetryEvidence(),
)

/**
 * A resolved, endpoint-local view over an existing RomRaider definition. The wrapped [RrParam] remains the sole
 * authority for address order, byte layout, formula evaluation and conversion semantics in this first migration step.
 */
data class TelemetryCatalogEntry(
    val endpoint: TelemetryEndpoint,
    val definition: RrParam,
    val provenance: TelemetryProvenance = TelemetryProvenance(),
) {
    val id: String get() = definition.id
    val readAddresses: List<Int> get() = definition.addresses.toList()

    init {
        require(definition.target in when (endpoint) {
            TelemetryEndpoint.ECU -> setOf(1, 3)
            TelemetryEndpoint.TCU -> setOf(2)
        }) {
            "${definition.id} target=${definition.target} cannot be placed in $endpoint catalogue"
        }
    }
}

/**
 * Resolved catalog snapshot built only after the current ROM/init filtering has run. ECU and TCU IDs are kept in
 * separate namespaces; duplicate IDs across endpoints are valid and must not share caches or dependencies.
 */
class TelemetryEndpointCatalog(
    val endpoint: TelemetryEndpoint,
    val romId: String,
    val ssmId: String,
    entries: List<TelemetryCatalogEntry>,
) {
    /** A shallow defensive copy; wrapped RrParam values remain owned by the existing resolver. */
    val entries: List<TelemetryCatalogEntry> = entries.toList()
    private val byId = this.entries.associateBy { it.id }
    internal val definitions = RrDefinitions { byId[it]?.definition }
    /** Existing RomRaider availability may contain a base/custom ID collision; retain and expose it. */
    val duplicateIds: Set<String> = this.entries.groupingBy { it.id }.eachCount().filterValues { it > 1 }.keys

    init {
        require(romId.matches(Regex("[0-9A-Fa-f]{10}"))) { "Invalid $endpoint ROM ID: $romId" }
        require(entries.all { it.endpoint == endpoint }) { "Mixed endpoints in $endpoint catalogue" }
    }

    fun find(id: String): TelemetryCatalogEntry? = byId[id]

    /** Selects the same ordered definitions and dependency-address closure as the legacy Watch resolver. */
    fun watchSelection(selectedIds: Set<String>): Pair<List<RrParam>, IntArray> {
        val selected = entries.filter { it.id in selectedIds }.map { it.definition }
        return selected to definitions.readList(selected)
    }

    /** Resolves selected IDs and their dependencies only against this endpoint's definitions. */
    fun readAddressesFor(selectedIds: Set<String>): List<Int> {
        return watchSelection(selectedIds).second.toList()
    }
}

data class UnifiedTelemetryCatalog(
    val ecu: TelemetryEndpointCatalog,
    val tcu: TelemetryEndpointCatalog?,
    /** Static ActiveOBD SSM2 metadata is retained separately until endpoint/post-processing rules are proven. */
    val activeObdSsm2: ActiveObdSsm2Catalog? = null,
    /** Static ActiveOBD AA builder metadata; never an input to endpoint selection or polling. */
    val activeObdAa: ActiveObdAaCatalog? = null,
    /** Static ActiveOBD capabilities memory layout; not mapped to live ECU/TCU support flags. */
    val activeObdCapabilities: ActiveObdCapabilitiesLayout? = null,
    /** Separate opaque Iog/Zx decoder-object layout; not the JA bitset state and never a poll filter. */
    val activeObdCapabilitiesDecoder: ActiveObdCapabilitiesDecoderLayout? = null,
) {
    init {
        require(ecu.endpoint == TelemetryEndpoint.ECU)
        require(tcu == null || tcu.endpoint == TelemetryEndpoint.TCU)
    }

    fun find(endpoint: TelemetryEndpoint, id: String): TelemetryCatalogEntry? = when (endpoint) {
        TelemetryEndpoint.ECU -> ecu.find(id)
        TelemetryEndpoint.TCU -> tcu?.find(id)
    }

    /**
     * Returns address-equality candidates only. This deliberately preserves endpoint and ID collisions and does not
     * infer an ActiveOBD header's ECU/TCU role or make any candidate eligible for polling.
     */
    fun candidateDefinitionsByAddress(address: Int): List<TelemetryCatalogEntry> =
        ecu.entries.filter { address in it.definition.addresses } +
            tcu?.entries.orEmpty().filter { address in it.definition.addresses }

    fun candidateDefinitionsForActiveObdSsm2(recordIndex: Int): List<TelemetryCatalogEntry> {
        val descriptor = activeObdSsm2?.findByRecordIndex(recordIndex) ?: return emptyList()
        return candidateDefinitionsByAddress(descriptor.ecuReg)
    }

    companion object {
        /**
         * Wraps already-resolved RomRaider lists. This does not select parameters, change precedence, or schedule reads;
         * those remain with `RomRaider.available*`, `Watch`, and the existing transport-aware poller.
         */
        fun fromResolvedRomRaider(
            ecuRomId: String,
            ecuSsmId: String,
            ecuDefinitions: List<RrParam>,
            tcuRomId: String? = null,
            tcuSsmId: String = "",
            tcuDefinitions: List<RrParam> = emptyList(),
            activeObdSsm2: ActiveObdSsm2Catalog? = null,
            activeObdAa: ActiveObdAaCatalog? = null,
            activeObdCapabilities: ActiveObdCapabilitiesLayout? = null,
            activeObdCapabilitiesDecoder: ActiveObdCapabilitiesDecoderLayout? = null,
            provenance: (TelemetryEndpoint, RrParam) -> TelemetryProvenance = { _, _ -> TelemetryProvenance() },
        ): UnifiedTelemetryCatalog {
            fun entries(endpoint: TelemetryEndpoint, definitions: List<RrParam>) = definitions.map { definition ->
                TelemetryCatalogEntry(endpoint, definition, provenance(endpoint, definition))
            }

            require(tcuRomId != null || tcuDefinitions.isEmpty()) {
                "TCU definitions cannot be supplied without a TCU ROM identity"
            }
            return UnifiedTelemetryCatalog(
                ecu = TelemetryEndpointCatalog(TelemetryEndpoint.ECU, ecuRomId.uppercase(), ecuSsmId, entries(TelemetryEndpoint.ECU, ecuDefinitions)),
                tcu = tcuRomId?.let {
                    TelemetryEndpointCatalog(TelemetryEndpoint.TCU, it.uppercase(), tcuSsmId, entries(TelemetryEndpoint.TCU, tcuDefinitions))
                },
                activeObdSsm2 = activeObdSsm2,
                activeObdAa = activeObdAa,
                activeObdCapabilities = activeObdCapabilities,
                activeObdCapabilitiesDecoder = activeObdCapabilitiesDecoder,
            )
        }

        /** Resolves both endpoint lists through the existing ROM/capability-aware RomRaider path. */
        fun fromLiveInit(
            context: android.content.Context,
            ecuInit: EcuInit,
            tcuInit: EcuInit? = null,
            profile: String = com.o2z.subidash.light.data.Repo.settings.loggerProfile,
            provenance: (TelemetryEndpoint, RrParam) -> TelemetryProvenance = { _, _ -> TelemetryProvenance() },
        ): UnifiedTelemetryCatalog = fromResolvedRomRaider(
            ecuRomId = ecuInit.romId,
            ecuSsmId = ecuInit.ssmId,
            ecuDefinitions = RomRaider.available(context, ecuInit, tcu = false, profile = profile),
            tcuRomId = tcuInit?.romId,
            tcuSsmId = tcuInit?.ssmId.orEmpty(),
            tcuDefinitions = tcuInit?.let { RomRaider.available(context, it, tcu = true, profile = profile) }.orEmpty(),
            activeObdSsm2 = ActiveObdSsm2Catalog.load(context),
            activeObdAa = ActiveObdAaCatalog.load(context),
            activeObdCapabilities = ActiveObdCapabilitiesLayout.ACTIVEOBD_386,
            activeObdCapabilitiesDecoder = ActiveObdCapabilitiesDecoderLayout.ACTIVEOBD_386,
            provenance = provenance,
        )
    }
}

package com.o2z.subidash.light.ssm

import android.content.Context
import org.json.JSONObject

/** One AA object created by ActiveOBD's static parameter builder. It is metadata, not a poll definition. */
data class ActiveObdAaDescriptor(
    val allocationSite: String,
    val shortName: String,
    val longName: String,
    /** Preserved literally; no formula interpreter was found in the static binary audit. */
    val formulaText: String,
    /** Raw builder fields. Do not normalize or reinterpret their indexing. */
    val byteIdxRaw: Int,
    val bitIdxRaw: Int,
    val unitType: String,
    val endpoint: String,
    val pollable: Boolean,
) {
    val provenance = TelemetryProvenance(
        source = TelemetrySource.ACTIVEOBD_386,
        sourceVersion = "3.8.6",
        sourceArtifact = "lib/armeabi-v7a/libapp.so",
        sourceSha256 = ActiveObdAaCatalog.SOURCE_BINARY_SHA256,
        evidence = TelemetryEvidence(
            level = TelemetryEvidenceLevel.CONFIRMED,
            kind = TelemetryEvidenceKind.STATIC_BINARY,
            artifact = ActiveObdAaCatalog.SOURCE_LISTING,
            reference = "builder 0x0036E544; allocation $allocationSite",
            note = "AA builder fields only; applicability, endpoint, request mapping and formula execution are not established.",
        ),
    )
}

/** The 52 statically recovered AA builder entries. Only recovered fields are represented; all remain non-pollable. */
class ActiveObdAaCatalog(descriptors: List<ActiveObdAaDescriptor>) {
    val descriptors: List<ActiveObdAaDescriptor> = descriptors.toList()
    private val byAllocationSite = this.descriptors.associateBy { it.allocationSite }
    private val byShortName = this.descriptors.groupBy { it.shortName }

    init {
        require(this.descriptors.size == EXPECTED_RECORD_COUNT) {
            "Expected $EXPECTED_RECORD_COUNT ActiveOBD AA records, got ${this.descriptors.size}"
        }
        require(byAllocationSite.size == this.descriptors.size) { "Duplicate ActiveOBD AA allocation site" }
        require(this.descriptors.all { it.endpoint == UNASSIGNED_ENDPOINT && !it.pollable }) {
            "ActiveOBD AA metadata must remain unassigned and non-pollable"
        }
    }

    fun findByAllocationSite(site: String): ActiveObdAaDescriptor? = byAllocationSite[site.uppercase().let {
        if (it.startsWith("0X")) it else "0x$it"
    }]

    fun findByShortName(name: String): List<ActiveObdAaDescriptor> = byShortName[name].orEmpty()

    companion object {
        const val ASSET_NAME = "activeobd_aa_catalog_3_8_6.json"
        const val SOURCE_LISTING = "evidence/final_pass/f_0x36e544.txt"
        const val SOURCE_BINARY_SHA256 = "e58f58940b7df5e5c7ae73173f594074272a836444c5f2d4c8eed6782d2fb4bc"
        // Canonical UTF-8 JSON text with LF line endings; the unit test normalizes Windows checkouts before hashing.
        const val ASSET_SHA256 = "18d18dc782187a6e491a9614d2894823b99fd98b01c395bc0884bd40fd93bd2c"
        const val EXPECTED_RECORD_COUNT = 52
        const val UNASSIGNED_ENDPOINT = "UNASSIGNED"

        @Volatile private var cached: ActiveObdAaCatalog? = null

        fun load(context: Context): ActiveObdAaCatalog = cached ?: synchronized(this) {
            cached ?: context.assets.open(ASSET_NAME).bufferedReader().use { parse(it.readText()) }.also { cached = it }
        }

        fun parse(json: String): ActiveObdAaCatalog {
            val root = JSONObject(json)
            require(root.getInt("schemaVersion") == 1) { "Unsupported ActiveOBD AA catalog schema" }
            require(root.getInt("recordCount") == EXPECTED_RECORD_COUNT) { "Unexpected ActiveOBD AA record count" }
            require(root.getString("sourceBinarySha256") == SOURCE_BINARY_SHA256) { "Unexpected ActiveOBD binary fingerprint" }
            val rows = root.getJSONArray("records")
            val descriptors = (0 until rows.length()).map { index ->
                val row = rows.getJSONObject(index)
                val site = row.getString("allocationSite")
                require(site.matches(Regex("0x[0-9A-Fa-f]{8}"))) { "Invalid AA allocation site: $site" }
                ActiveObdAaDescriptor(
                    allocationSite = site.uppercase().replaceFirst("0X", "0x"),
                    shortName = row.getString("shortName"),
                    longName = row.getString("longName"),
                    formulaText = row.getString("formulaText"),
                    byteIdxRaw = row.getInt("byteIdxRaw"),
                    bitIdxRaw = row.getInt("bitIdxRaw"),
                    unitType = row.getString("unitType"),
                    endpoint = row.getString("endpoint"),
                    pollable = row.getBoolean("pollable"),
                )
            }
            return ActiveObdAaCatalog(descriptors)
        }
    }
}

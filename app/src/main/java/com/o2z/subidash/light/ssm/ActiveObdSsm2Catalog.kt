package com.o2z.subidash.light.ssm

import android.content.Context
import org.json.JSONObject

/** Raw capture facts for a register observed in the real-car ActiveOBD ELM/RFCOMM transcript. */
data class ActiveObdSsm2CaptureMatch(
    /** Exact ELM ATSH arbitration header; 7E1's module role is intentionally not inferred. */
    val header: String,
    val sampleCount: Int,
    val rawMin: Int,
    val rawMax: Int,
) {
    val evidence = TelemetryEvidence(
        level = TelemetryEvidenceLevel.CONFIRMED,
        kind = TelemetryEvidenceKind.LIVE_CAPTURE,
        artifact = "ActiveOBD 3.8.6 Samsung S21 HCI/RFCOMM capture",
        reference = "a8-capture-to-sensor-mapping-2026-12-21.md:19-32",
        romId = "6202154007",
        ssmId = "A21002",
        transport = "ELM SPP/RFCOMM terminal text",
        note = "Confirms captured A8 address/E8 response bytes and ATSH header; not a raw CAN capture or universal ECU support.",
    )
}

/**
 * One recovered ActiveOBD 3.8.6 SSM2 register metadata row. `ecuReg` is the six-hex-digit register key.
 * `rsize`, `bytenr`, `bitnr` and `formula` are preserved verbatim; they are not treated as response width,
 * byte offset/bit mask or an executable RrExpr until their post-processing semantics are proven.
 */
data class ActiveObdSsm2Descriptor(
    val recordIndex: Int,
    val title: String,
    val alias: String,
    val exportable: Boolean,
    val valueType: String,
    val unitLabel: String?,
    val decimalPrecision: Int,
    val diesel: Boolean?,
    val ecuReg: Int,
    val rsize: Int,
    val bytenr: Int,
    val bitnr: Int,
    val formula: String,
    val captureMatch: ActiveObdSsm2CaptureMatch?,
) {
    val ecuRegHex: String get() = "%06X".format(java.util.Locale.ROOT, ecuReg)
    val provenance = TelemetryProvenance(
        source = TelemetrySource.ACTIVEOBD_386,
        sourceVersion = "3.8.6",
        sourceArtifact = ActiveObdSsm2Catalog.ASSET_NAME,
        sourceSha256 = ActiveObdSsm2Catalog.ASSET_SHA256,
        evidence = TelemetryEvidence(
            level = TelemetryEvidenceLevel.CONFIRMED,
            kind = TelemetryEvidenceKind.STATIC_BINARY,
            artifact = ActiveObdSsm2Catalog.ASSET_NAME,
            reference = "obd-info-item-catalog-reconstruction-2026-12-21.md:35-53",
            note = "Confirms recovered SSM2 metadata row; descriptor-instance TX linkage, endpoint and formula execution are separate claims.",
        ),
    )
}

/** Recovered 164-row SSM2 metadata set. It is research metadata, not an automatically pollable watch list. */
class ActiveObdSsm2Catalog(descriptors: List<ActiveObdSsm2Descriptor>) {
    val descriptors: List<ActiveObdSsm2Descriptor> = descriptors.toList()
    private val byRecordIndex = this.descriptors.associateBy { it.recordIndex }
    private val byRegister = this.descriptors.associateBy { it.ecuReg }

    val captureMatchedCount: Int get() = descriptors.count { it.captureMatch != null }

    init {
        require(this.descriptors.isNotEmpty()) { "ActiveOBD SSM2 catalog is empty" }
        require(byRecordIndex.size == this.descriptors.size) { "Duplicate ActiveOBD SSM2 record index" }
        require(byRegister.size == this.descriptors.size) { "Duplicate ActiveOBD SSM2 ecuReg" }
    }

    fun findByRecordIndex(index: Int): ActiveObdSsm2Descriptor? = byRecordIndex[index]
    fun findByRegister(ecuReg: Int): ActiveObdSsm2Descriptor? = byRegister[ecuReg]

    companion object {
        const val ASSET_NAME = "activeobd_ssm2_catalog_3_8_6.json"
        const val ASSET_SHA256 = "20981d6c8a0b9f847972ae186b2a2b7224d0ab5ba7e9cdb822050005820c2214"

        @Volatile private var cached: ActiveObdSsm2Catalog? = null

        private val captureMatches = mapOf(
            0x000008 to ActiveObdSsm2CaptureMatch("7E0", 226, 0x57, 0x68),
            0x00000A to ActiveObdSsm2CaptureMatch("7E0", 359, 0x92, 0x92),
            0x000011 to ActiveObdSsm2CaptureMatch("7E0", 191, 0x9B, 0xAB),
            0x000012 to ActiveObdSsm2CaptureMatch("7E0", 1, 0x3B, 0x3B),
            0x000014 to ActiveObdSsm2CaptureMatch("7E0", 1, 0xF8, 0xF8),
            0x000029 to ActiveObdSsm2CaptureMatch("7E0", 1, 0x00, 0x00),
            0x00003A to ActiveObdSsm2CaptureMatch("7E0", 1, 0x00, 0x00),
            0x0000D0 to ActiveObdSsm2CaptureMatch("7E0", 372, 0x40, 0x44),
            0x0000F9 to ActiveObdSsm2CaptureMatch("7E0", 48, 0x10, 0x10),
            0x00010A to ActiveObdSsm2CaptureMatch("7E0", 1, 0x00, 0x00),
            0x000113 to ActiveObdSsm2CaptureMatch("7E0", 227, 0x52, 0x62),
            0x00011E to ActiveObdSsm2CaptureMatch("7E0", 275, 0x01, 0x01),
            0x000199 to ActiveObdSsm2CaptureMatch("7E0", 390, 0x80, 0x80),
            0x00001C to ActiveObdSsm2CaptureMatch("7E1", 1, 0xAE, 0xAE),
        )

        fun load(context: Context): ActiveObdSsm2Catalog = cached ?: synchronized(this) {
            cached ?: context.assets.open(ASSET_NAME).bufferedReader().use { parse(it.readText()) }.also { cached = it }
        }

        fun parse(json: String): ActiveObdSsm2Catalog {
            val root = JSONObject(json)
            val keys = root.keys().asSequence().map { key ->
                key.toIntOrNull() ?: throw IllegalArgumentException("Invalid ActiveOBD SSM2 record key: $key")
            }.sorted().toList()
            require(keys == (1..keys.size).toList()) { "ActiveOBD SSM2 record keys must be contiguous from 1" }

            val descriptors = keys.map { index ->
                val row = root.getJSONObject(index.toString())
                val ssm2 = row.getJSONObject("SSM2")
                val reg = ssm2.getString("ecuReg")
                require(reg.matches(Regex("[0-9A-Fa-f]{6}"))) { "Invalid ecuReg at ActiveOBD record $index: $reg" }
                val ecuReg = reg.toInt(16)
                ActiveObdSsm2Descriptor(
                    recordIndex = index,
                    title = row.getString("title"),
                    alias = row.optString("alias", ""),
                    exportable = row.optBoolean("exportable", false),
                    valueType = row.optString("valueType", ""),
                    unitLabel = if (row.has("unitLabel")) row.getString("unitLabel") else null,
                    decimalPrecision = row.optInt("decimalPrec", 0),
                    diesel = if (row.has("diesel")) row.optBoolean("diesel") else null,
                    ecuReg = ecuReg,
                    rsize = ssm2.getInt("rsize"),
                    bytenr = ssm2.getInt("bytenr"),
                    bitnr = ssm2.getInt("bitnr"),
                    formula = ssm2.getString("formula"),
                    captureMatch = captureMatches[ecuReg],
                )
            }
            return ActiveObdSsm2Catalog(descriptors)
        }
    }
}

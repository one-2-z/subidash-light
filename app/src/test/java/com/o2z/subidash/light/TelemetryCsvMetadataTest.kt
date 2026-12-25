package com.o2z.subidash.light

import com.o2z.subidash.light.data.CsvRead
import com.o2z.subidash.light.service.LogColumns
import com.o2z.subidash.light.service.LogDirs
import com.o2z.subidash.light.service.TelemetryCsvMetadata
import com.o2z.subidash.light.ssm.RrExpr
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TelemetryEvidence
import com.o2z.subidash.light.ssm.TelemetryEvidenceKind
import com.o2z.subidash.light.ssm.TelemetryEvidenceLevel
import com.o2z.subidash.light.ssm.TelemetryProvenance
import com.o2z.subidash.light.ssm.TelemetrySource
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryCsvMetadataTest {
    private fun param(id: String, target: Int = 1) = RrParam(
        id = id, kind = RrParam.Kind.EXT, target = target, name = id, nameEn = "Name $id", desc = "",
        addr = 0x100, len = 1, bit = -1, units = "kPa", format = "0", storage = "", expr = RrExpr.parse("x"),
        deps = emptyList(), conversions = emptyMap(),
    )

    @Test fun provenanceIsStoredInACommentWithoutChangingTheCsvHeaderContract() {
        val extras = listOf(param("U1"), param("U1", target = 2))
        val provenance = listOf(
            TelemetryProvenance(
                source = TelemetrySource.CUSTOM_ECU_RAM,
                sourceArtifact = "SubiDash Light custom ECU RAM parameters",
                evidence = TelemetryEvidence(
                    level = TelemetryEvidenceLevel.INFERRED,
                    kind = TelemetryEvidenceKind.APPLICATION_TEST,
                    artifact = "unit-test",
                    reference = "TelemetryCsvMetadataTest",
                ),
            ),
            TelemetryProvenance(source = TelemetrySource.UNKNOWN),
        )
        val comment = TelemetryCsvMetadata.comment(
            extras, provenance, standardColumnCount = 2,
            endpointIdentities = mapOf("ECU" to ("52421A4007" to "A21002"), "TCU" to ("1234567890" to "B00001")),
        )!!
        assertTrue(LogDirs.isComment(comment))
        val json = JSONObject(comment.substringAfter(": "))
        assertEquals(1, json.getInt("schema_version"))
        val rows = json.getJSONArray("parameters")
        assertEquals(2, rows.length())
        assertEquals(3, rows.getJSONObject(0).getInt("column_index"))
        assertEquals("ECU", rows.getJSONObject(0).getString("endpoint"))
        assertEquals("52421A4007", rows.getJSONObject(0).getString("rom_id"))
        assertEquals("A21002", rows.getJSONObject(0).getString("ssm_id"))
        assertEquals("CUSTOM_ECU_RAM", rows.getJSONObject(0).getString("source"))
        assertEquals("INFERRED", rows.getJSONObject(0).getString("evidence_level"))
        assertEquals("TCU", rows.getJSONObject(1).getString("endpoint"))
        assertEquals("1234567890", rows.getJSONObject(1).getString("rom_id"))
        assertEquals("B00001", rows.getJSONObject(1).getString("ssm_id"))
        assertEquals("UNKNOWN", rows.getJSONObject(1).getString("source"))

        val header = LogColumns.header(listOf("rpm", "speed_kmh") + extras.map { "${it.id} ${it.nameEn} ${it.units}" })
        val csvLines = listOf("# ROM ID: 52421A4007", comment, header, "0,800,50,1,2,1000")
        val tableLines = csvLines.filterNot(LogDirs::isComment)
        assertEquals(header, tableLines.first())
        assertEquals(',', CsvRead.separator(tableLines.first()))
        assertEquals(6, CsvRead.split(tableLines.last(), ',').size)
    }

    @Test fun oldCsvWithoutMetadataRemainsReadableAndNoExtrasEmitNoComment() {
        val oldHeader = "Time,rpm,speed_kmh,epoch_ms"
        assertEquals(',', CsvRead.separator(oldHeader))
        assertEquals(listOf("Time", "rpm", "speed_kmh", "epoch_ms"), CsvRead.split(oldHeader, ','))
        assertNull(TelemetryCsvMetadata.comment(emptyList(), emptyList(), standardColumnCount = 2))
        assertFalse(LogDirs.isComment("#,Time,rpm"))
        assertNotNull(TelemetryCsvMetadata.comment(listOf(param("U2")), emptyList(), standardColumnCount = 1))
    }
}

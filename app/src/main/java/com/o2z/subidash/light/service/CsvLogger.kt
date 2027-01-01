package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.RrParam
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The recording token changes on reconnect or vehicle change. A manual file can span trip resets. */
internal class TripCsv(val file: File, val firstRow: Int, private val session: Any, private val sinceMs: Long) {
    fun belongsTo(recording: Any?, tripStart: Long) = session === recording && sinceMs == tripStart
}

/**
 * One CSV file per engine run in Android/data/com.o2z.subidash.light/files/logs/<ROM ID of the car's ECU>; the file starts
 * with «# ROM ID: …» (and «# VIN: …», «# Car: …» when known), then the table. Columns as chosen on the «Лог» screen. «Time»
 * first is ms from the start of the file, as in RomRaider logs (EcuEdit and the like choke on epoch ms); «epoch_ms»
 * last is the wall clock. The start, to the second, is the file name.
 */
class CsvLogger(
    dir: File,
    val extras: List<RrParam> = emptyList(),
    romId: String? = null,
    vin: String? = null,
    car: String? = null,
    gearbox: String? = null,
    val provenance: List<com.o2z.subidash.light.ssm.TelemetryProvenance> = emptyList(),
    val endpointIdentities: Map<String, Pair<String, String>> = emptyMap(),
    val columns: List<LogColumn> = LogColumns.enabled(),
    private val episode: Boolean = false,
) {
    val file: File
    private val w: FileWriter
    private var lines = 0
    /** The start: now, down to the whole second the file name shows. */
    private val t0 = System.currentTimeMillis() / 1000 * 1000

    init {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date(t0))
        file = LogDirs.createCsv(dir, if (episode) "${stamp}_episode" else stamp)
        w = FileWriter(file)
        try {
            LogDirs.preface(romId, vin, car, gearbox).forEach { w.write(it + "\n") }
            TelemetryCsvMetadata.comment(extras, provenance, columns.size, endpointIdentities)?.let { w.write(it + "\n") }
            w.write(LogColumns.header(columns.map { it.key } + extras.map { p -> "${p.id} ${p.nameEn} ${p.units}".trim().replace(',', ' ') }) + "\n")
            w.flush()
        } catch (e: Exception) {
            runCatching { w.close() }
            throw e
        }
        if (episode) currentEpisode = this else current = this
    }

    /** What is buffered goes to the file (the logger is held, or the file is about to be sent). */
    fun flush() {
        runCatching { w.flush() }
    }

    fun write(row: LogRow, extra: Map<String, Double> = emptyMap(), hidden: Set<String> = emptySet()) {
        val values = csvCells(row, columns, extras, extra, hidden)
        w.write(LogColumns.line(row.s.timeMs, t0, values.joinToString(","), hasColumns = values.isNotEmpty()) + "\n")
        if (!episode) {
            val session = Repo.recording.value.session
            val sinceMs = Repo.knock.value.sinceMs
            if (session != null && (lines == 0 || lastTripCsv?.belongsTo(session, sinceMs) != true)) {
                lastTripCsv = TripCsv(file, lines, session, sinceMs)
            }
        }
        if (++lines % 20 == 0) w.flush()
    }

    fun close() {
        runCatching { w.close() }
        if (current === this) current = null
        if (currentEpisode === this) currentEpisode = null
    }

    companion object {
        /** The file being written now, for a screen that wants all of it on the disk first. */
        @Volatile private var current: CsvLogger? = null
        @Volatile private var currentEpisode: CsvLogger? = null

        // Keep the last file available after Stop, only for the trip that wrote it.
        @Volatile internal var lastTripCsv: TripCsv? = null
            private set

        fun flushOpen() { current?.flush(); currentEpisode?.flush() }
    }
}

internal fun csvCells(
    row: LogRow, columns: List<LogColumn>, extras: List<RrParam>, extra: Map<String, Double>, hidden: Set<String>,
): List<String> = columns.map { if (it.key in hidden) "" else it.get(row) } + extras.map { p ->
    extra[p.id]?.let { v ->
        if (kotlin.math.abs(v) >= 1e7) "%.6g".format(Locale.US, v)
        else "%.4f".format(Locale.US, v).trimEnd('0').trimEnd('.')
    } ?: ""
}

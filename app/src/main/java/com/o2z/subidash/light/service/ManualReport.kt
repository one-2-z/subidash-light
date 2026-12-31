package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.CsvRead
import com.o2z.subidash.light.data.DtcEvent
import com.o2z.subidash.light.data.KnockEvent
import com.o2z.subidash.light.ssm.SsmTrace
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Index the frozen history, since codes can recur even in the same unit and bank. */
internal data class DtcSelection(val rows: List<DtcEvent>, val selected: Set<Int> = emptySet()) {
    fun toggle(index: Int) = copy(selected = if (index in selected) selected - index else selected + index)
    fun picked() = rows.filterIndexed { i, _ -> i in selected }
}

internal data class ReadingSnapshot(val capturedAt: Long, val lines: List<String>)
internal data class LearningSnapshot(val capturedAt: Long, val partial: Boolean, val values: String)

/** Only rows from the app's own recording. Never include its vehicle preface or location columns. */
internal class CsvSnapshot(val start: Double, val end: Double, private val header: List<String>, val rows: List<String>) {
    fun section(scrub: (String) -> String): String = buildString {
        val columns = header.indices.filter { header[it] != "gps_lat" && header[it] != "gps_lon" }
        appendLine("CSV (${rows.size})")
        appendLine(scrub(columns.joinToString(",") { header[it] }))
        for (row in rows) {
            val cells = CsvRead.split(row, ',')
            // Whole-line coordinate detection also matches runs of comma-separated numeric readings.
            appendLine(columns.joinToString(",") { i ->
                val value = cells.getOrNull(i).orEmpty()
                if (value.isEmpty() || value.toDoubleOrNull() != null) value else scrub(value)
            })
        }
    }
}

/** Do not re-read the live trip or history while preparing or saving a preview. */
internal data class ManualReport(
    val events: List<KnockEvent>,
    val comment: String,
    val dtcs: List<DtcEvent> = emptyList(),
    val readings: ReadingSnapshot? = null,
    val learning: LearningSnapshot? = null,
    val csv: CsvSnapshot? = null,
    // Kept separate from section() so only log lines can be trimmed to the upload limit.
    val trace: SsmTrace.Snapshot? = null,
) {
    fun section(scrub: (String) -> String = { it }): String = scrub(buildString {
        val note = comment.take(MAX_COMMENT).replace(Regex("[\\p{Cntrl}]+"), " ").trim()
        if (note.isNotEmpty()) appendLine("Comment: $note")
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        readings?.takeIf { it.lines.isNotEmpty() }?.let { snapshot ->
            appendLine("Readings at ${time.format(Date(snapshot.capturedAt))} (${snapshot.lines.size})")
            snapshot.lines.forEach { appendLine(it) }
        }
        learning?.let { snapshot ->
            appendLine("Обучение ЭБУ · ${time.format(Date(snapshot.capturedAt))}")
            if (snapshot.partial) appendLine("Неполное чтение")
            append(snapshot.values)
        }
        if (dtcs.isNotEmpty()) {
            appendLine("DTC history (${dtcs.size})")
            for (e in dtcs) {
                val unit = if (e.kind.tcu) "TCU" else "ECU"
                append("$unit ${e.kind.source} ${e.code}  ${e.kind.bank.name.lowercase()}")
                append("  first=${time.format(Date(e.first))}  last=${time.format(Date(e.last))}")
                e.gone?.let { append("  absent on scan=${time.format(Date(it))}") }
                appendLine()
            }
        }
        if (events.isNotEmpty()) {
            appendLine("Knock events (${events.size})")
            events.forEach { e ->
                append(time.format(Date(e.startMs)))
                append("  ${summary(e)}")
                append("  ${e.durationMs} ms")
                e.throttlePct?.let { append("  TPS $it%") }
                e.speedKmh?.let { append("  $it km/h") }
                e.coolantC?.let { append("  ECT $it C") }
                if (e.learnedOnly) append("  learned")
                if (e.bump) append("  possible bump")
                if (e.active) append("  active")
                appendLine()
            }
        }
    }) + csv?.section(scrub).orEmpty()

    companion object {
        const val MAX_COMMENT = 500
        fun summary(e: KnockEvent) = listOfNotNull(
            "%.2f°".format(Locale.US, e.maxPullDeg), e.source,
            e.rpm?.let { "$it rpm" }, e.loadGRev?.let { "%.2f g/rev".format(Locale.US, it) },
            e.boostKpa?.let { "%+.1f kPa".format(Locale.US, it) }, e.afr?.let { "AFR %.2f".format(Locale.US, it) }
        ).joinToString(" · ")
    }
}

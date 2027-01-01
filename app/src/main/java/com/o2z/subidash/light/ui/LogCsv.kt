package com.o2z.subidash.light.ui

import com.o2z.subidash.light.data.CsvRead
import com.o2z.subidash.light.service.CsvLogger
import com.o2z.subidash.light.service.EventJournal
import com.o2z.subidash.light.service.LogColumns
import com.o2z.subidash.light.service.LogDirs
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.ensureActive

/** Absolute sample numbers exclude the header, comments, blank lines and single fields. */
internal data class LogPage(val first: Int, val count: Int, val offset: Long)

internal class LogIndex(
    val file: File, val header: String, val sep: Char, val gearbox: String?,
    val report: Boolean, val pages: List<LogPage>, val originMs: Long?,
    val length: Long, private val modified: Long, private val generation: Long?,
) {
    fun readSource(action: (FileInputStream) -> Unit) = file.openCsv { input, size, version ->
        if (generation != version || size < length) throw IOException(CSV_CHANGED)
        // An append may have started between measuring the prefix and checking the timestamp.
        if (size == length && file.lastModified() != modified && input.channel.size() <= length) {
            throw IOException(CSV_CHANGED)
        }
        action(input)
    }

    val head = CsvRead.split(header, sep)
    val endRow = pages.lastOrNull()?.let { it.first + it.count } ?: 0
}

internal const val CSV_TOO_LARGE = "Недостаточно памяти для этого CSV. Откройте меньший отрезок."
internal const val CSV_CHANGED = "Файл CSV изменился. Откройте его заново."

/** Reserve half of the heap for the app and split the rest between two open logs.
 * A freeMemory snapshot also counts short-lived objects waiting for the next collection. */
private fun logBudget(): Long = Runtime.getRuntime().maxMemory() / 4

private fun <T> File.openCsv(indexing: Boolean = false, action: (FileInputStream, Long, Long?) -> T): T {
    val journal = EventJournal.forFile(this)
    if (journal != null) return journal.read(this, action)
    val end = if (indexing) CsvLogger.exportSize(this, allowPrevious = true) else null
    return inputStream().use { action(it, end ?: it.channel.size(), null) }
}

/**
 * Byte offsets let the picker and scissors seek straight to a page, even with UTF-8 comments.
 * Read at most the original length of a growing file. Match readLine for LF, CRLF, CR and EOF.
 */
private inline fun FileInputStream.csvLines(
    offset: Long, end: Long, context: CoroutineContext, visit: (Long, String) -> Boolean,
) {
    channel.position(offset)
    val buf = ByteArray(64 * 1024)
    val partial = ByteArrayOutputStream()
    var pos = offset
    while (pos < end) {
        context.ensureActive()
        val n = read(buf, 0, minOf(end - pos, buf.size.toLong()).toInt())
        if (n < 0) throw IOException(CSV_CHANGED)
        var start = 0
        for (i in 0 until n) {
            if (buf[i] != 10.toByte() && buf[i] != 13.toByte()) continue
            val length = i - start
            val at = pos + start - partial.size()
            val line = if (partial.size() == 0) String(buf, start, length, Charsets.UTF_8) else {
                partial.write(buf, start, length)
                partial.toString("UTF-8").also { partial.reset() }
            }
            if (!visit(at, line.removePrefix("\uFEFF"))) return
            start = i + 1
        }
        partial.write(buf, start, n - start)
        // A malformed file with no line breaks must not grow an unbounded buffer.
        if (partial.size() > 1024 * 1024) throw IOException(CSV_TOO_LARGE)
        pos += n
    }
    if (partial.size() != 0) visit(pos - partial.size(), partial.toString("UTF-8").removePrefix("\uFEFF"))
}

private fun isSample(line: String, sep: Char): Boolean =
    line.isNotBlank() && !LogDirs.isComment(line) && sep in line &&
        ('"' !in line || CsvRead.split(line, sep).size >= 2)

/** A sizing pass keeps only page offsets. Skip earlier trips before charging any memory to the picker. */
internal fun indexLog(
    file: File, reportFromRow: Int? = null, budget: Long = logBudget(),
    context: CoroutineContext = EmptyCoroutineContext,
): LogIndex = file.openCsv(indexing = true) { input, length, generation ->
    val modified = file.lastModified()
    var header = ""
    var sep = ','
    var gearbox: String? = null
    val pages = mutableListOf<LogPage>()
    var first = (reportFromRow ?: 0).coerceAtLeast(0)
    var index = 0
    var offset = 0L
    var used = 0L
    var bytesPerRow = 0L
    var nativeClock = -1
    var origin: Long? = null
    var retainText = reportFromRow != null
    input.csvLines(0, length, context) { at, line ->
        if (header.isEmpty()) {
            if (line.startsWith("# Gearbox: ")) {
                gearbox = line.substringAfter("# Gearbox: ").trim().takeIf { it == "at" || it == "mt" }
            }
            if (line.isNotBlank() && !LogDirs.isComment(line)) {
                header = line
                sep = CsvRead.separator(line)
                val head = CsvRead.split(line, sep)
                nativeClock = when {
                    head.first() == LogColumns.TIME && head.last() == LogColumns.EPOCH_MS -> 0
                    head.first() == "time" && head.last() == LogColumns.T_MS -> head.lastIndex
                    else -> -1
                }
                // Numeric series, time, continuity flags, GPS track and typed battery series.
                val battery = "type" in head && "volts" in head
                bytesPerRow = 36L + 4L * (if (battery) 14 else head.size) +
                    (if ("gps_lat" in head && "gps_lon" in head) 16 else 0)
                retainText = retainText || "max_pull_deg" in head
            }
        } else if (isSample(line, sep)) {
            if (index >= first) {
                if (index == first && pages.isEmpty() && nativeClock >= 0) {
                    val clock = CsvRead.split(line, sep).getOrNull(nativeClock)
                    origin = clock?.toDoubleOrNull()?.takeIf { it in -1e15..1e15 }?.let { Math.round(it) }
                }
                // Frozen report rows and journal text are the only retained strings.
                val cost = bytesPerRow + if (retainText) 96L + 2L * line.length else 0L
                if (cost > budget) throw IOException(CSV_TOO_LARGE)
                if (used + cost > budget) {
                    pages.add(LogPage(first, index - first, offset))
                    first = index
                    used = 0
                }
                if (used == 0L) offset = at
                used += cost
            }
            index++
        }
        true
    }
    if (index > first) pages.add(LogPage(first, index - first, offset))
    LogIndex(file, header, sep, gearbox, reportFromRow != null, pages, origin, length, modified, generation)
}

/** Only one record is split at a time. A comment breaks continuity at the next accepted sample. */
internal fun LogIndex.readRows(
    page: LogPage, context: CoroutineContext, consume: (Int, String, Boolean) -> Unit,
) = readSource { input ->
    var index = 0
    var boundary = false
    input.csvLines(page.offset, length, context) { _, line ->
        if (LogDirs.isComment(line)) boundary = true
        else if (isSample(line, sep)) {
            consume(index++, line, boundary)
            boundary = false
        }
        index < page.count
    }
    if (index != page.count) throw IOException(CSV_CHANGED)
}

/** Copy original fields verbatim, including preface and intervening session breaks. */
internal fun LogIndex.writeWindow(
    page: LogPage, rows: IntRange, out: BufferedWriter, context: CoroutineContext = EmptyCoroutineContext,
) = readSource { input ->
    require(!rows.isEmpty() && rows.first >= 0 && rows.last < page.count)
    fun write(line: String) {
        out.write(line)
        out.newLine()
    }
    input.csvLines(0, length, context) { _, line ->
        if (line.isBlank()) return@csvLines true
        val comment = LogDirs.isComment(line)
        if (!comment && line != header) throw IOException(CSV_CHANGED)
        write(line)
        comment
    }
    var index = 0
    input.csvLines(page.offset, length, context) { _, line ->
        if (isSample(line, sep)) {
            if (index in rows) write(line)
            index++
        } else if (index > rows.first && LogDirs.isComment(line)) write(line)
        index <= rows.last
    }
    if (index <= rows.last) throw IOException(CSV_CHANGED)
}

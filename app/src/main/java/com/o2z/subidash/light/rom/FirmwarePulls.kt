package com.o2z.subidash.light.rom

import com.o2z.subidash.light.data.CsvRead
import com.o2z.subidash.light.data.KnockStats
import com.o2z.subidash.light.service.EventJournal
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId

internal data class PullPeriod(val date: String?, val events: List<RomPull>, val manual: Boolean)

/** Read an immutable prefix from the same journal as KnockWatch. Never start the logger or rewrite a header. */
internal object FirmwarePulls {
    private const val MAX_BYTES = 2 * 1024 * 1024

    fun read(directory: File?, trip: KnockStats): List<PullPeriod> {
        val periods = mutableListOf<PullPeriod>()
        val now = trip.events.filter { !it.active }.map { event ->
            RomPull(event.startMs, event.rpm?.toDouble(), event.loadGRev?.toString()?.toDoubleOrNull(),
                event.maxPullDeg.toDouble(), event.boostKpa?.toDouble()?.takeIf(Double::isFinite),
                event.afr?.toDouble()?.takeIf { it.isFinite() && it > 0 }, event.source, bump = event.bump)
        }
        if (now.isNotEmpty()) periods += PullPeriod(null, now, true)
        val file = directory?.let { File(it, "logs/knock.csv") } ?: return periods
        if (!file.isFile) return periods
        val rows = EventJournal.KNOCK.read(file) snapshot@{ input, length, _ ->
            if (length == 0L) return@snapshot emptyList<RomPull>()
            val prefix = ByteArray(minOf(length, 4096L).toInt())
            DataInputStream(input).readFully(prefix)
            val header = prefix.toString(Charsets.UTF_8).substringBefore('\n').trimEnd('\r').removePrefix("\uFEFF")
            val offset = (length - MAX_BYTES).coerceAtLeast(0L)
            input.channel.position(offset)
            val tail = ByteArray((length - offset).toInt())
            DataInputStream(input).readFully(tail)
            val lines = tail.toString(Charsets.UTF_8).lineSequence().drop(1)
            parse(header, lines)
        }
        val zone = ZoneId.systemDefault()
        val grouped = rows.groupBy { Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate().toString() }
        for ((day, events) in grouped.toSortedMap(reverseOrder())) {
            for (manual in listOf(false, true)) {
                val group = events.filter { (it.imageHash == null) == manual }
                if (group.isNotEmpty()) periods += PullPeriod(day, group, manual)
            }
        }
        return periods
    }

    internal fun parse(header: String, lines: Sequence<String>): List<RomPull> {
        val keys = CsvRead.split(header, ',')
        if (keys.distinct().size != keys.size ||
            !keys.containsAll(listOf("time", "rpm", "load_g_rev", "max_pull_deg"))) throw IOException()
        val columns = keys.withIndex().associate { it.value to it.index }
        val result = ArrayDeque<RomPull>()
        for (line in lines) {
            if (line.isBlank() || line.length > 4096) continue
            val row = CsvRead.split(line, ',')
            fun field(key: String) = columns[key]?.let { row.getOrNull(it) }?.takeIf { it.isNotBlank() }
            fun number(key: String) = field(key)?.toDoubleOrNull()?.takeIf(Double::isFinite)
            val time = field("time")?.let { CsvRead.dateMs(it) } ?: continue
            if (result.size == EventJournal.KNOCK.keep) result.removeFirst()
            result.addLast(RomPull(time, number("rpm"), number("load_g_rev"), number("max_pull_deg"),
                number("boost_kpa"), number("afr")?.takeIf { it > 0 }, field("knock_source"),
                field("rom_id"), field("rom_sha256"), field("definition_sha256"), field("bump") == "1"))
        }
        return result.toList()
    }
}

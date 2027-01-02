package com.o2z.subidash.light.rom

import kg.forester.sg.rom.RomChecksum
import kg.forester.sg.rom.RomSession
import kg.forester.sg.rom.RomTable
import java.util.BitSet

/** Snapshot for display. No writable image or active selection crosses into the UI. */
class RomField internal constructor(
    val values: DoubleArray?, val raw: DoubleArray?, val units: String, val states: List<String>,
    val changed: Set<Int>, val owners: List<String>, val issue: RomIssue?,
)

class RomSheet internal constructor(val view: TableView, val fields: Map<RomPart, RomField>) {
    val hasSurface = view.info.cols > 1 && view.info.rows > 1 && RomPart.X in fields && RomPart.Y in fields &&
        fields.getValue(RomPart.CELLS).values != null
}

internal fun inspectTable(view: TableView, reader: RomSession, copy: RomWorkingCopy?, reason: RomIssue?): RomSheet {
    val table = reader.tables.single { it.name == view.info.name }
    val fields = mutableMapOf<RomPart, RomField>()
    fun add(part: RomPart, target: RomTable?) {
        if (target == null) return
        val selection = copy?.select(table.name, 0, part = part)
        val issue = try {
            selection?.requireEditable()
            reason
        } catch (e: RomFailure) {
            e.issue
        }
        val scale = target.scaling
        val raw = scale.storage?.let { type ->
            DoubleArray(target.count) { type.read(reader.bytes, target.at(it), scale.little) }
        }
        val values = raw?.let { DoubleArray(it.size) { i -> scale.value(it[i]) } }
        fields[part] = RomField(values, raw, scale.units, scale.states.map { it.first }.distinct(),
            reader.changed(target), selection?.owners.orEmpty(), issue)
    }
    add(RomPart.CELLS, table)
    add(RomPart.X, reader.axis(table, true))
    add(RomPart.Y, reader.axis(table, false))
    return RomSheet(view, fields)
}

data class RomDifference(
    val table: String?, val part: RomPart?, val column: Int, val row: Int,
    val addresses: IntRange, val before: String, val after: String, val checksum: Boolean = false,
)

data class RomComparison(
    val compatible: Boolean, val byteCount: Int, val tables: Set<String>, val unknownBytes: Int,
    val checksumBytes: Int, val differences: List<RomDifference>, val truncated: Boolean,
)

data class RomPreview(
    val name: String, val checksum: String?, val comparison: RomComparison, val audit: FileAudit? = null,
)

private fun ByteArray.hex(range: IntRange): String {
    if (range.first >= size) return "—"
    return (range.first..minOf(range.last, lastIndex)).joinToString(" ", limit = 8) {
        (this[it].toInt() and 255).toString(16).padStart(2, '0')
    }
}

/** Count a shared byte once and show each owner. Different schemas only get a byte comparison. */
internal fun compareImages(before: ByteArray, after: ByteArray, reader: RomSession?): RomComparison {
    val changed = BitSet()
    for (i in 0 until minOf(before.size, after.size)) if (before[i] != after[i]) changed.set(i)
    changed.set(minOf(before.size, after.size), maxOf(before.size, after.size))
    val remaining = changed.clone() as BitSet
    val names = linkedSetOf<String>()
    val rows = mutableListOf<RomDifference>()
    // Bound UI allocations for arbitrary pairs of BIN files. Counts include the entire image.
    val limit = 512
    var truncated = false
    fun describe(owner: String, part: RomPart, target: RomTable?) {
        if (target == null || reader == null) return
        val span = target.span
        if (changed.nextSetBit(span.first) !in span) return
        names += owner
        remaining.clear(span.first, span.last + 1)
        val width = target.scaling.storage?.bytes ?: span.last - span.first + 1
        for (i in 0 until target.count) {
            if (rows.size == limit) { truncated = true; break }
            val at = if (target.switch) span.first else target.at(i)
            val range = at until at + width
            if (range.none { changed[it] }) continue
            fun value(image: ByteArray): String {
                val text = if (target.switch) reader.state(target, image) ?: "?"
                    else reader.value(target, i, image).toString() + " " + target.scaling.units
                return text.trimEnd() + " [" + image.hex(range) + "]"
            }
            rows += RomDifference(owner, part, i % target.cols, i / target.cols, range, value(before), value(after))
        }
    }
    if (reader != null && !changed.isEmpty) for (table in reader.tables) {
        describe(table.name, RomPart.CELLS, table)
        describe(table.name, RomPart.X, reader.axis(table, true))
        describe(table.name, RomPart.Y, reader.axis(table, false))
    }
    fun ranges(bits: BitSet, checksum: Boolean) {
        var first = bits.nextSetBit(0)
        while (first >= 0) {
            if (rows.size == limit) { truncated = true; break }
            val end = bits.nextClearBit(first)
            val range = first until end
            rows += RomDifference(null, null, 0, 0, range, before.hex(range), after.hex(range), checksum)
            first = bits.nextSetBit(end)
        }
    }
    var sumBytes = 0
    if (reader != null && reader.checksum != RomChecksum.State.UNKNOWN) {
        val span = RomChecksum.span(before.size)
        val sums = BitSet().apply { set(span.first, span.last + 1); and(remaining) }
        sumBytes = sums.cardinality()
        remaining.andNot(sums)
        ranges(sums, true)
    }
    ranges(remaining, false)
    return RomComparison(reader != null, changed.cardinality(), names, remaining.cardinality(), sumBytes, rows, truncated)
}

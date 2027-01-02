package com.o2z.subidash.light.rom

import kg.forester.sg.rom.RomChecksum
import kg.forester.sg.rom.RomGrid
import kg.forester.sg.rom.RomScaling
import kg.forester.sg.rom.RomSession
import kg.forester.sg.rom.RomStorage
import kg.forester.sg.rom.RomTable
import kotlin.math.abs

private val decimal = Regex("""[+-]?(?:[0-9]+(?:[.,][0-9]+)?|[.,][0-9]+)(?:[Ee][+-]?[0-9]+)?""")

/** A single physical value, delta or percentage. Grouping separators are not supported. */
fun parseRomNumber(input: String): Double {
    val text = input.trim()
    ensureRom(text.length <= 64 && decimal.matches(text), RomIssue.VALUE)
    val value = text.replace(',', '.').toDoubleOrNull() ?: throw RomFailure(RomIssue.VALUE)
    ensureRom(value.isFinite() && (value != 0.0 || text.takeWhile { it != 'e' && it != 'E' }.none { it in '1'..'9' }),
        RomIssue.VALUE)
    return value
}

private fun RomScaling.checkLimits(v: Double) {
    ensureRom(v.isFinite() && (min == null || v >= min) && (max == null || v <= max), RomIssue.VALUE)
}

private fun RomStorage.round(raw: Double): Double =
    if (this == RomStorage.FLOAT) raw.toFloat().toDouble() else Math.rint(raw)

/** In addition to beta53's tolerance, require finite physical values and exact stored precision. */
internal fun RomSession.reversible(table: RomTable): Boolean {
    val scale = table.scaling
    val type = scale.storage ?: return false
    return editable(table) && (0 until table.count).all { i ->
        val raw = type.read(original, table.at(i), scale.little)
        val value = scale.value(raw)
        value.isFinite() && type.round(scale.raw(value)) == raw
    }
}

/** Predict the physical value after storage. CarPulse clamps on write, so validate before calling it. */
internal fun RomScaling.quantize(request: Double): Double {
    checkLimits(request)
    val type = storage ?: throw RomFailure(RomIssue.SCHEMA)
    val raw = raw(request)
    ensureRom(raw.isFinite(), RomIssue.FORMULA)
    ensureRom(raw in type.lo..type.hi, RomIssue.VALUE)
    // A wrong inverse may still pass editable() on an all-zero original.
    val back = value(raw)
    ensureRom(back.isFinite() && abs(back - request) <= 1e-12 * maxOf(1.0, abs(request)), RomIssue.FORMULA)
    val stored = type.round(raw)
    ensureRom(type != RomStorage.FLOAT || raw == 0.0 || stored != 0.0, RomIssue.VALUE)
    val actual = value(stored)
    ensureRom(actual.isFinite() && type.round(raw(actual)) == stored, RomIssue.FORMULA)
    checkLimits(actual)
    return actual
}

/** A smaller increment than the storage resolution still moves one raw step, including inverse scales. */
internal fun RomSession.stepValue(table: RomTable, cell: Int, direction: Int): Double {
    val scale = table.scaling
    val type = scale.storage!!
    val now = value(table, cell)
    val delta = inc(table)
    ensureRom(scale.inc == null || scale.inc > 0.0, RomIssue.SCHEMA)
    val request = now + direction * delta
    val actual = scale.quantize(request)
    if (actual != now) return request
    val old = type.read(bytes, table.at(cell), scale.little)
    val sign = Math.signum(scale.raw(request) - old)
    ensureRom(sign != 0.0, RomIssue.VALUE)
    val next = if (type == RomStorage.FLOAT) Math.nextAfter(old.toFloat(), sign * Double.POSITIVE_INFINITY).toDouble()
        else old + sign
    return scale.value(next)
}

internal fun axisOrder(values: DoubleArray): Int {
    ensureRom(values.all { it.isFinite() }, RomIssue.FORMULA)
    if (values.size < 2) return 0
    val ascending = values[1] > values[0]
    ensureRom((1 until values.size).all { i ->
        if (ascending) values[i] > values[i - 1] else values[i] < values[i - 1]
    }, RomIssue.AXIS)
    return if (ascending) 1 else -1
}

// Compute the requested values before RomStorage can clip them. Numeric axes use their real
// spacing. Only static labels (and editing the axis itself) use equally spaced positions.
internal fun interpolated(grid: RomGrid, table: RomTable, cells: List<Int>, way: Interpolation): DoubleArray {
    val left = cells.first() % grid.cols
    val right = cells.last() % grid.cols
    val top = cells.first() / grid.cols
    val bottom = cells.last() / grid.cols
    fun weights(axis: DoubleArray, numeric: Boolean, start: Int, end: Int): DoubleArray {
        if (numeric) axisOrder(axis)
        return DoubleArray(end - start + 1) { i ->
            if (numeric) (axis[start + i] - axis[start]) / (axis[end] - axis[start])
            else i.toDouble() / (end - start)
        }
    }
    val x = if (way == Interpolation.DOWN) null else weights(grid.x, table.x?.addr != null, left, right)
    val y = if (way == Interpolation.ACROSS) null else weights(grid.y, table.y?.addr != null, top, bottom)
    fun mix(a: Double, b: Double, fraction: Double) = a * (1 - fraction) + b * fraction
    return DoubleArray(cells.size) { i ->
        val col = cells[i] % grid.cols
        val row = cells[i] / grid.cols
        fun line(r: Int) = if (x == null) grid[col, r] else mix(grid[left, r], grid[right, r], x[col - left])
        if (y == null) line(row) else mix(line(top), line(bottom), y[row - top])
    }
}

private fun IntRange.overlaps(other: IntRange) = first <= other.last && other.first <= last

/** Only exact aliases of the same axis can share writable storage, even across X and Y. */
internal class RomLayout(reader: RomSession) {
    private data class Region(val table: RomTable, val owner: String, val axis: Boolean)

    private val regions = buildList {
        for (table in reader.tables) {
            add(Region(table, table.name, false))
            reader.axis(table, true)?.let { add(Region(it, table.name, true)) }
            reader.axis(table, false)?.let { add(Region(it, table.name, true)) }
        }
    }
    private val id = reader.def.internalIdAt!!.let { it until it + reader.def.internalId.length }
    private val checksum = RomChecksum.span(reader.original.size)

    fun owners(target: RomTable): List<String> = regions.filter { it.table.span.overlaps(target.span) }
        .map { it.owner }.distinct()

    fun check(target: RomTable, axis: Boolean) {
        val span = target.span
        ensureRom(!span.overlaps(id) && !span.overlaps(checksum), RomIssue.OVERLAP)
        for (region in regions) {
            val other = region.table
            if (other === target || !span.overlaps(other.span)) continue
            ensureRom(axis && region.axis && other.span == span && other.scaling === target.scaling, RomIssue.OVERLAP)
        }
    }
}

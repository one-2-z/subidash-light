package com.o2z.subidash.light.rom

import kg.forester.sg.rom.RomChecksum
import kg.forester.sg.rom.RomDef
import kg.forester.sg.rom.RomFiles
import kg.forester.sg.rom.RomPiece
import kg.forester.sg.rom.RomScaling
import kg.forester.sg.rom.RomSelection
import kg.forester.sg.rom.RomSession
import kg.forester.sg.rom.RomTable
import kg.forester.sg.rom.RomWay

enum class RomPart { CELLS, X, Y }
enum class Interpolation(internal val upstream: RomWay) {
    ACROSS(RomWay.ACROSS), DOWN(RomWay.DOWN), BOTH(RomWay.BOTH)
}
data class RomBlock(val cols: Int, val rows: Int, val units: String, val values: List<Double>)

/** A detached candidate for a new file. It has no write access to the library or the original URI. */
class RomVersion internal constructor(document: RomDocument, private val data: ByteArray, private val def: RomDef) {
    val parentHash = document.image.hash
    val definitions = document.version
    val definitionHash = document.selected!!.hash
    val hash = sha256(data)
    val checksum = RomChecksum.state(data).name
    fun bytes(): ByteArray = data.copyOf()

    internal fun verifyReadBack(read: ByteArray) {
        ensureRom(read.size == data.size && read.contentEquals(data) && sha256(read) == hash, RomIssue.EXPORT)
        val reopened = RomSession("version", read, def)
        ensureRom(reopened.compareProblem(data) == null && reopened.tables.size == def.tables.size, RomIssue.EXPORT)
        verifyRomSum(read, checksum)
    }
}

/** One editor, owned by one caller. Selections always address the definitions this document opened with. */
class RomWorkingCopy internal constructor(
    val document: RomDocument, original: ByteArray, definition: RomDef,
    private val readOnly: Set<RomScaling>,
) {
    private val session = RomSession(document.image.name, original.copyOf(), definition)
    private val layout = RomLayout(session)
    private val reversible = mutableMapOf<RomTable, Boolean>()
    private val touched = java.util.BitSet()
    private var pending: RomVersion? = null
    var closed = false
        private set
    val dirty get() = !closed && !session.bytes.contentEquals(session.original)
    val canUndo get() = !closed && session.canUndo

    fun table(name: String): TableView {
        check(!closed)
        return document.view(session, name)
    }

    fun inspect(name: String) = inspectTable(table(name), session, this, null)

    fun tableIssue(name: String): RomIssue? = try {
        select(name, 0).requireEditable()
        null
    } catch (e: RomFailure) {
        e.issue
    }

    fun compare(): RomComparison {
        check(!closed)
        return compareImages(session.original, session.bytes, session)
    }

    fun preview(taken: Set<String>, repairBadChecksum: Boolean = false): RomPreview {
        check(!closed)
        val valid = try { verifiedImage(repairBadChecksum) } catch (_: RomFailure) { null }
        val diff = compareImages(session.original, valid ?: session.bytes, session)
        val audit = if (valid != null && document.hardware?.model != null)
            auditFiles(document, document, session.original, valid, diff) else null
        return RomPreview(RomFiles.nextName(document.image.name, taken + document.image.name),
            valid?.let { RomChecksum.state(it).name }, diff, audit)
    }

    /** Zero-based corners in displayed row-major order, including for swapped tables. */
    fun select(name: String, from: Int, to: Int = from, part: RomPart = RomPart.CELLS): Selection {
        check(!closed)
        val table = session.tables.singleOrNull { it.name == name } ?: throw RomFailure(RomIssue.SCHEMA)
        val target = when (part) {
            RomPart.CELLS -> table
            RomPart.X, RomPart.Y -> session.axis(table, part == RomPart.X) ?: throw RomFailure(RomIssue.SCHEMA)
        }
        ensureRom(from in 0 until target.count && to in 0 until target.count, RomIssue.SELECTION)
        return Selection(target, part, RomSelection(from, to))
    }

    inner class Selection internal constructor(
        private val target: RomTable, val part: RomPart, private val rectangle: RomSelection,
    ) {
        private val cells = rectangle.cells(target.cols)
        private val cols = cells.last() % target.cols - cells.first() % target.cols + 1
        private val rows = cells.size / cols
        private val axis = part != RomPart.CELLS
        val owners get() = layout.owners(target)
        val units get() = target.scaling.units
        val states get() = target.scaling.states.map { it.first }.distinct()
        val changed: Boolean get() {
            check(!closed)
            val changed = session.changed(target)
            return cells.any { it in changed }
        }

        fun requireEditable() {
            check(!closed)
            layout.check(target, axis)
            ensureRom(target.scaling !in readOnly, RomIssue.SCHEMA)
            if (target.switch) {
                ensureRom(session.state(target) != null && states.none { it.isBlank() }, RomIssue.STATE)
                val variants = target.scaling.states.groupBy { it.second.toList() }
                ensureRom(variants.values.all { group -> group.all { it.first == group.first().first } }, RomIssue.STATE)
            } else {
                ensureRom(reversible.getOrPut(target) { session.reversible(target) }, RomIssue.FORMULA)
                if (axis) axisOrder(axisValues())
            }
        }

        private fun axisValues() = DoubleArray(target.count) { session.value(target, it) }

        private fun checkAxis(values: DoubleArray) {
            if (!axis) return
            val all = axisValues()
            val order = axisOrder(all)
            cells.forEachIndexed { index, cell -> all[cell] = values[index] }
            ensureRom(axisOrder(all) == order, RomIssue.AXIS)
        }

        private fun numeric() {
            check(!closed)
            ensureRom(!target.switch, RomIssue.SCHEMA)
        }

        fun copy(): RomBlock {
            numeric()
            val block = session.copy(target, cells)
            ensureRom(block.v.all { it.isFinite() }, RomIssue.FORMULA)
            return RomBlock(cols, rows, units, block.v.toList())
        }

        // Validate every result first, then make exactly one CarPulse history entry. Read storage back
        // before exposing the result. Never undo the preceding edit on a no-op or a failed preflight.
        private fun apply(requests: DoubleArray): List<Double> {
            numeric()
            requireEditable()
            val expected = DoubleArray(cells.size) { target.scaling.quantize(requests[it]) }
            checkAxis(expected)
            val before = target.span.let { session.bytes.copyOfRange(it.first, it.last + 1) }
            if (requests.all { it == requests.first() }) {
                session.set(target, cells, requests.first())
            } else {
                session.paste(target, cells.first(), RomPiece(cols, rows, requests, units))
            }
            val changed = before.indices.any { before[it] != session.bytes[target.addr + it] }
            val actual = cells.map { session.value(target, it) }
            if (actual.indices.any { actual[it] != expected[it] }) {
                if (changed) session.undo()
                throw RomFailure(RomIssue.FORMULA)
            }
            if (changed) {
                pending = null
                val width = target.scaling.storage!!.bytes
                cells.forEach { cell -> target.at(cell).let { touched.set(it, it + width) } }
            }
            return actual
        }

        fun set(value: Double) = apply(DoubleArray(cells.size) { value })

        private fun update(value: (Int) -> Double): List<Double> {
            numeric()
            return apply(DoubleArray(cells.size) { value(cells[it]) })
        }

        fun add(delta: Double) = update { session.value(target, it) + delta }
        fun scale(percent: Double) = update { session.value(target, it) * (1 + percent / 100) }

        fun step(direction: Int): List<Double> {
            ensureRom(direction == 1 || direction == -1, RomIssue.VALUE)
            return update { session.stepValue(target, it, direction) }
        }

        fun paste(block: RomBlock): List<Double> {
            ensureRom(block.cols == cols && block.rows == rows && block.values.size == cells.size, RomIssue.SELECTION)
            ensureRom(block.units == units, RomIssue.UNITS)
            return apply(block.values.toDoubleArray())
        }

        fun interpolate(way: Interpolation): List<Double> {
            numeric()
            ensureRom(way.upstream in rectangle.ways(target.cols), RomIssue.SELECTION)
            return apply(interpolated(session.grid(target), target, cells, way))
        }

        fun setState(name: String): String {
            ensureRom(target.switch && name in states, RomIssue.STATE)
            requireEditable()
            if (session.state(target) != name) {
                session.setState(target, name)
                touched.set(target.span.first, target.span.last + 1)
                pending = null
            }
            return session.state(target) ?: throw RomFailure(RomIssue.STATE)
        }

        fun revert() {
            requireEditable()
            if (!changed) return
            if (axis) checkAxis(DoubleArray(cells.size) { session.value(target, cells[it], session.original) })
            session.revert(target, cells)
            pending = null
        }
    }

    /** Returns every affected table, including all owners of a shared axis. */
    fun undo(): List<String> {
        check(!closed)
        val table = session.undo() ?: return emptyList()
        pending = null
        return layout.owners(table)
    }

    private fun verifiedImage(repairBadChecksum: Boolean): ByteArray {
        check(!closed)
        ensureRom(session.checksum != RomChecksum.State.BAD || repairBadChecksum, RomIssue.CHECKSUM)
        val built = session.build() ?: throw RomFailure(RomIssue.CHECKSUM)
        ensureRom(session.compareProblem(built) == null, RomIssue.CORRUPT)
        session.verifyChanges(built, touched)
        return built
    }

    fun prepareVersion(repairBadChecksum: Boolean = false): RomVersion {
        val version = RomVersion(document, verifiedImage(repairBadChecksum), session.def)
        pending = version
        return version
    }

    /** A dirty editor stays open until the caller explicitly discards it or verifies its current version. */
    fun close(discardChanges: Boolean = false): Boolean {
        if (dirty && !discardChanges) return false
        pending = null
        closed = true
        return true
    }

    fun closeAfterExport(version: RomVersion, result: ExportResult?): Boolean {
        if (closed || pending !== version || result != ExportResult.VERIFIED) return false
        return close(discardChanges = true)
    }
}

package com.o2z.subidash.light.rom

import kg.forester.sg.rom.RomAxis
import kg.forester.sg.rom.RomChecksum
import kg.forester.sg.rom.RomDef
import kg.forester.sg.rom.RomDefFile
import kg.forester.sg.rom.RomDefs
import kg.forester.sg.rom.RomScaling
import kg.forester.sg.rom.RomSession
import kg.forester.sg.rom.RomTable

internal data class Definition(
    val hash: String, val file: RomDefFile, val readOnly: Set<RomScaling>,
    val method: String = "", val chip: String = "",
)

data class RomChoice(
    val xmlId: String, val hash: String, val car: String, val ecuId: String, val offset: Int, val internalId: String,
)
data class TableInfo(val name: String, val category: String, val cols: Int, val rows: Int, val units: String)
data class AxisView(val name: String, val units: String, val labels: List<String>)
data class TableView(val info: TableInfo, val x: AxisView?, val y: AxisView?, val values: List<List<String>>)

/** Read-only projection pinned to the original and the exact definitions used when opening it. */
class RomDocument internal constructor(
    val image: RomImage,
    val version: String,
    val choices: List<RomChoice>,
    val selected: RomChoice?,
    val issue: RomIssue?,
    val excluded: Map<String, RomIssue>,
    private val session: RomSession?,
    private val original: ByteArray,
    private val editIssue: RomIssue? = null,
    private val readOnly: Set<RomScaling> = emptySet(),
    val hardware: RomHardware? = null,
) {
    val checksum: String = session?.checksum?.name ?: RomChecksum.State.UNKNOWN.name
    val tables = session?.tables.orEmpty().map {
        TableInfo(it.name, it.category, it.cols, it.rows, it.scaling.units)
    }

    val readOnlyReason = issue ?: if (session?.checksum == RomChecksum.State.UNKNOWN) RomIssue.CHECKSUM else editIssue

    fun workingCopy(): RomWorkingCopy {
        readOnlyReason?.let { throw RomFailure(it) }
        return RomWorkingCopy(this, original, session!!.def, readOnly)
    }

    fun compare(other: RomDocument): RomComparison {
        val sameMap = selected != null && selected.hash == other.selected?.hash && version == other.version &&
            issue == null && other.issue == null && original.size == other.original.size
        return compareImages(original, other.original, session.takeIf { sameMap })
    }

    fun reviewFiles(other: RomDocument): Pair<RomComparison, FileAudit> {
        val diff = compare(other)
        return diff to auditFiles(this, other, original, other.original, diff)
    }

    fun inspect(name: String) = inspectTable(table(name), session!!, null, readOnlyReason)

    fun table(name: String): TableView = view(session ?: throw RomFailure(issue ?: RomIssue.SCHEMA), name)

    internal fun view(reader: RomSession, name: String): TableView {
        val table = reader.tables.singleOrNull { it.name == name } ?: throw RomFailure(RomIssue.SCHEMA)
        val info = tables.single { it.name == name }
        if (table.switch) {
            val state = reader.state(table) ?: throw RomFailure(RomIssue.STATE)
            return TableView(info, null, null, listOf(listOf(state)))
        }
        val grid = reader.grid(table)
        fun number(value: Double, decimals: Int): String {
            ensureRom(value.isFinite(), RomIssue.FORMULA)
            return RomSession.text(value, decimals)
        }
        fun axis(a: RomAxis?, values: DoubleArray): AxisView? {
            if (a == null) return null
            val scale = a.scaling
            val labels = if (a.addr == null) a.labels.toList() else values.map { number(it, scale!!.decimals) }
            return AxisView(a.name, scale?.units.orEmpty(), labels)
        }
        return TableView(info, axis(table.x, grid.x), axis(table.y, grid.y), List(grid.rows) { r ->
            List(grid.cols) { c -> number(grid[c, r], table.scaling.decimals) }
        })
    }
}

private fun RomTable.problem(size: Int): RomIssue? {
    fun fits(at: Int, length: Long) = at >= 0 && length > 0 && at.toLong() + length <= size
    val length = if (switch) {
        if (count != 1 || scaling.states.map { it.second.size }.distinct().size != 1) return RomIssue.SCHEMA
        scaling.states.first().second.size.toLong()
    } else {
        val storage = scaling.storage ?: return RomIssue.SCHEMA
        if (cols.toLong() * rows > 65_536) return RomIssue.LIMIT
        cols.toLong() * rows * storage.bytes
    }
    if (!fits(addr, length)) return RomIssue.RANGE
    for (axis in listOfNotNull(x, y)) {
        val at = axis.addr
        if (at == null) {
            if (axis.labels.size != axis.elements) return RomIssue.SCHEMA
        } else {
            val width = axis.scaling?.storage?.bytes ?: return RomIssue.SCHEMA
            if (!fits(at, axis.elements.toLong() * width)) return RomIssue.RANGE
        }
    }
    return null
}

internal fun resolveChain(leaf: RomDefFile, definitions: List<Definition>): List<RomDefFile> {
    val files = definitions.associate { it.file.xmlId.uppercase() to it.file }
    val chain = mutableListOf<RomDefFile>()
    var current = leaf
    while (true) {
        ensureRom(current !in chain, RomIssue.CYCLE)
        ensureRom(chain.size < 32, RomIssue.LIMIT)
        chain += current
        val parents = current.includes.map { it.uppercase() }.distinct()
        if (parents.isEmpty()) return chain
        ensureRom(parents.size == 1, RomIssue.AMBIGUOUS)
        current = files[parents.single()] ?: throw RomFailure(RomIssue.MISSING_BASE)
    }
}

internal fun openDocument(
    image: RomImage, bytes: ByteArray, version: String, definitions: List<Definition>, choice: String?,
): RomDocument {
    // Check by subtraction before calling fits(), whose upstream Int addition can overflow.
    val candidates = definitions.mapNotNull { (hash, file) ->
        val at = file.internalIdAt ?: return@mapNotNull null
        if (at !in 0..(bytes.size - file.internalId.length) || !RomDefs.fits(bytes, file.internalId, at)) null
        else RomChoice(file.xmlId, hash, file.car, file.ecuId, at, file.internalId)
    }.sortedBy { it.xmlId }
    val selected = if (choice == null) candidates.singleOrNull() else candidates.singleOrNull { it.hash == choice }
    fun blocked(reason: RomIssue) = RomDocument(image, version, candidates, selected, reason, emptyMap(), null, bytes)
    if (selected == null) return blocked(when {
        definitions.isEmpty() -> RomIssue.NO_DEFS
        candidates.isEmpty() -> RomIssue.NO_MATCH
        else -> RomIssue.AMBIGUOUS
    })
    val leaf = definitions.single { it.hash == selected.hash }.file
    val chain = try {
        resolveChain(leaf, definitions)
    } catch (failure: RomFailure) {
        return blocked(failure.issue)
    }
    val resolved = RomDefs.resolve(leaf, chain)
    if (resolved.missing.isNotEmpty()) return blocked(RomIssue.MISSING_BASE)
    val def = resolved.def
    val layers = chain.flatMap { it.tables }.groupBy { it.name }
    val rejected = layers.keys.associateWith { RomIssue.SCHEMA }.toMutableMap()
    val safe = def.tables.filter { table ->
        val raw = layers.getValue(table.name)
        val axes = raw.flatMap { it.axes }
        // A misspelled or unresolved axis must never turn a matrix into a scalar.
        val kinds = axes.filter { it.kind != null }.associate { it.name to it.kind }
        val dimensions = listOfNotNull(table.x, table.y).size
        val type = raw.firstNotNullOfOrNull { it.attrs["type"] }?.uppercase()
        val invalid = raw.any { layer ->
            val ids = layer.axes.map { it.kind ?: kinds[it.name] }
            null in ids || ids.distinct().size != ids.size
        } || (type != null && type != "${dimensions + 1}D")
        val problem = if (invalid) RomIssue.SCHEMA else table.problem(bytes.size)
        if (problem == null) rejected.remove(table.name) else rejected[table.name] = problem
        problem == null
    }
    val validated = RomDef(def.xmlId, def.internalId, def.internalIdAt, def.ecuId, def.car, def.checksum, safe)
    // An unplaced base template has no bytes. For an excluded table with an address, however,
    // the extent of possible aliasing with the supposedly safe tables is unknown.
    val unverified = rejected.keys.firstOrNull { name ->
        layers.getValue(name).any { layer ->
            "address" in layer.attrs || layer.axes.any { "address" in it.attrs }
        }
    }
    val readOnly = definitions.filter { it.file in chain }.flatMap { it.readOnly }.toSet()
    return RomDocument(image, version, candidates, selected, if (safe.isEmpty()) RomIssue.SCHEMA else null,
        rejected, RomSession(image.name, bytes, validated), bytes, unverified?.let { rejected.getValue(it) }, readOnly,
        hardwareFor(chain, definitions))
}

package com.o2z.subidash.light.rom

import kg.forester.sg.rom.RomFiles
import com.o2z.subidash.light.ecuflash.EngineIdentity
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

data class RomImage(val name: String, val hash: String, val size: Int, val added: Long) {
    val simulated get() = size == 256 && name == "SIM-0001.sim"
}
data class RomCatalog(val images: List<RomImage>, val definitionCount: Int, val version: String)
data class ImportResult(val accepted: Int, val duplicates: Int, val ignored: Int)
enum class ExportResult { WRITTEN, VERIFIED }
data class CopyCheck(val hash: String, val size: Int, val differences: Int, val first: Int?) {
    val identical get() = differences == 0
}

/** Private files only. The index is the commit point for a whole import, including a ZIP of definitions. */
class RomLibrary(private val dir: File) {
    private data class Item(val file: RomImage, val xmlId: String = "")
    private class Index(
        val items: MutableList<Item> = mutableListOf(),
        val sources: MutableSet<String> = mutableSetOf(),
    ) {
        val defs get() = items.filter { it.xmlId.isNotEmpty() }
        val images get() = items.filter { it.xmlId.isEmpty() }.map { it.file }
        val version get() = sha256(defs.map { it.file.hash }.sorted().joinToString("").toByteArray())
        fun image(hash: String) = images.singleOrNull { it.hash == hash } ?: throw RomFailure(RomIssue.CORRUPT)
    }

    private val index = File(dir, "catalog")
    private val fingerprint = Regex("[0-9a-f]{64}")

    // One writer across Activity recreation. No caller-supplied names become paths.
    private companion object {
        val lock = Any()
        const val VERSION = 1
        const val MAX_IMAGES = 64
        const val MAX_SOURCES = 2048
    }

    private fun load(): Index {
        ensureRom(dir.isDirectory || dir.mkdirs(), RomIssue.SPACE)
        if (!index.exists()) return Index()
        val result = Index()
        DataInputStream(index.inputStream().buffered()).use { data ->
            ensureRom(data.readInt() == VERSION, RomIssue.CORRUPT)
            val count = data.readInt()
            ensureRom(count in 0..MAX_ENTRIES + MAX_IMAGES, RomIssue.CORRUPT)
            repeat(count) {
                val item = RomImage(data.readUTF(), data.readUTF(), data.readInt(), data.readLong())
                val id = data.readUTF()
                ensureRom(fingerprint.matches(item.hash) && item.size in 1..XML_LIMIT, RomIssue.CORRUPT)
                result.items += Item(item, id)
            }
            val sources = data.readInt()
            ensureRom(sources in 0..MAX_SOURCES, RomIssue.CORRUPT)
            repeat(sources) { result.sources += data.readUTF() }
            ensureRom(data.read() == -1 && result.sources.all(fingerprint::matches) &&
                result.defs.sumOf { it.file.size.toLong() } <= XML_LIMIT, RomIssue.CORRUPT)
        }
        return result
    }

    private fun publish(target: File, bytes: ByteArray) {
        ensureRom(dir.usableSpace > bytes.size, RomIssue.SPACE)
        val temp = File.createTempFile("pending-", ".tmp", dir)
        try {
            temp.outputStream().use { it.write(bytes); it.fd.sync() }
            ensureRom(temp.length() == bytes.size.toLong() && temp.readBytes().contentEquals(bytes), RomIssue.CORRUPT)
            Files.move(temp.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private fun store(catalog: Index, source: String?, additions: Map<String, ByteArray>) {
        if (source != null) catalog.sources += sha256(source.toByteArray())
        ensureRom(catalog.sources.size <= MAX_SOURCES, RomIssue.LIMIT)
        val buffer = java.io.ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            out.writeInt(VERSION)
            out.writeInt(catalog.items.size)
            catalog.items.forEach { (file, id) ->
                out.writeUTF(file.name)
                out.writeUTF(file.hash)
                out.writeInt(file.size)
                out.writeLong(file.added)
                out.writeUTF(id)
            }
            out.writeInt(catalog.sources.size)
            catalog.sources.forEach(out::writeUTF)
        }
        val created = mutableListOf<File>()
        try {
            for ((hash, bytes) in additions) {
                val target = File(dir, hash)
                if (target.exists()) {
                    ensureRom(target.length() == bytes.size.toLong() && target.readBytes().contentEquals(bytes), RomIssue.CORRUPT)
                } else {
                    publish(target, bytes)
                    created += target
                }
            }
            publish(index, buffer.toByteArray())
        } catch (e: Exception) {
            created.forEach { it.delete() }
            throw e
        }
    }

    private fun checked(file: RomImage): ByteArray {
        val bytes = File(dir, file.hash).inputStream().use { it.bounded(file.size) }
        ensureRom(bytes.size == file.size && sha256(bytes) == file.hash, RomIssue.CORRUPT)
        return bytes
    }

    private fun item(name: String, bytes: ByteArray): RomImage {
        val label = name.substringAfterLast('/').substringAfterLast('\\').filterNot { it.isISOControl() }
            .trim().take(120).ifBlank { "ROM" }
        return RomImage(label, sha256(bytes), bytes.size, System.currentTimeMillis())
    }

    fun catalog(): RomCatalog = synchronized(lock) {
        val catalog = load()
        RomCatalog(catalog.images.asReversed(), catalog.defs.size, catalog.version)
    }

    /** Revalidate the on-disk index, definitions and matched images for each explicit lookup. */
    fun engineFiles(engine: EngineIdentity): EngineFiles = synchronized(lock) {
        val catalog = load()
        findEngineFiles(engine, definitions(catalog, DefinitionBudget()), catalog.images.asReversed(), ::checked)
    }

    /** Called with the answer of the physical ECU, before entering its programming session. */
    fun engineDefinition(ecuId: String, version: String): EngineDefinition? = synchronized(lock) {
        val catalog = load()
        ensureRom(catalog.version == version, RomIssue.CONFLICT)
        engineDefinition(ecuId, definitions(catalog, DefinitionBudget()))
    }

    /** A saved image, never the editor's mutable buffer. Reopen it against the pinned XML set. */
    fun programmingImage(document: RomDocument): ByteArray = synchronized(lock) {
        val catalog = load()
        val image = catalog.image(document.image.hash)
        ensureRom(!image.simulated && image == document.image && catalog.version == document.version, RomIssue.CONFLICT)
        val bytes = checked(image)
        val reopened = openDocument(image, bytes, catalog.version, definitions(catalog, DefinitionBudget()), document.selected?.hash)
        ensureRom(reopened.selected != null && reopened.selected == document.selected &&
            reopened.hardware?.model != null && reopened.hardware == document.hardware &&
            reopened.hardware.conflicting == false && reopened.readOnlyReason == null, RomIssue.NO_MATCH)
        ensureRom(reopened.checksum == "OK", RomIssue.CHECKSUM)
        bytes
    }

    /** Compare against the copy made by the driver, even when the editor library is full. */
    fun reviewDeviceCopy(document: RomDocument, original: ByteArray): Pair<RomComparison, FileAudit> = synchronized(lock) {
        val catalog = load()
        ensureRom(catalog.version == document.version, RomIssue.CONFLICT)
        val fromEcu = openDocument(item("ECU.bin", original), original, catalog.version,
            definitions(catalog, DefinitionBudget()), document.selected?.hash)
        fromEcu.reviewFiles(document)
    }

    /** Compare independent file content; this never establishes who read a file or from which ECU. */
    fun verifyCopy(hash: String, input: InputStream): CopyCheck {
        val original = synchronized(lock) { checked(load().image(hash)) }
        val candidate = input.bounded(RomFiles.MAX)
        val common = minOf(original.size, candidate.size)
        var differences = maxOf(original.size, candidate.size) - common
        var first: Int? = null
        for (i in 0 until common) if (original[i] != candidate[i]) {
            if (first == null) first = i
            differences++
        }
        val digest = sha256(candidate)
        if (differences == 0) ensureRom(digest == hash, RomIssue.CORRUPT)
        return CopyCheck(digest, candidate.size, differences, first ?: common.takeIf { differences > 0 })
    }

    /** Commit only a verified, independently reopenable copy. A failed save must leave the editor intact. */
    fun saveVersion(name: String, version: RomVersion): RomImage = synchronized(lock) {
        val catalog = load()
        checked(catalog.image(version.parentHash))
        ensureRom(catalog.version == version.definitions, RomIssue.CONFLICT)
        val bytes = version.bytes()
        val image = item(name, bytes)
        val defs = definitions(catalog, DefinitionBudget())
        val reopened = openDocument(image, bytes, catalog.version, defs, version.definitionHash)
        ensureRom(reopened.readOnlyReason == null && reopened.checksum == version.checksum, RomIssue.EXPORT)
        version.verifyReadBack(bytes)
        val existing = catalog.images.find { it.hash == image.hash }
        if (existing == null) {
            ensureRom(catalog.images.size < MAX_IMAGES, RomIssue.LIMIT)
            catalog.items += Item(image)
            store(catalog, null, mapOf(image.hash to bytes))
        }
        val committed = load().image(image.hash)
        version.verifyReadBack(checked(committed))
        committed
    }

    /** Only the local library item. Never follow a caller-supplied path or forget an external source guard. */
    fun removeImage(expected: RomImage) = synchronized(lock) {
        val catalog = load()
        val stored = catalog.image(expected.hash)
        ensureRom(stored == expected, RomIssue.CONFLICT)
        catalog.items.removeAll { it.xmlId.isEmpty() && it.file == stored }
        store(catalog, null, emptyMap())
        // After the index commit a failed cleanup can at worst leave an unreferenced private blob.
        if (catalog.items.none { it.file.hash == stored.hash }) File(dir, stored.hash).delete()
        Unit
    }

    fun importBin(name: String, source: String, input: InputStream): RomImage = synchronized(lock) {
        val catalog = load()
        val bytes = input.bounded(RomFiles.MAX)
        ensureRom(RomFiles.problem(name, bytes) == null, RomIssue.BIN)
        addImage(catalog, item(name, bytes), source, bytes)
    }

    /** Only the private simulator archive can supply this small, read-only image. */
    internal fun addSimulationCopy(bytes: ByteArray): RomImage = synchronized(lock) {
        val image = item("SIM-0001.sim", bytes)
        ensureRom(image.simulated, RomIssue.BIN)
        addImage(load(), image, "sim://ecu/backup", bytes)
    }

    private fun addImage(catalog: Index, image: RomImage, source: String, bytes: ByteArray): RomImage {
        val previous = catalog.images.find { it.hash == image.hash }
        if (previous == null) {
            ensureRom(catalog.images.size < MAX_IMAGES, RomIssue.LIMIT)
            catalog.items += Item(image)
        }
        store(catalog, source, mapOf(image.hash to bytes))
        return previous ?: image
    }

    private fun definitions(catalog: Index, budget: DefinitionBudget) = catalog.defs.map { item ->
        val definition = budget.parse(checked(item.file), item.file.hash)
        ensureRom(definition.file.xmlId == item.xmlId, RomIssue.CORRUPT)
        definition
    }

    fun importDefinitions(name: String, source: String, input: InputStream): ImportResult = synchronized(lock) {
        val catalog = load()
        val budget = DefinitionBudget()
        definitions(catalog, budget)
        val additions = linkedMapOf<String, ByteArray>()
        var size = catalog.defs.sumOf { it.file.size }
        var duplicates = 0
        val ignored = readDefinitions(dir, input, name) { entry, bytes ->
            val file = item(entry, bytes)
            if (catalog.defs.any { it.file.hash == file.hash }) {
                duplicates++
            } else {
                size += bytes.size
                ensureRom(size <= XML_LIMIT && catalog.defs.size < MAX_ENTRIES, RomIssue.LIMIT)
                val id = budget.parse(bytes, file.hash).file.xmlId
                ensureRom(catalog.defs.none { it.xmlId.uppercase() == id.uppercase() }, RomIssue.CONFLICT)
                additions[file.hash] = bytes
                catalog.items += Item(file, id)
            }
        }
        store(catalog, source, additions)
        ImportResult(additions.size, duplicates, ignored)
    }

    fun open(hash: String, choice: String? = null): RomDocument = synchronized(lock) {
        val catalog = load()
        val image = catalog.image(hash)
        val bytes = checked(image)
        if (image.simulated)
            return@synchronized RomDocument(image, catalog.version, emptyList(), null, RomIssue.SIMULATION, emptyMap(), null, bytes)
        val definitions = try {
            definitions(catalog, DefinitionBudget())
        } catch (_: java.io.IOException) {
            null
        } catch (_: RomFailure) {
            null
        }
        // The original remains exportable even if a definition has gone missing or is damaged.
        if (definitions == null) RomDocument(image, catalog.version, emptyList(), null, RomIssue.CORRUPT, emptyMap(), null, bytes)
        else openDocument(image, bytes, catalog.version, definitions, choice)
    }

    /** A new destination must be opened only after source and integrity checks. */
    fun exportVersion(
        version: RomVersion, destination: String, create: () -> OutputStream, readBack: () -> InputStream?,
    ): ExportResult {
        synchronized(lock) {
            val catalog = load()
            ensureRom(sha256(destination.toByteArray()) !in catalog.sources, RomIssue.SOURCE)
            checked(catalog.image(version.parentHash))
            ensureRom(catalog.defs.any { it.file.hash == version.definitionHash }, RomIssue.CORRUPT)
            // Reserve the destination before the provider can receive even a partial write.
            store(catalog, destination, emptyMap())
        }
        val bytes = version.bytes()
        create().use { it.write(bytes) }
        val stream = readBack() ?: return ExportResult.WRITTEN
        version.verifyReadBack(stream.use { it.bounded(bytes.size) })
        return ExportResult.VERIFIED
    }

    fun exportOriginal(
        hash: String, destination: String, create: () -> OutputStream, readBack: () -> InputStream?,
    ): ExportResult {
        val bytes = synchronized(lock) {
            val catalog = load()
            ensureRom(sha256(destination.toByteArray()) !in catalog.sources, RomIssue.SOURCE)
            checked(catalog.image(hash))
        }
        create().use { it.write(bytes) }
        val stream = readBack() ?: return ExportResult.WRITTEN
        val copy = stream.use { it.bounded(bytes.size) }
        ensureRom(copy.size == bytes.size && sha256(copy) == hash, RomIssue.EXPORT)
        return ExportResult.VERIFIED
    }
}

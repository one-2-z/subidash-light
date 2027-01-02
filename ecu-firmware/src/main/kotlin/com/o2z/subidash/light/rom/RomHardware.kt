package com.o2z.subidash.light.rom

import com.o2z.subidash.light.ecuflash.DensoModel
import com.o2z.subidash.light.ecuflash.EngineIdentity
import com.o2z.subidash.light.ecuflash.validEcuId
import kg.forester.sg.rom.RomChecksum
import kg.forester.sg.rom.RomDefFile

/** A definition describes a file. Neither the description nor a matching SSM ID proves what is in flash. */
data class RomHardware(val ecuId: String, val model: DensoModel?, val conflicting: Boolean) {
    fun match(engine: EngineIdentity): EngineMatch = when {
        !validEcuId(ecuId) -> EngineMatch.NO_ID
        ecuId != engine.ecuId -> EngineMatch.OTHER_ECU
        conflicting -> EngineMatch.AMBIGUOUS
        model == null -> EngineMatch.UNKNOWN
        !model.accepts(engine.cable, engine.bus) -> EngineMatch.OTHER_BUS
        else -> EngineMatch.SAME_METADATA
    }
}

enum class EngineMatch { NO_ID, OTHER_ECU, AMBIGUOUS, UNKNOWN, OTHER_BUS, SAME_METADATA }

/** Only the leaf identifies a car. Shared bases may supply chip and method, never an ECU identity. */
internal fun hardwareFor(chain: List<RomDefFile>, definitions: List<Definition>): RomHardware {
    val layers = definitions.filter { it.file in chain }
    val methods = layers.map { it.method.lowercase() }.filter(String::isNotBlank).distinct()
    val chips = layers.map { it.chip.uppercase() }.filter(String::isNotBlank).distinct()
    return RomHardware(chain.first().ecuId,
        DensoModel.from(methods.singleOrNull().orEmpty(), chips.singleOrNull().orEmpty()),
        methods.size > 1 || chips.size > 1)
}

data class EngineFiles(
    val match: EngineMatch,
    val model: DensoModel?,
    val xmlIds: List<String>,
    val images: List<RomImage>,
)

/** All definitions for the same engine must agree on one chip and programming method. */
data class EngineDefinition(val model: DensoModel, val versions: List<Pair<String, Int>>)

internal fun engineDefinition(ecuId: String, definitions: List<Definition>): EngineDefinition? {
    if (!validEcuId(ecuId)) return null
    val own = definitions.filter { it.file.ecuId == ecuId }
    val description = own.map { hardwareFor(resolveChain(it.file, definitions), definitions) }
        .distinct().singleOrNull() ?: return null
    val model = description.model?.takeUnless { description.conflicting } ?: return null
    val versions = own.mapNotNull { entry ->
        val id = entry.file.internalId
        val at = entry.file.internalIdAt ?: return@mapNotNull null
        if (id.isBlank() || id.any { it !in ' '..'~' } || at !in 0..(model.size - id.length)) null else id to at
    }.distinct()
    return if (versions.isEmpty()) null else EngineDefinition(model, versions)
}

internal fun findEngineFiles(
    engine: EngineIdentity, definitions: List<Definition>, images: List<RomImage>, read: (RomImage) -> ByteArray,
): EngineFiles {
    val own = definitions.filter { it.file.ecuId == engine.ecuId }
    val xml = own.map { it.file.xmlId }.sorted()
    fun result(match: EngineMatch, model: DensoModel? = null, files: List<RomImage> = emptyList()) =
        EngineFiles(match, model, xml, files)
    if (own.isEmpty()) return result(EngineMatch.NO_ID)
    val descriptions = own.map {
        try {
            hardwareFor(resolveChain(it.file, definitions), definitions)
        } catch (_: RomFailure) {
            return result(EngineMatch.AMBIGUOUS)
        }
    }
    val description = descriptions.distinct().singleOrNull() ?: return result(EngineMatch.AMBIGUOUS)
    val match = description.match(engine)
    val model = description.model ?: return result(match)
    if (match != EngineMatch.SAME_METADATA) return result(match, model)
    val ids = own.mapNotNull { entry ->
        val file = entry.file
        val offset = file.internalIdAt ?: return@mapNotNull null
        val id = file.internalId
        if (id.isBlank() || offset !in 0..(model.size - id.length)) null else offset to id
    }.distinct()
    if (ids.isEmpty()) return result(EngineMatch.UNKNOWN, model)
    val matches = images.filter { image ->
        if (image.size != model.size || image.simulated) return@filter false
        val bytes = read(image)
        ids.any { (at, id) -> id.indices.all { bytes[at + it].toInt() == id[it].code } }
    }
    return result(match, model, matches)
}

enum class FileWarning {
    PROFILE, LENGTH, IDENTITY, CHECKSUM, CHECKSUM_LAYOUT, BOOT, BLANK_REGION, BLANK_END,
    OUTSIDE_TABLES, UNCHANGED,
}

/** Static file comparison only. Never a programming plan or permission to change a device. */
data class FileAudit(val model: DensoModel?, val warnings: Set<FileWarning>, val changedRegions: Int)

internal fun auditFiles(
    original: RomDocument, other: RomDocument, before: ByteArray, after: ByteArray, diff: RomComparison,
): FileAudit {
    val hardware = original.hardware
    val model = hardware?.model
    val issues = linkedSetOf<FileWarning>()
    if (hardware == null || model == null || hardware.conflicting || !validEcuId(hardware.ecuId) || hardware != other.hardware ||
        original.readOnlyReason != null || other.readOnlyReason != null) issues += FileWarning.PROFILE
    if (before.size != after.size || model != null && before.size != model.size) issues += FileWarning.LENGTH
    if (!diff.compatible || original.selected?.internalId.isNullOrBlank() || original.selected != other.selected)
        issues += FileWarning.IDENTITY
    if (original.checksum != "OK" || other.checksum != "OK") issues += FileWarning.CHECKSUM
    val layout = RomChecksum.records(before).map { it.start to it.end }
    if (layout != RomChecksum.records(after).map { it.start to it.end }) issues += FileWarning.CHECKSUM_LAYOUT
    if (model != null && before.size == model.size && after.size == model.size) {
        val span = RomChecksum.span(model.size)
        // compareImages groups the whole checksum table. Only the differences of active records
        // are calculated by a normal save. Do not hide edits to disabled records or padding.
        if (span.any { index ->
            val rel = index - span.first
            val range = layout.getOrNull(rel / 12)
            before[index] != after[index] && (range == null || range == (0 to 0) || rel % 12 < 8)
        }) issues += FileWarning.CHECKSUM_LAYOUT
    }
    if (diff.byteCount == 0) issues += FileWarning.UNCHANGED
    if (diff.unknownBytes != 0) issues += FileWarning.OUTSIDE_TABLES
    var changed = 0
    if (model != null && FileWarning.LENGTH !in issues) {
        // CarPulse beta53 FlashRules / EcuChip. Inspect the two files only, without a device connection.
        val boot = 32 * 1024
        if ((0 until boot).any { before[it] != after[it] }) issues += FileWarning.BOOT
        val stride = model.size / 8
        var start = boot
        for (end in stride..model.size step stride) {
            val region = start until end
            if (region.any { before[it] != after[it] }) {
                changed++
                if (region.all { after[it] == (-1).toByte() }) issues += FileWarning.BLANK_REGION
            }
            start = end
        }
        if ((after.size - 4 until after.size).all { after[it] == (-1).toByte() })
            issues += FileWarning.BLANK_END
    }
    return FileAudit(model, issues, changed)
}

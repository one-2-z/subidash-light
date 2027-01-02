package com.o2z.subidash.light.ecuflash

import com.o2z.subidash.light.rom.sha256

/** Synthetic status returned by the same virtual connection as the data. No vehicle thresholds. */
internal data class SimulationConditions(
    val fresh: Boolean = true,
    val parked: Boolean? = true,
    val engineOff: Boolean? = true,
    val supplyOk: Boolean? = true,
    val chargeOk: Boolean? = true,
) {
    fun requireReady() {
        if (!fresh || parked != true || engineOff != true || supplyOk != true || chargeOk != true)
            throw FirmwareRefusal(Refusal.CONDITIONS)
    }
}

internal data class SimulationBlock(val offset: Int, val bytes: ByteArray)

/** Private simulation format. Its images and identifiers have no hardware meaning. */
class SimulatedUnit {
    internal val memory = fixture(0)
    internal var phase = Phase.IDLE
    internal var sequence = 0L
    internal var trial: Trial? = null
    val profile = FirmwareProfile("ECU", "SIM-0001", "synthetic", "1", "memory", "fixture", "1",
        "1", "1", "fixture-v1", 256, "3f7149e789bc7f0802110995f122652cee1fdbeeae8dbc8798d147797bcdef56")

    // The reference is separate from the mutable memory being read.
    internal var reference: ByteArray? = fixture(0)
    internal var connected: FirmwareProfile? = profile
    internal var reply: FirmwareProfile = profile
    internal var permitted: Boolean? = true
    internal var conditions = SimulationConditions()
    internal var receive: (Int, Int) -> SimulationBlock = { offset, size ->
        SimulationBlock(offset, memory.copyOfRange(offset, offset + size))
    }

    companion object {
        fun fixture(value: Byte) = ByteArray(256) { value }.also { "SIM-0001".toByteArray().copyInto(it) }
    }
}

class MemoryBackupStore(
    private val capacityBytes: Long? = 256,
    private val writable: Boolean? = true,
) : BackupStore {
    private val copies = mutableMapOf<BackupId, ByteArray>()
    override fun checkWritable(id: BackupId) {
        if (writable != true) throw FirmwareRefusal(Refusal.STORAGE)
        val used = copies.entries.sumOf { if (it.key == id) 0L else it.value.size.toLong() }
        if (capacityBytes == null || capacityBytes < used + id.profile.length) throw FirmwareRefusal(Refusal.SPACE)
    }

    override fun save(id: BackupId, bytes: ByteArray) {
        checkWritable(id)
        if (id.hash != sha256(bytes) || id.hash != id.profile.originalSha256 || bytes.size != id.profile.length)
            throw FirmwareRefusal(Refusal.BACKUP)
        copies[id] = bytes.copyOf()
    }
    override fun load(id: BackupId) = copies[id]?.copyOf()
}

class FirmwareSimulator internal constructor(
    private val unit: SimulatedUnit,
    private val backups: BackupStore,
    allowed: Set<Capability>,
) : FirmwareProtocol, FirmwareReader, Compatibility, Programming, Recovery {
    constructor(unit: SimulatedUnit, backups: BackupStore) :
        this(unit, backups, setOf(Capability.IDENTIFY, Capability.READ, Capability.BACKUP))

    private val allowed = allowed.toSet()
    enum class Fault { NONE, TIMEOUT, SHORT_READ, INTERRUPT, VERIFY }
    var fault = Fault.NONE
    override val phase get() = synchronized(unit) { unit.phase }

    override fun supports(profile: FirmwareProfile, capability: Capability) =
        profile == unit.profile && capability in allowed

    private fun checkProfile(profile: FirmwareProfile, capability: Capability) {
        if (profile != unit.profile) throw FirmwareRefusal(Refusal.DIFFERENT_PROFILE)
        if (!supports(profile, capability)) throw FirmwareRefusal(Refusal.UNSUPPORTED)
    }

    private fun checkAccess(expected: FirmwareProfile) {
        checkProfile(expected, Capability.IDENTIFY)
        if (unit.permitted != true || unit.connected != expected) throw FirmwareRefusal(Refusal.TRANSPORT)
        unit.conditions.requireReady()
        val data = unit.reference
        if (data == null || data.size != expected.length || sha256(data) != expected.originalSha256)
            throw FirmwareRefusal(Refusal.RESOURCE)
    }

    override fun identify(): FirmwareProfile = synchronized(unit) {
        checkAccess(unit.profile)
        if (fault == Fault.TIMEOUT) throw FirmwareRefusal(Refusal.TIMEOUT)
        unit.reply.also { checkProfile(it, Capability.IDENTIFY) }
    }

    override fun read(expected: FirmwareProfile): ByteArray = synchronized(unit) {
        readBlocks(expected, {}, {})
    }

    internal fun reviewOriginal(expected: FirmwareProfile, checkConnection: () -> Unit): ByteArray =
        synchronized(unit) { readBlocks(expected, {}, checkConnection) }

    private fun readBlocks(
        expected: FirmwareProfile,
        progress: (ReadProgress) -> Unit,
        checkConnection: () -> Unit,
    ): ByteArray {
        checkProfile(expected, Capability.READ)
        if (unit.phase == Phase.RECOVERY_REQUIRED) throw FirmwareRefusal(Refusal.RECOVERY)
        val image = ByteArray(expected.length)
        var offset = 0
        while (offset < image.size) {
            checkConnection()
            identify()
            val size = minOf(32, image.size - offset)
            val block = unit.receive(offset, size)
            checkConnection()
            if (block.offset != offset || block.bytes.size != size || fault == Fault.SHORT_READ)
                throw FirmwareRefusal(Refusal.INCOMPLETE)
            block.bytes.copyInto(image, offset)
            offset += size
            progress(ReadProgress(ReadStage.READING, offset))
        }
        return image
    }

    internal fun resumeFromBackup() = synchronized(unit) {
        if (unit.phase == Phase.RECOVERY_REQUIRED) throw FirmwareRefusal(Refusal.RECOVERY)
        copyOf(BackupId(unit.profile, unit.profile.originalSha256))
        unit.trial = null
        unit.phase = Phase.BACKED_UP
    }

    private fun copyOf(id: BackupId): ByteArray {
        val data = backups.load(id)?.copyOf() ?: throw FirmwareRefusal(Refusal.BACKUP)
        if (data.size != id.profile.length || sha256(data) != id.hash || id.hash != id.profile.originalSha256)
            throw FirmwareRefusal(Refusal.BACKUP)
        return data
    }

    fun backup(
        expected: FirmwareProfile,
        progress: (ReadProgress) -> Unit = {},
        checkConnection: () -> Unit = {},
    ): BackupId = synchronized(unit) {
        checkProfile(expected, Capability.BACKUP)
        checkProfile(expected, Capability.READ)
        checkAccess(expected)
        if (unit.phase == Phase.RECOVERY_REQUIRED) throw FirmwareRefusal(Refusal.RECOVERY)
        val id = BackupId(expected, expected.originalSha256)
        backups.checkWritable(id)
        val original = readBlocks(expected, progress, checkConnection)
        val header = expected.romId.toByteArray()
        if (!original.copyOfRange(0, header.size).contentEquals(header) ||
            sha256(original) != expected.originalSha256) throw FirmwareRefusal(Refusal.IMAGE)
        progress(ReadProgress(ReadStage.SAVING, original.size))
        checkConnection()
        identify()
        backups.save(id, original)
        progress(ReadProgress(ReadStage.VERIFYING, original.size))
        if (!copyOf(id).contentEquals(original)) throw FirmwareRefusal(Refusal.BACKUP)
        checkConnection()
        identify()
        unit.trial = null
        unit.phase = Phase.BACKED_UP
        id
    }

    private fun checkedTarget(expected: FirmwareProfile, image: ByteArray): ByteArray {
        val bytes = image.copyOf()
        val header = expected.romId.toByteArray()
        if (bytes.size != expected.length || !bytes.copyOfRange(0, header.size).contentEquals(header))
            throw FirmwareRefusal(Refusal.IMAGE)
        if (sha256(read(expected)) != expected.originalSha256) throw FirmwareRefusal(Refusal.STALE)
        copyOf(BackupId(expected, expected.originalSha256))
        return bytes
    }

    override fun trial(expected: FirmwareProfile, image: ByteArray): Trial = synchronized(unit) {
        checkProfile(expected, Capability.TRIAL)
        checkProfile(expected, Capability.RECOVER)
        if (unit.phase !in setOf(Phase.BACKED_UP, Phase.TRIED)) throw FirmwareRefusal(Refusal.BACKUP)
        unit.trial = null
        unit.phase = Phase.BACKED_UP
        val target = checkedTarget(expected, image)
        val result = Trial(BackupId(expected, expected.originalSha256), sha256(target), ++unit.sequence)
        unit.trial = result
        unit.phase = Phase.TRIED
        result
    }

    override fun program(trial: Trial, image: ByteArray, confirmed: Boolean) = synchronized(unit) {
        val profile = trial.backup.profile
        checkProfile(profile, Capability.PROGRAM)
        checkProfile(profile, Capability.RECOVER)
        if (!confirmed) throw FirmwareRefusal(Refusal.CONFIRMATION)
        if (unit.phase != Phase.TRIED || unit.trial !== trial) throw FirmwareRefusal(Refusal.STALE)
        val target = checkedTarget(profile, image)
        if (sha256(target) != trial.targetHash) throw FirmwareRefusal(Refusal.STALE)
        unit.trial = null
        replaceMemory(target, Phase.VERIFIED)
    }

    override fun recover(expected: FirmwareProfile, confirmed: Boolean) = synchronized(unit) {
        identify()
        checkProfile(expected, Capability.RECOVER)
        if (!confirmed) throw FirmwareRefusal(Refusal.CONFIRMATION)
        if (unit.phase != Phase.RECOVERY_REQUIRED) throw FirmwareRefusal(Refusal.RECOVERY)
        replaceMemory(copyOf(BackupId(expected, expected.originalSha256)), Phase.RESTORED)
    }

    private fun replaceMemory(target: ByteArray, success: Phase) {
        unit.phase = Phase.RECOVERY_REQUIRED
        if (fault == Fault.INTERRUPT) {
            target.copyInto(unit.memory, endIndex = target.size / 2)
            throw FirmwareRefusal(Refusal.INTERRUPTED)
        }
        target.copyInto(unit.memory)
        if (fault == Fault.VERIFY || !unit.memory.contentEquals(target)) throw FirmwareRefusal(Refusal.INTERRUPTED)
        unit.phase = success
    }
}

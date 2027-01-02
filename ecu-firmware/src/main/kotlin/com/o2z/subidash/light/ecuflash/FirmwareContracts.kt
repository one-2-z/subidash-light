package com.o2z.subidash.light.ecuflash

/** A version or an adapter change requires a new match, independently for each operation. */
data class FirmwareProfile(
    val controller: String,
    val romId: String,
    val family: String,
    val revision: String,
    val protocol: String,
    val adapter: String,
    val hardware: String,
    val adapterFirmware: String,
    val component: String,
    val definitions: String,
    val length: Int,
    val originalSha256: String,
)

enum class Capability { IDENTIFY, READ, BACKUP, TRIAL, PROGRAM, RECOVER }
enum class Phase { IDLE, BACKED_UP, TRIED, RECOVERY_REQUIRED, VERIFIED, RESTORED }
enum class Refusal {
    UNSUPPORTED, DIFFERENT_PROFILE, INCOMPLETE, BACKUP, IMAGE, CONFIRMATION, STALE, INTERRUPTED, RECOVERY,
    BUSY, TRANSPORT, RESOURCE, SPACE, STORAGE, TIMEOUT, ADAPTER_BUSY, ADAPTER_TIMEOUT,
    BACKGROUND, DEMO, UPDATE, RESTARTING, UNFINISHED, DEADLINE, CONDITIONS,
}

class FirmwareRefusal(val reason: Refusal) : Exception(reason.name)
data class BackupId(val profile: FirmwareProfile, val hash: String)
enum class ReadStage { PREPARING, READING, SAVING, VERIFYING }
data class ReadProgress(val stage: ReadStage, val received: Int)
class Trial internal constructor(val backup: BackupId, val targetHash: String, val sequence: Long)

fun interface FirmwareProtocol {
    fun identify(): FirmwareProfile
}

fun interface FirmwareReader {
    fun read(expected: FirmwareProfile): ByteArray
}

interface BackupStore {
    /** Check the actual destination before requesting any data. Unknown capacity or access must fail. */
    fun checkWritable(id: BackupId)
    fun save(id: BackupId, bytes: ByteArray)
    fun load(id: BackupId): ByteArray?
}

fun interface Compatibility {
    fun supports(profile: FirmwareProfile, capability: Capability): Boolean
}

interface Programming {
    fun trial(expected: FirmwareProfile, image: ByteArray): Trial
    fun program(trial: Trial, image: ByteArray, confirmed: Boolean)
}

interface Recovery {
    val phase: Phase
    fun recover(expected: FirmwareProfile, confirmed: Boolean)
}

/** Default for unbound simulator contracts. The Android CarPulse driver uses its own live FlashSession. */
object NoFirmwareTransport : FirmwareProtocol, Compatibility {
    override fun identify(): FirmwareProfile = throw FirmwareRefusal(Refusal.UNSUPPORTED)
    override fun supports(profile: FirmwareProfile, capability: Capability) = false
}

package com.o2z.subidash.light.ecuflash

import com.o2z.subidash.light.rom.sha256
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.UUID

/** The only two targets. No file, definition or real transport can supply these bytes. */
enum class SimVersion(val label: String, val value: Byte) {
    A("SIM-A1", 1), B("SIM-B2", 2);

    internal fun image() = SimulatedUnit.fixture(0).apply {
        fill(value, 64, 80)
        fill(value, 192, 208)
    }

    val hash: String = sha256(image())
}

enum class ChangeStage { ARMED, PARTIAL, VERIFYING, APPLIED, RESTORING, RESTORED }

/** Target and simulated device memory are committed together. Both are checked on process restart. */
class SimChange internal constructor(
    val version: SimVersion,
    val stage: ChangeStage,
    memory: ByteArray,
) {
    private val snapshot = memory.copyOf()
    internal fun bytes() = snapshot.copyOf()

    internal fun write(out: DataOutputStream) {
        out.writeUTF(version.name)
        out.writeUTF(stage.name)
        out.writeUTF(version.hash)
        out.write(version.image())
        out.writeUTF(sha256(snapshot))
        out.write(snapshot)
    }

    override fun equals(other: Any?) = other is SimChange && version == other.version &&
        stage == other.stage && snapshot.contentEquals(other.snapshot)
    override fun hashCode() = 31 * stage.hashCode() + snapshot.contentHashCode()

    internal companion object {
        fun read(input: DataInputStream, closed: Boolean): SimChange {
            val version = SimVersion.valueOf(input.readUTF())
            val stage = ChangeStage.valueOf(input.readUTF())
            require(closed == (stage == ChangeStage.APPLIED || stage == ChangeStage.RESTORED))
            val target = version.image()
            require(input.readUTF() == version.hash)
            require(ByteArray(target.size).also(input::readFully).contentEquals(target))
            val hash = input.readUTF()
            val memory = ByteArray(target.size).also(input::readFully)
            require(sha256(memory) == hash)
            val original = SimulatedUnit.fixture(0)
            val partial = original.copyOf().also { target.copyInto(it, endIndex = target.size / 2) }
            require(when (stage) {
                ChangeStage.ARMED, ChangeStage.RESTORED -> memory.contentEquals(original)
                ChangeStage.PARTIAL -> memory.contentEquals(partial)
                ChangeStage.VERIFYING, ChangeStage.APPLIED -> memory.contentEquals(target)
                ChangeStage.RESTORING -> memory.contentEquals(partial) || memory.contentEquals(target) || memory.contentEquals(original)
            })
            return SimChange(version, stage, memory)
        }
    }
}

/** A one-use result local to a held virtual connection. It is never reconstructed from a log. */
class SimPlan internal constructor(
    val operation: UUID, val receipt: SimulationReceipt, val version: SimVersion,
    internal val previous: SimulationLog, internal val trial: Trial,
)

class VerifiedChange internal constructor(internal val entry: SimulationLog.Entry)

class SimulationChanges(private val archive: SimulationArchive, private val unit: SimulatedUnit) {
    private val journal = archive.journal
    private val store = MemoryBackupStore()
    private val simulator = FirmwareSimulator(unit, store, Capability.entries.toSet())
    private var pending: SimPlan? = null

    init {
        // Load virtual RAM only. A persisted stage never invokes program() or recover().
        val change = (journal.status() as? SimulationLog.Entry)?.change
        if (change != null) {
            change.bytes().copyInto(unit.memory)
            unit.phase = when (change.stage) {
                ChangeStage.APPLIED -> Phase.VERIFIED
                ChangeStage.RESTORED -> Phase.RESTORED
                else -> Phase.RECOVERY_REQUIRED
            }
        }
    }

    private fun requireSource(previous: SimulationLog, receipt: SimulationReceipt, port: String): ByteArray {
        if (previous != journal.status()) throw FirmwareRefusal(Refusal.STALE)
        if (receipt.adapter != port) throw FirmwareRefusal(Refusal.TRANSPORT)
        archive.requireOperationSpace()
        val bytes = archive.boundBytes(receipt)
        if (simulator.identify() != receipt.id.profile) throw FirmwareRefusal(Refusal.DIFFERENT_PROFILE)
        store.save(receipt.id, bytes)
        return bytes
    }

    fun trial(
        previous: SimulationLog, receipt: SimulationReceipt, port: String, version: SimVersion,
        check: () -> Unit,
    ): SimPlan = synchronized(SimulationArchive.writer) {
        pending = null
        check()
        journal.requireClear()
        val source = requireSource(previous, receipt, port)
        val target = version.image()
        if (target.size != source.size || target.contentEquals(source) || sha256(target) != version.hash ||
            target.indices.any { it !in 64..79 && it !in 192..207 && target[it] != source[it] })
            throw FirmwareRefusal(Refusal.IMAGE)
        simulator.resumeFromBackup()
        val before = simulator.reviewOriginal(unit.profile, check)
        if (!before.contentEquals(source)) throw FirmwareRefusal(Refusal.STALE)
        val result = simulator.trial(unit.profile, target)
        if (!simulator.reviewOriginal(unit.profile, check).contentEquals(before))
            throw FirmwareRefusal(Refusal.IMAGE)
        check()
        SimPlan(UUID.randomUUID(), receipt, version, previous, result).also { pending = it }
    }

    fun discard(plan: SimPlan) = synchronized(SimulationArchive.writer) {
        if (pending === plan) {
            pending = null
            unit.trial = null
            if (unit.phase == Phase.TRIED) unit.phase = Phase.BACKED_UP
        }
    }

    fun apply(
        plan: SimPlan, port: String, confirmed: Boolean, interrupt: Boolean, check: () -> Unit,
    ): VerifiedChange = synchronized(SimulationArchive.writer) {
        if (plan !== pending) throw FirmwareRefusal(Refusal.STALE)
        pending = null
        if (!confirmed) throw FirmwareRefusal(Refusal.CONFIRMATION)
        check()
        val original = requireSource(plan.previous, plan.receipt, port)
        val target = plan.version.image()
        if (!simulator.reviewOriginal(unit.profile, check).contentEquals(original) ||
            plan.trial.targetHash != sha256(target) || unit.trial !== plan.trial)
            throw FirmwareRefusal(Refusal.STALE)
        val armed = SimulationLog.Entry(plan.operation, plan.receipt, System.currentTimeMillis(),
            change = SimChange(plan.version, ChangeStage.ARMED, original))
        check()
        journal.publish(plan.previous, armed)
        check()
        simulator.fault = if (interrupt) FirmwareSimulator.Fault.INTERRUPT else FirmwareSimulator.Fault.NONE
        try {
            simulator.program(plan.trial, target, confirmed)
        } catch (failure: FirmwareRefusal) {
            if (failure.reason == Refusal.INTERRUPTED) {
                journal.publish(armed, armed.copy(change = SimChange(plan.version, ChangeStage.PARTIAL, unit.memory)))
            }
            throw failure
        } finally {
            simulator.fault = FirmwareSimulator.Fault.NONE
        }
        val verifying = armed.copy(change = SimChange(plan.version, ChangeStage.VERIFYING, unit.memory))
        journal.publish(armed, verifying)
        verify(verifying, target, check)
        VerifiedChange(verifying)
    }

    private fun verify(entry: SimulationLog.Entry, expected: ByteArray, check: () -> Unit) {
        if (!simulator.reviewOriginal(unit.profile, check).contentEquals(expected))
            throw FirmwareRefusal(Refusal.IMAGE)
        check()
        if (journal.status() != entry) throw FirmwareRefusal(Refusal.STALE)
        archive.boundBytes(entry.receipt)
    }

    fun restore(
        entry: SimulationLog.Entry, port: String, confirmed: Boolean, check: () -> Unit,
    ): VerifiedChange = synchronized(SimulationArchive.writer) {
        val change = entry.change ?: throw FirmwareRefusal(Refusal.STALE)
        if (!confirmed) throw FirmwareRefusal(Refusal.CONFIRMATION)
        if (change.stage == ChangeStage.RESTORED) throw FirmwareRefusal(Refusal.STALE)
        check()
        val original = requireSource(entry, entry.receipt, port)
        val restoring = entry.copy(confirmedAt = null,
            change = SimChange(change.version, ChangeStage.RESTORING, unit.memory))
        check()
        journal.publish(entry, restoring)
        check()
        unit.trial = null
        unit.phase = Phase.RECOVERY_REQUIRED
        simulator.recover(unit.profile, confirmed)
        verify(restoring, original, check)
        VerifiedChange(restoring)
    }

    /** Called only after verification and successful release of the original attachment. */
    fun close(evidence: VerifiedChange) = synchronized(SimulationArchive.writer) {
        val entry = evidence.entry
        val change = entry.change ?: throw FirmwareRefusal(Refusal.STALE)
        val stage = when (change.stage) {
            ChangeStage.VERIFYING -> ChangeStage.APPLIED
            ChangeStage.RESTORING -> ChangeStage.RESTORED
            else -> throw FirmwareRefusal(Refusal.STALE)
        }
        val original = archive.boundBytes(entry.receipt)
        val expected = if (stage == ChangeStage.APPLIED) change.version.image() else original
        if (!unit.memory.contentEquals(expected)) throw FirmwareRefusal(Refusal.IMAGE)
        journal.publish(entry, entry.copy(confirmedAt = System.currentTimeMillis(),
            change = SimChange(change.version, stage, expected)))
    }
}

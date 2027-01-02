package com.o2z.subidash.light.ecuflash

import com.o2z.subidash.light.rom.sha256
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID

/** The original read-only exercise stays byte-compatible. No command or consent is persisted. */
sealed interface SimulationLog {
    val blocked: Boolean
    object Empty : SimulationLog { override val blocked = false }
    object Damaged : SimulationLog { override val blocked = true }
    object Unsupported : SimulationLog { override val blocked = true }

    @ConsistentCopyVisibility
    data class Entry internal constructor(
        val operation: UUID,
        val receipt: SimulationReceipt,
        val startedAt: Long,
        val confirmedAt: Long? = null,
        val change: SimChange? = null,
    ) : SimulationLog {
        override val blocked get() = confirmedAt == null
    }
}

/** Evidence is valid only for this journal entry. It never authorizes a write. */
class OriginalMatch internal constructor(internal val entry: SimulationLog.Entry)

class SimulationJournal internal constructor(directory: File, private val archive: SimulationArchive) {
    private val file = File(directory, "operation.sim")
    private val staging = File(directory, "operation.tmp")

    private companion object {
        const val MAGIC = 0x53494D4A // SIMJ
        const val CHANGE = 0x53494D43 // SIMC, includes the virtual memory snapshot
        const val VERSION = 1
    }

    private fun encode(entry: SimulationLog.Entry): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(if (entry.change == null) MAGIC else CHANGE)
            out.writeInt(VERSION)
            out.writeLong(entry.operation.mostSignificantBits)
            out.writeLong(entry.operation.leastSignificantBits)
            out.writeLong(entry.startedAt)
            out.writeLong(entry.confirmedAt ?: 0)
            out.writeReceipt(entry.receipt)
            entry.change?.write(out)
            out.writeUTF(sha256(bytes.toByteArray()))
        }
        return bytes.toByteArray()
    }

    private fun decode(source: File): SimulationLog {
        val size = source.length()
        if (!source.isFile || size !in 8L..4096L) return SimulationLog.Damaged
        val bytes = ByteArray(size.toInt())
        DataInputStream(source.inputStream()).use {
            it.readFully(bytes)
            if (it.read() != -1) return SimulationLog.Damaged
        }
        val input = DataInputStream(bytes.inputStream())
        val kind = input.readInt()
        if (kind != MAGIC && kind != CHANGE) return SimulationLog.Damaged
        if (input.readInt() != VERSION) return SimulationLog.Unsupported
        val operation = UUID(input.readLong(), input.readLong())
        val start = input.readLong()
        val confirmed = input.readLong()
        if (start <= 0 || confirmed < 0) return SimulationLog.Damaged
        val receipt = input.readReceipt()
        val change = if (kind == CHANGE) SimChange.read(input, confirmed > 0) else null
        val entry = SimulationLog.Entry(operation, receipt, start, confirmed.takeIf { it > 0 }, change)
        return if (encode(entry).contentEquals(bytes)) entry else SimulationLog.Damaged
    }

    /** An inaccessible file is not an empty journal. A leftover staging file never commits itself. */
    fun status(): SimulationLog = try {
        if (Files.notExists(file.toPath())) SimulationLog.Empty else decode(file)
    } catch (_: Exception) {
        SimulationLog.Damaged
    }

    fun requireClear() {
        val log = status()
        if (log.blocked || (log as? SimulationLog.Entry)?.change?.stage == ChangeStage.APPLIED)
            throw FirmwareRefusal(Refusal.RECOVERY)
    }

    internal fun publish(previous: SimulationLog, entry: SimulationLog.Entry) {
        val bytes = encode(entry)
        try {
            staging.outputStream().use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (decode(staging) != entry) throw FirmwareRefusal(Refusal.STORAGE)
            if (status() != previous) throw FirmwareRefusal(Refusal.STALE)
            Files.move(staging.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            if (staging.isFile) staging.delete()
        }
    }

    /** Deliberately stop with an unresolved exercise. Never change the virtual device. */
    fun interruptExercise(previous: SimulationLog, receipt: SimulationReceipt) = synchronized(SimulationArchive.writer) {
        requireClear()
        if (status() != previous) throw FirmwareRefusal(Refusal.STALE)
        archive.boundBytes(receipt)
        val entry = SimulationLog.Entry(UUID.randomUUID(), receipt, System.currentTimeMillis())
        publish(previous, entry)
        entry
    }

    private fun original(entry: SimulationLog.Entry): ByteArray {
        if (!entry.blocked || entry.change != null || status() != entry) throw FirmwareRefusal(Refusal.STALE)
        return archive.boundBytes(entry.receipt)
    }

    /** Run while holding the explicitly chosen attachment. Only a full live read can issue evidence. */
    fun compare(
        entry: SimulationLog.Entry, adapter: String, simulator: FirmwareSimulator,
        checkConnection: () -> Unit,
    ): OriginalMatch {
        if (adapter != entry.receipt.adapter) throw FirmwareRefusal(Refusal.TRANSPORT)
        val saved = original(entry)
        checkConnection()
        val profile = entry.receipt.id.profile
        if (simulator.identify() != profile) throw FirmwareRefusal(Refusal.DIFFERENT_PROFILE)
        val current = simulator.reviewOriginal(profile, checkConnection)
        checkConnection()
        if (!current.contentEquals(saved)) throw FirmwareRefusal(Refusal.IMAGE)
        return OriginalMatch(entry)
    }

    /** Called after the adapter session has finished. A failed commit leaves the pending entry intact. */
    fun finish(match: OriginalMatch) = synchronized(SimulationArchive.writer) {
        val entry = match.entry
        original(entry)
        val done = entry.copy(confirmedAt = System.currentTimeMillis())
        publish(entry, done)
        done
    }
}

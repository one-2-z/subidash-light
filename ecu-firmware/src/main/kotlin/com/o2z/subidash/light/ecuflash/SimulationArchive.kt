package com.o2z.subidash.light.ecuflash

import com.o2z.subidash.light.rom.RomImage
import com.o2z.subidash.light.rom.RomLibrary
import com.o2z.subidash.light.rom.sha256
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.UTFDataFormatException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

@ConsistentCopyVisibility
data class SimulationReceipt internal constructor(val id: BackupId, val adapter: String, val savedAt: Long)

// Both files pin the full profile, port and timestamp. Keep the version 1 archive layout.
internal fun DataOutputStream.writeReceipt(receipt: SimulationReceipt) {
    writeLong(receipt.savedAt)
    writeUTF(receipt.adapter)
    with(receipt.id.profile) {
        listOf(controller, romId, family, revision, protocol, adapter, hardware,
            adapterFirmware, component, definitions).forEach(::writeUTF)
        writeInt(length)
    }
    writeUTF(receipt.id.hash)
}

internal fun DataInputStream.readReceipt(): SimulationReceipt {
    val date = readLong()
    val port = readUTF()
    val profile = FirmwareProfile(
        readUTF(), readUTF(), readUTF(), readUTF(), readUTF(),
        readUTF(), readUTF(), readUTF(), readUTF(), readUTF(), readInt(), readUTF(),
    )
    if (date <= 0 || port !in setOf("SIM-A", "SIM-B") || profile != SimulatedUnit().profile)
        throw FirmwareRefusal(Refusal.BACKUP)
    return SimulationReceipt(BackupId(profile, profile.originalSha256), port, date)
}

/** The complete SIM-0001 image and its read receipt share a single atomic commit. */
class SimulationArchive(private val directory: File) {
    val journal = SimulationJournal(directory, this)
    private val profile = SimulatedUnit().profile
    private val expected = BackupId(profile, profile.originalSha256)
    private val published = File(directory, "verified.sim")
    private val pending = File(directory, "reading.tmp")

    internal companion object {
        val writer = Any()
        private const val FORMAT = 1
        private const val MAX_RECORD = 4096L
    }

    private fun requireCopy(valid: Boolean) {
        if (!valid) throw FirmwareRefusal(Refusal.BACKUP)
    }

    private fun encode(receipt: SimulationReceipt, bytes: ByteArray): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            out.writeInt(FORMAT)
            out.writeReceipt(receipt)
            out.write(bytes)
            out.writeUTF(sha256(buffer.toByteArray()))
        }
        return buffer.toByteArray()
    }

    private class Record(val receipt: SimulationReceipt, val bytes: ByteArray)

    private fun read(file: File): Record {
        val length = file.length()
        requireCopy(file.isFile && length in 1L..MAX_RECORD)
        val record = ByteArray(length.toInt())
        try {
            DataInputStream(file.inputStream()).use {
                it.readFully(record)
                requireCopy(it.read() == -1)
            }
            val input = DataInputStream(record.inputStream())
            requireCopy(input.readInt() == FORMAT)
            val receipt = input.readReceipt()
            val bytes = ByteArray(profile.length)
            input.readFully(bytes)
            val digest = sha256(record.copyOf(record.size - input.available()))
            requireCopy(input.readUTF() == digest && input.read() == -1)
            requireCopy(sha256(bytes) == expected.hash && bytes.contentEquals(SimulatedUnit.fixture(0)))
            return Record(receipt, bytes)
        } catch (_: EOFException) {
            throw FirmwareRefusal(Refusal.BACKUP)
        } catch (_: UTFDataFormatException) {
            throw FirmwareRefusal(Refusal.BACKUP)
        }
    }

    fun latest(): SimulationReceipt? = if (published.exists()) read(published).receipt else null

    internal fun boundBytes(receipt: SimulationReceipt): ByteArray {
        val record = read(published)
        requireCopy(record.receipt == receipt)
        return record.bytes
    }

    internal fun requireOperationSpace() {
        if (!directory.canWrite()) throw FirmwareRefusal(Refusal.STORAGE)
        if (directory.usableSpace < MAX_RECORD * 2) throw FirmwareRefusal(Refusal.SPACE)
    }

    /** A previous process may leave a temporary file. It is never loaded as a completed read. */
    fun capture(adapter: String, backup: (BackupStore) -> BackupId): SimulationReceipt = synchronized(writer) {
        journal.requireClear()
        if (adapter != "SIM-A" && adapter != "SIM-B") throw FirmwareRefusal(Refusal.TRANSPORT)
        if (!directory.isDirectory && !directory.mkdirs()) throw FirmwareRefusal(Refusal.STORAGE)
        if (directory.usableSpace < MAX_RECORD) throw FirmwareRefusal(Refusal.SPACE)
        if (pending.exists() && !pending.delete()) throw FirmwareRefusal(Refusal.STORAGE)
        if (!pending.createNewFile()) throw FirmwareRefusal(Refusal.STORAGE)
        try {
            var saved: SimulationReceipt? = null
            var verified: SimulationReceipt? = null
            val id = backup(object : BackupStore {
                override fun checkWritable(id: BackupId) {
                    requireCopy(id == expected)
                    if (!pending.canWrite()) throw FirmwareRefusal(Refusal.STORAGE)
                    if (directory.usableSpace < MAX_RECORD) throw FirmwareRefusal(Refusal.SPACE)
                }

                override fun save(id: BackupId, bytes: ByteArray) {
                    checkWritable(id)
                    requireCopy(saved == null && bytes.size == profile.length && sha256(bytes) == expected.hash)
                    val receipt = SimulationReceipt(id, adapter, System.currentTimeMillis())
                    pending.outputStream().use { out ->
                        out.write(encode(receipt, bytes))
                        out.fd.sync()
                    }
                    saved = receipt
                }

                override fun load(id: BackupId): ByteArray {
                    requireCopy(id == expected && saved != null)
                    val record = read(pending)
                    requireCopy(record.receipt == saved)
                    verified = record.receipt
                    return record.bytes
                }
            })
            val receipt = verified ?: throw FirmwareRefusal(Refusal.BACKUP)
            requireCopy(id == receipt.id)
            journal.requireClear()
            Files.move(pending.toPath(), published.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            receipt
        } finally {
            pending.delete()
        }
    }

    fun copyToLibrary(receipt: SimulationReceipt, library: RomLibrary): RomImage =
        library.addSimulationCopy(boundBytes(receipt))
}

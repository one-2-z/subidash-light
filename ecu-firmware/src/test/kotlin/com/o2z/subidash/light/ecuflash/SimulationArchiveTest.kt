package com.o2z.subidash.light.ecuflash

import com.o2z.subidash.light.rom.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

class SimulationArchiveTest {
    @get:Rule val temp = TemporaryFolder()
    private val unit = SimulatedUnit()
    private val directory get() = File(temp.root, "private")
    private val published get() = File(directory, "verified.sim")
    private val staged get() = File(directory, "reading.tmp")
    private val archive get() = SimulationArchive(directory)

    private fun save(adapter: String = "SIM-A") = archive.capture(adapter) {
        FirmwareSimulator(unit, it).backup(unit.profile)
    }

    @Test fun reopenedCopyHasAnIndependentReadOnlyLibraryEntry() {
        val saved = save()
        assertEquals(saved, archive.latest())
        val library = RomLibrary(File(temp.root, "library"))
        val bytes = SimulatedUnit.fixture(0)
        assertEquals(RomIssue.BIN, assertThrows(RomFailure::class.java) {
            library.importBin("other.bin", "external", bytes.inputStream())
        }.issue)
        val image = archive.copyToLibrary(saved, library)
        assertEquals(image, archive.copyToLibrary(saved, library))
        assertEquals(1, library.catalog().images.size)
        assertEquals(RomIssue.SIMULATION, library.open(image.hash).readOnlyReason)
        assertEquals(saved.id.hash, image.hash)
        save("SIM-B")
        assertThrows(FirmwareRefusal::class.java) { archive.copyToLibrary(saved, library) }
        val out = ByteArrayOutputStream()
        assertEquals(ExportResult.VERIFIED, library.exportOriginal(image.hash, "out", { out },
            { out.toByteArray().inputStream() }))
        assertArrayEquals(bytes, out.toByteArray())
        assertEquals("SIM-B", archive.latest()!!.adapter)
    }

    @Test fun truncatedOrCorruptRecordsNeverReachTheLibrary() {
        val saved = save()
        val library = RomLibrary(File(temp.root, "library"))
        val original = published.readBytes()
        val damaged = listOf(original.copyOf(0), original.copyOf(20), original + 0.toByte()) +
            listOf(0, 10, 20, original.size / 2, original.lastIndex).map { at ->
                original.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
            }
        for (data in damaged) {
            published.writeBytes(data)
            assertEquals(Refusal.BACKUP, assertThrows(FirmwareRefusal::class.java) { archive.latest() }.reason)
            assertThrows(FirmwareRefusal::class.java) { archive.copyToLibrary(saved, library) }
        }
        assertTrue(library.catalog().images.isEmpty())
    }

    @Test fun aFailedReadBackOrLateDisconnectKeepsTheLastVerifiedReceipt() {
        val previous = save()
        val original = published.readBytes()
        for (damage in listOf(true, false)) {
            val failure = assertThrows(FirmwareRefusal::class.java) {
                archive.capture("SIM-B") { store ->
                    var verifying = false
                    FirmwareSimulator(unit, store).backup(unit.profile, progress = {
                        verifying = it.stage == ReadStage.VERIFYING
                        if (verifying && damage) staged.writeBytes(byteArrayOf(7))
                    }) { if (verifying) throw FirmwareRefusal(Refusal.TRANSPORT) }
                }
            }
            assertEquals(if (damage) Refusal.BACKUP else Refusal.TRANSPORT, failure.reason)
            assertFalse(staged.exists())
            assertEquals(previous, archive.latest())
            assertArrayEquals(original, published.readBytes())
        }
        staged.writeBytes(original)
        assertTrue(published.delete())
        assertNull(archive.latest())
        assertEquals(save("SIM-B"), archive.latest())
    }
}

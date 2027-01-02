package com.o2z.subidash.light.ecuflash

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SimulationJournalTest {
    @get:Rule val temp = TemporaryFolder()
    private val dir get() = temp.root
    private val journalFile get() = File(dir, "operation.sim")
    private val backupFile get() = File(dir, "verified.sim")
    private val unit = SimulatedUnit()
    private val reader = FirmwareSimulator(unit, MemoryBackupStore())
    private fun archive() = SimulationArchive(dir)
    private fun save(port: String = "SIM-A") = archive().capture(port) {
        FirmwareSimulator(unit, it).backup(unit.profile)
    }
    private fun refused(reason: Refusal, action: () -> Unit) {
        assertEquals(reason, assertThrows(FirmwareRefusal::class.java) { action() }.reason)
    }

    @Test fun restartDoesNotCommitAComparisonOrReplayThePreviousResult() {
        val receipt = save()
        val first = archive().journal
        assertSame(SimulationLog.Empty, first.status())
        val pending = first.interruptExercise(first.status(), receipt)
        val evidence = first.compare(pending, "SIM-A", reader) {}
        val restarted = archive().journal
        assertEquals(pending, restarted.status())
        assertTrue(restarted.status().blocked)
        val fresh = restarted.compare(pending, "SIM-A", reader) {}
        val done = restarted.finish(fresh)
        assertEquals(pending.operation, done.operation)
        assertFalse(done.blocked)
        assertEquals(done, archive().journal.status())
        refused(Refusal.STALE) { first.finish(evidence) }
        val next = restarted.interruptExercise(done, receipt)
        assertNotEquals(pending.operation, next.operation)
        refused(Refusal.STALE) { restarted.finish(fresh) }
        assertEquals(next, restarted.status())
        assertArrayEquals(SimulatedUnit.fixture(0), unit.memory)
    }

    @Test fun unreadableOrFutureJournalBlocksNewReadsAndPreservesBothFiles() {
        val receipt = save()
        val journal = archive().journal
        journal.interruptExercise(journal.status(), receipt)
        val original = journalFile.readBytes()
        val backup = backupFile.readBytes()
        for ((bytes, status) in listOf(
            original.copyOf(0) to SimulationLog.Damaged,
            original.copyOf(40) to SimulationLog.Damaged,
            original.copyOf().also { it[7] = 2 } to SimulationLog.Unsupported,
            original.copyOf().also { it[9] = (it[9].toInt() xor 1).toByte() } to SimulationLog.Damaged,
            (original + 1.toByte()) to SimulationLog.Damaged,
        )) {
            journalFile.writeBytes(bytes)
            assertSame(status, archive().journal.status())
            refused(Refusal.RECOVERY) { save("SIM-B") }
            refused(Refusal.RECOVERY) { journal.interruptExercise(status, receipt) }
            assertArrayEquals(bytes, journalFile.readBytes())
            assertArrayEquals(backup, backupFile.readBytes())
        }
    }

    @Test fun anIdenticalImageFromAnotherAdapterCannotReplaceTheBoundReceipt() {
        val other = save("SIM-B")
        val wrong = backupFile.readBytes()
        val receipt = save()
        val journal = archive().journal
        refused(Refusal.BACKUP) { journal.interruptExercise(journal.status(), other) }
        val pending = journal.interruptExercise(journal.status(), receipt)
        refused(Refusal.RECOVERY) { save() }
        val evidence = journal.compare(pending, "SIM-A", reader) {}
        backupFile.writeBytes(wrong)
        refused(Refusal.BACKUP) { journal.finish(evidence) }
        refused(Refusal.BACKUP) { journal.compare(pending, "SIM-A", reader) {} }
        assertTrue(backupFile.delete())
        refused(Refusal.BACKUP) { journal.compare(pending, "SIM-A", reader) {} }
        assertEquals(pending, journal.status())
    }

    @Test fun unknownIdentityInterruptedTransportAndDifferentLiveBytesNeverCloseTheJournal() {
        val receipt = save()
        val journal = archive().journal
        val pending = journal.interruptExercise(journal.status(), receipt)
        refused(Refusal.TRANSPORT) { journal.compare(pending, "SIM-B", reader) {} }
        unit.reply = unit.profile.copy(revision = "other")
        refused(Refusal.DIFFERENT_PROFILE) { journal.compare(pending, "SIM-A", reader) {} }
        unit.reply = unit.profile
        var checks = 0
        refused(Refusal.TRANSPORT) {
            journal.compare(pending, "SIM-A", reader) { if (++checks == 6) throw FirmwareRefusal(Refusal.TRANSPORT) }
        }
        unit.memory[255] = 1
        refused(Refusal.IMAGE) { journal.compare(pending, "SIM-A", reader) {} }
        assertEquals(1, unit.memory[255].toInt())
        assertEquals(pending, journal.status())
        assertEquals(receipt, archive().latest())
    }
}

package com.o2z.subidash.light.ecuflash

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class SimulationChangesTest {
    @get:Rule val temp = TemporaryFolder()
    private val unit = SimulatedUnit()
    private val original = SimulatedUnit.fixture(0)
    private val archive by lazy { SimulationArchive(temp.root) }
    private val changes by lazy { SimulationChanges(archive, unit) }
    private val copy by lazy {
        archive.capture("SIM-A") { FirmwareSimulator(unit, it).backup(unit.profile) }
    }
    private fun entry() = archive.journal.status() as SimulationLog.Entry
    private fun prepare(version: SimVersion = SimVersion.A) =
        changes.trial(archive.journal.status(), copy, "SIM-A", version) {}
    private fun refused(reason: Refusal, action: () -> Unit) {
        assertEquals(reason, assertThrows(FirmwareRefusal::class.java) { action() }.reason)
    }

    @Test fun versionChoiceIsPinnedAndAnUnconfirmedOrExpiredProbeCannotBeUsed() {
        val a = prepare()
        val b = prepare(SimVersion.B)
        assertNotEquals(a.version.hash, b.version.hash)
        assertArrayEquals(original, unit.memory)
        refused(Refusal.STALE) { changes.apply(a, "SIM-A", true, false) {} }
        refused(Refusal.CONFIRMATION) { changes.apply(b, "SIM-A", false, false) {} }
        refused(Refusal.STALE) { changes.apply(b, "SIM-A", true, false) {} }
        val c = prepare()
        changes.discard(c)
        refused(Refusal.STALE) { changes.apply(c, "SIM-A", true, false) {} }
        assertSame(SimulationLog.Empty, archive.journal.status())
        assertArrayEquals(original, unit.memory)
    }

    @Test fun rechecksAdapterPowerAndOriginalAndCannotStartWithoutADurableJournal() {
        val a = prepare()
        refused(Refusal.TRANSPORT) { changes.apply(a, "SIM-B", true, false) {} }
        val b = prepare()
        unit.conditions = SimulationConditions(supplyOk = null)
        refused(Refusal.CONDITIONS) { changes.apply(b, "SIM-A", true, false) {} }
        unit.conditions = SimulationConditions()
        val c = prepare()
        unit.memory[247] = 1
        refused(Refusal.STALE) { changes.apply(c, "SIM-A", true, false) {} }
        unit.memory[247] = 0
        val d = prepare()
        assertTrue(File(temp.root, "operation.tmp").mkdir())
        assertThrows(IOException::class.java) { changes.apply(d, "SIM-A", true, false) {} }
        assertSame(SimulationLog.Empty, archive.journal.status())
        assertArrayEquals(original, unit.memory)
    }

    @Test fun successfulWriteAndExplicitReturnSurviveReopeningAndDoNotReplaceTheBackup() {
        val plan = prepare(SimVersion.B)
        val verified = changes.apply(plan, "SIM-A", true, false) {}
        assertEquals(ChangeStage.VERIFYING, entry().change!!.stage)
        changes.close(verified)
        val completed = entry()
        assertFalse(completed.blocked)
        assertEquals(ChangeStage.APPLIED, completed.change!!.stage)
        assertEquals(plan.operation, completed.operation)
        refused(Refusal.STALE) { changes.close(verified) }
        refused(Refusal.RECOVERY) { archive.capture("SIM-A") { error("must not start") } }
        val reopened = SimulatedUnit()
        val fresh = SimulationChanges(archive, reopened)
        val offsets = original.indices.filter { original[it] != reopened.memory[it] }
        assertEquals((64..79).toList() + (192..207).toList(), offsets)
        assertTrue(offsets.all { reopened.memory[it].toInt() == 2 })
        refused(Refusal.CONFIRMATION) { fresh.restore(completed, "SIM-A", false) {} }
        fresh.close(fresh.restore(completed, "SIM-A", true) {})
        assertEquals(ChangeStage.RESTORED, entry().change!!.stage)
        assertArrayEquals(original, reopened.memory)
        assertEquals(copy, archive.latest())
        archive.journal.requireClear()
    }

    @Test fun partialMemoryIsPersistedAndOnlyItsBoundBackupCanBeRestored() {
        val plan = prepare()
        refused(Refusal.INTERRUPTED) { changes.apply(plan, "SIM-A", true, true) {} }
        val pending = entry()
        assertTrue(pending.blocked)
        assertEquals(ChangeStage.PARTIAL, pending.change!!.stage)
        val reopened = SimulatedUnit()
        val fresh = SimulationChanges(archive, reopened)
        assertEquals(1, reopened.memory[64].toInt())
        assertEquals(0, reopened.memory[192].toInt())
        refused(Refusal.TRANSPORT) { fresh.restore(pending, "SIM-B", true) {} }
        val file = File(temp.root, "verified.sim")
        val valid = file.readBytes()
        file.writeBytes(valid.copyOf(13))
        refused(Refusal.BACKUP) { fresh.restore(pending, "SIM-A", true) {} }
        assertEquals(pending, entry())
        file.writeBytes(valid)
        fresh.close(fresh.restore(pending, "SIM-A", true) {})
        assertArrayEquals(original, reopened.memory)
        refused(Refusal.STALE) { fresh.restore(pending, "SIM-A", true) {} }
    }

    @Test fun lostAcknowledgementNeverBecomesAutomaticSuccess() {
        val plan = prepare()
        refused(Refusal.TRANSPORT) {
            changes.apply(plan, "SIM-A", true, false) {
                if (unit.phase == Phase.VERIFIED) throw FirmwareRefusal(Refusal.TRANSPORT)
            }
        }
        assertEquals(ChangeStage.VERIFYING, entry().change!!.stage)
        val after = SimulatedUnit()
        val fresh = SimulationChanges(archive, after)
        assertTrue(entry().blocked)
        refused(Refusal.STALE) { fresh.apply(plan, "SIM-A", true, false) {} }
        fresh.close(fresh.restore(entry(), "SIM-A", true) {})
        assertArrayEquals(original, after.memory)
    }
}

package com.o2z.subidash.light

import com.o2z.subidash.light.data.UpdateRunGate
import com.o2z.subidash.light.ecuflash.*
import com.o2z.subidash.light.flash.*
import com.o2z.subidash.light.service.UsbAccess
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FirmwareRecoveryTest {
    @get:Rule val temp = TemporaryFolder()
    private val updates = UpdateRunGate()
    private val unit = SimulatedUnit()
    private val archive get() = SimulationArchive(File(temp.root, "sim"))
    private var connections = 0
    private var attached = listOf(port())
    private fun port() = SimulatedAdapter("SIM-A", unit.profile) { connections++; UsbAccess.GRANTED }
    private val lifecycle = FirmwareLifecycle({ temp.root }, updates, { true }, { false }, { false }, { 0L })
    private fun open() = FirmwareRecovery(archive, lifecycle, unit, FirmwareAdapterSession({ attached }))
    private fun backup() = archive.capture("SIM-A") { FirmwareSimulator(unit, it).backup(unit.profile) }

    @Test fun trialHoldsItsPortUntilOneExplicitDecisionAndCannotBeReplayed() = runBlocking<Unit> {
        val receipt = backup()
        val recovery = open()
        val old = recovery.state.value
        val task = launch { recovery.tryVersion(old, receipt, attached.single(), SimVersion.A) }
        val prompt = withTimeout(3000) { recovery.state.first { it.step == FirmwareRecovery.Step.CONFIRM } }
        assertNull(FlashOperationGate.acquire())
        assertNull(updates.start())
        assertFalse(updates.requestExit())
        recovery.decide(prompt, FirmwareRecovery.Decision.APPLY)
        recovery.decide(prompt, FirmwareRecovery.Decision.INTERRUPT)
        task.join()
        val applied = recovery.state.value
        assertEquals(ChangeStage.APPLIED, (applied.log as SimulationLog.Entry).change!!.stage)
        recovery.tryVersion(old, receipt, attached.single(), SimVersion.B)
        assertSame(applied, recovery.state.value)
        recovery.restoreOriginal(applied, attached.single())
        assertEquals(ChangeStage.RESTORED, (recovery.state.value.log as SimulationLog.Entry).change!!.stage)
        assertTrue(FlashOperationGate.release(FlashOperationGate.acquire()!!))
    }

    @Test fun aReplacementAttachmentCannotInheritTheProbeEvenWhenTheNameIsUnchanged() = runBlocking<Unit> {
        val receipt = backup()
        val recovery = open()
        val task = launch { recovery.tryVersion(recovery.state.value, receipt, attached.single(), SimVersion.A) }
        val prompt = withTimeout(3000) { recovery.state.first { it.step == FirmwareRecovery.Step.CONFIRM } }
        attached = listOf(port())
        recovery.decide(prompt, FirmwareRecovery.Decision.APPLY)
        task.join()
        assertEquals(Refusal.TRANSPORT, recovery.state.value.failure)
        assertSame(SimulationLog.Empty, archive.journal.status())
        assertFalse(updates.simulating)
    }

    @Test fun startupIsPassiveAndOnlyAnExplicitCurrentSelectionClosesTheExercise() = runBlocking<Unit> {
        val saved = backup()
        val first = open()
        val old = first.state.value
        first.rehearse(old, saved)
        val pending = first.state.value.log as SimulationLog.Entry
        first.rehearse(old, saved)
        assertEquals(pending, first.state.value.log)
        val selected = attached.single()
        attached = emptyList()
        val next = open()
        assertTrue(next.state.value.log.blocked)
        assertNull(next.attachment(pending))
        attached = listOf(port())
        next.review(next.state.value, selected)
        assertEquals(Refusal.TRANSPORT, next.state.value.failure)
        assertEquals(0, connections)
        val shown = next.state.value
        next.review(shown, next.attachment(pending)!!)
        val after = connections
        assertTrue(after > 0)
        assertTrue(next.state.value.matched)
        assertFalse(next.state.value.log.blocked)
        next.review(shown, attached.single())
        val restored = open().state.value
        assertFalse(restored.matched)
        assertFalse(restored.log.blocked)
        assertEquals(after, connections)
        assertEquals(saved, archive.latest())
    }

    @Test fun pendingJournalBlocksOrdinaryBackupBeforePortAcquisition() = runBlocking<Unit> {
        val saved = backup()
        val recovery = open()
        val sim = FirmwareSimulation(adapters = recovery.adapters, lifecycle = lifecycle, archive = archive)
        sim.restore()
        val ready = sim.state.value as FirmwareSimulation.Ready
        recovery.rehearse(recovery.state.value, saved)
        sim.run(ready, attached.single())
        assertEquals(Refusal.RECOVERY, (sim.state.value as FirmwareSimulation.Failed).reason)
        assertEquals(0, connections)
        assertFalse(updates.simulating)
        assertEquals(saved, archive.latest())
    }

    @Test fun failedPublicationKeepsTheObservedMatchSeparateFromTheDurableState() = runBlocking<Unit> {
        val saved = backup()
        val recovery = open()
        recovery.rehearse(recovery.state.value, saved)
        val pending = recovery.state.value.log
        val marker = File(temp.root, "ecu-simulation.pending").also { it.writeBytes(byteArrayOf(1)) }
        assertTrue(File(temp.root, "sim/operation.tmp").mkdir())
        recovery.review(recovery.state.value, attached.single())
        val state = recovery.state.value
        assertEquals(Refusal.STORAGE, state.failure)
        assertTrue(state.matched)
        assertEquals(pending, state.log)
        val restarted = open().state.value
        assertTrue(restarted.log.blocked)
        assertFalse(restarted.matched)
        assertTrue(marker.isFile)
        assertFalse(updates.simulating)
        assertTrue(FlashOperationGate.release(FlashOperationGate.acquire()!!))
    }

    @Test fun updateOrLostBackupNeverStartsAnotherOperation() = runBlocking<Unit> {
        val saved = backup()
        val recovery = open()
        recovery.rehearse(recovery.state.value, saved)
        val update = updates.start()!!
        recovery.review(recovery.state.value, attached.single())
        assertEquals(Refusal.UPDATE, recovery.state.value.failure)
        assertTrue(updates.finish(update))
        assertEquals(0, connections)
        assertTrue(File(temp.root, "sim/verified.sim").delete())
        recovery.review(recovery.state.value, attached.single())
        assertEquals(Refusal.BACKUP, recovery.state.value.failure)
        assertEquals(0, connections)
        assertTrue(open().state.value.log.blocked)
        assertFalse(updates.simulating)
    }
}

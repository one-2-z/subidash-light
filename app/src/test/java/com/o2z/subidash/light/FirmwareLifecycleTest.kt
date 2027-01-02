package com.o2z.subidash.light

import com.o2z.subidash.light.data.UpdateRunGate
import com.o2z.subidash.light.ecuflash.*
import com.o2z.subidash.light.flash.FirmwareLifecycle
import com.o2z.subidash.light.flash.FirmwareSimulation
import com.o2z.subidash.light.flash.FlashOperationGate
import com.o2z.subidash.light.service.ServiceRestoreAdmission
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FirmwareLifecycleTest {
    @get:Rule val folder = TemporaryFolder()
    private val updates = UpdateRunGate()
    private var foreground = true
    private var demo = false
    private var installer = false
    private var elapsed = 0L
    private val marker get() = File(folder.root, "ecu-simulation.pending")

    private fun lifecycle(directory: File = folder.root) = FirmwareLifecycle(
        { directory }, updates, { foreground }, { demo }, { installer }, { elapsed },
    )

    private fun simulation(store: BackupStore = MemoryBackupStore(), life: FirmwareLifecycle = lifecycle()) =
        FirmwareSimulation(store, lifecycle = life).also { it.restore() }

    private suspend fun FirmwareSimulation.check() {
        val ready = state.value as FirmwareSimulation.Ready
        run(ready, ready.adapters.first())
    }

    private fun FirmwareSimulation.failed(reason: Refusal) {
        assertEquals(reason, (state.value as FirmwareSimulation.Failed).reason)
    }

    private fun idle() {
        assertFalse(updates.simulating)
        assertFalse(marker.exists())
        assertTrue(FlashOperationGate.release(FlashOperationGate.acquire()!!))
        assertNotNull(ServiceRestoreAdmission.tryForSimulation()?.also { it.close() })
    }

    @Test fun processLossRequiresExplicitAcknowledgementAndNeverRestartsWork() = runBlocking<Unit> {
        marker.writeBytes(byteArrayOf(1))
        val first = simulation()
        first.failed(Refusal.UNFINISHED)
        first.dismiss(first.state.value)
        assertTrue(marker.exists())
        val restarted = simulation()
        val notice = restarted.state.value as FirmwareSimulation.Failed
        restarted.acknowledge(notice)
        assertTrue(restarted.state.value is FirmwareSimulation.Ready)
        idle()
        restarted.check()
        assertTrue(restarted.state.value is FirmwareSimulation.Verified)
        assertTrue(simulation().state.value is FirmwareSimulation.Ready)
        idle()
    }

    @Test fun replacementScreenCannotMistakeAnActiveMarkerForProcessDeath() = runBlocking<Unit> {
        val queued = simulation()
        lifecycle().run {
            val replacement = simulation()
            replacement.failed(Refusal.BUSY)
            replacement.acknowledge(replacement.state.value as FirmwareSimulation.Failed)
            queued.check()
            queued.failed(Refusal.BUSY)
            assertTrue(marker.isFile)
        }
        idle()
        assertTrue(simulation().state.value is FirmwareSimulation.Ready)
    }

    @Test fun backgroundDemoAndPendingInstallerAreRejectedWithoutAQueuedRetry() = runBlocking<Unit> {
        foreground = false
        val sim = simulation()
        sim.check()
        foreground = true
        sim.failed(Refusal.BACKGROUND)
        demo = true
        simulation().apply { check(); failed(Refusal.DEMO) }
        demo = false
        installer = true
        simulation().apply { check(); failed(Refusal.UPDATE) }
        idle()
    }

    @Test fun restoreOrServiceInitializationCannotOverlapTheStart() = runBlocking<Unit> {
        ServiceRestoreAdmission.acquireForRestore().use {
            simulation().apply { check(); failed(Refusal.RESTARTING) }
        }
        ServiceRestoreAdmission.duringServiceInitialization {
            simulation().apply { check(); failed(Refusal.RESTARTING) }
        }
        idle()
    }

    @Test fun exitAndUpdateCannotWinAfterAdmissionAndCleanupIsTokenBound() = runBlocking<Unit> {
        val old = updates.beginSimulation()!!
        updates.endSimulation(old)
        lifecycle().run {
            assertTrue(marker.isFile)
            updates.endSimulation(old)
            assertTrue(updates.simulating)
            assertFalse(updates.requestExit())
            assertNull(updates.start())
            assertNull(ServiceRestoreAdmission.tryForSimulation())
        }
        val update = updates.start()!!
        simulation().apply { check(); failed(Refusal.UPDATE) }
        assertTrue(updates.finish(update))
        assertTrue(updates.requestExit())
        simulation().apply { check(); failed(Refusal.UPDATE) }
        updates.resumed()
        simulation().apply { check(); assertTrue(state.value is FirmwareSimulation.Verified) }
        idle()
    }

    @Test fun sleepAndDemoChangesDuringTheCheckCannotReportSuccess() = runBlocking<Unit> {
        for (reason in listOf(Refusal.DEADLINE, Refusal.DEMO)) {
            val store = MemoryBackupStore()
            val sim = simulation(object : BackupStore by store {
                override fun checkWritable(id: BackupId) {
                    assertTrue(marker.isFile)
                    if (reason == Refusal.DEMO) demo = true else elapsed += 10_001
                }
            })
            sim.check()
            sim.failed(reason)
            assertNull(store.load(BackupId(sim.profile, sim.profile.originalSha256)))
            idle()
        }
    }

    @Test fun cancellationBeforeLaunchOrDuringReadLeavesNoPendingMarker() = runBlocking<Unit> {
        val unused = simulation()
        val queued = launch(start = CoroutineStart.LAZY) { unused.check() }
        queued.cancelAndJoin()
        assertTrue(unused.state.value is FirmwareSimulation.Ready)
        idle()

        lateinit var sim: FirmwareSimulation
        var running: FirmwareSimulation.Running? = null
        sim = simulation(object : BackupStore by MemoryBackupStore() {
            override fun checkWritable(id: BackupId) {
                assertTrue(marker.isFile)
                // Attaching a new observer must not reset the current operation.
                sim.restore()
                val previous = running
                if (previous == null) {
                    running = sim.state.value as FirmwareSimulation.Running
                    sim.cancel(running!!)
                } else sim.cancel(previous)
            }
        })
        val task = launch { sim.check() }
        task.join()
        assertTrue(task.isCancelled)
        sim.failed(Refusal.INTERRUPTED)
        idle()
        sim.dismiss(sim.state.value)
        sim.check()
        assertTrue(sim.state.value is FirmwareSimulation.Verified)
        idle()
    }

    @Test fun cancellingBetweenBlocksAndAcknowledgingProcessLossKeepTheEarlierBackup() = runBlocking<Unit> {
        val archive = SimulationArchive(File(folder.root, "private"))
        fun open(delay: Long = 0L) = FirmwareSimulation(lifecycle = lifecycle(), archive = archive,
            blockDelayMs = delay).also { it.restore() }
        val first = open()
        first.check()
        val saved = (first.state.value as FirmwareSimulation.Verified).receipt!!
        assertEquals(saved, archive.latest())
        val next = open(250)
        val task = launch(Dispatchers.IO) { next.check() }
        withTimeout(3000) {
            val running = next.state.first { it is FirmwareSimulation.Running } as FirmwareSimulation.Running
            running.progress.first { it.stage == ReadStage.READING }
            next.cancel(running)
        }
        task.join()
        next.failed(Refusal.INTERRUPTED)
        idle()
        marker.writeBytes(byteArrayOf(1))
        val restored = open()
        restored.failed(Refusal.UNFINISHED)
        restored.acknowledge(restored.state.value as FirmwareSimulation.Failed)
        assertEquals(saved, (restored.state.value as FirmwareSimulation.Ready).last)
        idle()
    }

    @Test fun markerFailureBeforeReadReleasesBothGates() = runBlocking<Unit> {
        val blocked = folder.newFile()
        val sim = simulation(life = lifecycle(blocked))
        sim.check()
        sim.failed(Refusal.STORAGE)
        assertTrue(blocked.isFile)
        idle()
    }
}

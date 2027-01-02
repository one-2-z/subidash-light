package com.o2z.subidash.light

import com.o2z.subidash.light.ecuflash.*
import com.o2z.subidash.light.flash.FirmwareAdapterSession
import com.o2z.subidash.light.flash.FirmwareSimulation
import com.o2z.subidash.light.flash.FlashOperationGate
import com.o2z.subidash.light.flash.SimulatedAdapter
import com.o2z.subidash.light.service.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class FirmwareAdapterSessionTest {
    private val profile = SimulatedUnit().profile
    private val bus = UsbOwnership()
    private val sessions = AdapterSessionLease()
    private val policy = AdapterLifecycleGate()
    private val first = SimulatedAdapter("A", profile)
    private val second = SimulatedAdapter("B", profile)
    private var attached = listOf(first, second)
    private var stops = 0
    private var starts = 0
    private var pending = false

    private fun session(waitMs: Long = 1000, stop: () -> Unit = {}) = FirmwareAdapterSession(
        { attached }, bus, sessions, policy,
        stopPolling = { stops++; stop() },
        resumePolling = {
            assertNull(bus.holder(first.path))
            assertNull(bus.holder(second.path))
            starts++
        },
        unresolved = { pending }, waitMs = waitMs,
    )

    private suspend fun refused(reason: Refusal, action: suspend () -> Unit) {
        try {
            action()
            fail("Expected $reason")
        } catch (failure: FirmwareRefusal) {
            assertEquals(reason, failure.reason)
        }
    }

    private suspend fun released() {
        assertNull(bus.holder(first.path))
        assertNull(bus.holder(second.path))
        assertEquals(true, sessions.withLeaseOrNull(500) { true })
        assertTrue(FlashOperationGate.release(FlashOperationGate.acquire()!!))
    }

    @Test fun filtersForeignReservedAndAmbiguousPortsAndOnlyUsesTheExplicitChoice() = runBlocking<Unit> {
        val reserved = SimulatedAdapter("C", profile)
        val held = SimulatedAdapter("D", profile)
        val duplicate = SimulatedAdapter("E", profile)
        val lc1 = bus.claim(held.path, UsbDeviceRegistry.LC1)!!
        bus.reserve(reserved.path, UsbDeviceRegistry.BOX)
        attached += listOf(reserved, held, duplicate, SimulatedAdapter("E", profile),
            SimulatedAdapter("F", profile, UsbDeviceRegistry.SCREEN),
            SimulatedAdapter("G", profile.copy(controller = "TCU")))
        val sim = FirmwareSimulation(adapters = session())
        val ready = sim.state.value as FirmwareSimulation.Ready
        assertEquals(listOf(first, second), ready.adapters)
        sim.run(ready, second)
        assertEquals(second.name, (sim.state.value as FirmwareSimulation.Verified).adapter)
        assertTrue(lc1.permitted)
        assertEquals(UsbDeviceRegistry.BOX, bus.reservedFor(reserved.path))
        lc1.close()
        released()
    }

    @Test fun stalePermissionCannotSelectAReplacementEvenAtTheSamePath() = runBlocking<Unit> {
        var access = UsbAccess.WAITING
        val old = SimulatedAdapter("A", profile) { access }
        attached = listOf(old, second)
        val sim = FirmwareSimulation(adapters = session())
        for (denied in listOf(UsbAccess.WAITING, UsbAccess.DENIED, UsbAccess.ERROR, UsbAccess.MISSING)) {
            access = denied
            sim.run(sim.state.value as FirmwareSimulation.Ready, old)
            assertEquals(Refusal.TRANSPORT, (sim.state.value as FirmwareSimulation.Failed).reason)
            sim.dismiss(sim.state.value)
        }
        val request = sim.state.value as FirmwareSimulation.Ready
        attached = listOf(second, first)
        access = UsbAccess.GRANTED
        sim.run(request, old)
        assertEquals(Refusal.TRANSPORT, (sim.state.value as FirmwareSimulation.Failed).reason)
        assertEquals(0, stops)
        sim.dismiss(sim.state.value)
        sim.run(sim.state.value as FirmwareSimulation.Ready, first)
        assertTrue(sim.state.value is FirmwareSimulation.Verified)
        released()
    }

    @Test fun waitsForThePollersFinallyAndRejectsAConcurrentFlash() = runBlocking<Unit> {
        val finish = CompletableDeferred<Unit>()
        val poller = launch(start = CoroutineStart.UNDISPATCHED) {
            sessions.withLease {
                bus.claim(first.path, UsbDeviceRegistry.ECU)!!.use { finish.await() }
            }
        }
        val adapter = session { finish.complete(Unit) }
        val result = async(start = CoroutineStart.UNDISPATCHED) {
            adapter.use(first, profile) {
                assertTrue(policy.snapshot().released)
                assertEquals(UsbDeviceRegistry.ECU_FIRMWARE, bus.holder(first.path))
                assertNull(bus.claim(first.path, UsbDeviceRegistry.ECU))
                17
            }
        }
        assertFalse(result.isCompleted)
        assertEquals(UsbDeviceRegistry.ECU, bus.holder(first.path))
        refused(Refusal.BUSY) { adapter.use(second, profile) { fail() } }
        assertEquals(17, result.await())
        poller.join()
        assertEquals(1, stops)
        assertEquals(1, starts)
        assertFalse(policy.snapshot().released)
        released()
    }

    @Test fun timeoutAndCancellationNeverUnlockThePollersLease() = runBlocking<Unit> {
        sessions.withLease {
            val owner = bus.claim(first.path, UsbDeviceRegistry.ECU)!!
            refused(Refusal.ADAPTER_TIMEOUT) { session(20).use(first, profile) { fail() } }
            val waiting = launch(start = CoroutineStart.UNDISPATCHED) { session().use(first, profile) { fail() } }
            waiting.cancelAndJoin()
            assertNull(sessions.withLeaseOrNull(20) { true })
            assertTrue(owner.permitted)
            assertTrue(policy.snapshot().released)
            assertEquals(0, starts)
            owner.close()
        }
        released()
    }

    @Test fun rechecksPermissionAndReservationsAfterThePollerStops() = runBlocking<Unit> {
        var permission = UsbAccess.GRANTED
        val device = SimulatedAdapter("A", profile) { permission }
        attached = listOf(device)
        refused(Refusal.TRANSPORT) {
            session { permission = UsbAccess.DENIED }.use(device, profile) { fail() }
        }
        permission = UsbAccess.GRANTED
        policy.transition(false) {}
        refused(Refusal.ADAPTER_BUSY) {
            session { bus.reserve(device.path, UsbDeviceRegistry.SCREEN) }.use(device, profile) { fail() }
        }
        assertEquals(UsbDeviceRegistry.SCREEN, bus.reservedFor(device.path))
        assertEquals(0, starts)
        released()
    }

    @Test fun stalePolicyManualPauseAndUnresolvedOperationsCannotTriggerReconnect() = runBlocking<Unit> {
        val adapter = session()
        policy.transition(true) {}
        adapter.use(first, profile) { Unit }
        assertEquals(0, stops)
        assertTrue(policy.snapshot().released)
        policy.transition(false) {}
        refused(Refusal.STALE) {
            adapter.use(first, profile) {
                policy.transition(false) {}
                policy.transition(true) {}
            }
        }
        policy.transition(false) {}
        refused(Refusal.RECOVERY) { adapter.use(first, profile) { pending = true } }
        refused(Refusal.RECOVERY) { adapter.use(first, profile) { fail() } }
        assertEquals(0, starts)
        assertTrue(policy.snapshot().released)
        released()
    }

    @Test fun losingOwnershipDuringPreflightPreventsSavingEvenIfTheReservationIsGone() = runBlocking<Unit> {
        val memory = MemoryBackupStore()
        val sim = FirmwareSimulation(object : BackupStore by memory {
            override fun checkWritable(id: BackupId) {
                assertEquals(UsbDeviceRegistry.ECU_FIRMWARE, bus.holder(first.path))
                bus.reserve(first.path, UsbDeviceRegistry.LC1)
                bus.unreserve(first.path, UsbDeviceRegistry.LC1)
            }
        }, session())
        sim.run(sim.state.value as FirmwareSimulation.Ready, first)
        assertEquals(Refusal.ADAPTER_BUSY, (sim.state.value as FirmwareSimulation.Failed).reason)
        assertNull(memory.load(BackupId(profile, profile.originalSha256)))
        assertEquals(0, starts)
        released()
    }

    @Test fun failureDuringReadClosesOnlyOurPortAndRestoresThePreviousPolicy() = runBlocking<Unit> {
        val adapter = session()
        refused(Refusal.INCOMPLETE) { adapter.use<Unit>(first, profile) { throw FirmwareRefusal(Refusal.INCOMPLETE) } }
        assertEquals(1, starts)
        released()
        refused(Refusal.TRANSPORT) { adapter.use(first, profile) { attached = listOf(second) } }
        assertEquals(1, starts)
        assertTrue(policy.snapshot().released)
        released()
    }

    @Test fun cancellationDuringReadAndLateCleanupCannotFreeTheNextOwner() = runBlocking<Unit> {
        val adapter = session()
        val previous = bus.claim(first.path, UsbDeviceRegistry.ECU)!!
        previous.close()
        lateinit var lateCheck: () -> Unit
        val worker = launch(start = CoroutineStart.UNDISPATCHED) {
            adapter.use(first, profile) { check ->
                lateCheck = check
                cancel()
                check()
                fail("Cancelled read continued")
            }
        }
        worker.join()
        assertTrue(worker.isCancelled)
        released()
        adapter.use(first, profile) { check ->
            previous.close()
            assertThrows(CancellationException::class.java) { lateCheck() }
            check()
            assertEquals(UsbDeviceRegistry.ECU_FIRMWARE, bus.holder(first.path))
            assertNull(FlashOperationGate.acquire())
        }
        released()
    }

    @Test fun earlyShutdownFailureKeepsTheOriginalOwnerAndReleasesTheFlashGate() = runBlocking<Unit> {
        val owner = bus.claim(first.path, UsbDeviceRegistry.ECU)!!
        val sim = FirmwareSimulation(adapters = session { error("poller shutdown failed") })
        sim.run(sim.state.value as FirmwareSimulation.Ready, first)
        assertEquals(Refusal.INTERRUPTED, (sim.state.value as FirmwareSimulation.Failed).reason)
        assertTrue(owner.permitted)
        assertEquals(0, starts)
        owner.close()
        released()
    }
}

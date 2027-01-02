package com.o2z.subidash.light

import com.o2z.subidash.light.ecuflash.*
import com.o2z.subidash.light.flash.FirmwareSimulation
import com.o2z.subidash.light.flash.FlashOperationGate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class FirmwareSimulationTest {
    private fun FirmwareSimulation.run(request: FirmwareSimulation.Ready) = runBlocking {
        run(request, request.adapters.single { it.name == "SIM-A" })
    }

    @Test fun duplicateCommandsAndReobservingTheResultDoNotCreateAnotherCopy() {
        val entered = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val memory = MemoryBackupStore()
        var saves = 0
        val session = FirmwareSimulation(object : BackupStore by memory {
            override fun save(id: BackupId, bytes: ByteArray) {
                saves++
                entered.countDown()
                check(resume.await(5, TimeUnit.SECONDS))
                memory.save(id, bytes)
            }
        })
        val observed = session.state
        val request = observed.value as FirmwareSimulation.Ready
        val worker = thread { session.run(request) }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val running = observed.value as FirmwareSimulation.Running
            session.dismiss(observed.value)
            session.run(request)
            assertSame(running, session.state.value)
            assertNull(FlashOperationGate.acquire())
        } finally {
            resume.countDown()
            worker.join(5000)
        }
        val result = observed.value as FirmwareSimulation.Verified
        session.run(request)
        assertSame(result, session.state.value)
        assertEquals(session.profile, result.id.profile)
        assertArrayEquals(SimulatedUnit.fixture(0), memory.load(result.id))
        session.dismiss(result)
        val next = observed.value as FirmwareSimulation.Ready
        session.dismiss(result)
        session.run(request)
        assertSame(next, observed.value)
        assertEquals(1, saves)
        session.run(next)
        assertEquals(2, saves)
        assertTrue(observed.value is FirmwareSimulation.Verified)
    }

    @Test fun busyGateRemainsWithItsOwnerAndReleaseDoesNotRetryTheRequest() {
        val session = FirmwareSimulation()
        val request = session.state.value as FirmwareSimulation.Ready
        val owner = FlashOperationGate.acquire()!!
        try {
            session.run(request)
            assertEquals(Refusal.BUSY, (session.state.value as FirmwareSimulation.Failed).reason)
            assertNull(FlashOperationGate.acquire())
        } finally {
            assertTrue(FlashOperationGate.release(owner))
        }
        session.run(request)
        assertEquals(Refusal.BUSY, (session.state.value as FirmwareSimulation.Failed).reason)
    }

    @Test fun refusalAndWriteFailureLeaveNoSuccessAndReleaseTheGate() {
        for ((destination, expected) in listOf(
            MemoryBackupStore(capacityBytes = null) to Refusal.SPACE,
            object : BackupStore by MemoryBackupStore() {
                override fun save(id: BackupId, bytes: ByteArray) = throw IOException()
            } to Refusal.STORAGE,
        )) {
            val session = FirmwareSimulation(destination)
            session.run(session.state.value as FirmwareSimulation.Ready)
            assertEquals(expected, (session.state.value as FirmwareSimulation.Failed).reason)
            assertNull(destination.load(BackupId(session.profile, session.profile.originalSha256)))
            assertTrue(FlashOperationGate.release(FlashOperationGate.acquire()!!))
        }
    }

    @Test fun interruptedCheckReleasesItsGateAndRequiresANewRequest() {
        val session = FirmwareSimulation(object : BackupStore by MemoryBackupStore() {
            override fun checkWritable(id: BackupId) = throw CancellationException()
        })
        val request = session.state.value as FirmwareSimulation.Ready
        assertThrows(CancellationException::class.java) { session.run(request) }
        session.run(request)
        assertEquals(Refusal.INTERRUPTED, (session.state.value as FirmwareSimulation.Failed).reason)
        assertTrue(FlashOperationGate.release(FlashOperationGate.acquire()!!))
    }
}

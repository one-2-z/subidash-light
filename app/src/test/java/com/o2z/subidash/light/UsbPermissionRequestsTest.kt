package com.o2z.subidash.light

import com.o2z.subidash.light.service.UsbAccess
import com.o2z.subidash.light.service.UsbPermissionRequests
import com.o2z.subidash.light.service.UsbPermissionRequests.Device
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class UsbPermissionRequestsTest {
    private val gate = UsbPermissionRequests()
    private val cable = Device("port1", 1, 2)
    private val other = Device("port2", 1, 2)
    private val sent = mutableListOf<String>()

    private fun check(device: Device = cable, present: Device? = device, allowed: Boolean = false, retry: Boolean = false) =
        gate.access(device, { present }, { allowed }, retry) { sent.add(it) }

    @Test fun alreadyGrantedAtStartupNeedsNoBroadcastOrDialog() {
        assertEquals(UsbAccess.GRANTED, check(allowed = true))
        assertTrue(sent.isEmpty())
    }

    @Test fun simultaneousClientsAndPollsShareOneDialog() {
        val pool = Executors.newFixedThreadPool(6)
        val start = CountDownLatch(1)
        try {
            val results = List(12) { i -> pool.submit<UsbAccess> { start.await(); check(retry = i % 2 == 0) } }
            start.countDown()
            results.forEach { assertEquals(UsbAccess.WAITING, it.get(5, TimeUnit.SECONDS)) }
            assertEquals(1, sent.size)
        } finally { pool.shutdownNow() }
    }

    @Test fun grantIsCheckedEvenIfReplyIsLateOrMissing() {
        assertEquals(UsbAccess.WAITING, check())
        assertEquals(UsbAccess.GRANTED, check(allowed = true))
        gate.answered(sent.single())
        assertEquals(UsbAccess.GRANTED, check(allowed = true))
        assertEquals(1, sent.size)
    }

    @Test fun denialStopsAutomaticPromptsButManualRetryCanProceed() {
        check()
        val first = sent.single()
        gate.answered(first)
        repeat(3) { assertEquals(UsbAccess.DENIED, check()) }
        assertEquals(UsbAccess.WAITING, check(retry = true))
        assertEquals(2, sent.size)
        gate.answered(first)
        assertEquals(UsbAccess.WAITING, check())
        gate.answered(sent.last())
        assertEquals(UsbAccess.GRANTED, check(allowed = true))
    }

    @Test fun twoIdenticalAdaptersOnDifferentPathsAreIndependent() {
        check()
        check(other)
        assertEquals(2, sent.distinct().size)
        gate.answered(sent.first())
        assertEquals(UsbAccess.DENIED, check())
        assertEquals(UsbAccess.WAITING, check(other))
    }

    @Test fun lateReplyAndStaleScanCannotReplaceNewDeviceAtSamePath() {
        check()
        val old = sent.single()
        val replacement = cable.copy(product = 3)
        assertEquals(UsbAccess.WAITING, check(replacement))
        gate.answered(old)
        gate.detached(cable)
        assertEquals(UsbAccess.MISSING, check(cable, replacement, allowed = true))
        assertEquals(UsbAccess.WAITING, check(replacement))
        assertEquals(2, sent.size)
    }

    @Test fun detachAllowsAnotherRequestEvenForTheSamePathAndIds() {
        check()
        val old = sent.single()
        gate.answered(old)
        assertEquals(UsbAccess.DENIED, check())
        gate.detached(cable)
        assertEquals(UsbAccess.WAITING, check())
        gate.answered(old)
        assertEquals(UsbAccess.WAITING, check())
        assertEquals(2, sent.size)
    }

    @Test fun waitingFlashWorkerCannotReissueAfterDeviceDisappears() {
        check()
        assertEquals(UsbAccess.MISSING, check(present = null))
        assertEquals(UsbAccess.MISSING, gate.access(cable, { cable }, { false }, send = null))
        assertEquals(1, sent.size)
    }

    @Test fun failedDispatchDoesNotLeaveAPermanentPendingRequest() {
        assertThrows(IllegalStateException::class.java) {
            gate.access(cable, { cable }, { false }) { error("no dialog") }
        }
        assertEquals(UsbAccess.WAITING, check())
        assertEquals(1, sent.size)
    }
}

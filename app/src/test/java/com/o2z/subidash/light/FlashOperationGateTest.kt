package com.o2z.subidash.light

import com.o2z.subidash.light.flash.FlashOperationGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlashOperationGateTest {
    @Test fun serializesTheTwoFirmwareFlashingEntryPoints() {
        val first = FlashOperationGate.acquire()
        assertNotNull(first)
        assertNull(FlashOperationGate.acquire())
        assertTrue(FlashOperationGate.release(first!!))
        val next = FlashOperationGate.acquire()
        assertNotNull(next)
        FlashOperationGate.release(next!!)
    }

    @Test fun staleCompletionCannotReleaseANewerFlash() {
        val old = FlashOperationGate.acquire()!!
        assertTrue(FlashOperationGate.release(old))
        val current = FlashOperationGate.acquire()!!
        assertFalse(FlashOperationGate.release(old))
        assertNull(FlashOperationGate.acquire())
        assertTrue(FlashOperationGate.release(current))
    }
}

package com.o2z.subidash.light.service

import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BootWakeGateTest {
    @Test fun repeatedExternalWakeBroadcastsAreDebounced() {
        val gate = BootWakeGate(debounceMs = 60_000L)

        assertTrue(gate.accept("com.fyt.boot.ACCON", 10_000L))
        assertFalse(gate.accept("com.fyt.boot.ACCON", 10_001L))
        assertFalse(gate.accept("com.glsx.boot.ACCON", 69_999L))
        assertTrue(gate.accept("com.glsx.boot.ACCON", 70_000L))
    }

    @Test fun protectedSystemLifecycleActionsAreNotDelayedByOemWakeDebounce() {
        val gate = BootWakeGate(debounceMs = 60_000L)
        assertTrue(gate.accept("com.fyt.boot.ACCON", 10_000L))

        assertTrue(gate.accept(Intent.ACTION_BOOT_COMPLETED, 10_001L))
        assertTrue(gate.accept(Intent.ACTION_MY_PACKAGE_REPLACED, 10_002L))
        assertFalse(gate.accept("com.fyt.boot.ACCOFF", 70_000L))
    }

    @Test fun unknownActionsAndBackwardElapsedTimeFailClosed() {
        val gate = BootWakeGate(debounceMs = 60_000L)
        assertFalse(gate.accept("com.example.UNRELATED", 10_000L))
        assertTrue(gate.accept("android.intent.action.ACC_ON", 20_000L))
        assertFalse(gate.accept("android.intent.action.ACC_ON", 19_999L))
        assertFalse(gate.accept("android.intent.action.ACC_ON", -1L))
    }
}

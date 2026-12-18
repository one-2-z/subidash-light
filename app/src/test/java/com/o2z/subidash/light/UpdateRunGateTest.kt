package com.o2z.subidash.light

import com.o2z.subidash.light.data.UpdateRunGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRunGateTest {
    @Test fun cancelledRunRemainsBusyUntilItsCleanupFinishes() {
        val gate = UpdateRunGate()
        val first = gate.start()!!
        assertTrue(gate.cancel(first) {})
        assertTrue(gate.busy)
        assertNull(gate.start())
        assertTrue(gate.finish(first))
        assertFalse(gate.busy)
        val second = gate.start()!!
        assertTrue(gate.finish(second))
    }

    @Test fun cancellationWinsBeforeInstallerHandoff() {
        val gate = UpdateRunGate()
        val token = gate.start()!!
        assertTrue(gate.cancel(token) {})
        assertFalse(gate.beginInstall(token) { true })
        assertTrue(gate.busy)
        gate.finish(token)
    }

    @Test fun installerHandoffMakesCancellationUnavailable() {
        val gate = UpdateRunGate()
        val token = gate.start()!!
        assertTrue(gate.beginInstall(token) { true })
        var cancelled = false
        assertFalse(gate.cancel(token) { cancelled = true })
        assertFalse(cancelled)
        assertTrue(gate.busy)
        gate.finish(token)
    }

    @Test fun cancelledCoroutineCannotEnterInstallerHandoff() {
        val gate = UpdateRunGate()
        val token = gate.start()!!
        assertFalse(gate.beginInstall(token) { false })
        assertTrue(gate.cancel(token) {})
        gate.finish(token)
    }

    @Test fun lateCompletionCannotReleaseANewerOperation() {
        val gate = UpdateRunGate()
        val old = gate.start()!!
        assertTrue(gate.finish(old))
        val current = gate.start()!!
        assertFalse(gate.finish(old))
        assertTrue(gate.busy)
        assertTrue(gate.cancel(current) {})
        gate.finish(current)
    }
}

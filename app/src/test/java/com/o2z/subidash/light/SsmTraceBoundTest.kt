package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.SsmTrace
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SsmTraceBoundTest {
    @Test fun oversizedMessagesAreCappedBeforeEnteringTheRings() {
        val wasPolling = SsmTrace.polling
        val wasEnabled = SsmTrace.enabled
        try {
            SsmTrace.clear()
            SsmTrace.polling = false
            SsmTrace.enabled = false
            SsmTrace.log("X".repeat(10_000), keep = true)
            SsmTrace.gap("Y".repeat(10_000))
            val lines = SsmTrace.lines()
            assertTrue(lines.contains("line truncated"))
            assertFalse(lines.contains("X".repeat(3_000)))
            assertFalse(lines.contains("Y".repeat(3_000)))
            assertTrue("unexpectedly large trace: ${lines.length}", lines.length < 5_000)
        } finally {
            SsmTrace.clear()
            SsmTrace.polling = wasPolling
            SsmTrace.enabled = wasEnabled
        }
    }
}

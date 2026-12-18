package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.SsmCanResponse
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SsmCanResponseTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test fun classifiesPendingAndTerminalNrcSeparately() {
        assertEquals(SsmCanResponse.Negative.Pending(0xA8), SsmCanResponse.classify(bytes(0x7F, 0xA8, 0x78), 0xA8))
        assertEquals(SsmCanResponse.Negative.Refused(0xA8, 0x12), SsmCanResponse.classify(bytes(0x7F, 0xA8, 0x12), 0xA8))
    }

    @Test fun rejectsMalformedOrMismatchedNegativeResponse() {
        assertEquals(
            SsmCanResponse.Negative.Malformed("negative response shorter than 3 bytes"),
            SsmCanResponse.classify(bytes(0x7F, 0xA8), 0xA8),
        )
        assertEquals(
            SsmCanResponse.Negative.Malformed("negative response SID A0 does not match request A8"),
            SsmCanResponse.classify(bytes(0x7F, 0xA0, 0x12), 0xA8),
        )
    }

    @Test fun pendingThenPositiveReturnsTheFinalResponse() {
        val frames = ArrayDeque(listOf(bytes(0x7F, 0xA8, 0x78), bytes(0xE8, 0x80)))
        var now = 100L
        val result = SsmCanResponse.awaitFinal(
            expectedSid = 0xA8,
            deadlineNanos = 500,
            receive = { frames.removeFirstOrNull() },
            nowNanos = { now++ },
        )
        assertArrayEquals(bytes(0xE8, 0x80), result)
    }

    @Test fun repeatedPendingCannotExtendAbsoluteDeadline() {
        var now = 100L
        var receives = 0
        val result = SsmCanResponse.awaitFinal(
            expectedSid = 0xA8,
            deadlineNanos = 103,
            receive = { receives++; bytes(0x7F, 0xA8, 0x78) },
            nowNanos = { now++ },
        )
        assertNull(result)
        assertEquals(2, receives)
    }

    @Test fun terminalNrcStopsWithoutWaitingForAnotherFrame() {
        var receives = 0
        val result = SsmCanResponse.awaitFinal(
            expectedSid = 0xA8,
            deadlineNanos = 500,
            receive = { receives++; bytes(0x7F, 0xA8, 0x12) },
            nowNanos = { 100L },
        )
        assertNull(result)
        assertEquals(1, receives)
    }

    @Test fun silenceReturnsNull() {
        var receives = 0
        val result = SsmCanResponse.awaitFinal(
            expectedSid = 0xA8,
            deadlineNanos = 500,
            receive = { receives++; null },
            nowNanos = { 100L },
        )
        assertNull(result)
        assertEquals(1, receives)
    }

    @Test fun responseCompletedAfterDeadlineIsDiscarded() {
        var now = 100L
        val result = SsmCanResponse.awaitFinal(
            expectedSid = 0xA8,
            deadlineNanos = 101,
            receive = { now = 102; bytes(0xE8, 0x80) },
            nowNanos = { now },
        )
        assertNull(result)
    }

    @Test fun monotonicDeadlineWorksWithNegativeNanoTimeOrigin() {
        var now = -500L
        val frames = ArrayDeque(listOf(bytes(0x7F, 0xA8, 0x78), bytes(0xE8, 0x80)))
        val result = SsmCanResponse.awaitFinal(
            expectedSid = 0xA8,
            deadlineNanos = -400,
            receive = { frames.removeFirstOrNull() },
            nowNanos = { now++ },
        )
        assertArrayEquals(bytes(0xE8, 0x80), result)
    }
}

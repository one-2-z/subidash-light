package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.ReadAges
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class LampNotesTest {
    private val session = LampSession()
    private fun feed(at: Long, rpm: Int, speed: Int?, poll: LampPoll = LampPoll.PLAIN) {
        session.observe(EcuSnapshot(rpm = rpm, speedKmh = speed), at, poll)
    }

    @Test fun freshStopAndObservedStartUseActualPollWithoutChangingProtection() {
        val rom = "4D42594006"
        assertFalse(FastPollPolicy.enabled(rom, true, false))
        feed(1000, 0, 0)
        feed(2000, 900, 0)
        feed(3000, 900, 0)
        assertNull(session.note(LampState.ABS, 3000, 10))
        feed(4000, 900, 0, LampPoll.ROTATING)
        assertEquals(LampNote(10, LampState.BOTH, LampPoll.ROTATING, 2), session.note(LampState.BOTH, 4000, 10))
        feed(5000, 900, 2, LampPoll.GENTLE)
        assertNull(session.note(LampState.OFF, 5000, 10))
        assertFalse(FastPollPolicy.enabled(rom, true, false))
    }

    @Test fun missingHistoryIsNotAnAllClearAndHeldSpeedCannotProveParking() {
        assertTrue(LampNote.read(null).isEmpty())
        for (i in 1L..4L) feed(i * 1000, 950, 0)
        val unknown = session.note(LampState.UNKNOWN, 4000, 10)!!
        assertNull(unknown.afterStartSec)
        val raw = JSONArray().put("bad").put(unknown.json()).toString()
        assertEquals(listOf(unknown), LampNote.read(raw))
        session.observe(EcuSnapshot(speedKmh = 0, ages = ReadAges(intArrayOf(EcuParams.SPEED), intArrayOf(1200))),
            5200, LampPoll.PLAIN)
        assertNull(session.note(LampState.ABS, 5501, 20))
        feed(6000, 900, null)
        assertNull(session.note(LampState.DCCD, 6000, 20))
    }
}

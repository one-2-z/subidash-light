package com.o2z.subidash.light

import com.o2z.subidash.light.service.PhoneReadWindow
import com.o2z.subidash.light.service.SleepWakes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWatchTest {
    private val screenOn = "android.intent.action.SCREEN_ON"
    private val unlock = "android.intent.action.USER_PRESENT"

    @Test fun phoneScreenOffMeasuresSilentEdgesAndEndsAtDisconnect() {
        val lines = mutableListOf<String>()
        var up = 1000L
        val monitor = PhoneReadWindow({ up }, lines::add)
        monitor.sample(900)
        monitor.screen(false, 1000)
        up = 2000
        monitor.screen(true, 11000)
        assertEquals("phone screen-off: duration=10000ms samples=0 maxGap=10000ms sleep=9000ms end=screen-on", lines.single())
        monitor.screen(false, 12000)
        monitor.sample(12200)
        monitor.sample(12500)
        up = 3000
        monitor.disconnect(13000)
        monitor.screen(true, 50000)
        assertEquals(2, lines.size)
        assertEquals("phone screen-off: duration=1000ms samples=2 maxGap=500ms sleep=0ms end=session-end", lines.last())
    }

    @Test fun theScreenOrAnUnlockIsNoNewSession() {
        val w = SleepWakes()
        assertFalse(w.take(screenOn, 1_000_000L))
        assertFalse(w.take(unlock, 2_000_000L))
    }

    @Test fun accAndADeepSleepGapAre() {
        for (why in listOf("com.fyt.boot.ACCON", "com.glsx.boot.ACCON", "android.intent.action.ACC_ON", "deep sleep 3600 s")) {
            assertTrue(why, SleepWakes().take(why, 1_000_000L))
        }
    }

    /** The screen usually comes first: it must not use up what ACC says a moment later. */
    @Test fun accRightAfterTheScreenStillCounts() {
        val w = SleepWakes()
        assertFalse(w.take(screenOn, 1_000_000L))
        assertTrue(w.take("com.fyt.boot.ACCON", 1_000_500L))
    }

    @Test fun oneWakeSaysSoOnce() {
        val w = SleepWakes()
        assertTrue(w.take("com.fyt.boot.ACCON", 1_000_000L))
        assertFalse("the gap of the same sleep", w.take("deep sleep 3600 s", 1_004_000L))
        assertTrue("the next sleep", w.take("com.fyt.boot.ACCON", 1_060_000L))
    }
}

package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.TelemetrySource
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DefogTriggerTest {
    private val trigger = DefogTrigger()
    private val session = Any()
    private fun sample(ms: Long, raw: Int?) = trigger.observe(session, raw, ms, ms)

    @Test fun matchesOnlyTheBundledSwitchAndSupportedCapability() {
        val p = RomRaider.parseBase(File("src/main/assets/romraider_ssm.json").readText()).first.single { it.id == "S20" }
        val init = EcuInit("", "", ByteArray(15).also { it[14] = 32 })
        val stock = TelemetrySource.ROMRAIDER_V370
        assertTrue(DefogTrigger.supported(p, init, stock))
        assertFalse(DefogTrigger.supported(p.copy(bit = 4), init, stock))
        assertFalse(DefogTrigger.supported(p.copy(addr = 0x221314), init, stock))
        assertFalse(DefogTrigger.supported(p, init.copy(capabilities = ByteArray(15)), stock))
        assertFalse(DefogTrigger.supported(p, init, null))
        assertFalse(DefogTrigger.supported(null, init, stock))
        assertEquals(1.0, RomRaider.decode(listOf(p), intArrayOf(0x64), byteArrayOf(32), listOf(p))["S20"])
    }

    @Test fun risingOnlyAfterStableOffIgnoresInitialOnBounceAndRepeat() {
        assertFalse(sample(100, 32))
        assertFalse(sample(300, 32))
        assertFalse(sample(400, 0))
        assertFalse(sample(600, 1))
        assertFalse(sample(700, 32))
        assertFalse(sample(700, 32))
        assertFalse(sample(760, 0))
        assertFalse(sample(800, 32))
        assertFalse(sample(949, 32))
        assertTrue(sample(950, 33))
        assertFalse(sample(1200, 32))
        assertFalse(sample(1300, 0))
        assertFalse(sample(1500, 0))
        assertFalse(sample(1600, 32))
        assertTrue(sample(1800, 32))
    }

    @Test fun lossDelayedFrameAndNewOptInRequireAnotherOff() {
        fun arm() {
            trigger.reset()
            assertFalse(sample(10, 0))
            assertFalse(sample(200, 0))
        }
        for (bad in listOf(null, 255)) {
            arm()
            assertFalse(sample(300, bad))
            assertFalse(sample(400, 32))
            assertFalse(sample(600, 32))
        }
        arm()
        assertFalse(sample(2701, 32))
        assertFalse(sample(2901, 32))
        arm()
        assertFalse(trigger.observe(session, 32, 300, 2801))
        assertFalse(sample(500, 32))
        assertFalse(sample(700, 32))
        arm()
        val next = Any()
        assertFalse(trigger.observe(next, 32, 300, 300))
        assertFalse(trigger.observe(next, 32, 500, 500))
    }
}

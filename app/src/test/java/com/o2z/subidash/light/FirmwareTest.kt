package com.o2z.subidash.light

import com.o2z.subidash.light.flash.Firmware
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FirmwareTest {
    @Test fun manifestGivesThePinnedUrlAndSum() {
        val m = "abc123\n0f0f sensorbox/bin/a.bin\n"
        val e = Firmware.entry(m, "sensorbox/bin/a.bin")!!
        assertEquals("https://raw.githubusercontent.com/one-2-z/subidash-light/abc123/hardware/sensorbox/bin/a.bin", e.url)
        assertEquals("0f0f", e.sha256)
        assertNull(Firmware.entry(m, "a.bin"))
    }

    @Test fun sha256IsLowerHex() =
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Firmware.sha256("abc".toByteArray()))
}

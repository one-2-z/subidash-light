package com.o2z.subidash.light.service

import com.o2z.subidash.light.service.Lc1Decoder.Status
import org.junit.Assert.*
import org.junit.Test

class Lc1DecoderTest {
    private val decoder = Lc1Decoder()
    // Public ISP2 captures linked in docs/light-after-071.md.
    private val normal = byteArrayOf(0xB2.toByte(), 0x82.toByte(), 0x43, 0x13, 4, 0x1A)
    private val warming = byteArrayOf(0xB2.toByte(), 0x82.toByte(), 0x53, 0x13, 5, 0x70)
    private fun feed(bytes: ByteArray, at: Long) = decoder.read(bytes, bytes.size, at)

    @Test fun fragmentedPacketsAndConfiguredFuelScale() {
        assertEquals(Status.WARMING, feed(warming, 100).status)
        assertNull(feed(normal, 180).afr)
        assertNull(feed(normal.copyOf(3), 260).afr)
        val result = feed(normal.copyOfRange(3, 6), 264)
        assertEquals(1.038f, result.lambda!!, 0.0001f)
        assertEquals(15.2586f, result.afr!!, 0.0001f)
        val other = normal.copyOf().apply { this[2] = 0x42; this[3] = 98 }
        assertNull(feed(other, 340).afr)
        assertEquals(10.1724f, feed(other, 420).afr!!, 0.0001f)
    }

    @Test fun faultsClearTheLastReadingAndRequireNewConfirmation() {
        for (mode in 1..7) {
            val at = mode * 500L
            assertNotNull(feed(normal + normal, at).afr)
            val packet = normal.copyOf().apply {
                this[2] = (0x43 or (mode shl 2)).toByte()
                this[4] = 0
                this[5] = 8
            }
            val status = feed(packet, at + 80)
            assertNull(status.lambda)
            assertNull(status.afr)
            if (mode == 6) assertEquals(8, status.error)
            assertNull(feed(normal, at + 160).afr)
        }
    }

    @Test fun lossGarbageAndOtherPacketSizesCannotCarryAnAfrForward() {
        assertNotNull(feed(normal + normal, 1000).afr)
        assertNull(feed(byteArrayOf(), 1301).afr)
        assertNull(feed(normal.copyOf(4), 1400).afr)
        assertNull(feed(normal.copyOfRange(4, 6) + normal, 1600).afr)
        assertNotNull(feed(normal, 1680).afr)
        val chain = normal.copyOf().apply { this[1] = 0x84.toByte() }
        assertNull(feed(chain + chain, 1760).afr)
        assertNull(feed(normal + byteArrayOf(-1) + normal, 1840).afr)
        assertNotNull(feed(normal, 1920).afr)
        assertNull(feed(normal.copyOf(3) + warming, 2000).afr)
        assertNull(Lc1Decoder().read(normal, normal.size, 2080).afr)
    }

    @Test fun readerCannotTakeAnEcuPortOrOverrideAReservation() {
        val bus = UsbOwnership()
        val ecu = bus.claim("a", UsbDeviceRegistry.ECU)!!
        ecu.interrupt = { fail("ECU interrupted") }
        assertNull(bus.claim("a", UsbDeviceRegistry.LC1))
        bus.reserve("b", UsbDeviceRegistry.FLASH)
        assertNull(bus.claim("b", UsbDeviceRegistry.LC1))
        val sensor = bus.claim("c", UsbDeviceRegistry.LC1)!!
        assertNull(bus.claim("c", UsbDeviceRegistry.ECU))
        sensor.close()
        assertNull(bus.holder("c"))
        assertTrue(ecu.permitted)
    }
}

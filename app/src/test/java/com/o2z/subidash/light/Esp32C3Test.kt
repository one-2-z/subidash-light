package com.o2z.subidash.light

import com.o2z.subidash.light.data.BoxBoard
import com.o2z.subidash.light.data.DispKind
import com.o2z.subidash.light.flash.EspFlasher
import com.o2z.subidash.light.flash.FirmwareCheck
import com.o2z.subidash.light.flash.FirmwareFlasher
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/** The ESP32-C3 SuperMini as a display-only SensorBox board: its entry, the image checked by its header, its firmware. */
class Esp32C3Test {
    private val dir = File("../hardware/sensorbox")

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** An image as far as the check looks: the 0xE9 mark, the chip id at byte 12, the partition table's mark at 0x8000. */
    private fun image(chip: Int): ByteArray = ByteArray(0x10000 + 16).also {
        it[0] = 0xE9.toByte()
        it[12] = (chip and 0xFF).toByte()
        it[13] = (chip shr 8).toByte()
        it[0x8000] = 0xAA.toByte()
        it[0x8001] = 0x50
    }

    @Test fun theBoardIsDisplayOnly() {
        val b = BoxBoard.ESP32C3
        assertTrue(b.displayOnly)
        assertTrue(b.inputs.isEmpty())
        assertTrue(b.esp)
        assertEquals(5, b.chipId)
        assertEquals(9, BoxBoard.ESP32S3.chipId)
        assertNull(BoxBoard.NANO.chipId)
        assertEquals("ESP32-C3 SuperMini", b.short)
        assertEquals(BoxBoard.ESP32C3, BoxBoard.of("esp32c3"))
        // every pin the app wires to is printed on the board
        val printed = (b.topRow + b.bottomRow).toSet()
        (b.outPins + b.sck + b.cs + b.sda + b.scl + b.mosi).forEach { assertTrue(it, it in printed) }
    }

    @Test fun anImageIsCheckedByItsHeader() {
        assertEquals(5, EspFlasher.chipIdOf(image(5)))
        assertNull(EspFlasher.checkImage(image(5), 5))
        assertNull(EspFlasher.checkImage(image(9), 9))
        assertNotNull(EspFlasher.checkImage(image(9), 5))
        assertNotNull(EspFlasher.checkImage(image(5), 9))
        // no board named: as before
        assertNull(EspFlasher.checkImage(image(5)))
        assertEquals("ESP32-C3", EspFlasher.chipName(5))
    }

    @Test fun theBoardPicksItsOwnImage() {
        assertEquals("sensorbox/bin/sensorbox-esp32c3.bin", FirmwareFlasher.espAsset(BoxBoard.ESP32C3))
        assertEquals("sensorbox/bin/sensorbox-esp32s3.bin", FirmwareFlasher.espAsset(BoxBoard.ESP32S3))
    }

    @Test fun theShippedImageIsForTheC3() {
        val b = File(dir, "bin/sensorbox-esp32c3.bin").readBytes()
        assertEquals(5, EspFlasher.chipIdOf(b))
        val manifest = org.json.JSONObject(File(dir, "bin/manifest.json").readText())
        assertEquals(manifest.getJSONObject("files").getJSONObject("esp32c3").getString("sha256"), sha(b))
        val c = FirmwareCheck.ofEsp(b, BoxBoard.ESP32C3)
        assertTrue(c.lines.toString(), c.ok)
        assertEquals("esp32c3", c.builtFor)
        // not the S3's box, and an S3 image is not the C3's
        assertFalse(FirmwareCheck.ofEsp(b, BoxBoard.ESP32S3).ok)
        assertFalse(FirmwareCheck.ofEsp(File(dir, "bin/sensorbox-esp32s3.bin").readBytes(), BoxBoard.ESP32C3).ok)
    }

    @Test fun theSketchsC3BranchMatchesTheBoard() {
        // the sketch may have CRLF line ends: the anchors below span lines
        val ino = File(dir, "sensorbox.ino").readText().replace("\r\n", "\n")
        val c3 = ino.substringAfter("#elif defined(CONFIG_IDF_TARGET_ESP32C3)").substringBefore("#elif")
        assertTrue(c3.contains("#define BOARD \"esp32c3\""))
        assertTrue(c3.contains("#define ESP_C3 1"))
        // the pins the screen and the TM1637 may be given are the ones the app offers
        val allowed = Regex("if \\(p == [^)]*\\) return true;").find(ino.substringAfter("#if defined(ESP_C3)\n  // the display-only board"))!!.value
        val b = BoxBoard.ESP32C3
        (b.outPins + b.sck + b.mosi).forEach { assertTrue("$it in $allowed", "p == $it " in "$allowed " || "p == $it)" in allowed) }
        // no CAN on this board
        assertTrue(ino.contains("#if defined(ESP_BOX) && !defined(ESP_C3)"))
    }

    @Test fun theSt7735IsInTheSketchAndTheList() {
        val k = DispKind.TFT_18
        assertEquals('5', k.code)
        assertEquals(128, k.w)
        assertEquals(160, k.h)
        assertTrue(k.colour)
        val ino = File(dir, "sensorbox.ino").readText()
        assertTrue(ino.contains("colKind == '5'"))
        assertTrue(File(dir, "README.md").readText().contains("5 ST7735"))
    }
}

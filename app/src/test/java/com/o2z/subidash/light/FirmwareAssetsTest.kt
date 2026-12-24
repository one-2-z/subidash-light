package com.o2z.subidash.light

import com.o2z.subidash.light.data.ScreenModel
import com.o2z.subidash.light.flash.FirmwareAssets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FirmwareAssetsTest {
    @Test fun everyOnDemandImageMatchesTheBundledTrustedManifest() {
        val hardware = File("../hardware")
        val sensor = File(hardware, "sensorbox/bin/manifest.json").readText()
        val screen = File(hardware, "usbscreen/bin/manifest.json").readText()
        val big = File(hardware, "usbscreen/bin/manifest-big.json").readText()
        val paths = buildList {
            add("sensorbox/bin/sensorbox-esp32s3.bin")
            add("sensorbox/bin/sensorbox-esp32c3.bin")
            ScreenModel.entries.forEach { model ->
                add(model.asset)
                model.assetPre3?.let(::add)
            }
        }

        assertEquals("Every firmware image must have exactly one catalogue entry", 19, paths.size)
        paths.forEach { path ->
            val metadata = FirmwareAssets.metadata(path, sensor, screen, big)
            val bytes = File(hardware, path).readBytes()
            assertEquals("byte length: $path", metadata.bytes, bytes.size.toLong())
            assertTrue("SHA-256: $path", FirmwareAssets.isValid(bytes, metadata))
            val tampered = bytes.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() }
            assertFalse("modified firmware must be rejected: $path", FirmwareAssets.isValid(tampered, metadata))
        }
    }
}

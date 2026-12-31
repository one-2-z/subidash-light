package com.o2z.subidash.light

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android's USB dialog cannot run in a local JVM. Keep the service and the flash tools on one entry point. */
class UsbPermissionWiringTest {
    @Test fun onlyTheSharedPermissionHandlerCanShowTheUsbDialog() {
        val root = File("src/main/java/com/o2z/subidash/light")
        val callers = root.walkTopDown().filter { it.extension == "kt" && "usb.requestPermission(" in it.readText() }
            .map { it.name }.sorted().toList()
        assertEquals(listOf("UsbPermissions.kt"), callers)
        for (file in listOf("service/EcuService.kt", "flash/EspFlasher.kt", "flash/FirmwareFlasher.kt")) {
            assertTrue(file, "UsbPermissions." in File(root, file).readText())
        }
    }
}

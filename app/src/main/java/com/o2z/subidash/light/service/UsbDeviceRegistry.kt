package com.o2z.subidash.light.service

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.Ch34xSerialDriver
import com.hoho.android.usbserial.driver.Cp21xxSerialDriver
import com.hoho.android.usbserial.driver.FtdiSerialDriver
import com.hoho.android.usbserial.driver.ProlificSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.o2z.subidash.light.ssm.OpenPort13
import com.o2z.subidash.light.ssm.OpenPort2
import com.o2z.subidash.light.ssm.Slcan

/**
 * Who may open which USB device: a firmware update keeps its device to itself, the ECU, box and screen loops
 * ask before they open one.
 */
object UsbDeviceRegistry {
    const val ECU = "ecu"
    const val BOX = "sensorbox"
    const val LC1 = "lc1"
    const val SCREEN = "screen"
    const val FLASH = "flash"
    val ownership = UsbOwnership()

    /** The serial number, null while Android doesn't let us read it (no permission yet). */
    fun serial(d: UsbDevice): String? = runCatching { d.serialNumber.orEmpty() }.getOrNull()

    /**
     * A firmware update has [device] (or its bootloader) to itself: nobody new opens it. Whoever has it open lets go
     * the way it always did (the screen and the box loops are paused for the update), nothing is closed under them.
     */
    fun flash(device: String, on: Boolean) {
        if (on) ownership.reserve(device, FLASH, interrupt = false)
        else {
            ownership.unreserve(device, FLASH)
        }
    }

    fun available(d: UsbDevice, owner: String): Boolean = ownership.available(d.deviceName, owner)

    fun claim(d: UsbDevice, owner: String): UsbOwnership.Lease? = ownership.claim(d.deviceName, owner)

}

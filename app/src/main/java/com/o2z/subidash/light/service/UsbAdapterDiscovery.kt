package com.o2z.subidash.light.service

import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.CdcAcmSerialDriver
import com.hoho.android.usbserial.driver.FtdiSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.o2z.subidash.light.ssm.OpenPort13
import com.o2z.subidash.light.ssm.OpenPort2

/** USB serial probing and canonical adapter-type recognition; port ownership stays in [EcuService]. */
internal class UsbAdapterDiscovery {
    /** Stock KKL chips plus Tactrix OpenPort 2.0 (CDC-ACM), OpenPort 1.3 (FTDI) and slcan CAN adapters. */
    private val adapterProber = UsbSerialProber(UsbSerialProber.getDefaultProbeTable().apply {
        OpenPort2.PIDS.forEach { addProduct(OpenPort2.VID, it, CdcAcmSerialDriver::class.java) }
        OpenPort13.PIDS.forEach { addProduct(OpenPort13.VID, it, FtdiSerialDriver::class.java) }
        addProduct(0xAD50, 0x60C4, CdcAcmSerialDriver::class.java)
        addProduct(0x16D0, 0x117E, CdcAcmSerialDriver::class.java)
    })

    /** Keep the ECU scan's existing two probe passes and append only devices not in the known table. */
    fun findAllDrivers(usb: UsbManager): List<UsbSerialDriver> =
        adapterProber.findAllDrivers(usb) + unknownSerial(usb, adapterProber.findAllDrivers(usb))

    /**
     * USB devices the driver table does not list but whose chip vendor we know (FTDI, WCH CH340, Prolific,
     * Silicon Labs): KKL clones and rebadged cables (e.g. an OpenPort 1.3 with its own product id) come with ids
     * nobody listed.
     */
    fun unknownSerial(usb: UsbManager, known: List<UsbSerialDriver>): List<UsbSerialDriver> {
        val names = known.map { it.device.deviceName }.toSet()
        return usb.deviceList.values.filter { it.deviceName !in names }.mapNotNull { d ->
            runCatching<UsbSerialDriver?> {
                when (d.vendorId) {
                    0x0403 -> FtdiSerialDriver(d)
                    0x1A86 -> com.hoho.android.usbserial.driver.Ch34xSerialDriver(d)
                    0x067B -> com.hoho.android.usbserial.driver.ProlificSerialDriver(d)
                    0x10C4 -> com.hoho.android.usbserial.driver.Cp21xxSerialDriver(d)
                    // Not a generic CDC-ACM fallback: a head unit's internal 4G modem looks like one.
                    else -> if (com.o2z.subidash.light.ssm.Slcan.matches(d.vendorId, d.productId, runCatching { d.productName }.getOrNull())) {
                        CdcAcmSerialDriver(d)
                    } else null
                }
            }.getOrNull()?.takeIf { it.ports.isNotEmpty() }
        }
    }

    fun isOp2(d: UsbSerialDriver) = OpenPort2.matches(d.device.vendorId, d.device.productId)

    /** An OpenPort 1.3 can retain its product name after an FTDI clone chip loses its product id. */
    fun isOp13(d: UsbSerialDriver) = OpenPort13.matches(d.device.vendorId, d.device.productId) ||
        (d.device.vendorId == OpenPort13.VID && runCatching { d.device.productName }.getOrNull()?.contains("OpenPort 1.3", true) == true)

    /** The head unit's own serial chip is never treated as a cable or reset as one. */
    fun isUnitChip(d: UsbSerialDriver) = SensorBoxLink.isUnitChip(d)

    /** A USB-CAN stick speaking slcan (CANable): the dash CAN of a sports ECU, not a diagnostic cable. */
    fun isCanable(d: UsbSerialDriver) = com.o2z.subidash.light.ssm.Slcan.matches(
        d.device.vendorId, d.device.productId, runCatching { d.device.productName }.getOrNull())
}

package com.o2z.subidash.light.flash

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.o2z.subidash.light.ecuflash.DiagnosticBus
import com.o2z.subidash.light.ecuflash.DiagnosticCable
import com.o2z.subidash.light.service.SensorBoxLink
import com.o2z.subidash.light.service.UsbAdapterDiscovery
import com.o2z.subidash.light.service.UsbDeviceRegistry
import com.o2z.subidash.light.ssm.OpenPort2
import kg.forester.sg.ecuflash.*
import org.json.JSONObject

/** Persistent recovery records contain no USB path or plaintext serial number. */
internal data class ProgrammingPort(
    val vendor: Int, val product: Int, val cable: DiagnosticCable, val can: Boolean,
    val lines: Pair<Boolean, Boolean>, val serial: String, val firmware: String,
) {
    fun encode(): String = JSONObject().put("vid", vendor).put("pid", product).put("kind", cable.name)
        .put("can", can).put("dtr", lines.first).put("rts", lines.second)
        .put("serial", serial).put("fw", firmware).toString()

    companion object {
        private fun serialId(device: UsbDevice): String =
            UsbDeviceRegistry.serial(device)?.takeIf { it.isNotBlank() }?.let { EcuFamily.sha(it.toByteArray()) }.orEmpty()

        fun from(active: FirmwareUsb.Active) = ProgrammingPort(
            active.device.vendorId, active.device.productId, active.cable, active.bus == DiagnosticBus.CAN,
            active.serialLines, serialId(active.device), active.firmware,
        )

        fun decode(note: FlashNote): ProgrammingPort = with(JSONObject(note.binding)) {
            ProgrammingPort(getInt("vid"), getInt("pid"), DiagnosticCable.valueOf(getString("kind")),
                getBoolean("can"), getBoolean("dtr") to getBoolean("rts"), getString("serial"), getString("fw"))
                .also { require(it.can == note.family.can && (!it.can || it.cable == DiagnosticCable.OPENPORT_20)) }
        }
    }

    fun matches(device: UsbDevice) = vendor == device.vendorId && product == device.productId

    fun requireAttached(usb: UsbManager, device: UsbDevice) {
        val now = usb.deviceList[device.deviceName]
        if (now == null || now.deviceId != device.deviceId || !matches(now) || !usb.hasPermission(now) ||
            serial.isNotEmpty() && serialId(now) != serial) throw FlashTrouble("Адаптер отключён, заменён или недоступен.")
    }

    /** The polling job has closed its connection and released the process-wide adapter lease. */
    suspend fun <T> use(
        usb: UsbManager, device: UsbDevice, operation: suspend (FlashWay, () -> Unit) -> T,
    ): T {
        requireAttached(usb, device)
        val discovery = UsbAdapterDiscovery()
        val driver = discovery.findAllDrivers(usb).singleOrNull {
            it.device.deviceName == device.deviceName && it.device.deviceId == device.deviceId && matches(it.device)
        } ?: throw FlashTrouble("Выбранный USB-адаптер не найден.")
        val kind = when {
            discovery.isOp2(driver) -> DiagnosticCable.OPENPORT_20
            discovery.isOp13(driver) -> DiagnosticCable.OPENPORT_13
            discovery.isCanable(driver) || discovery.isUnitChip(driver) || SensorBoxLink.isArduino(vendor) ||
                device.deviceName == SensorBoxLink.lastBoxDevice -> null
            else -> DiagnosticCable.KKL
        }
        if (kind != cable || can && kind != DiagnosticCable.OPENPORT_20 || driver.ports.size != 1)
            throw FlashTrouble("Адаптер не соответствует выбранному профилю.")
        val lease = UsbDeviceRegistry.claim(device, UsbDeviceRegistry.ECU_FIRMWARE)
            ?: throw FlashTrouble("USB-адаптер занят.")
        return lease.use {
            fun connected() {
                if (!lease.permitted) throw FlashTrouble("Потерян доступ к USB-адаптеру.")
                requireAttached(usb, device)
            }
            connected()
            val port = driver.ports.single()
            val connection = usb.openDevice(driver.device) ?: throw FlashTrouble("Не удалось открыть USB-адаптер.")
            var op2: OpenPort2? = null
            try {
                port.open(connection)
                val way = if (kind == DiagnosticCable.OPENPORT_20) {
                    val adapter = OpenPort2(port)
                    op2 = adapter
                    adapter.open()
                    if (firmware.isNotEmpty() && adapter.firmware.take(64).filter { c -> c in ' '..'~' } != firmware)
                        throw FlashTrouble("Версия OpenPort изменилась.")
                    if (can) Op2CanWay(adapter) else Op2KWay(adapter)
                } else SerialWay(port, lines)
                connected()
                operation(way, ::connected)
            } finally {
                runCatching { op2?.close() ?: port.close() }
                runCatching { connection.close() }
            }
        }
    }
}

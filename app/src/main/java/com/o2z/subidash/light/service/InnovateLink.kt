package com.o2z.subidash.light.service

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.SystemClock
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.o2z.subidash.light.data.CanConfig
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.Repo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Manual, attachment-scoped input. No probing by writing to a serial port and no automatic reconnect. */
internal object InnovateLink {
    data class Adapter(val path: String, val id: Int, val vendor: Int, val product: Int) {
        val label get() = "USB #%d · %04X:%04X".format(id, vendor, product)
    }

    class Request(val adapter: Adapter)
    data class Display(
        val request: Request? = null,
        val reading: Lc1Decoder.Reading? = null,
        val problem: String? = null,
    )

    private val current = MutableStateFlow(Display())
    val display = current.asStateFlow()

    private fun UsbDevice.adapter() = Adapter(deviceName, deviceId, vendorId, productId)

    /** A generic serial chip alone is indistinguishable from a KKL cable. Identify the ECU first. */
    fun ready(): Boolean {
        if (Repo.demoOn.value || Repo.linkDemo.value || Repo.adapterReleased.value) return false
        return when (Repo.settings.adapter) {
            "elm_bt", "elm_wifi", "mt_bt" -> true
            "canable" -> CanConfig.transport != "usb" || wiredEcu()
            else -> wiredEcu()
        }
    }

    private fun wiredEcu() = SensorBoxLink.ecuDevice != null && Repo.link.value == LinkState.CONNECTED

    private fun drivers(usb: UsbManager): List<UsbSerialDriver> {
        if (!ready()) return emptyList()
        val discovery = UsbAdapterDiscovery()
        return SensorBoxLink.drivers(usb).filter { d ->
            val device = d.device
            device.vendorId in setOf(0x0403, 0x067B, 0x10C4, 0x1A86) && d.ports.size == 1 &&
                !discovery.isOp2(d) && !discovery.isOp13(d) && !discovery.isCanable(d) &&
                SensorBoxLink.freeForLc1(device.deviceName)
        }
    }

    fun choices(usb: UsbManager): List<Adapter> = drivers(usb).map { it.device.adapter() }
    fun select(adapter: Adapter) { current.value = Display(Request(adapter)) }
    fun stop() { current.value = Display() }

    fun detached(device: UsbDevice) {
        current.update { if (it.request?.adapter == device.adapter()) Display(problem = "LC-1 отключён") else it }
    }

    private fun publish(request: Request, next: Display) {
        current.update { if (it.request === request) next else it }
    }

    fun start(scope: CoroutineScope, context: Context, usb: UsbManager) {
        scope.launch {
            current.map { it.request }.distinctUntilChanged().collectLatest { request ->
                if (request == null) return@collectLatest
                val problem = try {
                    val driver = drivers(usb).singleOrNull { it.device.adapter() == request.adapter }
                    val lease = driver?.let { SensorBoxLink.claimLc1(it.device.deviceName) }
                    if (lease == null) "Адаптер LC-1 занят или недоступен"
                    else try {
                        read(context, usb, driver, request, lease)
                    } finally {
                        lease.close()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    "Не удалось прочитать данные LC-1"
                }
                publish(request, Display(problem = problem))
            }
        }
    }

    private suspend fun read(
        context: Context, usb: UsbManager, driver: UsbSerialDriver, request: Request, lease: UsbOwnership.Lease,
    ): String {
        val device = driver.device
        var permission = UsbPermissions.access(context, usb, device, retryDenied = true)
        while (permission == UsbAccess.WAITING && lease.permitted && current.value.request === request) {
            delay(250)
            permission = UsbPermissions.access(context, usb, device, ask = false)
        }
        if (permission != UsbAccess.GRANTED) return UsbPermissions.message(permission, "Ожидание доступа к USB")
        if (!lease.permitted || current.value.request !== request || !ready()) return "LC-1 отключён"
        val port = driver.ports.single()
        val connection = usb.openDevice(device) ?: return "Адаптер LC-1 занят или недоступен"
        try {
            port.open(connection)
            port.setParameters(19200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            val decoder = Lc1Decoder()
            val buffer = ByteArray(256)
            var seen = SystemClock.elapsedRealtime()
            while (currentCoroutineContext().isActive && current.value.request === request &&
                lease.permitted && !Repo.demoOn.value && !Repo.linkDemo.value && !Repo.adapterReleased.value) {
                val count = port.read(buffer, 100)
                val now = SystemClock.elapsedRealtime()
                if (count > 0) seen = now
                if (count < 0 || now - seen > 1500L) return "Нет сигнала LC-1"
                publish(request, Display(request, decoder.read(buffer, count, now)))
            }
            return "LC-1 отключён"
        } finally {
            if (port.isOpen) runCatching { port.close() } else connection.close()
        }
    }
}

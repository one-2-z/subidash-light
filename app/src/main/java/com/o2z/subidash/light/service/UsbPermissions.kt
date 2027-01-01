package com.o2z.subidash.light.service

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import java.util.UUID

enum class UsbAccess { GRANTED, WAITING, DENIED, MISSING, ERROR }

/** One request per attached device across all USB clients. A reply never grants access by itself. */
internal class UsbPermissionRequests {
    data class Device(val path: String, val vendor: Int, val product: Int)
    private class Request(val device: Device, val token: String = UUID.randomUUID().toString(), var answered: Boolean = false)
    private val requests = mutableMapOf<String, Request>()

    /** Only a new, explicit user action may retry a denial without a detach. */
    @Synchronized fun access(
        device: Device,
        current: () -> Device?,
        granted: () -> Boolean,
        retryDenied: Boolean = false,
        send: ((String) -> Unit)?,
    ): UsbAccess {
        if (current() != device) {
            detached(device)
            return UsbAccess.MISSING
        }
        if (granted()) {
            requests.remove(device.path)
            return UsbAccess.GRANTED
        }
        val previous = requests[device.path]
        if (previous?.device == device) {
            if (!previous.answered) return UsbAccess.WAITING
            if (!retryDenied) return UsbAccess.DENIED
        }
        // A flash worker waiting on its original device must not start another dialog after detach.
        if (send == null) return UsbAccess.MISSING
        val request = Request(device)
        requests[device.path] = request
        return try {
            send(request.token)
            UsbAccess.WAITING
        } catch (e: Exception) {
            requests.remove(device.path, request)
            throw e
        }
    }

    @Synchronized fun answered(token: String) {
        requests.values.firstOrNull { it.token == token }?.answered = true
    }

    @Synchronized fun detached(device: Device) {
        if (requests[device.path]?.device == device) requests.remove(device.path)
    }
}

/** The application owns the permission dialog even when the service is being recreated. */
internal object UsbPermissions {
    fun message(state: UsbAccess, waiting: String): String = when (state) {
        UsbAccess.DENIED -> "Доступ к USB отклонён. Чтобы запросить его снова, отключите и подключите устройство"
        UsbAccess.ERROR -> "Не удалось запросить доступ к USB. Переподключите устройство"
        UsbAccess.MISSING -> "USB-устройство недоступно. Проверьте подключение кабеля"
        UsbAccess.WAITING -> waiting
        UsbAccess.GRANTED -> ""
    }

    private const val ACTION = "com.o2z.subidash.light.USB_PERMISSION"
    private const val TOKEN = "request"
    private val requests = UsbPermissionRequests()
    private var nextCode = 0

    private fun UsbDevice.key() = UsbPermissionRequests.Device(deviceName, vendorId, productId)

    fun register(app: Context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    ACTION -> intent.getStringExtra(TOKEN)?.let(requests::answered)
                    UsbManager.ACTION_USB_DEVICE_DETACHED ->
                        IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                            ?.let {
                                requests.detached(it.key())
                                InnovateLink.detached(it)
                            }
                }
            }
        }
        val filter = IntentFilter(ACTION).apply { addAction(UsbManager.ACTION_USB_DEVICE_DETACHED) }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun access(ctx: Context, usb: UsbManager, device: UsbDevice, retryDenied: Boolean = false, ask: Boolean = true): UsbAccess =
        try {
            requests.access(device.key(),
                current = { usb.deviceList[device.deviceName]?.key() },
                granted = { usb.hasPermission(device) },
                retryDenied = retryDenied,
                send = if (!ask) null else { token ->
                    // No mutable extras are needed. The next scan checks Android's actual permission.
                    val intent = Intent(ACTION).setPackage(ctx.packageName).putExtra(TOKEN, token)
                    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_CANCEL_CURRENT
                    val reply = PendingIntent.getBroadcast(ctx, ++nextCode, intent, flags)
                    usb.requestPermission(device, reply)
                },
            )
        } catch (_: Exception) {
            UsbAccess.ERROR
        }

    /** Blocking only on the existing flash worker threads. */
    fun await(ctx: Context, usb: UsbManager, device: UsbDevice, waitMs: Long) {
        var state = access(ctx, usb, device, retryDenied = true)
        val end = SystemClock.elapsedRealtime() + waitMs
        while (state == UsbAccess.WAITING && SystemClock.elapsedRealtime() < end) {
            Thread.sleep(200)
            state = access(ctx, usb, device, ask = false)
        }
        if (state != UsbAccess.GRANTED) throw IllegalStateException(
            "Нет доступа к USB-устройству. Нажмите «Прошить» ещё раз и в окне Android поставьте галочку «по умолчанию» и ОК")
    }
}

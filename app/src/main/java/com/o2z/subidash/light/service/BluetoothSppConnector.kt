package com.o2z.subidash.light.service

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.util.UUID

/** Opens the classic Bluetooth SPP socket; the caller retains ownership of a successful socket. */
internal object BluetoothSppConnector {
    private val sppUuid = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    /** Try secure RFCOMM first, then insecure RFCOMM; each failed socket is closed before the fallback. */
    suspend fun connect(device: BluetoothDevice): Result<BluetoothSocket> {
        suspend fun attempt(create: () -> BluetoothSocket): Result<BluetoothSocket> {
            return runSuspendCatching { connectCancellable(create = create, connect = { it.connect() }) }
        }

        val secure = attempt { device.createRfcommSocketToServiceRecord(sppUuid) }
        if (secure.isSuccess) return secure
        return attempt { device.createInsecureRfcommSocketToServiceRecord(sppUuid) }
    }
}

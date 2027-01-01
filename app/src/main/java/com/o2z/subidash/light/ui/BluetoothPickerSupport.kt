package com.o2z.subidash.light.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

internal data class PairedAdapters(
    val adapter: BluetoothAdapter,
    val enabled: Boolean,
    val devices: List<Pair<String, String>>,
)

// Permission can change between the check and any Bluetooth call, including a device name lookup.
internal inline fun <T> readBluetooth(granted: Boolean, read: () -> T): T? {
    if (!granted) return null
    return try {
        read()
    } catch (_: SecurityException) {
        null
    }
}

@ChecksSdkIntAtLeast(api = 31)
private fun usesNearbyDevices(sdk: Int) = sdk >= 31

// Listing paired devices needs no runtime location grant. Only a BLE search needs scan access.
internal fun bluetoothPermissions(scan: Boolean, sdk: Int = Build.VERSION.SDK_INT): Array<String> {
    return if (usesNearbyDevices(sdk)) {
        if (scan) arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        else arrayOf(Manifest.permission.BLUETOOTH_CONNECT)
    } else if (scan) arrayOf(Manifest.permission.ACCESS_FINE_LOCATION) else emptyArray()
}

@android.annotation.SuppressLint("MissingPermission")
@Composable
internal fun pairedAdapters(): PairedAdapters? {
    val ctx = LocalContext.current
    val bt = ctx.getSystemService(BluetoothManager::class.java)?.adapter
    if (bt == null) {
        T("На устройстве нет Bluetooth", 12.sp, C.Orange)
        return null
    }
    val permissions = remember { bluetoothPermissions(scan = false) }
    fun read(): PairedAdapters? = readBluetooth(
        permissions.all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    ) {
        val enabled = bt.isEnabled
        val devices = if (enabled) bt.bondedDevices.orEmpty().map { (it.name ?: it.address) to it.address } else emptyList()
        PairedAdapters(bt, enabled, devices)
    }

    var paired by remember(bt) { mutableStateOf(read()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { paired = read() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { paired = read() }
    val current = paired
    if (current == null && permissions.isNotEmpty()) {
        ActionButton("Разрешить Bluetooth", true) { ask.launch(permissions) }
    } else if (current?.enabled != true) {
        T("Bluetooth выключен", 12.sp, C.Orange)
    }
    return current?.takeIf { it.enabled }
}

package com.o2z.subidash.light.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Zap
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.tr
import kotlin.math.roundToInt

internal data class DeviceCharge(val percent: Int, val charging: Boolean) {
    companion object {
        fun read(present: Boolean, level: Int, scale: Int, status: Int): DeviceCharge? {
            if (!present || scale <= 0 || level !in 0..scale) return null
            return DeviceCharge((100.0 * level / scale).roundToInt(), status == BatteryManager.BATTERY_STATUS_CHARGING)
        }
    }
}

@Composable
private fun rememberCharge(): DeviceCharge? {
    val context = LocalContext.current
    var charge by remember(context) { mutableStateOf<DeviceCharge?>(null) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                charge = DeviceCharge.read(
                    intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false),
                    intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                    intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1),
                    intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN),
                )
            }
        }
        // Android delivers the current battery state to new receivers too.
        ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return charge
}

@Composable
internal fun HeaderClock(now: String) {
    val enabled by Repo.deviceCharge.collectAsStateWithLifecycle()
    val charge = if (enabled) rememberCharge() else null
    val car = LocalCar.current
    // Use the space below the clock even when no optional header readings fit.
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        T(now, car.label, weight = FontWeight.SemiBold, maxLines = 1)
        if (charge != null) {
            val color = if (charge.charging) C.Green else C.Sub
            Row(Modifier.widthIn(max = car.label.asDp() * 3.1f), verticalAlignment = Alignment.CenterVertically) {
                if (charge.charging) Icon(Lucide.Zap, tr("Зарядка"), tint = color, modifier = Modifier.size(car.secondary.asDp()))
                FitText("${charge.percent}%", car.secondary, Modifier.weight(1f, fill = false), color)
            }
        }
    }
}

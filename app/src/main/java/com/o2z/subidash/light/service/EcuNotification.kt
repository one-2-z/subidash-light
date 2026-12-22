package com.o2z.subidash.light.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import com.o2z.subidash.light.MainActivity
import com.o2z.subidash.light.R
import com.o2z.subidash.light.data.Repo

/** The foreground notification of [EcuService]. */
internal class EcuNotification(private val service: Service) {
    fun startInForeground() {
        val nm = service.getSystemService(NotificationManager::class.java)
        // Android 7.1 (some head units claim 13 and run 7.1 underneath) has no channels
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(EcuService.CHANNEL, "ЭБУ", NotificationManager.IMPORTANCE_LOW))
        val n = buildNotification("Подключение…")
        if (Build.VERSION.SDK_INT >= 29) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            if (service.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            }
            // Android 14+ refuses some types (e.g. microphone when started at boot): keep the USB part at least.
            try {
                service.startForeground(1, n, type)
            } catch (e: Exception) {
                runCatching { service.startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }
            }
        } else {
            service.startForeground(1, n)
        }
    }

    private var lastNotifMs = 0L
    fun refresh() {
        lastNotifMs = 0L
        update()
    }

    fun update() {
        val now = System.currentTimeMillis()
        if (now - lastNotifMs < 5000) return
        lastNotifMs = now
        val t = Repo.trip.value
        val text = if (Repo.adapterReleased.value) "Адаптер отпущен для другой программы"
        else t.instPer100?.let { com.o2z.subidash.light.data.DistanceUnits.consumptionText(it) } ?: "%.1f л/ч".format(t.instLh)
        service.getSystemService(NotificationManager::class.java).notify(1, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            service, 0, Intent(service, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("DEPRECATION")
        return (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(service, EcuService.CHANNEL) else Notification.Builder(service))
            .setContentTitle(service.getString(R.string.app_name))
            .setContentText(com.o2z.subidash.light.data.tr(text))
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pi)
            .setOngoing(true)
            .apply {
                // another diagnostic app (BTSSM…) wants the same adapter: let it go from here, and take it back
                if (!Repo.settings.demo) {
                    val (label, action) = if (Repo.adapterReleased.value) "Подключиться" to EcuService.ACTION_RECONNECT else "Отпустить адаптер" to EcuService.ACTION_RELEASE
                    addAction(Notification.Action.Builder(null, com.o2z.subidash.light.data.tr(label), PendingIntent.getService(
                        service, 2, Intent(service, EcuService::class.java).setAction(action),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )).build())
                }
            }
            .addAction(Notification.Action.Builder(null, com.o2z.subidash.light.data.I18n.pick("Выход", "Exit"), PendingIntent.getService(
                service, 1, Intent(service, EcuService::class.java).setAction(EcuService.ACTION_EXIT), PendingIntent.FLAG_IMMUTABLE
            )).build())
            .build()
    }
}

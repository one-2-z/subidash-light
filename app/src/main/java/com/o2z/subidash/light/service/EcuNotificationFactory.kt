package com.o2z.subidash.light.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.o2z.subidash.light.MainActivity
import com.o2z.subidash.light.R
import com.o2z.subidash.light.data.Repo

/** Builds the foreground notification; foreground-service lifecycle remains owned by [EcuService]. */
internal class EcuNotificationFactory(private val context: Context) {
    fun create(text: String): Notification {
        val openApp = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("DEPRECATION")
        return (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, EcuService.CHANNEL) else Notification.Builder(context))
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(com.o2z.subidash.light.data.tr(text))
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(openApp)
            .setOngoing(true)
            .apply {
                // Another diagnostic app (BTSSM…) may need the adapter; let it go and take it back here.
                if (!Repo.settings.demo) {
                    val (label, action) = if (Repo.adapterReleased.value) "Подключиться" to EcuService.ACTION_RECONNECT
                    else "Отпустить адаптер" to EcuService.ACTION_RELEASE
                    addAction(Notification.Action.Builder(null, com.o2z.subidash.light.data.tr(label), PendingIntent.getService(
                        context, 2, Intent(context, EcuService::class.java).setAction(action),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )).build())
                }
            }
            .addAction(Notification.Action.Builder(null, com.o2z.subidash.light.data.I18n.pick("Выход", "Exit"), PendingIntent.getService(
                context, 1, Intent(context, EcuService::class.java).setAction(EcuService.ACTION_EXIT), PendingIntent.FLAG_IMMUTABLE
            )).build())
            .build()
    }
}

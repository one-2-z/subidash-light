package com.o2z.subidash.light.flash

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.o2z.subidash.light.MainActivity
import com.o2z.subidash.light.SubiDashApplication
import com.o2z.subidash.light.data.tr

/** A non-sticky foreground service. Only an in-process request made on screen can be consumed. */
class ProgrammingService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = (application as SubiDashApplication).programming
        val ticket = intent?.getLongExtra("ticket", -1L) ?: -1L
        try {
            val channel = "ecu-programming"
            val title = tr("Чтение и запись ЭБУ")
            getSystemService(NotificationManager::class.java)!!.createNotificationChannel(
                NotificationChannel(channel, title, NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(this, 482, Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
            val notification = Notification.Builder(this, channel).setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(title).setContentText(tr("Не отключайте питание и USB."))
                .setContentIntent(open).setOngoing(true).build()
            if (Build.VERSION.SDK_INT >= 29)
                startForeground(482, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            else startForeground(482, notification)
            if (!controller.accept(ticket) { stopSelf(startId) }) stopSelf(startId)
        } catch (_: Exception) {
            controller.refused(ticket)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }
}

package com.o2z.subidash.light.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.SsmTrace

/**
 * Autostart: a real boot, a "quick boot", or ACC on after the FYT/Teyes head unit slept (those units mostly
 * sleep instead of shutting down, so BOOT_COMPLETED alone is not enough). Which ACC broadcast a given firmware
 * sends varies, so several known ones are listed in the manifest.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        com.o2z.subidash.light.RunTrail.note("boot receiver: ${intent.action}")
        SsmTrace.log("boot receiver: ${intent.action}", keep = true)
        Repo.init(context)
        val s = Repo.settings
        // after an update the service was running before: it comes back whatever the autostart says
        val updated = intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        // Android 12+ refuses a foreground service started from the background (ACC_ON is no boot broadcast): logged, the
        // app's own start or the activity brings it up then
        if (updated || s.autostartService || s.autostartApp) {
            runCatching { EcuService.start(context) }.onFailure { SsmTrace.log("boot receiver: service start refused: $it", keep = true) }
        }
        // allowed from the background only with "display over other apps" (Android 10+)
        if (!updated) WakeWatch.openApp(context)
    }
}

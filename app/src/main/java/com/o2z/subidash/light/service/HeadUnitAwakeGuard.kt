package com.o2z.subidash.light.service

import android.content.Context
import android.os.PowerManager
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.Repo
import kotlinx.coroutines.delay

/** Watches for a head unit that stays awake for a long time after the ECU has gone silent. */
internal class HeadUnitAwakeGuard(
    context: Context,
    private val serviceActive: () -> Boolean,
) {
    private val powerManager = context.getSystemService(PowerManager::class.java)

    suspend fun run() {
        var ranMs = 0L
        var silentSince = 0L
        var said = 0
        var lastTick = android.os.SystemClock.elapsedRealtime()
        while (serviceActive()) {
            delay(30_000)
            // Awake time only: a unit that slept after the drive did the right thing.
            val now = android.os.SystemClock.uptimeMillis()
            val tick = android.os.SystemClock.elapsedRealtime()
            val slept = tick - lastTick > 5 * 60_000L
            lastTick = tick
            if (slept) { ranMs = 0L; silentSince = 0L; said = 0; continue }
            if (Repo.settings.demo) { ranMs = 0L; silentSince = 0L; said = 0; continue }
            if (Repo.link.value == LinkState.CONNECTED) {
                if ((Repo.live.value.rpm ?: 0) > 400) ranMs = now
                silentSince = 0L
                said = 0
                continue
            }
            if (ranMs == 0L || Repo.settings.demo || !Repo.settings.feature("battAlert")) continue
            if (silentSince == 0L) silentSince = now
            val off = (now - silentSince) / 60_000L
            if (powerManager?.isInteractive != true) continue
            if ((said == 0 && off >= 10) || (said == 1 && off >= 60)) {
                said++
                Alerts.raise(
                    "headUnitOn",
                    "Связи с ЭБУ нет уже $off мин, а магнитола работает. Если зажигание выключено, она разряжает аккумулятор: " +
                        "за ночь он может сесть так, что машина не заведётся. Проверьте, что провод ACC отключается вместе с ключом",
                    Alerts.Level.WARN,
                    30 * 60_000L,
                )
            }
        }
    }
}

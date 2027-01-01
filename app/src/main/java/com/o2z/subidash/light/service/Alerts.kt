package com.o2z.subidash.light.service

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.core.content.edit
import com.o2z.subidash.light.data.Repo
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Warnings for the driver (IAM drop, overheating, cold engine revved, maintenance due…): a banner on every screen
 * and a short beep. Each warning has an id and
 * is repeated no more often than its cooldown.
 */
object Alerts {
    enum class Level { INFO, WARN, DANGER }

    data class Alert(
        val id: String, val text: String, val level: Level, val timeMs: Long,
        val snapshot: AlertSnapshot? = null,
    )

    /** The banner shown now, null = none. */
    val current = MutableStateFlow<Alert?>(null)
    /** Recent warnings, newest first, for the «Мониторинг» screen. */
    val history = MutableStateFlow<List<Alert>>(emptyList())

    private val cooldown = AlertCooldown()
    private var prefs: android.content.SharedPreferences? = null

    @Synchronized
    fun init(ctx: Context) {
        if (prefs == null) {
            // the list survives a restart, so a warning seen while driving can be read later
            val p = ctx.applicationContext.getSharedPreferences("alerts", Context.MODE_PRIVATE).also { prefs = it }
            val saved = AlertHistory.decode(p.getString("history", null).orEmpty())
            history.value = (history.value + saved).take(AlertHistory.LIMIT)
            save()
        }
    }

    internal fun policy() = with(Repo.settings) { AlertPolicy(disabledAlertChannels, alertBeep, demo) }

    /**
     * Shows [text] (and beeps) unless the same [id] was raised less than [cooldownMs] ago; a more serious [level]
     * than last time gets through all the same (a warning must not hold back the danger that follows it).
     */
    @Synchronized
    fun raise(
        id: String, text: String, level: Level = Level.WARN, cooldownMs: Long = 10 * 60_000L,
        speak: Boolean = true, banner: Boolean = true, input: RuleInput? = null,
        extra: Map<AlertSnapshot.Field, Float> = emptyMap(),
    ) {
        val elapsed = android.os.SystemClock.elapsedRealtime()
        if (!cooldown.accept(id, level, elapsed, cooldownMs)) return
        val now = System.currentTimeMillis()
        val delivery = policy().delivery(id, level, current.value?.level, banner, speak)
        val tcu = if (input != null) input.t else Repo.tcu.value
        val snapshot = AlertSnapshot.capture(elapsed, delivery.banner, delivery.sound,
            input?.e ?: Repo.live.value, tcu, input, extra)
        val a = Alert(id, text, level, now, snapshot)
        if (delivery.banner) current.value = a
        history.value = (listOf(a) + history.value).take(AlertHistory.LIMIT)
        save()
        if (delivery.sound) beep()
    }

    /** A short beep; the tone generator (a native audio session) is released when it has sounded. */
    fun beep(volume: Int = 80, ms: Int = 300) {
        runCatching {
            val g = ToneGenerator(AudioManager.STREAM_NOTIFICATION, volume)
            g.startTone(ToneGenerator.TONE_PROP_BEEP2, ms)
            main.postDelayed({ runCatching { g.release() } }, ms + 100L)
        }
    }

    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    private fun save() {
        val p = prefs ?: return
        p.edit { putString("history", AlertHistory.encode(history.value)) }
    }

    /** The banner goes away when the condition is over (e.g. the turbo has cooled down). */
    fun clear(id: String) {
        current.value?.takeIf { it.id == id }?.let(::dismiss)
    }

    fun dismiss(alert: Alert) {
        current.compareAndSet(alert, null)
    }
}

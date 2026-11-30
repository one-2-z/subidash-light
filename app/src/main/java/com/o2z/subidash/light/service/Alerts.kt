package com.o2z.subidash.light.service

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import com.o2z.subidash.light.data.Repo
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Warnings for the driver (IAM drop, overheating, cold engine revved, maintenance due…): a banner on every screen
 * and a short beep. Each warning has an id and
 * is repeated no more often than its cooldown.
 */
object Alerts {
    enum class Level { INFO, WARN, DANGER }

    data class Alert(val id: String, val text: String, val level: Level, val timeMs: Long)

    /** The banner shown now (the latest one), null = none. */
    val current = MutableStateFlow<Alert?>(null)
    /** Recent warnings, newest first, for the «Мониторинг» screen. */
    val history = MutableStateFlow<List<Alert>>(emptyList())

    private val lastShown = HashMap<String, Long>()
    private val lastLevel = HashMap<String, Level>()
    private var prefs: android.content.SharedPreferences? = null

    fun init(ctx: Context) {
        if (prefs == null) {
            // the list survives a restart, so a warning seen while driving can be read later
            val p = ctx.applicationContext.getSharedPreferences("alerts", Context.MODE_PRIVATE).also { prefs = it }
            val saved = runCatching {
                val a = org.json.JSONArray(p.getString("history", "[]"))
                (0 until a.length()).map { i ->
                    val o = a.getJSONObject(i)
                    Alert(o.getString("id"), o.getString("text"), Level.valueOf(o.getString("level")), o.getLong("time"))
                }
            }.getOrDefault(emptyList())
            history.value = (history.value + saved).take(50)
            save()
        }
    }

    /**
     * Shows [text] (and beeps) unless the same [id] was raised less than [cooldownMs] ago; a more serious [level]
     * than last time gets through all the same (a warning must not hold back the danger that follows it).
     */
    fun raise(id: String, text: String, level: Level = Level.WARN, cooldownMs: Long = 10 * 60_000L, speak: Boolean = true, banner: Boolean = true) {
        val now = System.currentTimeMillis()
        synchronized(lastShown) {
            val last = lastShown[id]
            val worse = lastLevel[id]?.let { level > it } ?: false
            if (last != null && now - last < cooldownMs && !worse) return
            lastShown[id] = now
            lastLevel[id] = level
        }
        val a = Alert(id, text, level, now)
        if (banner) current.value = a
        history.value = (listOf(a) + history.value).take(50)
        save()
        // [speak]: the warning may sound; INFO is only shown
        if (!speak || !Repo.settings.alertBeep || Repo.settings.demo || level == Level.INFO) return
        beep()
    }

    /** A short beep; the tone generator (a native audio session) is released when it has sounded. */
    fun beep(volume: Int = 80, ms: Int = 300) {
        runCatching {
            val g = ToneGenerator(AudioManager.STREAM_NOTIFICATION, volume)
            g.startTone(ToneGenerator.TONE_PROP_BEEP2, ms)
            main.postDelayed({ runCatching { g.release() } }, ms + 100L)
        }
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun save() {
        val p = prefs ?: return
        val a = org.json.JSONArray()
        history.value.forEach {
            a.put(org.json.JSONObject().put("id", it.id).put("text", it.text).put("level", it.level.name).put("time", it.timeMs))
        }
        p.edit().putString("history", a.toString()).apply()
    }

    /** The banner goes away when the condition is over (e.g. the turbo has cooled down). */
    fun clear(id: String) {
        if (current.value?.id == id) current.value = null
    }

    fun dismiss() {
        current.value = null
    }
}

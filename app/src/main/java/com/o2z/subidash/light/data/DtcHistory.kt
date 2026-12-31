package com.o2z.subidash.light.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.WeakHashMap

/** A check can only resolve codes from its own unit and status bank. */
internal enum class DtcKind(val tcu: Boolean, val source: String, val bank: DtcBank) {
    ECU_CURRENT(false, "SSM", DtcBank.CURRENT),
    ECU_MEMORY(false, "SSM", DtcBank.STORED),
    TCU_CURRENT(true, "SSM", DtcBank.CURRENT),
    TCU_MEMORY(true, "SSM", DtcBank.STORED),
    OBD_STORED(false, "OBD-II", DtcBank.STORED),
    OBD_PENDING(false, "OBD-II", DtcBank.PENDING),
}

internal enum class DtcBank { CURRENT, STORED, PENDING }

/** [checked] is the SSM table actually covered by valid bytes. Null means a complete OBD mode response. */
internal data class DtcCheck(val kind: DtcKind, val codes: Set<String>, val checked: Set<String>? = null)

internal data class DtcEvent(val kind: DtcKind, val code: String, val first: Long, val last: Long, val gone: Long? = null)

internal data class DtcLog(
    val events: List<DtcEvent> = emptyList(),
    private val latest: Map<DtcKind, Long> = emptyMap(),
) {
    fun update(check: DtcCheck, now: Long): DtcLog {
        val kind = check.kind
        if (now < (latest[kind] ?: 0L)) return this
        val newCodes = check.codes.toMutableSet()
        val next = events.map { event ->
            when {
                event.kind != kind || event.gone != null -> event
                newCodes.remove(event.code) -> event.copy(last = now)
                check.checked != null && event.code !in check.checked -> event
                else -> event.copy(gone = now)
            }
        } + newCodes.map { DtcEvent(kind, it, now, now) }
        val keep = next.filter { it.gone == null } + next.filter { it.gone != null }.sortedByDescending { it.gone }.take(200)
        return DtcLog(keep, latest + (kind to now))
    }

    fun encode(): String {
        val times = JSONObject()
        latest.forEach { (kind, ms) -> times.put(kind.name, ms) }
        val rows = JSONArray()
        for (e in events) rows.put(JSONArray().put(e.kind.name).put(e.code).put(e.first).put(e.last).put(e.gone ?: 0L))
        return JSONObject().put("latest", times).put("events", rows).toString()
    }

    companion object {
        fun decode(text: String?): DtcLog {
            if (text.isNullOrEmpty()) return DtcLog()
            return runCatching {
                val root = JSONObject(text)
                val times = root.getJSONObject("latest")
                val latest = DtcKind.entries.filter { times.has(it.name) }.associateWith { times.getLong(it.name) }
                val rows = root.getJSONArray("events")
                DtcLog(List(rows.length()) { i ->
                    val r = rows.getJSONArray(i)
                    DtcEvent(DtcKind.valueOf(r.getString(0)), r.getString(1), r.getLong(2), r.getLong(3), r.getLong(4).takeIf { it > 0 })
                }, latest)
            }.getOrDefault(DtcLog())
        }
    }
}

/** One private log per VIN. ROM IDs are shared by different cars, so without a VIN retain only this connection. */
internal object DtcHistory {
    private val sessions = WeakHashMap<Any, DtcLog>()
    val revision = MutableStateFlow(0L)

    fun carKey(vin: String): String? {
        val id = Brands.normalize(vin)?.takeUnless { v -> v.all { it == v.first() } } ?: return null
        return MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("dtc_history", Context.MODE_PRIVATE)

    @Synchronized
    fun read(ctx: Context, vin: String, session: Any?): DtcLog {
        val key = carKey(vin) ?: return sessions[session] ?: DtcLog()
        return DtcLog.decode(prefs(ctx).getString(key, null))
    }

    /** Call on the I/O dispatcher only after checking that the reader still owns the connection. */
    @Synchronized
    fun record(ctx: Context, vin: String, session: Any, checks: List<DtcCheck>, now: Long) {
        if (checks.isEmpty() || Repo.demoOn.value || Repo.linkDemo.value || Repo.vin.value != vin) return
        val old = read(ctx, vin, session)
        val next = checks.fold(old) { log, check -> log.update(check, now) }
        if (next == old || next.events.isEmpty() && old.events.isEmpty()) return
        val key = carKey(vin)
        if (key == null) sessions[session] = next
        else prefs(ctx).edit { putString(key, next.encode()) }
        revision.value++
    }
}

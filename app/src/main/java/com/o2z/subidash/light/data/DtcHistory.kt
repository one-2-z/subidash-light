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

internal data class DtcEvent(
    val kind: DtcKind, val code: String, val first: Long, val last: Long, val gone: Long? = null,
    val clean: Long? = null, val cleanKm: Double? = null, val firstKm: Double? = null,
    val lastKm: Double? = null, val goneKm: Double? = null,
)

internal data class DtcScanTime(val at: Long, val km: Double?)

private fun Double?.validKm() = this?.takeIf { it.isFinite() && it >= 0.0 }
private fun JSONArray.km(index: Int) = optDouble(index, Double.NaN).validKm()

internal data class DtcLog(
    val events: List<DtcEvent> = emptyList(),
    private val latest: Map<DtcKind, Long> = emptyMap(),
    // A complete OBD response covers the whole bank. SSM proves absence only for the bytes it read.
    private val complete: Map<DtcKind, DtcScanTime> = emptyMap(),
    private val absent: Map<DtcKind, Map<String, DtcScanTime>> = emptyMap(),
) {
    fun update(check: DtcCheck, now: Long, odometerKm: Double? = null): DtcLog {
        val kind = check.kind
        if (now <= (latest[kind] ?: 0L) || (check.codes.isEmpty() && check.checked?.isEmpty() == true)) return this
        val km = odometerKm.validKm()
        val stamp = DtcScanTime(now, km)
        val newCodes = check.codes.toMutableSet()
        val next = events.map { event ->
            when {
                event.kind != kind || event.gone != null -> event
                newCodes.remove(event.code) -> event.copy(last = now, lastKm = km)
                check.checked != null && event.code !in check.checked -> event
                else -> event.copy(gone = now, goneKm = km)
            }
        } + newCodes.map { code ->
            val clean = absent[kind]?.get(code) ?: complete[kind]
            DtcEvent(kind, code, now, now, clean = clean?.at, cleanKm = clean?.km, firstKm = km, lastKm = km)
        }
        val keep = next.filter { it.gone == null } + next.filter { it.gone != null }.sortedByDescending { it.gone }.take(200)
        val times = latest + (kind to now)
        if (check.checked == null) return DtcLog(keep, times, complete + (kind to stamp), absent - kind)
        val negatives = absent[kind].orEmpty().toMutableMap()
        for (code in check.checked) if (code !in check.codes) negatives[code] = stamp
        for (code in check.codes) negatives.remove(code)
        val history = if (negatives.isEmpty()) absent - kind else absent + (kind to negatives)
        return DtcLog(keep, times, complete, history)
    }

    fun encode(): String {
        val times = JSONObject()
        latest.forEach { (kind, ms) -> times.put(kind.name, ms) }
        val rows = JSONArray()
        for (e in events) rows.put(JSONArray().put(e.kind.name).put(e.code).put(e.first).put(e.last)
            .put(e.gone ?: 0L).put(e.clean ?: 0L).put(e.cleanKm).put(e.firstKm).put(e.lastKm).put(e.goneKm))
        val scans = JSONArray()
        // Hundreds of SSM codes usually share a timestamp. Store their coverage once per scan.
        fun add(kind: DtcKind, stamp: DtcScanTime, codes: List<String>?) {
            val row = JSONArray().put(kind.name).put(stamp.at).put(stamp.km)
            if (codes != null) row.put(JSONArray(codes))
            scans.put(row)
        }
        complete.forEach { (kind, stamp) -> add(kind, stamp, null) }
        absent.forEach { (kind, byCode) ->
            byCode.entries.groupBy({ it.value }, { it.key }).forEach { (stamp, codes) -> add(kind, stamp, codes) }
        }
        return JSONObject().put("latest", times).put("events", rows).put("scans", scans).toString()
    }

    companion object {
        fun decode(text: String?): DtcLog {
            if (text.isNullOrEmpty()) return DtcLog()
            return runCatching {
                val root = JSONObject(text)
                val times = root.getJSONObject("latest")
                val latest = DtcKind.entries.filter { times.has(it.name) }.associateWith { times.getLong(it.name) }
                val rows = root.getJSONArray("events")
                val events = (0 until rows.length()).mapNotNull { i ->
                    runCatching {
                        val r = rows.getJSONArray(i)
                        val first = r.getLong(2)
                        val clean = r.optLong(5).takeIf { it in 1 until first }
                        DtcEvent(DtcKind.valueOf(r.getString(0)), r.getString(1), first, r.getLong(3),
                            r.getLong(4).takeIf { it > 0 }, clean, r.km(6).takeIf { clean != null },
                            r.km(7), r.km(8), r.km(9))
                    }.getOrNull()
                }
                // Old "latest" contains no coverage. Never infer a negative result from it.
                val complete = mutableMapOf<DtcKind, DtcScanTime>()
                val absent = mutableMapOf<DtcKind, MutableMap<String, DtcScanTime>>()
                val scans = root.optJSONArray("scans") ?: JSONArray()
                for (i in 0 until scans.length()) {
                    val r = scans.optJSONArray(i) ?: continue
                    val kind = DtcKind.entries.find { it.name == r.optString(0) } ?: continue
                    val time = r.optLong(1).takeIf { it in 1L..(latest[kind] ?: 0L) } ?: continue
                    val stamp = DtcScanTime(time, r.km(2))
                    if (r.length() == 3) complete[kind] = stamp
                    else {
                        val codes = r.optJSONArray(3) ?: continue
                        val map = absent.getOrPut(kind) { mutableMapOf() }
                        for (j in 0 until codes.length()) map[codes.getString(j)] = stamp
                    }
                }
                DtcLog(events, latest, complete, absent)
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
    fun record(ctx: Context, vin: String, session: Any, checks: List<DtcCheck>, now: Long, odometerKm: Double? = null) {
        if (checks.isEmpty() || Repo.demoOn.value || Repo.linkDemo.value || Repo.vin.value != vin) return
        val old = read(ctx, vin, session)
        val next = checks.fold(old) { log, check -> log.update(check, now, odometerKm) }
        if (next == old) return
        val key = carKey(vin)
        if (key == null) sessions[session] = next
        else prefs(ctx).edit { putString(key, next.encode()) }
        revision.value++
    }
}

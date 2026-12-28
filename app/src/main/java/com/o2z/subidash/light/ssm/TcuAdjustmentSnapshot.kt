package com.o2z.subidash.light.ssm

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** A durable, opt-in recovery point for one TCU's pre-clear Adjustments. */
data class TcuAdjustmentSnapshot(
    val ssmId: String,
    val romId: String,
    val savedAtMs: Long,
    /** Full ordered address list used by the current TCU definition. */
    val addresses: List<Int>,
    /** One decoded raw value per adjustment (16-bit values remain a single value). */
    val values: List<Int>,
    /** Set durably before the first restore write; after this, factory-discard is unsafe because writes may be partial. */
    val restoreAttempted: Boolean = false,
) {
    fun valid(): Boolean =
        ssmId.matches(HEX_ID) && romId.matches(HEX_ID) && savedAtMs > 0 &&
            addresses.isNotEmpty() && addresses.size <= MAX_ADDRESSES &&
            addresses.all { it in 0..0xFFFFFF } && addresses.distinct().size == addresses.size &&
            values.isNotEmpty() && values.size <= MAX_ADDRESSES && values.all { it in 0..0xFFFF }

    fun matches(init: EcuInit): Boolean = valid() &&
        ssmId.equals(init.ssmId, ignoreCase = true) && romId.equals(init.romId, ignoreCase = true)

    /** Exact ordered address equality prevents a definition change from shifting values onto other settings. */
    fun matchesAdjustments(adj: List<TcuReset.Adjustment>): Boolean =
        valid() && addresses == TcuReset.addresses(adj).toList() && values.size == adj.size &&
            values.indices.all { adj[it].inRange(values[it]) } && TcuReset.offerRestore(adj, values.toIntArray())

    fun encode(): String {
        require(valid()) { "Invalid TCU adjustment snapshot" }
        return JSONObject().apply {
            put("version", VERSION)
            put("ssmId", ssmId.uppercase())
            put("romId", romId.uppercase())
            put("savedAtMs", savedAtMs)
            put("addresses", JSONArray(addresses))
            put("values", JSONArray(values))
            put("restoreAttempted", restoreAttempted)
        }.toString()
    }

    companion object {
        private const val VERSION = 1
        private const val MAX_ADDRESSES = 64
        private val HEX_ID = Regex("[0-9A-Fa-f]{4,32}")

        fun create(init: EcuInit, adj: List<TcuReset.Adjustment>, values: IntArray, nowMs: Long): TcuAdjustmentSnapshot? {
            if (adj.isEmpty() || values.size != adj.size || nowMs <= 0) return null
            val snapshot = TcuAdjustmentSnapshot(
                ssmId = init.ssmId,
                romId = init.romId,
                savedAtMs = nowMs,
                addresses = TcuReset.addresses(adj).toList(),
                values = values.toList(),
            )
            return snapshot.takeIf { it.valid() && it.matchesAdjustments(adj) }
        }

        fun decode(encoded: String?): TcuAdjustmentSnapshot? {
            return try {
                if (encoded.isNullOrBlank()) return null
                val json = JSONObject(encoded)
                if (json.getInt("version") != VERSION) return null
                fun intList(name: String): List<Int> {
                    val array = json.getJSONArray(name)
                    if (array.length() > MAX_ADDRESSES) return emptyList()
                    return List(array.length()) { array.getInt(it) }
                }
                TcuAdjustmentSnapshot(
                    ssmId = json.getString("ssmId"),
                    romId = json.getString("romId"),
                    savedAtMs = json.getLong("savedAtMs"),
                    addresses = intList("addresses"),
                    values = intList("values"),
                    restoreAttempted = json.optBoolean("restoreAttempted", false),
                ).takeIf { it.valid() }
            } catch (_: Exception) {
                null
            }
        }
    }
}

/** SharedPreferences commit is deliberately synchronous: the destructive TCU write must not outrun the backup. */
class TcuAdjustmentSnapshotStore(private val prefs: SharedPreferences) {
    fun load(): TcuAdjustmentSnapshot? = TcuAdjustmentSnapshot.decode(prefs.getString(KEY, null))

    fun hasStoredValue(): Boolean = prefs.contains(KEY)

    fun isCorrupt(): Boolean = prefs.contains(KEY) && load() == null

    /** Only an unreadable/unsupported record may be discarded without reconnecting its owning TCU. */
    fun deleteCorrupt(): Boolean = try {
        if (!prefs.contains(KEY) || load() != null) false
        else prefs.edit().remove(KEY).commit()
    } catch (_: Exception) {
        false
    }

    fun save(snapshot: TcuAdjustmentSnapshot): Boolean = try {
        val encoded = snapshot.encode()
        prefs.edit().putString(KEY, encoded).commit()
    } catch (_: Exception) {
        false
    }

    /** Persist the partial-write guard before a restore starts; idempotent across retries. */
    fun markRestoreAttempted(snapshot: TcuAdjustmentSnapshot): Boolean {
        return try {
            val current = load() ?: return false
            if (current.copy(restoreAttempted = false) != snapshot.copy(restoreAttempted = false)) false
            else if (current.restoreAttempted) true
            else prefs.edit().putString(KEY, current.copy(restoreAttempted = true).encode()).commit()
        } catch (_: Exception) {
            false
        }
    }

    fun delete(): Boolean = try {
        prefs.edit().remove(KEY).commit()
    } catch (_: Exception) {
        false
    }

    companion object {
        private const val KEY = "pending_adjustments_v1"
        fun from(context: Context) = TcuAdjustmentSnapshotStore(
            context.applicationContext.getSharedPreferences("tcu_adjustment_recovery", Context.MODE_PRIVATE),
        )
    }
}

package com.o2z.subidash.light.data

import com.o2z.subidash.light.ssm.RrParam
import java.util.concurrent.ConcurrentHashMap

/** Monotonic read times for RomRaider values. A value is refreshed only when all of its source bytes were read. */
object RrValueAge {
    private data class ReadAt(val ms: Long, val limitMs: Long)
    private val reads = ConcurrentHashMap<String, ReadAt>()

    fun note(
        params: Collection<RrParam>,
        nowMs: Long = monotonicMs(),
        expectedAgeMs: Long = DEFAULT_VALUE_OLD_MS,
    ) {
        params.forEach { p ->
            val limit = if (p.units == "°C") maxOf(TEMPERATURE_OLD_MS, expectedAgeMs) else expectedAgeMs
            reads[p.id] = ReadAt(nowMs, limit)
        }
    }

    fun clear(ids: Collection<String>) { ids.forEach(reads::remove) }
    fun clear() = reads.clear()

    fun ageMs(id: String, nowMs: Long = monotonicMs()): Long? = reads[id]?.let { (nowMs - it.ms).coerceAtLeast(0L) }

    fun isFresh(id: String, nowMs: Long = monotonicMs()): Boolean {
        val read = reads[id] ?: return true // CAN/OBD/other sources keep their own freshness rules.
        return nowMs >= read.ms && nowMs - read.ms <= read.limitMs
    }

    fun fresh(values: Map<String, Double>, nowMs: Long = monotonicMs()): Map<String, Double> =
        values.filterKeys { isFresh(it, nowMs) }

    private fun monotonicMs() = android.os.SystemClock.elapsedRealtime()

    const val DEFAULT_VALUE_OLD_MS = 10_000L
    private const val TEMPERATURE_OLD_MS = 30_000L
}

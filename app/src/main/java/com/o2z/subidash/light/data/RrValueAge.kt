package com.o2z.subidash.light.data

import com.o2z.subidash.light.ssm.RrParam

/** Monotonic read times for RomRaider values. A value is refreshed only when all of its source bytes were read. */
object RrValueAge {
    data class Timing(val ageMs: Long, val hz: Double?, val stale: Boolean)

    // Keep the last 16 completed intervals. There is no rate until two distinct replies.
    private class ReadAt(val target: Int) {
        private val times = LongArray(17)
        private var cursor = 0
        private var count = 0
        var ms = 0L
        var limitMs = 0L

        fun add(now: Long, limit: Long) {
            if (now < ms || now - ms > limitMs) count = 0
            if (count == 0 || now != ms) {
                times[cursor] = now
                cursor = (cursor + 1) % times.size
                count = minOf(times.size, count + 1)
            }
            ms = now
            limitMs = limit
        }

        fun timing(now: Long): Timing {
            val age = (now - ms).coerceAtLeast(0L)
            val stale = now < ms || age > limitMs
            val hz = if (stale || count < 2) null else {
                val first = times[(cursor - count + times.size) % times.size]
                (count - 1) * 1000.0 / (ms - first)
            }
            return Timing(age, hz, stale)
        }
    }
    private val reads = HashMap<String, ReadAt>()

    @Synchronized fun note(
        params: Collection<RrParam>,
        nowMs: Long = monotonicMs(),
        expectedAgeMs: Long = DEFAULT_VALUE_OLD_MS,
    ) {
        params.forEach { p ->
            // The bundled definitions use "C" (e.g. P122), imported definitions can use "°C".
            val celsius = p.units.equals("C", ignoreCase = true) || p.units.equals("°C", ignoreCase = true)
            val limit = if (celsius) maxOf(TEMPERATURE_OLD_MS, expectedAgeMs) else expectedAgeMs
            val read = reads[p.id]?.takeIf { it.target == p.target }
                ?: ReadAt(p.target).also { reads[p.id] = it }
            read.add(nowMs, limit)
        }
    }

    @Synchronized fun timing(p: RrParam, nowMs: Long = monotonicMs()): Timing? =
        reads[p.id]?.takeIf { it.target == p.target }?.timing(nowMs)

    @Synchronized fun clear(ids: Collection<String>) { ids.forEach(reads::remove) }
    @Synchronized fun clear() = reads.clear()

    @Synchronized fun ageMs(id: String, nowMs: Long = monotonicMs()): Long? = reads[id]?.let { (nowMs - it.ms).coerceAtLeast(0L) }

    @Synchronized fun isFresh(id: String, nowMs: Long = monotonicMs()): Boolean {
        val read = reads[id] ?: return true // CAN/OBD/other sources keep their own freshness rules.
        return nowMs >= read.ms && nowMs - read.ms <= read.limitMs
    }

    fun fresh(values: Map<String, Double>, nowMs: Long = monotonicMs()): Map<String, Double> =
        values.filterKeys { isFresh(it, nowMs) }

    private fun monotonicMs() = android.os.SystemClock.elapsedRealtime()

    const val DEFAULT_VALUE_OLD_MS = 10_000L
    private const val TEMPERATURE_OLD_MS = 30_000L
}

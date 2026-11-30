package com.o2z.subidash.light.service

/**
 * How late a sample's value reaches the screen, for the log the owner of a car can send: every sample of a window is
 * counted, and one line at its end gives the percentiles. Nothing here changes what the samples do.
 * [publish]: from the reading (or the stream frame's taking) to the value going out; [queue]: from the stream frame's
 * arrival to it being taken (-1 for a plain read); [read]: the ECU's answer time (-1 for a stream).
 */
class AgeLog(private val windowMs: Long = 60_000L, private val out: (String) -> Unit) {
    private val publish = IntArray(CAP)
    private val queue = IntArray(CAP)
    private val answer = IntArray(CAP)
    private var n = 0
    private var windowStart = -1L

    @Synchronized
    fun add(nowMs: Long, publishMs: Long, queueMs: Long, readMs: Long) {
        if (windowStart < 0L) windowStart = nowMs
        if (n < CAP) {
            publish[n] = publishMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            queue[n] = queueMs.coerceIn(-1L, Int.MAX_VALUE.toLong()).toInt()
            answer[n] = readMs.coerceIn(-1L, Int.MAX_VALUE.toLong()).toInt()
            n++
        }
        if (nowMs - windowStart >= windowMs) {
            out("ecu age: $n samples in ${(nowMs - windowStart) / 1000} s; reading to screen ${stat(publish)}; " +
                "stream wait ${stat(queue)}; ECU answer ${stat(answer)}")
            n = 0
            windowStart = nowMs
        }
    }

    private fun stat(a: IntArray): String {
        val v = a.copyOf(n).filter { it >= 0 }.sorted()
        if (v.isEmpty()) return "—"
        fun at(q: Double) = v[((v.size - 1) * q).toInt()]
        return "p50 ${at(0.5)}, p95 ${at(0.95)}, max ${v.last()} ms"
    }

    private companion object {
        const val CAP = 2048
    }
}

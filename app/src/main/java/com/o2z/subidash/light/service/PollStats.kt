package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * One SSM session, elapsed-realtime timestamps. [discard] and [diagnosticPause] may run off the polling loop.
 * A rate counts fresh decoded values per second of observation, including time without answers.
 * Keep the previous reading across minute boundaries, but never across a change of read plan.
 */
internal class PollStats(private val out: (String) -> Unit) {
    enum class Mode { STREAM, PLAIN, ROTATING }

    private class Series(val name: String) {
        private val gaps = IntArray(2048)
        private var last = -1L
        private var intervals = 0
        var samples = 0
            private set
        var overFiveSeconds = 0
            private set

        fun add(now: Long) {
            if (last >= 0) {
                val ms = (now - last).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
                gaps[intervals++ % gaps.size] = ms
                if (ms > 5000) overFiveSeconds++
            }
            last = now
            samples++
        }

        fun summary(duration: Long): String {
            val hz = if (duration == 0L) "-" else String.format(Locale.ROOT, "%.2f", samples * 1000.0 / duration)
            val p95 = if (intervals == 0) "-" else {
                val n = minOf(intervals, gaps.size)
                // Nearest rank. A tilde marks a percentile over only the most recent intervals.
                val ms = gaps.copyOf(n).apply { sort() }[(95 * n - 1) / 100]
                if (intervals > n) "~$ms" else ms.toString()
            }
            return "$name=$samples/$hz/$p95"
        }

        fun reset(newPlan: Boolean) {
            if (newPlan) last = -1L
            intervals = 0
            samples = 0
            overFiveSeconds = 0
        }
    }

    private val rpm = Series("rpm")
    private val speed = Series("speed")
    private val throttle = Series("throttle")
    private val pedal = Series("pedal")
    private val maf = Series("maf")
    private val boost = Series("boost")
    private val knock = Series("p23")
    private val coolant = Series("coolant")
    private val atf = Series("atf")
    private val all = arrayOf(rpm, speed, throttle, pedal, maf, boost, knock, coolant, atf)
    private var mode: Mode? = null
    private var read = intArrayOf()
    private var watch = intArrayOf()
    private var start = 0L
    private var frames = 0
    private var missing = 0
    private var timeouts = 0
    private var refusals = 0
    private var started = false
    private var restarts = 0
    private val discarded = AtomicInteger()

    // These transitions span windows and plan changes, but never a new SSM connection.
    private enum class Link { WAITING, LIVE, LOST }
    private var link = Link.WAITING
    private var drops = 0
    private var pauses = 0
    private var recovered = 0
    private val diagnostic = AtomicBoolean()

    /** One pause for adjacent diagnostic operations, including all chunks of a DTC snapshot. */
    fun diagnosticPause() { diagnostic.set(true) }

    private fun collectPause() {
        if (diagnostic.getAndSet(false) && link == Link.LIVE) pauses++
    }

    /** A transport failure may end the connection without an ordinary unanswered read. */
    fun lost() {
        collectPause()
        if (link == Link.LIVE) {
            link = Link.LOST
            drops++
        }
    }

    fun plan(now: Long, next: Mode, addresses: IntArray, watched: IntArray) {
        if (mode == next && addresses.contentEquals(read) && watched.contentEquals(watch)) return
        if (mode != null) report(now, newPlan = true)
        mode = next
        read = addresses.copyOf()
        watch = watched.copyOf()
        start = now
    }

    fun streamStarted() {
        if (started) restarts++
        started = true
    }

    fun refused() { refusals++ }
    fun discard() { discarded.incrementAndGet() }

    /** Only unanswered sent reads and waits on a live stream. A queue rejection never reached the ECU. */
    fun miss(now: Long, retryingBase: Boolean = false) {
        if (mode == Mode.STREAM) timeouts++ else missing++
        // Failure of the optional list alone does not interrupt the base poll.
        if (!retryingBase) lost()
        tick(now)
    }

    /** [asked] is the actual SlowPoll slice. Cached bytes in its filled snapshot did not arrive again. */
    fun frame(now: Long, s: EcuSnapshot, asked: IntArray? = null) {
        fun fresh(a: Int) = asked == null || a in asked
        collectPause()
        if (link == Link.LOST) recovered++
        link = Link.LIVE
        frames++
        if (s.rpm != null && fresh(EcuParams.RPM_H) && fresh(EcuParams.RPM_L)) rpm.add(now)
        if (s.speedKmh != null && fresh(EcuParams.SPEED)) speed.add(now)
        if (s.throttlePct != null && fresh(EcuParams.THROTTLE)) throttle.add(now)
        if (s.pedalPct != null && fresh(EcuParams.PEDAL)) pedal.add(now)
        if (s.mafGs != null && fresh(EcuParams.MAF_H) && fresh(EcuParams.MAF_L)) maf.add(now)
        if (s.boostKpa != null && fresh(EcuParams.BOOST)) boost.add(now)
        if (s.knockDeg != null && fresh(EcuParams.KNOCK)) knock.add(now)
        if (s.coolantC != null && fresh(EcuParams.COOLANT)) coolant.add(now)
        tick(now)
    }

    /** Called on publication of a new TCU reading, never on reuse by the engine loop. */
    fun atfReading(now: Long) = atf.add(now)

    private fun tick(now: Long) {
        if (now - start >= 60_000L) report(now, newPlan = false)
    }

    fun finish(now: Long) {
        collectPause()
        if (mode != null) report(now, newPlan = true, stopped = link == Link.LIVE)
        mode = null
        link = Link.WAITING
        started = false
    }

    private fun report(now: Long, newPlan: Boolean, stopped: Boolean = false) {
        val lost = discarded.getAndSet(0)
        val duration = (now - start).coerceAtLeast(0)
        if (frames + missing + timeouts + refusals + restarts + lost + drops + pauses + recovered > 0 || atf.samples > 0 || stopped) {
            val id = read.contentHashCode().toUInt().toString(16) + "/" + watch.contentHashCode().toUInt().toString(16)
            out("ssm poll $mode plan=$id ms=$duration frames=$frames noReply=$missing timeout=$timeouts " +
                "discarded=$lost refused=$refusals restarts=$restarts atfOver5s=${atf.overFiveSeconds} " +
                "drops=$drops diagPauses=$pauses stops=${if (stopped) 1 else 0} recovered=$recovered " +
                "n/Hz/p95ms " + all.joinToString(" ") { it.summary(duration) })
        }
        start = now
        all.forEach { it.reset(newPlan) }
        frames = 0
        missing = 0
        timeouts = 0
        refusals = 0
        restarts = 0
        drops = 0
        pauses = 0
        recovered = 0
    }
}

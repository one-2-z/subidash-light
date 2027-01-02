package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuParams

/**
 * Plain requests on a cable that asks one address per request (ELM327: A8 00 and one address fill its single CAN
 * frame). Every address is a request of its own, about 95 ms over Bluetooth, and a list of 28 made one round 2.8 s
 * (VWBNW9VF, JDM Legacy GT 2008 on an alps 8227L with 1 GB, beta15 log of 2026-11-30): the gauges moved once every
 * three seconds.
 *
 * So what moves with the pedal ([PRIORITY]: rpm, speed, gas, boost and manifold pressure, airflow, injection, the
 * mixture and the timing, knock correction; plus [alsoEvery], the ROM's own knock pulls and pressure) is asked every
 * round, the rest [slice] addresses at a time in turn; an address not asked this round keeps the value it last read.
 * Coolant, intake air, battery and the like change over seconds and come back every few rounds. Addresses next to each
 * other (a two- or four-byte value) are asked together. A list the cable can take whole in [slice] more requests is
 * read whole every round, and so is any address with no value yet: the first round, and the one after a lost round
 * ([forget]), read everything.
 */
internal class SlowPoll(private val slice: Int = SLICE) {
    /** More addresses for every round: the ROM's own values the alerts take as they happen (EngineGuard.pedalRoles). */
    var alsoEvery: Set<Int> = emptySet()
        set(v) { if (v != field) { field = v; key = emptyList() } }
    private var groups: Collection<Set<Int>> = emptyList()
    private var preferred: Set<Int> = emptySet()
    private var preferredUnits: List<IntArray> = emptyList()
    private var bonus = 0

    /** Formula dependencies may be non-contiguous. Keep each complete set in one rotation unit. */
    fun watch(groups: Collection<Set<Int>>, preferred: Set<Int>) {
        if (this.groups === groups && this.preferred == preferred) return
        this.groups = groups
        this.preferred = preferred
        key = emptyList()
    }

    private val last = HashMap<Int, Byte>()
    /** Monotonic time of the last successful read of each address. Cached bytes never refresh this timestamp. */
    private val readAt = HashMap<Int, Long>()
    private var key: List<Int> = emptyList()
    /** Where the turn of the rest goes on next round. */
    private var next = 0
    private var units: List<IntArray> = emptyList()
    /** How many addresses the last short round asked. */
    private var lastAsked = 0
    /** Completion time of the previous successful round; includes work between polls, not just transport latency. */
    private var lastFilledAtMs = 0L
    private var shortRoundMs = 0.0
    private data class PlanState(
        val next: Int,
        val bonus: Int,
        val askedLast: IntArray,
        val lastAsked: Int,
    )
    /** A planned slice is provisional until a successful transport read fills it. */
    private var pendingPlanState: PlanState? = null
    var receivedLast: Set<Int> = emptySet()
        private set
    var askedLast: IntArray = IntArray(0)
        private set

    fun everyRound(a: Int) = a in PRIORITY || a in alsoEvery

    /** The addresses of [read] to ask this round, in [read]'s order. */
    fun plan(read: IntArray): IntArray {
        use(read)
        pendingPlanState = PlanState(next, bonus, askedLast.copyOf(), lastAsked)
        if (units.sumOf { it.size } <= slice || read.any { it !in last }) {
            askedLast = read.copyOf()
            lastAsked = askedLast.size
            return askedLast
        }
        val take = HashSet<Int>()
        var n = 0
        var i = 0
        while (i < units.size && n < slice) {
            val u = units[(next + i) % units.size]
            take += u.toList(); n += u.size; i++
        }
        next = (next + i) % units.size
        // The normal rotation always advances by the full slice. Give one more complete unit
        // to the driver's priorities, in turn, without adding them all to the permanent hot set.
        for (offset in preferredUnits.indices) {
            val index = (bonus + offset) % preferredUnits.size
            val unit = preferredUnits[index]
            if (unit.first() !in take) {
                take += unit.toList()
                bonus = (index + 1) % preferredUnits.size
                break
            }
        }
        return read.filter { everyRound(it) || it in take }.toIntArray().also {
            askedLast = it
            lastAsked = it.size
        }
    }

    /** Undo a slice that never crossed the transport boundary; the next attempt must ask the same addresses. */
    fun rollbackPlan() {
        val previous = pendingPlanState ?: return
        next = previous.next
        bonus = previous.bonus
        askedLast = previous.askedLast
        lastAsked = previous.lastAsked
        pendingPlanState = null
    }

    /** The bytes for all of [read]: those of [asked] fresh from [got], the others as they last read. */
    fun fill(read: IntArray, asked: IntArray, got: ByteArray, nowMs: Long = monotonicMs()): ByteArray {
        val elapsed = (nowMs - lastFilledAtMs).coerceAtLeast(0L)
        pendingPlanState = null
        if (lastFilledAtMs != 0L && asked.size < read.size && elapsed in 1L..30_000L) {
            shortRoundMs = if (shortRoundMs == 0.0) elapsed.toDouble() else shortRoundMs * 0.8 + elapsed * 0.2
        }
        lastFilledAtMs = nowMs
        receivedLast = asked.take(got.size).toSet()
        asked.forEachIndexed { i, a ->
            if (i < got.size) {
                last[a] = got[i]
                readAt[a] = nowMs
            }
        }
        return ByteArray(read.size) { last[read[it]] ?: 0 }
    }

    /** Age of each byte in [read], in the same order. Missing timestamps are treated as not read yet. */
    fun ages(read: IntArray, nowMs: Long = monotonicMs()): com.o2z.subidash.light.ssm.ReadAges =
        com.o2z.subidash.light.ssm.ReadAges(read, IntArray(read.size) { i ->
            val at = readAt[read[i]]
            if (at == null && last.isNotEmpty()) Int.MAX_VALUE
            else (nowMs - (at ?: nowMs)).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        }, expectedAgeMs(read).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(), receivedLast)

    /** A round was lost: no value from before it is shown as new, the next round reads everything. */
    fun forget() {
        pendingPlanState = null
        last.clear()
        readAt.clear()
        receivedLast = emptySet()
        askedLast = IntArray(0)
        lastAsked = 0
        lastFilledAtMs = 0L
    }

    /** Rounds it takes the rest of [read] to come round once, about: 1 when it is read whole. */
    fun rounds(read: IntArray): Int {
        use(read)
        val rest = units.sumOf { it.size }
        return if (rest <= slice) 1 else (rest + slice - 1) / slice
    }

    /** About how many short rounds take the time of one whole read of [read]: 1 when it is read whole. */
    fun shortRounds(read: IntArray): Int {
        if (rounds(read) == 1 || lastAsked == 0) return 1
        return maxOf(1, Math.round(read.distinct().size.toDouble() / lastAsked).toInt())
    }

    /** How long a value may wait between its actual reads: 1.5 measured full turns, at least 10 s. */
    fun expectedAgeMs(read: IntArray): Long = maxOf(
        DEFAULT_VALUE_AGE_MS,
        if (shortRoundMs <= 0.0) 0L else (rounds(read) * shortRoundMs * AGE_GRACE).toLong(),
    )

    /**
     * A new list: its rest made into runs. The turn goes on where it was (a list that changes back and forth, the
     * watched addresses joined and then not, must not start the turn over each time and leave its tail unread).
     */
    private fun use(read: IntArray) {
        val list = read.toList()
        if (list == key) return
        key = list
        units = units(read)
        preferredUnits = units.filter { addresses -> addresses.any { it in preferred } }
        bonus = if (preferredUnits.isEmpty()) 0 else bonus % preferredUnits.size
        next = if (units.isEmpty()) 0 else next % units.size
    }

    /** What is left out of the addresses read every round, as runs of addresses next to each other. */
    private fun units(read: IntArray): List<IntArray> {
        val rest = read.filter { !everyRound(it) }.distinct()
        val set = rest.toHashSet()
        val out = ArrayList<IntArray>()
        val done = HashSet<Int>()
        for (a in rest) {
            if (a in done) continue
            var lo = a
            while (lo - 1 in set) lo--
            val run = ArrayList<Int>()
            var x = lo
            while (x in set) { run += x; x++ }
            done += run
            out += run.toIntArray()
        }
        // Merge overlapping formulas transitively, even if some bytes are already hot.
        for (group in groups) {
            if (group.size < 2) continue
            val first = out.indexOfFirst { unit -> unit.any { it in group } }
            if (first < 0) continue
            for (index in out.lastIndex downTo first + 1) {
                if (out[index].any { it in group }) out[first] = out[first] + out.removeAt(index)
            }
        }
        return out
    }

    companion object {
        /** Addresses asked of the rest each round. */
        const val SLICE = 4

        /** K-Line can carry a larger request; keep the hot set and fill the rest of a 20-address round. */
        const val KLINE_ROUND = 20
        const val DEFAULT_VALUE_AGE_MS = 10_000L
        private const val AGE_GRACE = 1.5

        val PRIORITY: Set<Int> = setOf(
            EcuParams.RPM_H, EcuParams.RPM_L, EcuParams.SPEED, EcuParams.THROTTLE, EcuParams.PEDAL,
            EcuParams.BOOST, EcuParams.MAP, EcuParams.ATM, EcuParams.MAF_H, EcuParams.MAF_L, EcuParams.INJ_PW, EcuParams.KNOCK,
            // the lean-on-boost alert and the fuel count take the mixture with the boost; a knock event keeps the timing
            EcuParams.AF_SENSOR, EcuParams.TIMING,
        )

        val KLINE_SLICE: Int get() = (KLINE_ROUND - PRIORITY.size).coerceAtLeast(1)

        private fun monotonicMs() = System.nanoTime() / 1_000_000L
    }
}

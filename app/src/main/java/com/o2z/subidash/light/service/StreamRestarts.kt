package com.o2z.subidash.light.service

/** CarPulse beta28 reported ABS/DCCD lamps with continuous reads on this exact Impreza STI ROM. */
internal object FastPollPolicy {
    fun needsOptIn(rom: String) = rom.equals("4D42594006", ignoreCase = true)
    fun enabled(rom: String, global: Boolean, stiOptIn: Boolean, gentle: Boolean = false) =
        !gentle && (if (needsOptIn(rom)) stiOptIn else global)
    const val NOTICE = "Для этой прошивки быстрый опрос выключен по умолчанию. При его использовании на Impreza STI загорались лампы ABS и DCCD."
}

/**
 * Stream restarts each ECU (by ROM) let pass in silence, the line live. A Legacy BP had 104 of 117 stream drops right
 * after a restart (the transmission read in between), one restart in seven, the ECU mute each time until the line was
 * held low. Once: the transmission far less often ([tcuGapMs]); [MAX] times: plain requests for that ROM, which kept
 * its line up far better. An ECU that streams through it all keeps the stream as it was.
 *
 * One mute counts once: the restarts that follow it with no frame in between ([streamed]) are the same silence (a KKL
 * cable on a 4244307006 had two counted 1.6 s apart, and its stream was gone at once).
 *
 * The count lasts a drive: the connections that follow each other less than [DRIVE_GAP_MS] apart. Within it the off
 * decision holds through cable reopens, a service restart or an app relaunch (the Legacy BP's log of 2026-11-16 had
 * 12 session restarts in 65 min, each one starting the 25-address stream afresh before falling back to plain
 * requests); [load] and [save] carry it, with the time of the last connection. The next drive tries the stream again:
 * kept for good (1.0-beta12) it cost Enderold's 572 its fast poll for every drive after one mute in one of them, at
 * 2 rows a second instead of 10. [load] is only called from the constructor; [clock] is the wall clock (the drive
 * spans app restarts), one that went back ends the drive.
 */
internal class StreamRestarts(
    load: () -> Map<String, Long> = { emptyMap() },
    private val save: (Map<String, Long>) -> Unit = { },
    private val clock: () -> Long = { System.currentTimeMillis() },
    /** Grows when the owner asks to try the stream once more (the Fast Poll switch on again): the counts go. */
    private val retries: () -> Int = { 0 },
) {
    val starts = FastPollStarts()
    private var retriesSeen = retries()

    /** [n] silent restarts this drive, the ECU last seen at [atMs] (a connection or a counted restart). */
    private class Count(val n: Int, val atMs: Long)
    private val counts = java.util.concurrent.ConcurrentHashMap<String, Count>().also { m ->
        load().forEach { (rom, at) -> if (rom.isNotBlank()) m[rom] = Count(MAX, at) }
    }
    /** ROMs whose last counted restart has had no frame since. */
    private val mute = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    /** This drive's count for [rom], null when there is none or the drive is over (the entry goes then). */
    private fun count(rom: String, now: Long): Count? {
        val c = counts[rom] ?: return null
        if (now - c.atMs in 0 until DRIVE_GAP_MS) return c
        counts.remove(rom); mute.remove(rom)
        if (c.n >= MAX) persist()
        return null
    }

    private fun persist() = save(counts.filterValues { it.n >= MAX }.mapValues { it.value.atMs })

    /**
     * Asked once per connection: true while this drive's restarts have fallen silent [MAX] times. A connection inside
     * the drive moves its end on, so an ECU that keeps going mute stays on plain requests to the end of it.
     */
    fun off(rom: String): Boolean {
        retries().let { if (it != retriesSeen) { retriesSeen = it; counts.clear(); mute.clear(); starts.clear() } }
        val now = clock()
        val c = count(rom, now) ?: return false
        counts[rom] = Count(c.n, now)
        if (c.n < MAX) return false
        persist()
        return true
    }

    /** A frame came on the stream: the next silent restart is another mute. */
    fun streamed(rom: String) { mute.remove(rom) }

    /**
     * No frame since the stream was started again ([run] 0) though it ran in this connection ([frameSeen]), and our
     * start and stop came back off a live line ([ignored], see KLineTransport.ignoredRequests: not the ignition off).
     * Returns how many such mutes this ROM has had this drive, 0 when this restart is not one or the same mute goes on.
     * On the [MAX]-th one the ROM is saved so a service restart or an app relaunch inside the drive doesn't try the
     * stream again.
     */
    fun silent(rom: String, run: Int, frameSeen: Boolean, ignored: Int): Int {
        if (run > 0 || !frameSeen || ignored < 2) return 0
        val now = clock()
        val n = (count(rom, now)?.n ?: 0) + 1
        if (!mute.add(rom)) return 0
        counts[rom] = Count(n, now)
        if (n == MAX) persist()
        return n
    }

    fun tcuGapMs(rom: String, tcuEvery: Int) = EcuService.fastTcuGapMs(tcuEvery, counts[rom]?.n ?: 0)

    companion object {
        const val MAX = 2
        /** No connection to the ROM this long: the car stood, the next connection is another drive. */
        const val DRIVE_GAP_MS = 30 * 60_000L
    }
}

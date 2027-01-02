package com.o2z.subidash.light.ssm

import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.util.SerialInputOutputManager
import java.io.IOException

data class EcuInit(
    val ssmId: String,
    val romId: String,
    val capabilities: ByteArray,
) {
    fun supports(ecuByteIndex: Int, ecuBit: Int): Boolean {
        val i = ecuByteIndex - 8
        if (i < 0 || i >= capabilities.size) return false
        return (capabilities[i].toInt() shr ecuBit) and 1 == 1
    }
}

/**
 * Carries one SSM command to a control unit and returns its answer (starting with the response code,
 * e.g. E8 for A8). The SSM commands are the same on K-line and CAN, only the framing differs.
 */
interface SsmTransport {
    /** Shown in the status line, e.g. "KKL, K-Line". */
    val name: String
    /** CAN units answer the init with 0xAA/0xEA instead of 0xBF/0xFF. */
    val isCan: Boolean
    /** NRC of the most recent explicit CAN ECU refusal; null for silence, malformed data or a positive reply. */
    val lastNrc: Int? get() = null
    /** True when this physical transport cannot safely accept another request until it is reopened. */
    val retired: Boolean get() = false
    /**
     * Another tester (a laptop on a second cable on the same K-line) is talking to the ECU: we must not, or the
     * requests collide. Meanwhile [sniffed] gives what the ECU answered it.
     */
    val passive: Boolean get() = false
    /** The latest values the ECU sent the other tester for any of [addrs], at most [maxAgeMs] old: (addresses, bytes). */
    fun sniffed(addrs: IntArray, maxAgeMs: Long): Pair<IntArray, ByteArray>? = null
    /** Addresses per read request (an ELM327 fits only one into its single frame). */
    val maxReadAddrs: Int get() = 64
    /**
     * States of the cable's control lines worth trying when the ECU stays silent: KKL cables with a chip
     * inside (VAG K+CAN Commander and the like) only pass the K-line through with DTR/RTS set their way.
     */
    val lineModes: Int get() = 1
    fun setLineMode(i: Int) {}
    fun exchange(dest: Int, body: ByteArray): ByteArray?
    /** Additive typed API; legacy implementations remain usable and opt into UNKNOWN/null semantics. */
    fun exchangeDetailed(dest: Int, body: ByteArray): SsmExchangeResult = synchronized(this) {
        try {
            val response = exchange(dest, body)
            if (response != null) classifySsmResponse(body, response)
            else lastNrc?.let { SsmExchangeResult.EcuRefused(body.firstOrNull()?.toInt()?.and(0xFF) ?: -1, it) }
                ?: SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.UNKNOWN)
        } catch (e: IOException) {
            SsmExchangeResult.TransportFailure(e)
        }
    }
    fun close()
}

/**
 * Automatic mode is allowed to fall back from a retired CAN transport to K-line on the same adapter.
 * Explicit CAN mode has no alternate bus and must let its owner reopen the physical adapter instead.
 */
internal fun retiredTransportFallbackIndex(buses: List<Boolean>, transportIsKline: Boolean): Int? {
    if (transportIsKline) return null
    return buses.indexOfFirst { it }.takeIf { it >= 0 }
}

/** A retired K-line is reopened on the same bus; only retired CAN may select the K-line fallback. */
internal fun retiredTransportRecoveryIndex(buses: List<Boolean>, transportIsKline: Boolean, currentBusIndex: Int): Int? {
    if (transportIsKline) return currentBusIndex.takeIf { it in buses.indices && buses[it] }
    return retiredTransportFallbackIndex(buses, transportIsKline)
}

/**
 * K-line SSM2 framing: 80 <dest> F0 <len> <body> <checksum>, the answer comes back as 80 F0 <dest> …
 *
 * Every byte on the line is also read as a stream of frames, so a second tester on the same K-line (a laptop with its
 * own cable, for diagnostics) shows up: its requests are not ours. Then we fall silent ([passive]) and keep the
 * values the ECU sends it ([sniffed]); when it has been quiet for a few seconds we ask again ourselves.
 */
abstract class KLineTransport @JvmOverloads constructor(
    private val pendingTimeoutMs: Long = KLINE_PENDING_TIMEOUT_MS,
    private val responseTimeoutMs: Long = 2000L,
) : SsmTransport {
    private val inbox = java.io.ByteArrayOutputStream()
    private val lock = Object()
    @Volatile protected var ioError: Exception? = null
    override val isCan = false

    protected abstract fun writeRaw(packet: ByteArray)

    /** The serial chip's break: the K-line held low for [ms]; false when this cable cannot. */
    protected open fun breakLine(ms: Long): Boolean = false

    /**
     * Holds the K-line low for [ms] (see [breakLine]); false when this cable cannot, or the line is another device's
     * ([listenOnly]). Whatever was half heard before goes: after the break a Legacy BP log had our own init parsed
     * late, behind a half frame, and taken for another tester's request (quiet mode, then one more reconnect).
     */
    fun holdLineLow(ms: Long): Boolean {
        if (listenOnly || !breakLine(ms)) return false
        // the chip's last bytes of the break come a USB packet or two later
        Thread.sleep(BREAK_SETTLE_MS)
        synchronized(lock) { inbox.reset(); stream.reset(); sent.clear() }
        // held low for an ECU silent to our echoed requests: one that goes mute so
        longGapOn()
        return true
    }

    /**
     * Another device owns the K-line (a Blitz gauge on an OBD splitter, a laptop): nothing at all is sent, no init,
     * no stop, no break. The values are only what that device asks for (see [sniffed]).
     */
    @Volatile var listenOnly = false

    /**
     * Plain cables: this much quiet line before each request. A Legacy BP went mute (until the line was held low) on
     * requests sent 2-8 ms after the last answer, most after the transmission's; ISO 14230 asks 55 ms (P3min), but
     * that everywhere cost every KKL car a sixth of its poll rate. So [longGapMs] only after another unit's answer, and
     * on every request once this ECU has gone mute ([longGap]).
     */
    protected open val requestGapMs: Long get() = 0L
    protected open val longGapMs: Long get() = 0L

    /** This ECU has gone mute on our requests (see [ecuMute], [holdLineLow]): [longGapMs] before each one from now on. */
    @Volatile var longGap = false

    private fun longGapOn() {
        if (longGap || longGapMs <= 0) return
        longGap = true
        SsmTrace.log("K-line: the ECU went mute, $longGapMs ms of quiet line before each request from now on")
    }

    /** The unit whose answer the line carried last (0 before any). */
    @Volatile private var lastFrom = 0
    /** A pending response that never completed leaves the next response boundary unsafe. */
    @Volatile private var transportRetired = false
    override val retired: Boolean get() = transportRetired

    // ---- the line as a whole
    private val stream = java.io.ByteArrayOutputStream()
    /**
     * Our latest requests (under [lock]): an echo of any of them is ours, any other request is someone else's. Not only
     * the last one: a frame parsed late (behind a garbled half) comes when the next request is already on its way.
     */
    private val sent = ArrayDeque<Pair<ByteArray, Long>>()
    @Volatile private var lastForeignMs = 0L
    /** When requests not ours were heard lately (under [lock]): one alone is not yet another tester (see [foreignAgain]). */
    private val foreignTimes = ArrayDeque<Long>()
    /** What the other tester asked last, per unit: the addresses whose values come back in that order. */
    private val pending = HashMap<Int, IntArray>()
    /** ECU memory as the other tester's answers showed it: address → (value, when). */
    private val seen = java.util.concurrent.ConcurrentHashMap<Int, Pair<Byte, Long>>()
    /** The ECU's init answer to the other tester (its ROM ID), if it asked. */
    @Volatile var sniffedInit: ByteArray? = null
        private set
    /** The ECU answering one request over and over by itself (see [startStream]): each answer's body goes here. */
    @Volatile private var streamSink: ((ByteArray) -> Unit)? = null
    @Volatile private var lastRxMs = 0L
    @Volatile private var lastRxNanos = 0L
    @Volatile private var lastTxMs = 0L
    /** Receive callbacks captured before this request's write must not be queued as its response. */
    @Volatile private var activeRequestStartNanos = 0L
    @Volatile private var lateResponseQuarantineUntilNanos = 0L
    /** Whole frames from the engine unit so far: [stopStream] goes right after one. */
    @Volatile private var ecuFrames = 0

    /** The ECU is sending its answers by itself; any other request stops that (see [exchange]). */
    val streaming: Boolean get() = streamSink != null

    override val passive: Boolean get() = listenOnly || System.currentTimeMillis() - lastForeignMs < QUIET_MS

    override fun sniffed(addrs: IntArray, maxAgeMs: Long): Pair<IntArray, ByteArray>? {
        val now = System.currentTimeMillis()
        val got = addrs.filter { a -> seen[a]?.let { now - it.second <= maxAgeMs } == true }
        if (got.isEmpty()) return null
        return got.toIntArray() to ByteArray(got.size) { seen.getValue(got[it]).first }
    }

    /** Bytes received from the line (with or without the echo of our own request). */
    protected fun onBytes(data: ByteArray) {
        val receivedAtMs = System.currentTimeMillis()
        val receivedAtNanos = System.nanoTime()
        lastRxMs = receivedAtMs
        lastRxNanos = receivedAtNanos
        synchronized(lock) {
            // while the ECU streams nobody waits in [exchange]: the answers would only pile up
            if (streamSink == null && receivedAtNanos >= activeRequestStartNanos) {
                inbox.write(data); inboxMs = receivedAtMs; inboxSeq++; lock.notifyAll()
                // a chip that is no cable (a head unit's own, see SsmTrace.hexHead) can pour bytes in without end: a megabyte
                // of zeros made a 2 s wait last 12 s. An echo and an answer take under 1 KB
                if (inbox.size() > INBOX_MAX) {
                    val b = inbox.toByteArray()
                    inbox.reset(); inbox.write(b, b.size - INBOX_KEEP, INBOX_KEEP)
                }
            }
            stream.write(data)
            scan()
        }
    }

    /** Whole frames out of [stream]: a request of another tester marks the line busy, the ECU's answer to it is kept. */
    private fun scan() {
        val b = stream.toByteArray()
        var i = 0
        while (true) {
            while (i < b.size && b[i] != 0x80.toByte()) i++
            if (b.size - i < 4) break
            // a real header has a unit on one end: a stray 0x80 (a collision, the break) with a made-up length held
            // up every frame behind it, our own echoes then parsed late
            if (!plausible(b[i + 1].toInt() and 0xFF, b[i + 2].toInt() and 0xFF)) { i++; continue }
            val total = 5 + (b[i + 3].toInt() and 0xFF)
            if (b.size - i < total) break
            if (checksum(b.copyOfRange(i, i + total), total - 1) != b[i + total - 1]) { i++; continue }
            frame(b.copyOfRange(i, i + total))
            i += total
        }
        stream.reset()
        // keep at most one frame's worth of an unfinished tail
        if (i < b.size) stream.write(b, i, minOf(b.size - i, 300))
    }

    private fun isUnit(a: Int) = a == SsmClient.ECU || a == SsmClient.TCU

    private fun plausible(dst: Int, src: Int) = dst != src && (isUnit(dst) || isUnit(src))

    private fun frame(f: ByteArray) {
        val dst = f[1].toInt() and 0xFF
        val src = f[2].toInt() and 0xFF
        val body = f.copyOfRange(4, f.size - 1)
        if (body.isEmpty()) return
        val now = System.currentTimeMillis()
        // a request to a unit from any tester address, not only F0 (another device may use its own)
        if (isUnit(dst) && !isUnit(src)) {
            val k = sent.indexOfFirst { it.first.contentEquals(f) && now - it.second < SENT_MAX_AGE_MS }
            if (k >= 0) { // our own echo; the ones before it never came back whole
                repeat(k + 1) { sent.removeFirst() }
                if (dst == SsmClient.ECU) ecuEchoes++
                return
            }
            // the very bytes of a request of ours lately, on this connection or the one before: our own echo, late. A
            // CH340 (NWD unit, 1A86:7523) handed each new open what it still held of the closed connection, a request
            // of ours to a mute ECU 50 ms after the open: quiet mode for nothing a dozen times in one drive
            if (wasOwn(f, now)) {
                if (now - lastLateMs > 30_000) { lastLateMs = now; SsmTrace.log("K-line: our own earlier request heard late, not another tester", f) }
                return
            }
            // a garbled run of bytes whose checksum happens to fit is no read request
            if (!wellFormed(body)) return
            when (body[0].toInt() and 0xFF) {
                // A8 00 aaa aaa …: single addresses
                0xA8 -> pending[dst] = IntArray((body.size - 2) / 3) { k ->
                    ((body[2 + k * 3].toInt() and 0xFF) shl 16) or ((body[3 + k * 3].toInt() and 0xFF) shl 8) or (body[4 + k * 3].toInt() and 0xFF)
                }
                // A0 00 aaa nn: a block of nn + 1 bytes
                0xA0 -> if (body.size >= 6) {
                    val a = ((body[2].toInt() and 0xFF) shl 16) or ((body[3].toInt() and 0xFF) shl 8) or (body[4].toInt() and 0xFF)
                    pending[dst] = IntArray((body[5].toInt() and 0xFF) + 1) { a + it }
                }
                else -> pending.remove(dst)
            }
            if (!foreignAgain(now)) {
                if (now - lastOddMs > 30_000) { lastOddMs = now; SsmTrace.log("K-line: a request not ours, quiet only if more follow", f) }
                return
            }
            lastForeignMs = now
            if (lastForeignMs - lastLoggedMs > 30_000) { lastLoggedMs = lastForeignMs; SsmTrace.log("another tester on the K-line: listening", f) }
            return
        }
        if (isUnit(src) && !isUnit(dst)) lastFrom = src
        // the engine unit to any tester: us, or the other device at whatever address it has
        if (src == SsmClient.ECU && !isUnit(dst)) {
            ecuAnsweredMs = now
            ecuEchoes = 0
            ecuFrames++
            when (body[0].toInt() and 0xFF) {
                0xFF -> if (passive) sniffedInit = body
                0xE8, 0xE0 -> {
                    if (!passive) { streamSink?.invoke(body); return }
                    // an answer to the other tester, not to us. Its request stays: one with the continuous flag
                    // (A8 01) is answered over and over; a new request of his replaces it
                    val asked = pending[SsmClient.ECU] ?: return
                    if (body.size == 1 + asked.size) for (k in asked.indices) seen[asked[k]] = body[1 + k] to now
                }
            }
        }
    }

    private var lastLoggedMs = 0L
    private var lastLateMs = 0L
    private var lastOddMs = 0L

    /**
     * A request not ours at [now] (under [lock]): another tester only once [FOREIGN_CONFIRM] of them have come within
     * [FOREIGN_WINDOW_MS], or while it is already heard. A tester polls on and on, one stray frame is a leftover or a
     * garble. Frames of one burst count once: what a chip kept comes all at once, a tester's requests have the
     * ECU's answers between them.
     */
    private fun foreignAgain(now: Long): Boolean {
        while (foreignTimes.isNotEmpty() && now - foreignTimes.first() > FOREIGN_WINDOW_MS) foreignTimes.removeFirst()
        if (foreignTimes.isEmpty() || now - foreignTimes.last() >= FOREIGN_SPACING_MS) foreignTimes.addLast(now)
        return foreignTimes.size >= FOREIGN_CONFIRM || now - lastForeignMs < QUIET_MS
    }

    /** A read request has its shape: A8 <mode 0/1> and whole 3-byte addresses, A0 its one block. Other commands pass. */
    private fun wellFormed(body: ByteArray): Boolean = when (body[0].toInt() and 0xFF) {
        0xA8 -> body.size >= 5 && (body.size - 2) % 3 == 0 && (body[1].toInt() == 0 || body[1].toInt() == 1)
        0xA0 -> body.size == 6
        else -> true
    }

    /** When the engine unit last sent anything (an answer, a stream frame, the init); 0 before it ever did. */
    @Volatile var ecuAnsweredMs = 0L
        private set
    /** Our own requests to the engine unit heard back off the line since its last answer. */
    @Volatile private var ecuEchoes = 0

    /**
     * The engine unit answered on this line before, and now our requests come back off a live K-line ([ECU_MUTE_ECHOES]
     * of them) with nothing from it for [ECU_MUTE_MS]: the Legacy BP state that only a K-line held low ends (see
     * [holdLineLow]). Not the ignition off: then the line gives no echo either.
     */
    fun ecuMute(now: Long = System.currentTimeMillis()): Boolean =
        ecuAnsweredMs > 0 && ecuEchoes >= ECU_MUTE_ECHOES && now - ecuAnsweredMs >= ECU_MUTE_MS

    /** Our requests to the engine unit heard back off the line since it last sent anything: the line is live, it lets them pass. */
    val ignoredRequests: Int get() = ecuEchoes

    /**
     * A plain cable answers as fast as the line carries it: a read the unit has answered before gets a timeout for its
     * length ([readTimeoutMs]) instead of the 2 s for a first answer. Off for adapters that frame the bytes themselves.
     */
    protected open val quickAnswers: Boolean get() = false
    /** Units that have answered a plain read (A8 00) on this line. */
    private val answeredReads = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Int, Boolean>()) // newKeySet needs API 24
    /** Our own request has come back at the start of the answer before: this cable echoes. */
    @Volatile private var cableEchoes = false

    /**
     * Sends a read request with the continuous flag (A8 01, RomRaider's «fast poll»): the ECU then answers it again
     * and again without waiting to be asked, about three times as often as request and answer in turn. Each answer's
     * body (E8 …) goes to [sink] until [stopStream] or any other request.
     */
    @Synchronized
    fun startStream(dest: Int, body: ByteArray, sink: (ByteArray) -> Unit): Boolean {
        if (passive) return false
        ioError?.let { throw IOException(it) }
        val packet = packet(dest, body)
        // the restart right after the transmission's answer is where a Legacy BP fell silent most
        keepGap(dest)
        if (passive) return false
        synchronized(lock) { inbox.reset() }
        SsmTrace.log("TX stream", packet)
        streamSink = sink
        send(packet)
        return true
    }

    /**
     * Stops the ECU's stream: any request does it. Then waits for the line to go quiet, so an answer still on its way
     * is not taken for the next request's. The request may collide with an answer on the single wire, so it is sent
     * again while the ECU keeps talking.
     */
    @Synchronized
    fun stopStream(): Boolean {
        if (streamSink == null) return true
        streamSink = null
        // another tester's request has already stopped it, and ours would garble his
        if (passive) return true
        try {
            ioError?.let { throw IOException(it) }
            val stop = packet(SsmClient.ECU, byteArrayOf(0xA8.toByte(), 0x00))
            repeat(3) {
                // into the pause after a whole frame: the line is busy nearly all the time (a 33-address frame takes 81 ms
                // at 4800 baud, one comes every 80 ms), and a stop sent at any moment landed inside one every time
                afterFrame(STOP_WAIT_MS)
                send(stop)
                val deadline = System.currentTimeMillis() + 600
                while (System.currentTimeMillis() < deadline) {
                    Thread.sleep(15)
                    if (System.currentTimeMillis() - lastRxMs > STREAM_QUIET_MS) {
                        synchronized(lock) { inbox.reset(); stream.reset() }
                        SsmTrace.log("stream stopped")
                        return true
                    }
                }
            }
            synchronized(lock) { inbox.reset() }
            SsmTrace.log("stream: the ECU keeps sending; retiring K-line transport")
            transportRetired = true
            return false
        } catch (e: InterruptedException) {
            transportRetired = true
            Thread.currentThread().interrupt()
            throw java.util.concurrent.CancellationException("K-line stream stop interrupted").also { it.initCause(e) }
        } catch (e: IOException) {
            transportRetired = true
            throw e
        }
    }

    /** Waits (at most [maxMs]) for the engine unit to finish a frame; at once when the line is quiet. */
    private fun afterFrame(maxMs: Long) {
        val n = ecuFrames
        val until = System.currentTimeMillis() + maxMs
        while (ecuFrames == n) {
            val now = System.currentTimeMillis()
            if (now >= until || now - lastRxMs > STREAM_QUIET_MS) return
            Thread.sleep(1)
        }
    }

    /**
     * Quiet since the last byte either way before a request to [dest]: [requestGapMs], or [longGapMs] after another
     * unit's answer (0x18 → 0x10 and back) or for an ECU that has gone mute. At most [GAP_WAIT_MAX_MS] when the line
     * keeps talking.
     */
    private fun keepGap(dest: Int) {
        val gap = if (longGap || (lastFrom != 0 && lastFrom != dest)) maxOf(longGapMs, requestGapMs) else requestGapMs
        if (gap <= 0) return
        val until = System.currentTimeMillis() + GAP_WAIT_MAX_MS
        while (true) {
            val now = System.currentTimeMillis()
            val wait = minOf(maxOf(lastRxMs, lastTxMs) + gap, until) - now
            if (wait <= 0) return
            Thread.sleep(wait)
        }
    }

    /**
     * A K-line response has no transaction identifier. After a normal timeout, keep the line quiet for a short,
     * bounded grace period and discard anything arriving in that window before sending another request. This lets
     * genuine silent-ECU detection continue without ever treating an immediately late frame as the next reply.
     */
    private fun quarantineLateResponse() {
        val until = lateResponseQuarantineUntilNanos
        if (until <= 0L) return
        var observedRx = lastRxNanos
        var quietSince = System.nanoTime()
        while (true) {
            val now = System.nanoTime()
            val remaining = until - now
            if (remaining <= 0L) break
            val currentRx = lastRxNanos
            if (currentRx != observedRx) {
                observedRx = currentRx
                quietSince = now
            }
            val quietRemaining = LATE_RESPONSE_QUIET_NANOS - (now - quietSince)
            if (quietRemaining <= 0L) break
            java.util.concurrent.TimeUnit.NANOSECONDS.sleep(minOf(remaining, quietRemaining))
        }
        synchronized(lock) { inbox.reset() }
        lateResponseQuarantineUntilNanos = 0L
    }

    private fun send(packet: ByteArray) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            sent.addLast(packet to now)
            while (sent.size > SENT_KEPT) sent.removeFirst()
            rememberOwn(packet, now)
        }
        writeRaw(packet)
        lastTxMs = System.currentTimeMillis()
    }

    /**
     * Atomically clear stale receive bytes and begin the new request before the reader can enqueue more data. The
     * write itself is outside the lock: the OpenPort's transmit waits for a reply that only the reader thread
     * parses, and that thread needs this lock for the echo records that come before it.
     */
    private fun sendExchange(packet: ByteArray): Long {
        val nowMs = synchronized(lock) {
            inbox.reset()
            val now = System.currentTimeMillis()
            sent.addLast(packet to now)
            while (sent.size > SENT_KEPT) sent.removeFirst()
            rememberOwn(packet, now)
            activeRequestStartNanos = System.nanoTime()
            now
        }
        writeRaw(packet)
        lastTxMs = System.currentTimeMillis()
        return nowMs
    }

    @Synchronized
    override fun exchange(dest: Int, body: ByteArray): ByteArray? = exchangeDetailed(dest, body).bytesOrThrow(includeNegativeResponse = true)

    @Synchronized
    override fun exchangeDetailed(dest: Int, body: ByteArray): SsmExchangeResult {
        var requestSent = false
        try {
        if (transportRetired) return SsmExchangeResult.TransportFailure(IOException("K-line response boundary is uncertain; reopen transport"))
        // someone else has the line: asking now would garble both
        if (passive) return SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.PASSIVE)
        // the ECU streams (the trouble codes screen, the transmission asking in between): stop it first. Still
        // talking: our request would only collide with its frames on the one wire, and a stream frame taken for
        // the answer gave made-up trouble codes and a silent TCU
        if (!stopStream()) return SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.STREAM_BUSY)
        val packet = packet(dest, body)

        ioError?.let { return SsmExchangeResult.TransportFailure(IOException(it)) }
        keepGap(dest)
        if (passive) return SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.PASSIVE)
        quarantineLateResponse()
        if (passive) return SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.PASSIVE)
        SsmTrace.log("TX", packet)
        requestSent = true // writeRaw may fail after transmitting a prefix
        val sentMs = sendExchange(packet)

        // 2 s like RomRaider and FreeSSM: older (16-bit) ECUs can be slow with the first answer. A plain read that this
        // unit has answered before, on a plain cable: as long as the line needs plus a margin (they come in 60-250 ms;
        // a Legacy BP that let one in ten pass froze the gauges 2 s each time)
        val plainRead = body.size >= 5 && body[0] == 0xA8.toByte() && body[1] == 0x00.toByte()
        val waitMs = if (quickAnswers && plainRead && dest in answeredReads) readTimeoutMs(packet.size, (body.size - 2) / 3) else responseTimeoutMs
        var deadline = System.currentTimeMillis() + waitMs
        var pendingDeadline: Long? = null
        var all = ByteArray(0)
        var responseOffset = 0
        // the buffer is copied only when something new came: an idle line used to copy it 60 times a second
        var seenSeq = -1L
        while (System.currentTimeMillis() < deadline) {
            var rxMs = 0L
            val fresh = synchronized(lock) {
                // sleep until the reader writes something new (notifyAll in onBytes); the timeout keeps a silent line
                // from waiting past the deadline, and the 50 ms cap keeps the loop's checks as often as they were
                if (inboxSeq == seenSeq) {
                    val left = deadline - System.currentTimeMillis()
                    if (left > 0) lock.wait(minOf(left, 50L))
                }
                rxMs = inboxMs
                if (inboxSeq == seenSeq) false else { seenSeq = inboxSeq; all = inbox.toByteArray(); true }
            }
            if (!fresh) continue
            val resp = stripEcho(all, packet)
            if (resp == null) {
                val lost = echoLost(all, packet, dest, body, sentMs, rxMs) ?: continue
                SsmTrace.log("RX, our echo lost", all)
                answeredReads += dest
                when (val result = classifySsmResponse(body, lost)) {
                    is SsmExchangeResult.EcuPending -> {
                        deadline = pendingDeadline ?: (System.currentTimeMillis() + pendingTimeoutMs).also { pendingDeadline = it }
                        SsmTrace.log("K-line: ECU response pending (NRC 78), waiting for final response")
                    }
                    else -> return result
                }
                continue
            }
            while (resp.size - responseOffset >= 4) {
                val start = indexOfHeader(resp, dest, responseOffset)
                if (start < 0) break
                val len = resp[start + 3].toInt() and 0xFF
                val total = 4 + len + 1
                if (resp.size - start < total) break
                val frame = resp.copyOfRange(start, start + total)
                responseOffset = start + total
                SsmTrace.log("RX", all)
                if (checksum(frame, total - 1) != frame[total - 1]) {
                    SsmTrace.log("bad checksum")
                    return SsmExchangeResult.Malformed("K-line response checksum mismatch")
                }
                if (plainRead && len > 0 && frame[4] == 0xE8.toByte()) answeredReads += dest
                when (val result = classifySsmResponse(body, frame.copyOfRange(4, 4 + len))) {
                    is SsmExchangeResult.EcuPending -> {
                        deadline = pendingDeadline ?: (System.currentTimeMillis() + pendingTimeoutMs).also { pendingDeadline = it }
                        SsmTrace.log("K-line: ECU response pending (NRC 78), waiting for final response")
                    }
                    else -> return result
                }
            }
        }
        SsmTrace.log("timeout, got ${all.size} bytes: ${SsmTrace.hexHead(all)}")
        if (all.size >= packet.size && all.copyOf(packet.size).contentEquals(packet)) heardEcho = true
        if (dest == SsmClient.ECU && ecuMute()) longGapOn()
        if (pendingDeadline != null) {
            transportRetired = true
            SsmTrace.log("K-line: pending response deadline expired; retiring transport")
            return SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.PENDING_TIMEOUT)
        }
        // A late K-line response has no transaction identifier; quarantine it before the next request instead of
        // retiring on every silent ECU round (which would prevent the session's mute/echo recovery logic).
        lateResponseQuarantineUntilNanos = System.nanoTime() + LATE_RESPONSE_QUARANTINE_NANOS
        SsmTrace.log("K-line: response timeout; quarantining late frames before the next request")
        return SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT)
        } catch (e: InterruptedException) {
            if (requestSent) transportRetired = true
            Thread.currentThread().interrupt()
            throw java.util.concurrent.CancellationException("K-line exchange interrupted").also { it.initCause(e) }
        } catch (e: IOException) {
            if (requestSent) transportRetired = true
            return SsmExchangeResult.TransportFailure(e)
        }
    }

    /**
     * Our own request came back off the line since the last [heardEcho] = false: the cable sits on a K-line with 12 V on
     * it (the ignition on). A head unit's own USB-serial chip, or the line with the ignition off, gives nothing back.
     */
    @Volatile var heardEcho = false

    private fun stripEcho(all: ByteArray, packet: ByteArray): ByteArray? {
        if (all.size < packet.size) return null
        val at = if (startsWith(all, packet, 0)) 0
            // with the short timeouts an answer may come late, just before our next request's echo: on a cable that
            // echoes, only what follows our own request is its answer
            else if (quickAnswers && cableEchoes) (1..all.size - packet.size).firstOrNull { startsWith(all, packet, it) } ?: return null
            else return all // no echo (cable without loopback)
        if (at == 0) cableEchoes = true
        return all.copyOfRange(at + packet.size, all.size)
    }

    /** When the last bytes went into [inbox]. */
    @Volatile private var inboxMs = 0L
    /** Counts every write into [inbox]: two pieces in one millisecond still tell apart. */
    @Volatile private var inboxSeq = 0L

    /**
     * The answer to a plain read whose echo the cable lost: a CH340 on an NWD unit dropped our whole request (or its
     * first bytes, or the answer's header) and gave the ECU's answer whole, six times in a row, so six timeouts, «ECU
     * silent» and a reconnect while the ECU answered every one. Taken only when it is the very answer this request
     * wants (E8 and a byte per address, the checksum right with a lost header filled in), it is the last thing that
     * came, what came before it is only a piece of our own request, and it ended no sooner than the line could carry
     * our request and it ([sentMs], [rxMs]): an earlier request's late answer ends before that.
     */
    private fun echoLost(all: ByteArray, packet: ByteArray, dest: Int, body: ByteArray, sentMs: Long, rxMs: Long): ByteArray? {
        if (!(quickAnswers && cableEchoes) || body.size < 5 || body[0] != 0xA8.toByte() || body[1] != 0.toByte()) return null
        // our echo still on its way, whole so far
        if (startsWith(packet, all, 0)) return null
        val n = (body.size - 2) / 3
        val total = 6 + n
        val head = byteArrayOf(0x80.toByte(), 0xF0.toByte(), dest.toByte(), (1 + n).toByte())
        for (lost in 0..4) {
            val size = total - lost
            if (all.size < size) continue
            val at = all.size - size
            if (!startsWith(all, head.copyOfRange(lost, 4), at)) continue
            val frame = head.copyOf(lost) + all.copyOfRange(at, all.size)
            if (frame[4] != 0xE8.toByte() || checksum(frame, total - 1) != frame[total - 1]) continue
            if (!pieceOf(all.copyOf(at), packet)) continue
            if (rxMs - sentMs < (packet.size + size) * 10_000L / 4800 - ECHO_LOST_SLACK_MS) continue
            return frame.copyOfRange(4, total - 1)
        }
        return null
    }

    /** [b] is [packet] with bytes missing (none at all, its head, its tail, or some in between). */
    private fun pieceOf(b: ByteArray, packet: ByteArray): Boolean {
        var j = 0
        for (x in b) {
            while (j < packet.size && packet[j] != x) j++
            if (j == packet.size) return false
            j++
        }
        return true
    }

    private fun startsWith(b: ByteArray, p: ByteArray, from: Int): Boolean {
        if (b.size - from < p.size) return false
        for (i in p.indices) if (b[from + i] != p[i]) return false
        return true
    }

    private fun indexOfHeader(b: ByteArray, dest: Int, from: Int = 0): Int {
        for (i in from.coerceAtLeast(0)..b.size - 4) {
            if (b[i] == 0x80.toByte() && b[i + 1] == 0xF0.toByte() && b[i + 2] == dest.toByte()) return i
        }
        return -1
    }

    companion object {
        /** The other tester quiet this long: the line is ours again. */
        const val QUIET_MS = 3000L
        /** Silent this long, with [ECU_MUTE_ECHOES] of our requests heard back: see [ecuMute]. */
        const val ECU_MUTE_MS = 2500L
        const val ECU_MUTE_ECHOES = 3
        /** The margin of a quick read over the time its bytes take on the line. */
        const val QUICK_MARGIN_MS = 600L
        /** One bounded P2* window after the first K-line NRC 0x78; repeated pending cannot extend it. */
        const val KLINE_PENDING_TIMEOUT_MS = 5000L
        private const val LATE_RESPONSE_QUARANTINE_NANOS = 250_000_000L
        private const val LATE_RESPONSE_QUIET_NANOS = 50_000_000L
        /** A plain cable's quiet line before a request, and the long one (see [requestGapMs]). */
        const val REQUEST_GAP_MS = 15L
        const val LONG_GAP_MS = 55L
        const val GAP_WAIT_MAX_MS = 500L
        /** The longest wait for a stream frame to end before the stop goes anyway (two frames of 64 addresses). */
        const val STOP_WAIT_MS = 300L
        /** No byte this long: the stream has stopped. */
        const val STREAM_QUIET_MS = 120L
        const val BREAK_SETTLE_MS = 50L
        /** The inbox past this many bytes keeps only its last [INBOX_KEEP]: an echo and an answer take under 1 KB. */
        const val INBOX_MAX = 8192
        const val INBOX_KEEP = 2048
        /** Our requests kept for their echoes (see [sent]), and for how long. */
        const val SENT_KEPT = 8
        const val SENT_MAX_AGE_MS = 10_000L
        /** Requests not ours that make another tester (see [foreignAgain]): this many, within this time, this far apart. */
        const val FOREIGN_CONFIRM = 2
        const val FOREIGN_WINDOW_MS = 5000L
        const val FOREIGN_SPACING_MS = 20L
        /** Our requests remembered across connections (see [wasOwn]), and for how long. */
        const val OWN_KEPT = 64
        const val OWN_MAX_AGE_MS = 120_000L
        /** USB and clocks: an answer whose echo was lost may seem to end this much before the line could carry it. */
        const val ECHO_LOST_SLACK_MS = 10L

        /**
         * Our latest requests on any K-line connection of this run: a new connection's transport starts with an empty
         * [sent], while the cable may still hand it the echoes of the one before (see [frame]).
         */
        private val own = ArrayDeque<Pair<ByteArray, Long>>()

        private fun rememberOwn(packet: ByteArray, now: Long) = synchronized(own) {
            own.addLast(packet to now)
            while (own.size > OWN_KEPT) own.removeFirst()
        }

        private fun wasOwn(f: ByteArray, now: Long): Boolean = synchronized(own) {
            own.any { now - it.second < OWN_MAX_AGE_MS && it.first.contentEquals(f) }
        }

        /** Tests: a run with no requests of ours before. */
        internal fun forgetOwn() = synchronized(own) { own.clear() }

        /**
         * The wait for the answer to a plain read of [addrs] addresses sent as [packetBytes]: the request's echo and the
         * answer (6 bytes and one per address) at 4800 baud, 10 bits a byte, plus [QUICK_MARGIN_MS]. 8 addresses: ~0.7 s.
         */
        fun readTimeoutMs(packetBytes: Int, addrs: Int): Long =
            QUICK_MARGIN_MS + (packetBytes + addrs + 6) * 10_000L / 4800

        fun checksum(b: ByteArray, len: Int): Byte {
            var s = 0
            for (i in 0 until len) s += b[i].toInt() and 0xFF
            return s.toByte()
        }

        /** One request as it goes out on the K-line: 80 <dest> F0 <len> <body> <checksum>. */
        fun packet(dest: Int, body: ByteArray): ByteArray {
            val packet = ByteArray(body.size + 5)
            packet[0] = 0x80.toByte()
            packet[1] = dest.toByte()
            packet[2] = 0xF0.toByte()
            packet[3] = body.size.toByte()
            body.copyInto(packet, 4)
            packet[packet.size - 1] = checksum(packet, packet.size - 1)
            return packet
        }
    }
}

/** Tactrix OpenPort 1.3 (M, S and U versions): an FTDI K-line cable with Tactrix product ids. */
object OpenPort13 {
    const val VID = 0x0403
    val PIDS = intArrayOf(0xCC48, 0xCC49, 0xCC4A)

    fun matches(vid: Int, pid: Int) = vid == VID && pid in PIDS
}

/**
 * Plain USB KKL cable (CH340/FTDI/PL2303/CP210x) or OpenPort 1.3: the K-line is the serial port itself, 4800 8N1.
 * DTR and RTS start on (RTS off for the OpenPort 1.3, as RomRaider does); the other combinations are tried
 * while the ECU stays silent, both off being what Windows programs leave them at.
 */
class KklTransport(val port: UsbSerialPort, val openPort13: Boolean = false) : KLineTransport() {
    private val modes = if (openPort13) listOf(true to false, true to true, false to false, false to true)
    else listOf(true to true, false to false, true to false, false to true)
    @Volatile private var mode = 0
    internal val activeLines get() = modes[mode]
    override val name: String
        get() = (if (openPort13) "OpenPort 1.3, K-Line" else "KKL, K-Line") +
            if (mode == 0) "" else modes[mode].let { (d, r) -> ", DTR ${if (d) 1 else 0} RTS ${if (r) 1 else 0}" }
    override val lineModes get() = modes.size
    override val quickAnswers get() = true
    override val requestGapMs get() = REQUEST_GAP_MS
    override val longGapMs get() = LONG_GAP_MS
    private var io: SerialInputOutputManager? = null

    override fun setLineMode(i: Int) {
        mode = i.mod(modes.size)
        val (d, r) = modes[mode]
        runCatching { port.dtr = d }
        runCatching { port.rts = r }
        SsmTrace.log("lines: DTR ${if (d) 1 else 0} RTS ${if (r) 1 else 0}")
    }

    fun open() {
        port.setParameters(4800, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        setLineMode(0)
        io = SerialInputOutputManager(port, object : SerialInputOutputManager.Listener {
            override fun onNewData(data: ByteArray) = onBytes(data)
            override fun onRunError(e: Exception) {
                ioError = e
            }
        }).also { it.readTimeout = 0; it.start() }
    }

    override fun writeRaw(packet: ByteArray) = port.write(packet, 1000)

    override fun breakLine(ms: Long): Boolean = runCatching {
        port.setBreak(true)
        try { Thread.sleep(ms) } finally { port.setBreak(false) }
        true
    }.onFailure { SsmTrace.log("break: $it") }.getOrDefault(false)

    /** Stops reading; the port itself is closed by whoever opened it. */
    override fun close() {
        runCatching { io?.stop() }
    }
}

class SsmClient(val transport: SsmTransport) {
    /** Attached only while this exact client's engine polling session is active. */
    @Volatile internal var onDiagnosticStart: (() -> Unit)? = null


    fun init(dest: Int = ECU): EcuInit? = decodeInit(initDetailed(dest))

    /** A user-requested identity check on an already awake engine must not retry after detachment. */
    internal fun confirmEngine(): EcuInit? = decodeInit(initDetailed(ECU, wakeRetry = false))

    /** Decode the already validated init without sending another request. Keep transport errors in the command queue. */
    internal fun decodeInit(result: SsmExchangeResult): EcuInit? {
        val data = result.bytesOrThrow() ?: return null
        return EcuInit(
            ssmId = data.copyOfRange(1, 4).toHex(),
            romId = data.copyOfRange(4, 9).toHex(),
            capabilities = data.copyOfRange(9, data.size),
        )
    }

    /** Init exchange with the retryable transport outcome preserved for diagnostics and safe retry policy. */
    fun initDetailed(dest: Int = ECU): SsmExchangeResult = initDetailed(dest, wakeRetry = true)

    private fun initDetailed(dest: Int, wakeRetry: Boolean): SsmExchangeResult {
        val (cmd, ok) = if (transport.isCan) 0xAA to 0xEA else 0xBF to 0xFF
        // The engine ECU gets one extra K-line attempt after a safe miss: just woken up, it may let the first request
        // pass unanswered. Do not resend a refusal, passive/busy line, pending timeout or I/O error.
        var result = transport.exchangeDetailed(dest, byteArrayOf(cmd.toByte()))
        if (wakeRetry && result !is SsmExchangeResult.Reply && !transport.isCan && dest == ECU && result.allowsReadRepeat(kline = true)) {
            result = transport.exchangeDetailed(dest, byteArrayOf(cmd.toByte()))
        }
        if (result !is SsmExchangeResult.Reply) return result
        val data = result.bytes
        if (data.size < 9 || data[0] != ok.toByte()) {
            return SsmExchangeResult.Malformed("SSM init response must be $ok plus at least 8 identity bytes")
        }
        return result
    }

    /** The engine unit's own limit of addresses per request, learnt this connection; 0 while it takes the cable's. */
    @Volatile var ecuReadLimit = 0
        private set
    private var longMisses = 0
    /** The most addresses one request to the engine unit has had answered on this client (see [readChunk]'s retry). */
    @Volatile private var provenChunk = 0

    /**
     * The limit learnt on an earlier connection to the same ECU this session ([SsmClient] is made anew for each one):
     * a Legacy BP learnt 25 → 12 → 8 again after every reconnect, two more 2 s timeouts each step.
     */
    fun presetReadLimit(limit: Int) {
        if (limit <= 0 || ecuReadLimit > 0) return
        ecuReadLimit = limit.coerceAtLeast(MIN_SPLIT)
        provenChunk = maxOf(provenChunk, ecuReadLimit)
    }

    private fun step(dest: Int): Int {
        val max = transport.maxReadAddrs.coerceAtLeast(1)
        return if (dest == ECU && ecuReadLimit > 0) minOf(ecuReadLimit, max) else max
    }

    /**
     * Some engine units take only so many addresses in one request and never answer a longer one: a Legacy GT 2004
     * (ROM 3C04504316) let all 64 of 1.0's list pass in silence, every cycle a 2 s timeout, while one by one they all
     * answered. Two such misses in a row: half as many per request, down to [MIN_SPLIT], for this connection.
     */
    fun read(addresses: IntArray, dest: Int = ECU, checkCancelled: () -> Unit = {}): ByteArray? =
        readDetailed(addresses, dest, checkCancelled).bytesOrThrow()

    /** A read with its terminal transport/ECU outcome preserved for retry policy and Learning recovery. */
    fun readDetailed(addresses: IntArray, dest: Int = ECU, checkCancelled: () -> Unit = {}): SsmExchangeResult {
        checkCancelled()
        val step = step(dest)
        val whole = readSplitDetailed(addresses, dest, step, checkCancelled)
        if (whole is SsmExchangeResult.Reply) {
            if (dest == ECU && minOf(addresses.size, step) > MIN_SPLIT) longMisses = 0
            return whole
        }
        checkCancelled()
        // A refusal, malformed reply, passive bus or adapter problem is not evidence of an ECU request-size limit.
        if (!whole.allowsReadRetry()) return whole
        val size = minOf(addresses.size, step)
        if (dest != ECU || transport.passive || size <= MIN_SPLIT || transport.maxReadAddrs <= MIN_SPLIT) return whole
        // a mute ECU lets every request pass, short or long: nothing to learn from it (a Legacy BP went 25 → 12 → 8
        // this way and read by 8 for the rest of the drive, although its 33-address stream worked)
        if ((transport as? KLineTransport)?.ecuMute() == true) { longMisses = 0; return whole }
        if (++longMisses < 2) return whole
        longMisses = 0
        val limit = (size / 2).coerceAtLeast(MIN_SPLIT)
        // kept only when the shorter requests do get answers: an ECU silent to them too is not over a limit
        val parts = readSplitDetailed(addresses, dest, limit, checkCancelled)
        if (parts !is SsmExchangeResult.Reply) return parts
        ecuReadLimit = limit
        SsmTrace.log("ECU: no answer to $size addresses in one request, reading by $ecuReadLimit")
        return parts
    }

    /**
     * [n] bytes from [addr] in one block (A0): the last resort of a list that [read] could not get, for a unit that
     * serves an area whole and refuses it address by address. Null when it is refused or not answered, or the answer
     * is not exactly [n] bytes.
     */
    fun readBlock(addr: Int, n: Int, dest: Int = ECU, checkCancelled: () -> Unit = {}): ByteArray? {
        return readBlockDetailed(addr, n, dest, checkCancelled).bytesOrThrow()
    }

    /** One A0 block read, retaining an explicit ECU refusal or malformed payload. */
    fun readBlockDetailed(addr: Int, n: Int, dest: Int = ECU, checkCancelled: () -> Unit = {}): SsmExchangeResult {
        checkCancelled()
        if (n !in 1..BLOCK_MAX) return SsmExchangeResult.Malformed("A0 block length outside 1..$BLOCK_MAX")
        val result = transport.exchangeDetailed(dest, blockBody(addr, n))
        checkCancelled()
        if (result !is SsmExchangeResult.Reply) return result
        val data = result.bytes
        if (data.size != 1 + n || data[0] != 0xE0.toByte()) {
            return SsmExchangeResult.Malformed("A0 response must be E0 plus exactly $n data bytes")
        }
        return SsmExchangeResult.Reply(data.copyOfRange(1, data.size))
    }

    /** In even parts of at most [step]: 33 by 12 is 11+11+11, by 8 it is 6+6+7+7+7 (not 8+8+8+8+1). */
    private fun readSplitDetailed(addresses: IntArray, dest: Int, step: Int, checkCancelled: () -> Unit): SsmExchangeResult {
        checkCancelled()
        if (addresses.size <= step) return readChunkDetailed(addresses, dest, checkCancelled)
        val parts = (addresses.size + step - 1) / step
        val out = java.io.ByteArrayOutputStream(addresses.size)
        var from = 0
        for (p in 0 until parts) {
            checkCancelled()
            val n = (addresses.size - from) / (parts - p)
            val part = readChunkDetailed(addresses.copyOfRange(from, from + n), dest, checkCancelled)
            if (part !is SsmExchangeResult.Reply) return part
            out.write(part.bytes)
            from += n
        }
        return SsmExchangeResult.Reply(out.toByteArray())
    }

    /**
     * [n] addresses answered in one request (a stream frame): a lower limit learnt earlier was wrong, the ECU mute
     * a moment then. Requests go whole again; a real limit is learnt anew.
     */
    private fun proven(n: Int) {
        if (n > provenChunk) provenChunk = n
        if (ecuReadLimit in 1 until n) {
            SsmTrace.log("ECU: $n addresses answered in one request, no longer reading by $ecuReadLimit")
            ecuReadLimit = 0
        }
    }

    /**
     * One request, asked once more when the engine unit lets it pass although it has answered as many addresses before:
     * a Legacy BP lost one request in ten at random, and a read in several parts lost the whole cycle with any of them.
     * Not the first long request (that one may be over the unit's limit, see [read]), not a cable of one address
     * per request (ELM) nor while another tester talks.
     */
    private fun readChunkDetailed(addresses: IntArray, dest: Int, checkCancelled: () -> Unit): SsmExchangeResult {
        checkCancelled()
        val first = readOnceDetailed(addresses, dest, checkCancelled)
        if (first is SsmExchangeResult.Reply) {
            if (dest == ECU && addresses.size > provenChunk) provenChunk = addresses.size
            return first
        }
        if (!first.allowsReadRepeat(kline = !transport.isCan)) return first
        if (dest != ECU || addresses.size > provenChunk || transport.passive || transport.maxReadAddrs <= MIN_SPLIT) return first
        return readOnceDetailed(addresses, dest, checkCancelled)
    }

    /** The gentle poller queues and spaces each exchange itself. Never retry or learn a size limit here. */
    internal fun readPollOnce(addresses: IntArray): ByteArray? {
        require(!transport.isCan && addresses.size in 1..minOf(MIN_SPLIT, step(ECU)))
        return readOnceDetailed(addresses, ECU) {}.bytesOrThrow()
    }

    private fun readOnceDetailed(addresses: IntArray, dest: Int, checkCancelled: () -> Unit): SsmExchangeResult {
        checkCancelled()
        val request = readBody(addresses, 0x00)
        val result = transport.exchangeDetailed(dest, request)
        checkCancelled()
        if (result !is SsmExchangeResult.Reply) return result
        val data = result.bytes
        // exactly one byte per address: a longer E8 frame is the stream's or another request's answer, not ours
        if (data.isEmpty() || data[0] != 0xE8.toByte() || data.size != 1 + addresses.size) {
            return SsmExchangeResult.Malformed("A8 response must be E8 plus exactly ${addresses.size} data bytes")
        }
        return SsmExchangeResult.Reply(data.copyOfRange(1, 1 + addresses.size))
    }

    /** A8 <mode> aaa aaa …: mode 0 is one answer, 1 the continuous one. */
    private fun readBody(addresses: IntArray, mode: Int): ByteArray {
        val body = ByteArray(2 + addresses.size * 3)
        body[0] = 0xA8.toByte()
        body[1] = mode.toByte()
        addresses.forEachIndexed { i, a ->
            body[2 + i * 3] = (a shr 16).toByte()
            body[3 + i * 3] = (a shr 8).toByte()
            body[4 + i * 3] = a.toByte()
        }
        return body
    }

    /**
     * K-line only: the engine unit answers [addresses] over and over by itself (see [KLineTransport.startStream]),
     * [onValues] gets the bytes of each answer in their order. False when the cable can't or the list is too long
     * for one request.
     */
    fun startStream(addresses: IntArray, onValues: (ByteArray) -> Unit): Boolean {
        val kt = transport as? KLineTransport ?: return false
        if (addresses.isEmpty() || addresses.size > kt.maxReadAddrs) return false
        return kt.startStream(ECU, readBody(addresses, 0x01)) { b ->
            if (b.size == 1 + addresses.size && b[0] == 0xE8.toByte()) {
                proven(addresses.size)
                onValues(b.copyOfRange(1, 1 + addresses.size))
            }
        }
    }

    fun stopStream() = (transport as? KLineTransport)?.stopStream()

    /** The stream still runs: no other request has stopped it. */
    val streaming: Boolean get() = (transport as? KLineTransport)?.streaming == true

    /** SSM2 single write (B8), with the ECU/adapter outcome preserved. A write is never retried. */
    fun writeDetailed(address: Int, value: Int, dest: Int = ECU): SsmExchangeResult {
        val result = transport.exchangeDetailed(dest, writeBody(address, value))
        if (result !is SsmExchangeResult.Reply) return result
        val data = result.bytes
        // F8 acknowledges exactly one byte. Trailing bytes must not turn a malformed acknowledgement into success.
        if (data.size != 2 || data[0] != 0xF8.toByte()) {
            return SsmExchangeResult.Malformed("B8 response must be F8 plus exactly one echoed byte")
        }
        return SsmExchangeResult.Reply(byteArrayOf(data[1]))
    }

    /** Nullable compatibility projection: transport I/O failures still propagate as the original IOException. */
    fun write(address: Int, value: Int, dest: Int = ECU): Int? = when (val result = writeDetailed(address, value, dest)) {
        is SsmExchangeResult.Reply -> result.bytes.single().toInt() and 0xFF
        is SsmExchangeResult.TransportFailure -> throw result.error
        else -> null
    }

    fun close() = transport.close()

    companion object {
        const val ECU = 0x10
        const val TCU = 0x18
        /** The fewest addresses per request [read] goes down to. */
        const val MIN_SPLIT = 8
        /** The most bytes one block is asked for: the request counts them less one, in a byte. */
        const val BLOCK_MAX = 256

        /** A0 <address, 3 bytes> <n − 1>: [n] bytes read as one block, answered with E0. */
        fun blockBody(addr: Int, n: Int) = byteArrayOf(
            0xA0.toByte(), 0x00,
            (addr shr 16).toByte(), (addr shr 8).toByte(), addr.toByte(),
            (n - 1).toByte(),
        )

        /** B8 <address, 3 bytes> <value>: one byte written, the way FreeSSM's writeDatabyte sends it. */
        fun writeBody(address: Int, value: Int) = byteArrayOf(
            0xB8.toByte(),
            (address shr 16).toByte(), (address shr 8).toByte(), address.toByte(),
            value.toByte(),
        )
    }
}

fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it.toInt() and 0xFF) }

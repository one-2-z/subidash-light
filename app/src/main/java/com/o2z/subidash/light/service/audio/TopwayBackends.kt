package com.o2z.subidash.light.service.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Message
import com.o2z.subidash.light.service.RadioState
import com.o2z.subidash.light.ssm.SsmTrace
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/*
 * Topway's TWUtil, EXPERIMENTAL and never run on a unit. The write calls are as the stock radio makes them; what the
 * unit answers with isn't known, so the frequency is taken only from a message of the radio's channel (1026) that
 * carries something that is a frequency. The channels are opened only when the driver picks the radio (a crash in
 * the open leaves the mark of [TwMark]), kept while it plays and closed again by [TopwayRadio.off]. [caps] stays
 * empty until such a report has been seen: a unit that says nothing gets internet radio.
 */
internal const val TOPWAY_CLASS = "android.tw.john.TWUtil"
private const val TW_TUNE = 1026
private const val TW_SEEK = 1025
private const val TW_SOURCE = 769
private const val TW_SOURCE_HI = 40465
// TWUtil's reflected registration key is a vendor contract; changing it can break callbacks on the head unit.
private const val TW_HANDLER_NAME = "carpulse"

/**
 * TWUtil is supplied by the firmware. Both callers run behind TwMark on a worker thread.
 * Resolve close before acquiring any channels so an incompatible implementation can't strand them.
 */
internal class TopwayChannels(cls: Class<*> = Class.forName(TOPWAY_CLASS)) {
    private val openMethod = cls.getMethod("open", ShortArray::class.java)
    private val closeMethod = cls.getMethod("close")
    val util: Any = cls.getConstructor(Int::class.javaPrimitiveType).newInstance(1)

    fun open(): Int = try {
        openMethod.invoke(util, shortArrayOf(265, 513, 769, 1025, 1026, 1028, 1029, 1030)) as Int
    } catch (failure: Throwable) {
        // The native call may have acquired channels before failing or returning a malformed answer.
        runCatching { close() }
        throw failure
    }

    fun close() { closeMethod.invoke(util) }

    /** Only a successful open owns the channels. A busy stock radio must be left alone. */
    fun probe(): Int = open().also { if (it == 0) close() }
}

/** The detection probe only needs open/close. Playback must be able to send commands and detach its callback. */
internal class TopwayPlayback(private val channels: TopwayChannels = TopwayChannels()) {
    private val util = channels.util
    private val cls = util.javaClass
    private val writeMethod = cls.getMethod("write", Integer.TYPE, Integer.TYPE, Integer.TYPE)
    private val addHandler = cls.getMethod("addHandler", String::class.java, Handler::class.java)
    private val removeHandler = cls.getMethod("removeHandler", String::class.java)
    private val startMethod = cls.getMethod("start")

    fun open() = channels.open()

    fun start(handler: Handler) {
        addHandler.invoke(util, TW_HANDLER_NAME, handler)
        startMethod.invoke(util)
    }

    fun write(what: Int, a: Int, b: Int) { writeMethod.invoke(util, what, a, b) }

    fun close() {
        runCatching { removeHandler.invoke(util, TW_HANDLER_NAME) }
        runCatching { channels.close() }
    }
}

class TopwayRadio(private val ctx: Context) : RadioBackend {
    private val capsState = MutableStateFlow(emptySet<RadioCap>())
    override val capsFlow: StateFlow<Set<RadioCap>> = capsState.asStateFlow()
    override val tryable = true
    private val st = MutableStateFlow(RadioState())
    override val state: StateFlow<RadioState> = st.asStateFlow()
    private val running = MutableStateFlow(false)
    override val active: StateFlow<Boolean> = running.asStateFlow()

    @Volatile private var tw: TopwayPlayback? = null
    private var seen = 0
    /** Counts the valid frequency reports; a state seen before a command can't confirm it. */
    private val reports = AtomicInteger()
    private val opening = AtomicBoolean(false)
    @Volatile private var first = CompletableDeferred<Unit>()

    private fun write(what: Int, a: Int, b: Int): Boolean {
        val t = tw ?: return false
        return runCatching { t.write(what, a, b) }
            .onFailure { SsmTrace.log("topway: write $what failed: $it", keep = true) }
            .isSuccess
    }

    /** A message of the unit: the first few go to the log, so the format can be learned from a real unit. */
    private fun onMessage(m: Message) {
        if (seen < 12) { seen++; SsmTrace.log("topway: msg what=${m.what} arg1=${m.arg1} arg2=${m.arg2}", keep = true) }
        if (m.what != TW_TUNE) return
        val f = listOf(m.arg2, m.arg1).firstNotNullOfOrNull { tsNormFreq(it) } ?: return
        st.value = st.value.copy(freq = f, band = if (f >= 8750) 65536 else 0)
        reports.incrementAndGet()
        first.complete(Unit)
    }

    /** Opens the channels (they fail while the stock radio holds them) and waits for the unit's first frequency. */
    override suspend fun on() {
        if (tw != null) { write(TW_SOURCE, 192, 1); write(TW_SOURCE_HI, 192, 1); return }
        if (!opening.compareAndSet(false, true)) return
        try {
            if (!TwMark.due(ctx)) { SsmTrace.log("topway: the last open didn't come back, not tried", keep = true); return }
            first = CompletableDeferred()
            val opened = withContext(Dispatchers.IO) { openWithin(5000) }
            if (opened == null) return
            tw = opened
            write(TW_SOURCE, 192, 1)
            write(TW_SOURCE_HI, 192, 1)
            if (withTimeoutOrNull(2500) { first.await() } == null) {
                SsmTrace.log("topway: no frequency report, radio left alone", keep = true)
                off()
                return
            }
            capsState.value = setOf(RadioCap.TUNE, RadioCap.SEEK)
            running.value = true
        } finally {
            opening.set(false)
        }
    }

    /** The open on its own thread with a limit; the mark stays if it doesn't come back, so a hang isn't repeated. */
    private suspend fun openWithin(limitMs: Long): TopwayPlayback? {
        val done = CompletableDeferred<TopwayPlayback?>()
        val gate = Any()
        var abandoned = false
        TwMark.begin(ctx)
        val t = Thread({
            var opened: TopwayPlayback? = null
            try {
                val playback = TopwayPlayback()
                val code = playback.open()
                if (code != 0) {
                    SsmTrace.log("topway: open answered $code, radio left alone", keep = true)
                } else {
                    opened = playback
                    val h = object : Handler(Looper.getMainLooper()) { override fun handleMessage(msg: Message) { onMessage(msg) } }
                    playback.start(h)
                }
            } catch (e: Throwable) {
                SsmTrace.log("topway: open failed: $e", keep = true)
                opened?.close()
                opened = null
            }
            TwMark.end(ctx)
            val closeLate = synchronized(gate) {
                if (abandoned) true else { done.complete(opened); false }
            }
            if (closeLate) opened?.close()
        }, "tw-open")
        t.isDaemon = true
        t.start()
        var adopted = false
        try {
            val got = withTimeoutOrNull(limitMs) { done.await() }
            if (got != null) {
                adopted = true
                return got
            }
            val completedBeforeAbandon = synchronized(gate) {
                abandoned = true
                done.isCompleted
            }
            if (completedBeforeAbandon) {
                val completed = done.await()
                adopted = true
                return completed
            }
            return null
        } finally {
            // Cancellation is also abandonment. If the worker already published, this side owns closing it;
            // otherwise the worker observes abandoned under the same gate and closes its late result.
            if (!adopted) {
                val completedBeforeAbandon = synchronized(gate) {
                    abandoned = true
                    done.isCompleted
                }
                if (completedBeforeAbandon) withContext(NonCancellable) { done.await()?.close() }
            }
        }
    }

    /** Source off, handler removed, channels closed: the stock radio can have them again. */
    override suspend fun off() {
        val t = tw ?: return
        withContext(Dispatchers.IO) {
            write(TW_SOURCE, 192, 0)
            write(TW_SOURCE_HI, 192, 129)
            tw = null
            t.close()
        }
        running.value = false
        capsState.value = emptySet()
        st.value = RadioState()
    }

    override suspend fun tune(f: Int): Boolean {
        if (tw == null) return false
        val tol = tuneTolerance(f)
        val before = reports.get()
        val sent = withContext(Dispatchers.IO) { write(TW_TUNE, 255, f) }
        if (!sent) return false
        // only a report of the unit that came after the command counts
        return withTimeoutOrNull(2500) {
            while (!readBackConfirms(f, st.value.freq.takeIf { it > 0 }, tol, before, reports.get())) delay(100)
            true
        } == true
    }

    override fun seek(up: Boolean) { audioScope.launch(Dispatchers.IO) { write(TW_SEEK, 1, if (up) 1 else 0) } }
    override fun band(b: Int) {}
}

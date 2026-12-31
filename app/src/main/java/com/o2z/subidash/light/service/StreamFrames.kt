package com.o2z.subidash.light.service

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/** One inbox per live SSM session. A late callback belongs to the exact stream that installed it. */
internal class StreamFrames(
    private val discard: () -> Unit,
    private val clock: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) {
    data class Frame(val bytes: ByteArray, val receivedMs: Long)
    private val frames = Channel<Frame>(Channel.CONFLATED, onUndeliveredElement = { discard() })
    private var generation = 0L

    @Synchronized fun reset() {
        generation++
        while (frames.tryReceive().isSuccess) discard()
    }

    @Synchronized fun begin(): (ByteArray) -> Unit {
        reset()
        val active = generation
        return { bytes ->
            val at = clock()
            synchronized(this) {
                if (active == generation) frames.trySend(Frame(bytes, at)) else discard()
            }
        }
    }

    /** Diagnostics can stop a stream while the owner waits. Recheck its state without sending a probe. */
    suspend fun receive(running: () -> Boolean): Frame? = withTimeoutOrNull(1500L) {
        while (running()) {
            val frame = withTimeoutOrNull(100L) { frames.receive() } ?: continue
            if (running()) return@withTimeoutOrNull frame
            discard()
            break
        }
        null
    }
}

/** Allow one unpenalised restart near a measured engine start, never a permanent ROM exemption. */
internal class CrankWindow {
    private var stoppedAt: Long? = null
    private var graceUntil: Long? = null
    private var cranking = false

    fun observe(rpm: Int?, now: Long) {
        when {
            rpm == null -> return
            rpm == 0 -> {
                stoppedAt = now
                cranking = false
            }
            rpm in 1..400 -> {
                if (!cranking) graceUntil = now + 3_000
                cranking = true
            }
            rpm > 400 -> {
                if (!cranking && stoppedAt?.let { now - it in 0L..3_000L } == true) graceUntil = now + 3_000
                stoppedAt = null
                cranking = false
            }
        }
    }

    /** Inspecting an optional-list miss must leave the allowance for the actual base restart. */
    fun active(now: Long): Boolean = graceUntil?.let { now in (it - 3_000)..it } == true

    fun consume(now: Long): Boolean {
        val allowed = active(now)
        graceUntil = null
        return allowed
    }
}

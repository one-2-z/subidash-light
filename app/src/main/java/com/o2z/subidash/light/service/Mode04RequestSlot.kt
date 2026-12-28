package com.o2z.subidash.light.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.o2z.subidash.light.ui.DtcClearOutcome

/** Single-flight hand-off for a service-owned Mode 04 operation. The slot stays occupied after claim. */
internal class Mode04RequestSlot {
    private val mutex = Mutex()
    internal enum class Phase { IDLE, QUEUED, EXECUTING }
    private data class State(val request: CompletableDeferred<DtcClearOutcome>?, val owner: Any?, val phase: Phase)
    @Volatile private var state = State(null, null, Phase.IDLE)

    suspend fun enqueue(next: CompletableDeferred<DtcClearOutcome>, owner: Any): Boolean = mutex.withLock {
        if (state.request?.isCompleted == false) return@withLock false
        state = State(next, owner, Phase.QUEUED)
        true
    }

    suspend fun claim(owner: Any): CompletableDeferred<DtcClearOutcome>? = mutex.withLock {
        val current = state.request?.takeUnless { it.isCompleted } ?: return@withLock null
        if (state.phase != Phase.QUEUED || state.owner !== owner) return@withLock null
        state = State(current, owner, Phase.EXECUTING)
        current
    }

    /** UI-owned direct OBD requests claim their exact deferred after capturing the currently published OBD handle. */
    suspend fun claim(candidate: CompletableDeferred<DtcClearOutcome>): Any? = mutex.withLock {
        val current = state
        if (current.request !== candidate || current.phase != Phase.QUEUED) return@withLock null
        state = State(candidate, current.owner, Phase.EXECUTING)
        current.owner
    }

    /** One volatile snapshot avoids transient or contradictory QUEUED/EXECUTING observations. */
    fun phase(candidate: CompletableDeferred<DtcClearOutcome>): Phase = state.let {
        if (it.request === candidate) it.phase else Phase.IDLE
    }

    suspend fun complete(candidate: CompletableDeferred<DtcClearOutcome>, outcome: DtcClearOutcome) = mutex.withLock {
        candidate.complete(outcome)
        if (state.request === candidate) {
            state = State(null, null, Phase.IDLE)
        }
    }

    /** A session teardown completes only its own queued request as unattempted; EXECUTING remains service-owned. */
    suspend fun retireQueued(owner: Any): Boolean = mutex.withLock {
        val current = state
        if (current.owner !== owner || current.phase != Phase.QUEUED) return@withLock false
        current.request?.complete(DtcClearOutcome.NOT_SENT)
        state = State(null, null, Phase.IDLE)
        true
    }

    /** A timed-out/cancelled caller may withdraw only work the service has not claimed. */
    suspend fun abandonQueued(candidate: CompletableDeferred<DtcClearOutcome>): Boolean = mutex.withLock {
        if (state.request === candidate && state.phase == Phase.QUEUED) {
            state = State(null, null, Phase.IDLE)
            true
        } else false
    }
}

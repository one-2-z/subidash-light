package com.o2z.subidash.light.service

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Serializes ownership of the physical diagnostic adapter across overlapping Android service instances. */
internal class AdapterSessionLease {
    private val mutex = Mutex()

    suspend fun <T> withLease(block: suspend () -> T): T = mutex.withLock { block() }

    /** Only bound the wait for ownership. Never time out a running operation or its cleanup. */
    suspend fun <T : Any> withLeaseOrNull(waitMs: Long, block: suspend () -> T): T? {
        var acquired = false
        try {
            val ready = withTimeoutOrNull(waitMs) {
                mutex.lock()
                acquired = true
                true
            }
            return if (ready == true) block() else null
        } finally {
            if (acquired) mutex.unlock()
        }
    }
}

/** Process-wide: a replacement EcuService must wait until the previous instance has left its adapter session. */
internal val ecuAdapterSessionLease = AdapterSessionLease()

/** Generation-checked release/reconnect transitions; stale coroutine continuations cannot undo a newer choice. */
internal class AdapterLifecycleGate(initiallyReleased: Boolean = false) {
    class Transition internal constructor(val generation: Long, val released: Boolean)

    private var generation = 0L
    private var released = initiallyReleased

    @Synchronized fun snapshot() = Transition(generation, released)

    @Synchronized
    fun transition(toReleased: Boolean, applyState: () -> Unit): Transition? {
        if (released == toReleased) return null
        released = toReleased
        val token = Transition(++generation, released)
        applyState()
        return token
    }

    @Synchronized
    fun isCurrent(token: Transition): Boolean = generation == token.generation && released == token.released

    @Synchronized
    fun runIfCurrent(token: Transition, action: () -> Unit): Boolean {
        if (generation != token.generation || released != token.released) return false
        action()
        return true
    }
}

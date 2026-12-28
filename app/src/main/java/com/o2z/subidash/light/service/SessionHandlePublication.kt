package com.o2z.subidash.light.service

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serializes publication and owner-checked retirement of one session's shared handle. */
internal class SessionHandlePublication<H : Any, O : Any>(
    private val owner: O,
    private val mutex: Mutex,
    private val currentHandle: () -> H?,
    private val currentOwner: () -> O?,
    private val publishHandle: (H?, O?) -> Unit,
    private val retireQueued: suspend (H) -> Unit,
    private val closeHandle: (H) -> Unit,
) {
    suspend fun publish(handle: H) = mutex.withLock { publishLocked(handle) }

    /** Call only while holding [mutex]. */
    suspend fun publishLocked(handle: H) {
        currentHandle()?.takeIf { it !== handle }?.let { retireQueued(it) }
        publishHandle(handle, owner)
    }

    suspend fun detach(
        expected: H,
        beforeDetach: () -> Boolean = { true },
        close: () -> Unit,
    ): Boolean = mutex.withLock { detachLocked(expected, beforeDetach, close) }

    /** Call only while holding [mutex]. */
    fun ownsLocked(expected: H): Boolean =
        currentHandle() === expected && currentOwner() === owner

    /** Call only while holding [mutex]. The close callback runs after unpublication. */
    suspend fun detachLocked(
        expected: H,
        beforeDetach: () -> Boolean = { true },
        close: () -> Unit,
    ): Boolean {
        if (!beforeDetach() || !ownsLocked(expected)) return false
        retireQueued(expected)
        publishHandle(null, null)
        close()
        return true
    }

    /** Retires the transport even if this session has already lost publication ownership. */
    suspend fun retireTransport(expected: H?, close: () -> Unit) = mutex.withLock {
        if (currentOwner() === owner && currentHandle() === expected) {
            expected?.let { retireQueued(it) }
            publishHandle(null, null)
        }
        close()
    }

    /** Call only while holding [mutex]; does not close the handle. */
    suspend fun unpublishOwnedLocked(): Boolean {
        if (currentOwner() !== owner) return false
        currentHandle()?.let { retireQueued(it) }
        publishHandle(null, null)
        return true
    }

    /** Call only while holding [mutex]. Retires queued one-off work but leaves final close to the adapter owner. */
    suspend fun retireQueuedOwnedLocked(): Boolean {
        if (currentOwner() !== owner) return false
        currentHandle()?.let { retireQueued(it) }
        return true
    }

    suspend fun closeOwned() = mutex.withLock {
        if (currentOwner() !== owner) return@withLock false
        val dying = currentHandle()
        dying?.let { retireQueued(it) }
        publishHandle(null, null)
        runCatching { dying?.let(closeHandle) }
        true
    }

}

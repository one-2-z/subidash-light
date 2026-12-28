package com.o2z.subidash.light.service

import kotlinx.coroutines.CompletableDeferred

/** Tracks every service instance until its asynchronous shutdown has fully finished. */
internal class ServiceShutdownBarrier {
    private val lock = Any()
    private val pending = LinkedHashSet<CompletableDeferred<Unit>>()

    /** Register at instance construction, before Android can publish it as the active service. */
    fun register(): CompletableDeferred<Unit> = CompletableDeferred<Unit>().also { ticket ->
        synchronized(lock) { pending.add(ticket) }
    }

    /** Complete only after this instance's scope children and owned resources have shut down. */
    fun complete(ticket: CompletableDeferred<Unit>) {
        val removed = synchronized(lock) { pending.remove(ticket) }
        if (removed) ticket.complete(Unit)
    }

    fun hasPending(): Boolean = synchronized(lock) { pending.isNotEmpty() }

    /** Wait for all instances known now, including instances that replaced one another. */
    suspend fun awaitAll() {
        while (true) {
            val snapshot = synchronized(lock) { pending.toList() }
            if (snapshot.isEmpty()) return
            snapshot.forEach { it.await() }
        }
    }

    /** A new service waits for every predecessor but must not wait for its own shutdown ticket. */
    suspend fun awaitPredecessors(ticket: CompletableDeferred<Unit>) {
        while (true) {
            val snapshot = synchronized(lock) { pending.filter { it !== ticket } }
            if (snapshot.isEmpty()) return
            snapshot.forEach { it.await() }
        }
    }
}

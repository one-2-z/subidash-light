package com.o2z.subidash.light.service

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Serializes the short EcuService startup phase with a database/file restore.
 *
 * The service holds the gate only while installing its process-wide observers and workers; it does not
 * hold it for the lifetime of the service. Restore holds it from before stopping the service until the
 * replacement files are committed (or rollback has finished).
 */
internal object ServiceRestoreAdmission {
    private val mutex = Mutex()

    suspend fun <T> duringServiceInitialization(block: suspend () -> T): T =
        mutex.withLock { block() }

    suspend fun acquireForRestore(): Lease {
        mutex.lock()
        return Lease()
    }

    /** No queued simulation may start later as a side effect of a restore or a sticky service restart. */
    fun tryForSimulation(): Lease? = tryForFirmware()

    fun tryForFirmware(): Lease? = if (mutex.tryLock()) Lease() else null

    class Lease internal constructor() : AutoCloseable {
        private var released = false

        @Synchronized
        override fun close() {
            if (released) return
            released = true
            mutex.unlock()
        }
    }
}

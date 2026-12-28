package com.o2z.subidash.light.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceShutdownBarrierTest {
    @Test fun restoreWaitsForOldShutdownEvenAfterAReplacementBecomesActive() = runBlocking {
        val barrier = ServiceShutdownBarrier()
        val oldServiceShutdown = barrier.register()
        val replacementShutdown = barrier.register()
        var activeService = "old"
        assertEquals("old", activeService)
        activeService = "replacement"
        assertEquals("replacement", activeService)

        // The old instance is no longer active, but its scope children/logger shutdown are still pending.
        val restore = async { barrier.awaitAll() }
        yield()
        assertFalse(restore.isCompleted)

        // The replacement can finish first; that must not hide the predecessor from the restore barrier.
        barrier.complete(replacementShutdown)
        yield()
        assertFalse("restore passed while the old service was still shutting down", restore.isCompleted)

        barrier.complete(oldServiceShutdown)
        restore.await()
        assertTrue(restore.isCompleted)
    }

    @Test fun replacementWaitsForPredecessorsButNotItsOwnShutdownTicket() = runBlocking {
        val barrier = ServiceShutdownBarrier()
        val old = barrier.register()
        val replacement = barrier.register()
        var started = false

        val startup = async {
            ServiceRestoreAdmission.duringServiceInitialization {
                barrier.awaitPredecessors(replacement)
                started = true
            }
        }
        yield()
        assertFalse("replacement installed workers before predecessor shutdown", started)

        barrier.complete(old)
        startup.await()
        assertTrue(started)
        assertFalse(replacement.isCompleted)
    }
}

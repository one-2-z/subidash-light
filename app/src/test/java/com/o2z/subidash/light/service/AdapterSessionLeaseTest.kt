package com.o2z.subidash.light.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdapterSessionLeaseTest {
    @Test fun aNewServiceSessionWaitsUntilThePreviousSessionReleasesTheAdapter() = runBlocking {
        val lease = AdapterSessionLease()
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val secondEntered = CompletableDeferred<Unit>()

        val first = async {
            lease.withLease {
                firstEntered.complete(Unit)
                releaseFirst.await()
                "first"
            }
        }
        firstEntered.await()
        val second = async {
            lease.withLease {
                secondEntered.complete(Unit)
                "second"
            }
        }
        yield()
        assertFalse("replacement entered while the old session still owned the adapter", secondEntered.isCompleted)

        releaseFirst.complete(Unit)
        assertEquals("first", first.await())
        assertEquals("second", second.await())
        assertTrue(secondEntered.isCompleted)
    }

    @Test fun cancellingAnOwnerReleasesTheAdapterLease() = runBlocking {
        val lease = AdapterSessionLease()
        val entered = CompletableDeferred<Unit>()
        val owner = async {
            lease.withLease {
                entered.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            }
        }
        entered.await()
        owner.cancelAndJoin()

        var acquired = false
        lease.withLease { acquired = true }
        assertTrue(acquired)
    }

    @Test fun staleReleaseContinuationCannotOverrideAReconnect() {
        val gate = AdapterLifecycleGate()
        val release = gate.transition(toReleased = true) {}
        assertNotNull(release)
        val reconnect = gate.transition(toReleased = false) {}
        assertNotNull(reconnect)
        assertFalse(gate.isCurrent(release!!))
        assertTrue(gate.isCurrent(reconnect!!))
        assertFalse(gate.runIfCurrent(release) { throw AssertionError("stale release must not run") })
    }

    @Test fun aLaterReleaseInvalidatesAQueuedReconnect() {
        val gate = AdapterLifecycleGate()
        val release = gate.transition(toReleased = true) {}
        val reconnect = gate.transition(toReleased = false) {}
        val releaseAgain = gate.transition(toReleased = true) {}
        assertNotNull(release)
        assertNotNull(reconnect)
        assertNotNull(releaseAgain)
        assertFalse(gate.isCurrent(reconnect!!))
        assertTrue(gate.isCurrent(releaseAgain!!))
        assertNull(gate.transition(toReleased = true) {})
    }

    @Test fun lifecycleGateStartsFromThePersistedServiceReleaseState() {
        val gate = AdapterLifecycleGate(initiallyReleased = true)
        assertNull("already-released state must not schedule a duplicate release", gate.transition(toReleased = true) {})
        val reconnect = gate.transition(toReleased = false) {}
        assertNotNull(reconnect)
        assertTrue(gate.isCurrent(reconnect!!))
    }
}

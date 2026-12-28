package com.o2z.subidash.light.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import com.o2z.subidash.light.ui.DtcClearOutcome
import com.o2z.subidash.light.ssm.Obd2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Mode04RequestSlotTest {
    @Test fun concurrentEnqueueHasExactlyOneOwner() = runBlocking {
        val slot = Mode04RequestSlot()
        val owner = Any()
        val a = CompletableDeferred<DtcClearOutcome>()
        val b = CompletableDeferred<DtcClearOutcome>()
        val results = listOf(async { slot.enqueue(a, owner) }, async { slot.enqueue(b, owner) }).map { it.await() }

        assertEquals(1, results.count { it })
        assertEquals(1, results.count { !it })
        val claimed = slot.claim(owner)
        assertTrue(claimed === a || claimed === b)
        slot.complete(claimed!!, DtcClearOutcome.ACCEPTED)
    }

    @Test fun executingRequestKeepsTheSlotUntilCompletion() = runBlocking {
        val slot = Mode04RequestSlot()
        val owner = Any()
        val first = CompletableDeferred<DtcClearOutcome>()
        val second = CompletableDeferred<DtcClearOutcome>()

        assertTrue(slot.enqueue(first, owner))
        assertSame(first, slot.claim(owner))
        assertEquals(Mode04RequestSlot.Phase.EXECUTING, slot.phase(first))
        assertFalse("a second request must not replace an executing operation", slot.enqueue(second, owner))

        slot.complete(first, DtcClearOutcome.ACCEPTED)
        assertEquals(DtcClearOutcome.ACCEPTED, first.await())
        assertTrue(slot.enqueue(second, owner))
        assertSame(second, slot.claim(owner))
        slot.complete(second, DtcClearOutcome.UNKNOWN)
    }

    @Test fun timeoutCanWithdrawQueuedWorkButCannotCancelClaimedWork() = runBlocking {
        val slot = Mode04RequestSlot()
        val owner = Any()
        val queued = CompletableDeferred<DtcClearOutcome>()
        assertTrue(slot.enqueue(queued, owner))
        assertTrue(slot.abandonQueued(queued))
        assertEquals(null, slot.claim(owner))

        val executing = CompletableDeferred<DtcClearOutcome>()
        assertTrue(slot.enqueue(executing, owner))
        assertSame(executing, slot.claim(owner))
        assertFalse(slot.abandonQueued(executing))
        assertEquals(Mode04RequestSlot.Phase.EXECUTING, slot.phase(executing))
        assertFalse("claimed work must keep the single-flight slot", slot.enqueue(CompletableDeferred(), owner))
        slot.complete(executing, DtcClearOutcome.ACCEPTED)
    }

    @Test fun staleCleanupForAnOldRequestCannotRemoveANewerRequest() = runBlocking {
        val slot = Mode04RequestSlot()
        val owner = Any()
        val old = CompletableDeferred<DtcClearOutcome>()
        val current = CompletableDeferred<DtcClearOutcome>()
        assertTrue(slot.enqueue(old, owner))
        assertSame(old, slot.claim(owner))
        slot.complete(old, DtcClearOutcome.ACCEPTED)
        assertTrue(slot.enqueue(current, owner))
        assertFalse(slot.abandonQueued(old))
        assertEquals(Mode04RequestSlot.Phase.QUEUED, slot.phase(current))
        assertSame(current, slot.claim(owner))
        slot.complete(current, DtcClearOutcome.UNKNOWN)
    }

    @Test fun queuedRequestCannotBeClaimedByAReplacementSession() = runBlocking {
        val slot = Mode04RequestSlot()
        val oldSession = Any()
        val newSession = Any()
        val request = CompletableDeferred<DtcClearOutcome>()

        assertTrue(slot.enqueue(request, oldSession))
        assertEquals(null, slot.claim(newSession))
        assertEquals(Mode04RequestSlot.Phase.QUEUED, slot.phase(request))
        assertSame(request, slot.claim(oldSession))
        slot.complete(request, DtcClearOutcome.ACCEPTED)
    }

    @Test fun sessionTeardownRetiresOnlyItsOwnQueuedRequestAsUnsent() = runBlocking {
        val slot = Mode04RequestSlot()
        val oldSession = Any()
        val newSession = Any()
        val request = CompletableDeferred<DtcClearOutcome>()

        assertTrue(slot.enqueue(request, oldSession))
        assertFalse(slot.retireQueued(newSession))
        assertTrue(slot.retireQueued(oldSession))
        assertEquals(DtcClearOutcome.NOT_SENT, request.await())
        assertEquals(Mode04RequestSlot.Phase.IDLE, slot.phase(request))
    }

    @Test fun directObdCallerCanClaimOnlyItsOwnQueuedRequest() = runBlocking {
        val slot = Mode04RequestSlot()
        val obdSession = Any()
        val request = CompletableDeferred<DtcClearOutcome>()

        assertTrue(slot.enqueue(request, obdSession))
        assertSame(obdSession, slot.claim(request))
        assertEquals(Mode04RequestSlot.Phase.EXECUTING, slot.phase(request))
        assertFalse("session teardown must not retire an operation already executing", slot.retireQueued(obdSession))
        slot.complete(request, DtcClearOutcome.ACCEPTED)
        assertEquals(DtcClearOutcome.ACCEPTED, request.await())
    }

    @Test fun claimedRequestRetainsItsFinalSafetyGateUntilTheWriteBoundary() = runBlocking {
        val slot = Mode04RequestSlot()
        val owner = Any()
        val request = CompletableDeferred<DtcClearOutcome>()
        val gate: (Obd2) -> Unit = {}

        assertTrue(slot.enqueue(request, owner, gate))
        assertSame(request, slot.claim(owner))
        assertSame(gate, slot.beforeWrite(request))
        slot.complete(request, DtcClearOutcome.NOT_SENT)
        assertEquals(null, slot.beforeWrite(request))
    }
}

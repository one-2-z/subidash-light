package com.o2z.subidash.light.service

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionHandlePublicationTest {
    private class Fixture {
        val mutex = Mutex()
        val owner = Any()
        var handle: Any? = null
        var publishedOwner: Any? = null
        val events = mutableListOf<String>()
        val publication = SessionHandlePublication(
            owner = owner,
            mutex = mutex,
            currentHandle = { handle },
            currentOwner = { publishedOwner },
            publishHandle = { next, nextOwner ->
                handle = next
                publishedOwner = nextOwner
                events += if (next == null) "unpublish" else "publish"
            },
            retireQueued = { events += "retire:$it" },
            closeHandle = { events += "close:$it" },
        )
    }

    @Test fun publishRetiresQueuedWorkBeforeReplacingTheHandle() = runBlocking {
        val f = Fixture()
        val old = Any()
        val next = Any()
        f.handle = old
        f.publishedOwner = Any()

        f.publication.publish(next)

        assertSame(next, f.handle)
        assertSame(f.owner, f.publishedOwner)
        assertEquals(listOf("retire:$old", "publish"), f.events)
    }

    @Test fun staleOwnerCannotDetachOrCloseAReplacement() = runBlocking {
        val f = Fixture()
        val replacementOwner = Any()
        val replacement = Any()
        f.handle = replacement
        f.publishedOwner = replacementOwner

        val detached = f.publication.detach(replacement) { f.events += "close" }

        assertFalse(detached)
        assertSame(replacement, f.handle)
        assertSame(replacementOwner, f.publishedOwner)
        assertTrue(f.events.isEmpty())
    }

    @Test fun detachUnpublishesBeforeClosingAndHonorsTheFinalGuard() = runBlocking {
        val f = Fixture()
        val handle = Any()
        f.handle = handle
        f.publishedOwner = f.owner

        val blocked = f.publication.detach(handle, beforeDetach = { false }) { f.events += "close" }
        assertFalse(blocked)
        assertSame(handle, f.handle)
        assertTrue(f.events.isEmpty())

        val detached = f.publication.detach(handle) {
            assertNull(f.handle)
            assertNull(f.publishedOwner)
            f.events += "close"
        }
        assertTrue(detached)
        assertEquals(listOf("retire:$handle", "unpublish", "close"), f.events)
    }

    @Test fun retireTransportAlwaysClosesButOnlyUnpublishesItsOwnHandle() = runBlocking {
        val f = Fixture()
        val replacement = Any()
        f.handle = replacement
        f.publishedOwner = Any()

        f.publication.retireTransport(Any()) { f.events += "close-transport" }

        assertSame(replacement, f.handle)
        assertEquals(listOf("close-transport"), f.events)
    }

    @Test fun retireTransportUnpublishesItsOwnHandleBeforeClosing() = runBlocking {
        val f = Fixture()
        val handle = Any()
        f.handle = handle
        f.publishedOwner = f.owner

        f.publication.retireTransport(handle) {
            assertNull(f.handle)
            assertNull(f.publishedOwner)
            f.events += "close-transport"
        }

        assertEquals(listOf("retire:$handle", "unpublish", "close-transport"), f.events)
    }

    @Test fun closeOwnedUnpublishesAndClosesOnlyItsOwnHandle() = runBlocking {
        val f = Fixture()
        val handle = Any()
        f.handle = handle
        f.publishedOwner = f.owner

        assertTrue(f.publication.closeOwned())

        assertNull(f.handle)
        assertNull(f.publishedOwner)
        assertEquals(listOf("retire:$handle", "unpublish", "close:$handle"), f.events)
    }

    @Test fun retiringQueuedWorkKeepsTheHandleForItsOuterOwnerToClose() = runBlocking {
        val f = Fixture()
        val handle = Any()
        f.handle = handle
        f.publishedOwner = f.owner

        assertTrue(f.mutex.withLock { f.publication.retireQueuedOwnedLocked() })

        assertSame(handle, f.handle)
        assertSame(f.owner, f.publishedOwner)
        assertEquals(listOf("retire:$handle"), f.events)
    }

    @Test fun staleOwnerCannotClosePublishedReplacement() = runBlocking {
        val f = Fixture()
        val replacement = Any()
        f.handle = replacement
        f.publishedOwner = Any()

        assertFalse(f.publication.closeOwned())

        assertSame(replacement, f.handle)
        assertEquals(emptyList<String>(), f.events)
    }
}

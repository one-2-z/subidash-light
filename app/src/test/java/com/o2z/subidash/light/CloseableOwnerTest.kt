package com.o2z.subidash.light

import com.o2z.subidash.light.flash.CloseableOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.Closeable

class CloseableOwnerTest {
    private class Tracked : Closeable {
        var closes = 0
        override fun close() { closes++ }
    }

    @Test fun closesOwnedResourceOnFailure() {
        val resource = Tracked()
        try {
            CloseableOwner(resource).use { throw IllegalStateException("attach failed") }
        } catch (_: IllegalStateException) {
        }
        assertEquals(1, resource.closes)
    }

    @Test fun transferMovesOwnershipToCaller() {
        val resource = Tracked()
        val owner = CloseableOwner(resource)
        assertSame(resource, owner.transfer())
        owner.close()
        assertEquals(0, resource.closes)
        resource.close()
        assertEquals(1, resource.closes)
    }

    @Test fun replacingClosesPreviousResource() {
        val first = Tracked()
        val second = Tracked()
        val owner = CloseableOwner(first)
        owner.replace(second)
        assertEquals(1, first.closes)
        owner.close()
        assertEquals(1, second.closes)
    }
}

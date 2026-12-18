package com.o2z.subidash.light

import com.o2z.subidash.light.flash.CloseableOwner
import com.o2z.subidash.light.flash.closeOnFailure
import com.o2z.subidash.light.flash.openPortWithOwnership
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable

class CloseableOwnerTest {
    private class Tracked : Closeable {
        var closes = 0
        override fun close() { closes++ }
    }

    private class FakePort : Closeable {
        var opened = false
        var closes = 0
        private var connection: Closeable? = null
        fun adopt(value: Closeable) { connection = value; opened = true }
        override fun close() {
            closes++
            opened = false
            connection?.close()
            connection = null
        }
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

    @Test fun setupFailureClosesThePartiallyOpenedResource() {
        val resource = Tracked()
        try {
            closeOnFailure(resource) { throw IllegalStateException("setParameters failed") }
        } catch (_: IllegalStateException) {
        }
        assertEquals(1, resource.closes)
    }

    @Test fun successfulSetupTransfersTheResourceWithoutClosingIt() {
        val resource = Tracked()
        assertSame(resource, closeOnFailure(resource) { resource })
        assertEquals(0, resource.closes)
    }

    @Test fun alreadyOpenPortRejectsAndClosesOnlyTheNewRawConnection() {
        val connection = Tracked()
        val port = FakePort().apply { opened = true }
        val result = runCatching {
            openPortWithOwnership(connection, port, { port.opened }, { error("must not call open") }) { "ready" }
        }
        assertTrue(result.isFailure)
        assertEquals(1, connection.closes)
        assertEquals(0, port.closes)
        assertTrue(port.opened)
    }

    @Test fun libraryOpenFailureAfterAdoptionDoesNotDoubleCloseConnection() {
        val connection = Tracked()
        val port = FakePort()
        val result = runCatching {
            openPortWithOwnership(connection, port, { port.opened }, {
                port.adopt(connection)
                port.close() // CommonUsbSerialPort.open() closes itself when openInt fails.
                error("openInt failed")
            }) { "ready" }
        }
        assertTrue(result.isFailure)
        assertEquals(1, connection.closes)
        assertEquals(1, port.closes)
    }

    @Test fun setupFailureClosesThePortOwnedConnection() {
        val connection = Tracked()
        val port = FakePort()
        val result = runCatching {
            openPortWithOwnership(connection, port, { port.opened }, { port.adopt(connection) }) {
                throw IllegalStateException("setParameters failed")
            }
        }
        assertTrue(result.isFailure)
        assertEquals(1, connection.closes)
        assertEquals(1, port.closes)
    }
}

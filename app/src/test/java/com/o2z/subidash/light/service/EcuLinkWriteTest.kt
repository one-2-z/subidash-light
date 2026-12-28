package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class EcuLinkWriteTest {
    private class TestTransport : SsmTransport {
        override val name = "test"
        override val isCan = false
        override fun exchange(dest: Int, body: ByteArray): ByteArray? = null
        override fun close() = Unit
    }

    @Test fun destructiveUsePropagatesUnexpectedFailureInsteadOfReturningNull() = runBlocking {
        val previousClient = EcuLink.client
        val previousOwner = EcuLink.clientOwner
        val testClient = SsmClient(TestTransport())
        val failure = IllegalStateException("failure after write boundary")
        try {
            EcuLink.mutex.withLock {
                EcuLink.client = testClient
                EcuLink.clientOwner = null
            }

            try {
                EcuLink.useForWrite { throw failure }
                throw AssertionError("the destructive write failure must propagate")
            } catch (actual: IllegalStateException) {
                assertSame(failure, actual)
            }
        } finally {
            EcuLink.mutex.withLock {
                EcuLink.client = previousClient
                EcuLink.clientOwner = previousOwner
            }
        }
    }

    @Test fun absentClientIsTheOnlyNullResult() = runBlocking {
        val previousClient = EcuLink.client
        val previousOwner = EcuLink.clientOwner
        try {
            EcuLink.mutex.withLock {
                EcuLink.client = null
                EcuLink.clientOwner = null
            }
            assertNull(EcuLink.useForWrite { Unit })
        } finally {
            EcuLink.mutex.withLock {
                EcuLink.client = previousClient
                EcuLink.clientOwner = previousOwner
            }
        }
    }

    @Test fun destructiveUseDoesNotSwallowCancellation() = runBlocking {
        val previousClient = EcuLink.client
        val previousOwner = EcuLink.clientOwner
        val testClient = SsmClient(TestTransport())
        val cancelled = CancellationException("cancelled")
        try {
            EcuLink.mutex.withLock {
                EcuLink.client = testClient
                EcuLink.clientOwner = null
            }
            try {
                EcuLink.useForWrite { throw cancelled }
                throw AssertionError("cancellation must propagate")
            } catch (actual: CancellationException) {
                assertSame(cancelled, actual)
            }
        } finally {
            EcuLink.mutex.withLock {
                EcuLink.client = previousClient
                EcuLink.clientOwner = previousOwner
            }
        }
    }
}

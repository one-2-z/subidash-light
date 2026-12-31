package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class EcuLinkWriteTest {
    private class TestTransport : SsmTransport {
        override val name = "test"
        override val isCan = false
        override fun exchange(dest: Int, body: ByteArray): ByteArray? = null
        override fun close() = Unit
    }

    @Test fun onlySentDiagnosticsInterruptPollingForThePublishedClient() = runBlocking {
        val previous = EcuLink.client
        val previousOwner = EcuLink.clientOwner
        val client = SsmClient(TestTransport())
        var pauses = 0
        client.onDiagnosticStart = { pauses++ }
        try {
            EcuLink.mutex.withLock {
                EcuLink.client = client
                EcuLink.clientOwner = null
            }
            suspend fun command(kind: EcuCommandKind, target: SsmClient = client, send: Boolean = true) =
                EcuLink.executeSsmCommandResult(kind, expectedClient = target) {
                    if (send) markTransportStarted()
                }
            assertEquals(EcuCommandResult.NotSent, command(EcuCommandKind.READ, SsmClient(TestTransport())))
            command(EcuCommandKind.READ, send = false)
            command(EcuCommandKind.POLL)
            command(EcuCommandKind.TCU_READ)
            command(EcuCommandKind.STREAM_STOP)
            assertEquals(0, pauses)
            command(EcuCommandKind.READ)
            command(EcuCommandKind.WRITE)
            command(EcuCommandKind.LEARNING)
            assertEquals(3, pauses)
            client.onDiagnosticStart = null
            command(EcuCommandKind.READ)
            assertEquals(3, pauses)
        } finally {
            EcuLink.mutex.withLock {
                EcuLink.retireQueuedClearRequest(client)
                EcuLink.client = previous
                EcuLink.clientOwner = previousOwner
            }
        }
    }

    @Test fun queuedDestructiveCommandPropagatesUnexpectedFailureAfterWriteBoundary() = runBlocking {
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
                EcuLink.executeSsmCommandOrThrow(EcuCommandKind.WRITE, expectedClient = testClient) {
                    markTransportStarted()
                    throw failure
                }
                throw AssertionError("the destructive write failure must propagate")
            } catch (actual: IllegalStateException) {
                assertSame(failure, actual)
            }
        } finally {
            EcuLink.mutex.withLock {
                EcuLink.retireQueuedClearRequest(testClient)
                EcuLink.client = previousClient
                EcuLink.clientOwner = previousOwner
            }
        }
    }

    @Test fun absentPublishedClientIsRejectedBeforeQueueAdmission() = runBlocking {
        val previousClient = EcuLink.client
        val previousOwner = EcuLink.clientOwner
        try {
            EcuLink.mutex.withLock {
                EcuLink.client = null
                EcuLink.clientOwner = null
            }
            val result = EcuLink.executeSsmCommandResult(EcuCommandKind.WRITE, expectedClient = SsmClient(TestTransport())) {
                markTransportStarted()
                Unit
            }
            assertEquals(EcuCommandResult.NotSent, result)
        } finally {
            EcuLink.mutex.withLock {
                EcuLink.client = previousClient
                EcuLink.clientOwner = previousOwner
            }
        }
    }

    @Test fun queuedDestructiveCommandDoesNotSwallowCancellationCause() = runBlocking {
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
                EcuLink.executeSsmCommandOrThrow(EcuCommandKind.WRITE, expectedClient = testClient) {
                    markTransportStarted()
                    throw cancelled
                }
                throw AssertionError("cancellation must propagate")
            } catch (actual: CancellationException) {
                assertSame(cancelled, actual)
            }
        } finally {
            EcuLink.mutex.withLock {
                EcuLink.retireQueuedClearRequest(testClient)
                EcuLink.client = previousClient
                EcuLink.clientOwner = previousOwner
            }
        }
    }
}

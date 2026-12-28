package com.o2z.subidash.light.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

class ConnectCloseableTest {
    private class TrackedCloseable(private val closeFailure: Throwable? = null) : Closeable {
        var closeCount = 0
        override fun close() {
            closeCount++
            closeFailure?.let { throw it }
        }
    }

    @Test fun closesExactlyOnceWhenConnectFails() {
        val resource = TrackedCloseable()
        val failure = IllegalStateException("connect failed")

        val result = runCatching {
            connectCloseable(create = { resource }, connect = { throw failure })
        }

        assertSame(failure, result.exceptionOrNull())
        assertEquals(1, resource.closeCount)
    }

    @Test fun successfulConnectReturnsResourceWithoutClosingIt() {
        val resource = TrackedCloseable()

        val connected = connectCloseable(create = { resource }, connect = {})

        assertSame(resource, connected)
        assertEquals(0, resource.closeCount)
    }

    @Test fun closeFailureDoesNotMaskOriginalConnectFailure() {
        val closeFailure = IllegalArgumentException("close failed")
        val resource = TrackedCloseable(closeFailure)
        val connectFailure = IllegalStateException("connect failed")

        val result = runCatching {
            connectCloseable(create = { resource }, connect = { throw connectFailure })
        }

        assertSame(connectFailure, result.exceptionOrNull())
        assertEquals(1, resource.closeCount)
    }

    @Test fun closesConnectedResourceWhenPostConnectSetupFails() {
        val resource = TrackedCloseable()
        val setupFailure = IllegalStateException("stream acquisition failed")

        val result = runCatching {
            closeOnFailure(resource) { throw setupFailure }
        }

        assertSame(setupFailure, result.exceptionOrNull())
        assertEquals(1, resource.closeCount)
    }

    @Test fun successfulPostConnectSetupTransfersOwnershipWithoutClosing() {
        val resource = TrackedCloseable()
        val adapter = Any()

        val result = closeOnFailure(resource) { adapter }

        assertSame(adapter, result)
        assertEquals(0, resource.closeCount)
    }

    @Test fun postConnectCloseFailureDoesNotMaskSetupFailure() {
        val closeFailure = IllegalArgumentException("close failed")
        val resource = TrackedCloseable(closeFailure)
        val setupFailure = IllegalStateException("adapter construction failed")

        val result = runCatching {
            closeOnFailure(resource) { throw setupFailure }
        }

        assertSame(setupFailure, result.exceptionOrNull())
        assertEquals(1, resource.closeCount)
    }

    @Test fun cancellationClosesAnInFlightBlockingConnection() = runBlocking {
        val entered = CountDownLatch(1)
        val released = CountDownLatch(1)
        val resource = object : Closeable {
            var closeCount = 0
            override fun close() { closeCount++; released.countDown() }
        }
        val job = launch {
            connectCancellable(create = { resource }) {
                entered.countDown()
                released.await()
            }
        }

        withContext(Dispatchers.IO) { assertEquals(true, entered.await(2, TimeUnit.SECONDS)) }
        job.cancelAndJoin()

        assertEquals(1, resource.closeCount)
    }
}

package com.o2z.subidash.light.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class CancellationSafeResultTest {
    @Test fun suspendHelperCapturesOrdinaryFailure() = runBlocking {
        val failure = IllegalStateException("optional diagnostic failed")
        val result = runSuspendCatching { throw failure }
        assertSame(failure, result.exceptionOrNull())
    }

    @Test fun suspendHelperRethrowsCancellation() = runBlocking {
        val cancelled = CancellationException("service stopped")
        val task = async {
            runSuspendCatching<Unit> { throw cancelled }
        }
        val caught = try {
            task.await()
            null
        } catch (failure: CancellationException) {
            failure
        }
        assertEquals(cancelled.message, caught?.message)
    }

    @Test fun synchronousHelperAlsoRethrowsCancellation() {
        val cancelled = CancellationException("transport cancelled")
        val caught = try {
            runCatchingExceptCancellation { throw cancelled }
            null
        } catch (failure: CancellationException) {
            failure
        }
        assertSame(cancelled, caught)
    }

    @Test fun synchronousHelperKeepsOrdinaryFailuresInResult() {
        val result = runCatchingExceptCancellation { error("bad response") }
        assertEquals("bad response", result.exceptionOrNull()?.message)
    }
}

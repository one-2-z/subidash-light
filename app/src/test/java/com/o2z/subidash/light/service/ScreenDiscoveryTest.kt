package com.o2z.subidash.light.service

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class ScreenDiscoveryTest {
    @Test fun quietBusStillHasABoundedFallbackAndBoardsKeepTheFastRetry() {
        val discovery = ScreenDiscovery()
        assertEquals(360L, 3_600_000L / discovery.intervalMs(idle = true))
        assertEquals(2_000L, discovery.intervalMs(idle = false))
        assertTrue(ScreenLink.isScreen(0x303A))
        assertFalse(ScreenLink.isScreen(0x0403))
    }

    @Test fun changesDuringEnumerationCoalesceAndANewEventWakesTheWaiter() = runBlocking {
        val discovery = ScreenDiscovery()
        repeat(100) { discovery.changed() }
        withTimeout(1_000) { discovery.awaitScan(idle = true) }
        val second = launch(start = CoroutineStart.UNDISPATCHED) { discovery.awaitScan(idle = true) }
        assertTrue(second.isActive)
        discovery.changed()
        withTimeout(1_000) { second.join() }
    }

    @Test fun serviceCancellationDoesNotConsumeTheNextSignal() = runBlocking {
        val discovery = ScreenDiscovery()
        val old = launch(start = CoroutineStart.UNDISPATCHED) { discovery.awaitScan(idle = false) }
        old.cancelAndJoin()
        discovery.changed()
        withTimeout(1_000) { discovery.awaitScan(idle = true) }
    }
}

package com.o2z.subidash.light.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

class FuelAccountingTest {
    @Test fun oldTrackerCannotClearNewTrackersFlushHandler() {
        val calls = mutableListOf<String>()
        val oldAction: () -> Unit = { calls += "old" }
        val newAction: () -> Unit = { calls += "new" }

        FuelAccounting.installFlush(oldAction)
        FuelAccounting.installFlush(newAction)
        FuelAccounting.clearFlush(oldAction)
        FuelAccounting.flushPendingFuel()
        FuelAccounting.clearFlush(newAction)

        assertEquals(listOf("new"), calls)
    }

    @Test fun flushRunsBeforeInsertAndFailedInsertKeepsAccountedFuel() {
        var pendingFuel = 3.25
        var usedSinceRefill = 8.0
        var usedSinceFull = 12.0
        var refillCommitted = false
        val events = mutableListOf<String>()
        val insertFailure = IllegalStateException("disk full")

        val result = runCatching {
            FuelAccounting.afterFlush(
                flush = {
                    // Production's flush callback re-enters the same accounting monitor.
                    FuelAccounting.serialized {
                        events += "flush"
                        usedSinceRefill += pendingFuel
                        usedSinceFull += pendingFuel
                        pendingFuel = 0.0
                    }
                },
            ) {
                events += "insert"
                val inserted = runCatching<Long> { throw insertFailure }.getOrThrow()
                assertEquals(1L, inserted)
                events += "commit"
                refillCommitted = true
            }
        }

        assertSame(insertFailure, result.exceptionOrNull())
        assertEquals(listOf("flush", "insert"), events)
        assertEquals(0.0, pendingFuel, 0.0)
        assertEquals(11.25, usedSinceRefill, 0.0)
        assertEquals(15.25, usedSinceFull, 0.0)
        assertFalse(refillCommitted)
    }

    @Test fun successfulInsertCommitsOnlyAfterFlushAndInsert() {
        val events = mutableListOf<String>()
        val result = FuelAccounting.afterFlush(
            flush = { events += "flush" },
        ) {
            events += "insert"
            42L.also { events += "commit" }
        }

        assertEquals(42L, result)
        assertEquals(listOf("flush", "insert", "commit"), events)
    }
}

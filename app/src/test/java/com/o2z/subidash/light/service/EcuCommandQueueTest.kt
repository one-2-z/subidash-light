package com.o2z.subidash.light.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class EcuCommandQueueTest {
    @Test fun fifoCommandsNeverOverlapTransportOperations() = runBlocking {
        val fixture = Fixture()
        val token = fixture.activate()
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val secondEntered = CompletableDeferred<Unit>()
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)

        val first = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) {
                val current = inFlight.incrementAndGet()
                maxInFlight.updateAndGet { maxOf(it, current) }
                firstEntered.complete(Unit)
                releaseFirst.await()
                inFlight.decrementAndGet()
                "first"
            })
        }
        firstEntered.await()
        val second = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.POLL, Long.MAX_VALUE) {
                val current = inFlight.incrementAndGet()
                maxInFlight.updateAndGet { maxOf(it, current) }
                secondEntered.complete(Unit)
                inFlight.decrementAndGet()
                "second"
            })
        }

        assertFalse(secondEntered.isCompleted)
        releaseFirst.complete(Unit)
        assertEquals(EcuCommandResult.Completed("first"), first.await())
        assertEquals(EcuCommandResult.Completed("second"), second.await())
        assertEquals(1, maxInFlight.get())
        fixture.close()
    }

    @Test fun cancellingAQueuedCallerSkipsItsCommandInvocation() = runBlocking {
        val fixture = Fixture()
        val token = fixture.activate()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val secondInvocations = AtomicInteger(0)

        val first = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) {
                entered.complete(Unit)
                release.await()
                "done"
            })
        }
        entered.await()
        val queued = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) {
                secondInvocations.incrementAndGet()
                "must not run"
            })
        }
        queued.cancel()
        queued.join()
        release.complete(Unit)
        first.await()

        assertEquals(0, secondInvocations.get())
        fixture.close()
    }

    @Test fun retiringSessionMakesAlreadyQueuedCommandsNotSent() = runBlocking {
        val fixture = Fixture()
        val token = fixture.activate()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val invoked = AtomicInteger(0)
        val first = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) {
                markTransportStarted()
                entered.complete(Unit)
                release.await()
                "first"
            })
        }
        entered.await()
        val stale = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.POLL, Long.MAX_VALUE) {
                invoked.incrementAndGet()
                "stale"
            })
        }
        fixture.queue.retire(token)
        release.complete(Unit)

        assertEquals(EcuCommandResult.Completed("first"), first.await())
        assertEquals(EcuCommandResult.NotSent, stale.await())
        assertEquals(0, invoked.get())
        fixture.close()
    }

    @Test fun deadlineBeforeTransportMarkerReturnsNotSentAndReleasesLane() = runBlocking {
        val deadline = CompletableDeferred<Unit>()
        val fixture = Fixture(awaitDeadline = { deadlineNanos, _ ->
            if (deadlineNanos == 100L) deadline.await() else CompletableDeferred<Unit>().await()
        })
        val token = fixture.activate()
        val preTransportEntered = CompletableDeferred<Unit>()
        val neverReleased = CompletableDeferred<Unit>()
        val secondEntered = CompletableDeferred<Unit>()

        val timed = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, 100L) {
                preTransportEntered.complete(Unit)
                neverReleased.await()
                ensureActiveBeforeTransport()
                markTransportStarted()
                "too late"
            })
        }
        preTransportEntered.await()
        deadline.complete(Unit)
        assertEquals(EcuCommandResult.NotSent, timed.await())

        val next = fixture.queue.submit(EcuCommand(token, EcuCommandKind.POLL, Long.MAX_VALUE) {
            secondEntered.complete(Unit)
            "next"
        })
        assertEquals(EcuCommandResult.Completed("next"), next)
        assertTrue(secondEntered.isCompleted)
        fixture.close()
    }

    @Test fun deadlineAfterTransportMarkerReportsUnknownAndRetainsLaneUntilReturn() = runBlocking {
        val deadline = CompletableDeferred<Unit>()
        val fixture = Fixture(awaitDeadline = { deadlineNanos, _ ->
            if (deadlineNanos == 100L) deadline.await() else CompletableDeferred<Unit>().await()
        })
        val token = fixture.activate()
        val transportStarted = CompletableDeferred<Unit>()
        val releaseTransport = CompletableDeferred<Unit>()
        val secondEntered = CompletableDeferred<Unit>()

        val timed = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.WRITE, 100L) {
                ensureActiveBeforeTransport()
                markTransportStarted()
                transportStarted.complete(Unit)
                releaseTransport.await()
                "late response"
            })
        }
        transportStarted.await()
        val next = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) {
                secondEntered.complete(Unit)
                "next"
            })
        }

        deadline.complete(Unit)
        assertEquals(EcuCommandResult.OutcomeUnknown(), timed.await())
        assertFalse(secondEntered.isCompleted)
        releaseTransport.complete(Unit)
        assertEquals(EcuCommandResult.Completed("next"), next.await())
        assertTrue(secondEntered.isCompleted)
        fixture.close()
    }

    @Test fun callerCancellationAfterTransportMarkerReportsUnknownButKeepsLane() = runBlocking {
        val fixture = Fixture()
        val token = fixture.activate()
        val transportStarted = CompletableDeferred<Unit>()
        val releaseTransport = CompletableDeferred<Unit>()
        val secondEntered = CompletableDeferred<Unit>()
        val callerResult = CompletableDeferred<EcuCommandResult<String>>()

        val caller = launch {
            callerResult.complete(fixture.queue.submit(EcuCommand(token, EcuCommandKind.WRITE, Long.MAX_VALUE) {
                markTransportStarted()
                transportStarted.complete(Unit)
                releaseTransport.await()
                "late response"
            }))
        }
        transportStarted.await()
        val next = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) {
                secondEntered.complete(Unit)
                "next"
            })
        }

        caller.cancel()
        assertEquals(EcuCommandResult.OutcomeUnknown(), callerResult.await())
        assertFalse(secondEntered.isCompleted)
        releaseTransport.complete(Unit)
        assertEquals(EcuCommandResult.Completed("next"), next.await())
        fixture.close()
    }

    @Test fun commandCancellationBecomesNotSentAndDoesNotStopTheWorker() = runBlocking {
        val fixture = Fixture()
        val token = fixture.activate()
        val cancelled = fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) {
            throw CancellationException("cancel this command only")
        })
        val next = fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) { "worker alive" })

        assertEquals(EcuCommandResult.NotSent, cancelled)
        assertEquals(EcuCommandResult.Completed("worker alive"), next)
        fixture.close()
    }

    @Test fun retirementBeforeMarkerWinsAndPreventsTheTransportBoundary() = runBlocking {
        val fixture = Fixture()
        val token = fixture.activate()
        val entered = CompletableDeferred<Unit>()
        val allowMarker = CompletableDeferred<Unit>()
        val invoked = AtomicInteger(0)

        val command = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.WRITE, Long.MAX_VALUE) {
                entered.complete(Unit)
                allowMarker.await()
                ensureActiveBeforeTransport()
                markTransportStarted()
                invoked.incrementAndGet()
                "should not send"
            })
        }
        entered.await()
        fixture.queue.retire(token)
        assertEquals(EcuCommandResult.NotSent, command.await())
        allowMarker.complete(Unit)
        assertEquals(0, invoked.get())
        fixture.close()
    }

    @Test fun deadlineAndTransportMarkerRaceCannotProduceANotSentResultAfterAWrite() = runBlocking {
        val now = AtomicLong(0L)
        val deadline = CompletableDeferred<Unit>()
        val fixture = Fixture(
            awaitDeadline = { _, _ -> deadline.await() },
            nowNanos = now::get,
        )
        val token = fixture.activate()
        val readyToMark = CompletableDeferred<Unit>()
        val releaseMarker = CompletableDeferred<Unit>()
        val writes = AtomicInteger(0)

        val command = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.WRITE, 100L) {
                readyToMark.complete(Unit)
                releaseMarker.await()
                markTransportStarted()
                writes.incrementAndGet()
                "sent"
            })
        }
        readyToMark.await()
        now.set(100L)
        deadline.complete(Unit)
        releaseMarker.complete(Unit)

        assertEquals(EcuCommandResult.NotSent, command.await())
        assertEquals(0, writes.get())
        fixture.close()
    }

    @Test fun workerScopeCancellationCompletesPendingWaitersAndPreservesStartedLane() = runBlocking {
        val fixture = Fixture()
        val token = fixture.activate()
        val transportStarted = CompletableDeferred<Unit>()
        val releaseTransport = CompletableDeferred<Unit>()
        val secondInvoked = AtomicInteger(0)

        val active = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.WRITE, Long.MAX_VALUE) {
                markTransportStarted()
                transportStarted.complete(Unit)
                releaseTransport.await()
                "late"
            })
        }
        transportStarted.await()
        val queued = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) {
                secondInvoked.incrementAndGet()
                "must not run"
            })
        }

        fixture.cancelParentScope()
        assertEquals(EcuCommandResult.OutcomeUnknown(), active.await())
        assertEquals(EcuCommandResult.NotSent, queued.await())
        releaseTransport.complete(Unit)
        assertEquals(0, secondInvoked.get())
        fixture.close()
    }

    @Test fun exceptionAfterTransportMarkerIsOutcomeUnknownWithCause() = runBlocking {
        val fixture = Fixture()
        val token = fixture.activate()
        val failure = IOException("connection lost after write")

        val result = fixture.queue.submit(EcuCommand(token, EcuCommandKind.WRITE, Long.MAX_VALUE) {
            markTransportStarted()
            throw failure
        })

        assertTrue(result is EcuCommandResult.OutcomeUnknown)
        assertEquals(failure, (result as EcuCommandResult.OutcomeUnknown).cause)
        fixture.close()
    }

    @Test fun independentDeadlineCompletesCallerWhileSingleThreadTransportStillOwnsLane() = runBlocking {
        val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val deadline = CompletableDeferred<Unit>()
        val fixture = Fixture(
            dispatcher = dispatcher,
            awaitDeadline = { deadlineNanos, _ ->
                if (deadlineNanos == 1L) deadline.await() else CompletableDeferred<Unit>().await()
            },
        )
        val token = fixture.activate()
        val transportEntered = CompletableDeferred<Unit>()
        val releaseTransport = CountDownLatch(1)
        val secondEntered = CompletableDeferred<Unit>()

        try {
            val first = async {
                fixture.queue.submit(EcuCommand(token, EcuCommandKind.WRITE, 1L) {
                    markTransportStarted()
                    transportEntered.complete(Unit)
                    releaseTransport.await()
                    "late"
                })
            }
            transportEntered.await()
            val second = async {
                fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) {
                    secondEntered.complete(Unit)
                    "next"
                })
            }

            deadline.complete(Unit)
            assertEquals(EcuCommandResult.OutcomeUnknown(), first.await())
            assertFalse(secondEntered.isCompleted)
            releaseTransport.countDown()
            assertEquals(EcuCommandResult.Completed("next"), second.await())
        } finally {
            releaseTransport.countDown()
            fixture.close()
            dispatcher.close()
        }
    }

    @Test fun reservationRunsOnSubmittingOwnerAndBlocksLaterFifoCommandsUntilItReturns() = runBlocking {
        val fixture = Fixture()
        val token = fixture.activate()
        val ownerEntered = CompletableDeferred<Unit>()
        val ownerContextName = CompletableDeferred<String?>()
        val releaseOwner = CompletableDeferred<Unit>()
        val laterEntered = CompletableDeferred<Unit>()

        val reserved = async {
            withContext(CoroutineName("session-owner")) {
                fixture.queue.submitReserved(EcuCommand(token, EcuCommandKind.MODE04, Long.MAX_VALUE) {
                    ownerContextName.complete(currentCoroutineContext()[CoroutineName]?.name)
                    ensureActiveBeforeTransport()
                    ownerEntered.complete(Unit)
                    releaseOwner.await()
                    markTransportStarted()
                    "owner done"
                })
            }
        }
        ownerEntered.await()
        assertEquals("session-owner", ownerContextName.await())
        val later = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) {
                laterEntered.complete(Unit)
                "later"
            })
        }

        assertFalse(laterEntered.isCompleted)
        releaseOwner.complete(Unit)
        assertEquals(EcuCommandResult.Completed("owner done"), reserved.await())
        assertEquals(EcuCommandResult.Completed("later"), later.await())
        assertTrue(laterEntered.isCompleted)
        fixture.close()
    }

    @Test fun reservationRetirementBeforeMarkerCancelsOwnerAndReleasesLane() = runBlocking {
        val fixture = Fixture()
        val token = fixture.activate()
        val ownerEntered = CompletableDeferred<Unit>()
        val laterEntered = CompletableDeferred<Unit>()
        val markerReached = AtomicInteger(0)

        val reserved = async {
            fixture.queue.submitReserved(EcuCommand(token, EcuCommandKind.MODE04, Long.MAX_VALUE) {
                ownerEntered.complete(Unit)
                CompletableDeferred<Unit>().await()
                ensureActiveBeforeTransport()
                markTransportStarted()
                markerReached.incrementAndGet()
                "must not send"
            })
        }
        ownerEntered.await()
        fixture.queue.retire(token)
        assertEquals(EcuCommandResult.NotSent, reserved.await())

        // A fresh token can use the lane once the retired reservation has physically unwound.
        val nextToken = fixture.queue.newSessionToken().also(fixture.queue::activate)
        assertEquals(EcuCommandResult.Completed("next"), fixture.queue.submit(
            EcuCommand(nextToken, EcuCommandKind.READ, Long.MAX_VALUE) {
                laterEntered.complete(Unit)
                "next"
            },
        ))
        assertEquals(0, markerReached.get())
        assertTrue(laterEntered.isCompleted)
        fixture.close()
    }

    @Test fun queueCloseWakesReservationStillWaitingBehindActiveEntry() = runBlocking {
        val fixture = Fixture()
        val token = fixture.activate()
        val activeEntered = CompletableDeferred<Unit>()
        val releaseActive = CompletableDeferred<Unit>()
        val ownerInvocations = AtomicInteger(0)

        val active = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.WRITE, Long.MAX_VALUE) {
                markTransportStarted()
                activeEntered.complete(Unit)
                releaseActive.await()
                "active"
            })
        }
        activeEntered.await()
        val reserved = async {
            fixture.queue.submitReserved(EcuCommand(token, EcuCommandKind.MODE04, Long.MAX_VALUE) {
                ownerInvocations.incrementAndGet()
                markTransportStarted()
                "must not run"
            })
        }

        fixture.queue.close()
        assertEquals(EcuCommandResult.NotSent, reserved.await())
        assertEquals(0, ownerInvocations.get())
        releaseActive.complete(Unit)
        assertEquals(EcuCommandResult.OutcomeUnknown(), active.await())
        fixture.close()
    }

    @Test fun reservationCallerCancellationBeforeMarkerIsNotSentAndReleasesLane() = runBlocking {
        val fixture = Fixture()
        val token = fixture.activate()
        val ownerEntered = CompletableDeferred<Unit>()
        val callerResult = CompletableDeferred<EcuCommandResult<String>>()
        val laterEntered = CompletableDeferred<Unit>()

        val caller = launch {
            callerResult.complete(fixture.queue.submitReserved(EcuCommand(token, EcuCommandKind.MODE04, Long.MAX_VALUE) {
                ownerEntered.complete(Unit)
                CompletableDeferred<Unit>().await()
                markTransportStarted()
                "must not send"
            }))
        }
        ownerEntered.await()
        caller.cancel()
        assertEquals(EcuCommandResult.NotSent, callerResult.await())
        assertEquals(EcuCommandResult.Completed("next"), fixture.queue.submit(
            EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) {
                laterEntered.complete(Unit)
                "next"
            },
        ))
        assertTrue(laterEntered.isCompleted)
        fixture.close()
    }

    @Test fun reservationCancellationAfterMarkerReturnsUnknownButRetainsLaneUntilOwnerReturns() = runBlocking {
        val fixture = Fixture()
        val token = fixture.activate()
        val markerReached = CompletableDeferred<Unit>()
        val releaseOwner = CompletableDeferred<Unit>()
        val callerResult = CompletableDeferred<EcuCommandResult<String>>()
        val laterEntered = CompletableDeferred<Unit>()

        val caller = launch {
            callerResult.complete(fixture.queue.submitReserved(EcuCommand(token, EcuCommandKind.MODE04, Long.MAX_VALUE) {
                markTransportStarted()
                markerReached.complete(Unit)
                releaseOwner.await()
                "late"
            }))
        }
        markerReached.await()
        val later = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) {
                laterEntered.complete(Unit)
                "next"
            })
        }

        caller.cancel()
        assertFalse(callerResult.isCompleted)
        assertFalse(laterEntered.isCompleted)
        releaseOwner.complete(Unit)
        assertEquals(EcuCommandResult.OutcomeUnknown(), callerResult.await())
        assertEquals(EcuCommandResult.Completed("next"), later.await())
        assertTrue(laterEntered.isCompleted)
        fixture.close()
    }

    @Test fun reservationDeadlineAfterMarkerReturnsUnknownButRetainsLaneUntilOwnerReturns() = runBlocking {
        val now = AtomicLong(0L)
        val deadline = CompletableDeferred<Unit>()
        val fixture = Fixture(
            awaitDeadline = { deadlineNanos, _ ->
                if (deadlineNanos == 100L) deadline.await() else CompletableDeferred<Unit>().await()
            },
            nowNanos = now::get,
        )
        val token = fixture.activate()
        val markerReached = CompletableDeferred<Unit>()
        val releaseOwner = CompletableDeferred<Unit>()
        val laterEntered = CompletableDeferred<Unit>()

        val reserved = async {
            fixture.queue.submitReserved(EcuCommand(token, EcuCommandKind.MODE04, 100L) {
                markTransportStarted()
                markerReached.complete(Unit)
                releaseOwner.await()
                "late"
            })
        }
        markerReached.await()
        val later = async {
            fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) {
                laterEntered.complete(Unit)
                "next"
            })
        }

        now.set(100L)
        deadline.complete(Unit)
        assertFalse(reserved.isCompleted)
        assertFalse(laterEntered.isCompleted)
        releaseOwner.complete(Unit)
        assertEquals(EcuCommandResult.OutcomeUnknown(), reserved.await())
        assertEquals(EcuCommandResult.Completed("next"), later.await())
        assertTrue(laterEntered.isCompleted)
        fixture.close()
    }

    @Test fun reservationDeadlineKeepsLaneAndOwnerAliveDuringBlockingSyncIo() = runBlocking {
        val ownerDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val now = AtomicLong(0L)
        val deadline = CompletableDeferred<Unit>()
        val fixture = Fixture(
            awaitDeadline = { deadlineNanos, _ ->
                if (deadlineNanos == 100L) deadline.await() else CompletableDeferred<Unit>().await()
            },
            nowNanos = now::get,
        )
        val token = fixture.activate()
        val ownerEntered = CompletableDeferred<Unit>()
        val releaseBlockingIo = CountDownLatch(1)
        val laterEntered = CompletableDeferred<Unit>()
        val reserved = async {
            withContext(ownerDispatcher) {
                fixture.queue.submitReserved(EcuCommand(token, EcuCommandKind.MODE04, 100L) {
                    markTransportStarted()
                    ownerEntered.complete(Unit)
                    releaseBlockingIo.await()
                    "late sync response"
                })
            }
        }

        try {
            ownerEntered.await()
            val later = async {
                fixture.queue.submit(EcuCommand(token, EcuCommandKind.READ, Long.MAX_VALUE) {
                    laterEntered.complete(Unit)
                    "next"
                })
            }
            now.set(100L)
            deadline.complete(Unit)
            assertFalse(reserved.isCompleted)
            assertFalse(laterEntered.isCompleted)
            releaseBlockingIo.countDown()
            assertEquals(EcuCommandResult.OutcomeUnknown(), reserved.await())
            assertEquals(EcuCommandResult.Completed("next"), later.await())
            assertTrue(laterEntered.isCompleted)
        } finally {
            releaseBlockingIo.countDown()
            fixture.close()
            ownerDispatcher.close()
        }
    }

    private class Fixture(
        awaitDeadline: suspend (Long, () -> Long) -> Unit = { _, _ -> CompletableDeferred<Unit>().await() },
        dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined,
        nowNanos: () -> Long = { 0L },
    ) {
        private val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val queue = EcuCommandQueue(
            scope = scope,
            dispatcher = dispatcher,
            nowNanos = nowNanos,
            awaitDeadline = awaitDeadline,
        )

        fun activate(): EcuSessionToken = queue.newSessionToken().also(queue::activate)

        fun close() {
            queue.close()
            scope.cancel()
        }

        fun cancelParentScope() = scope.cancel()
    }
}

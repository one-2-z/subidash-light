package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.LearnedValues
import com.o2z.subidash.light.ssm.Obd2
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ui.DtcClearOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/** Shared publication and request hand-off for session-owned diagnostic clients. */
object EcuLink {
    /** Guards handle publication/retirement and identity snapshots; transport ordering belongs to [commandQueue]. */
    val mutex = Mutex()
    /** Published SSM handle for identity/lifecycle checks; diagnostic exchanges must use the command queue. */
    @Volatile var client: SsmClient? = null
    /** Service instance that published [client]; an old service must never close a replacement's session. */
    @Volatile var clientOwner: EcuService? = null
    data class LearningRecoveryRequest(val init: EcuInit, val result: CompletableDeferred<LearnedValues.Result?>)
    /** Control-plane hand-off only: the session owner performs recovery; diagnostic I/O still enters [commandQueue]. */
    @Volatile var learningRecovery: LearningRecoveryRequest? = null
    /** Set instead of [client] while the car is read over standard OBD-II. */
    @Volatile var obd: Obd2? = null
    /** Identity owner prevents an old service's finally block from clearing a replacement session's OBD handle. */
    @Volatile var obdOwner: EcuService? = null

    /** Process-wide diagnostic lane; each published SSM client receives its own non-reusable session token. */
    private val commandScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val commandQueue = EcuCommandQueue(commandScope, Dispatchers.IO)
    private var commandSessionHandle: Any? = null
    private var commandSessionToken: EcuSessionToken? = null

    /**
     * Control-plane hand-off for the scanner's «стереть коды» while SSM is active. The session owner claims it between
     * polls and submits the actual detach/OBD/reattach operation as one FIFO owner reservation.
     */
    private val clearRequests = Mode04RequestSlot()

    /** These requests need the session owner back in its loop before they can enter the FIFO. */
    internal fun diagnosticPending(expectedClient: SsmClient) =
        clearRequests.queuedFor(expectedClient) || learningRecovery?.result?.isActive == true

    internal suspend fun queueClearRequest(
        request: CompletableDeferred<DtcClearOutcome>,
        beforeWrite: (Obd2) -> Unit,
    ): Boolean = mutex.withLock {
        val owner = client ?: return@withLock false
        clearRequests.enqueue(request, owner, beforeWrite)
    }

    internal suspend fun claimClearRequest(expectedClient: SsmClient): CompletableDeferred<DtcClearOutcome>? = mutex.withLock {
        if (client !== expectedClient) return@withLock null
        clearRequests.claim(expectedClient)
    }

    internal suspend fun queueDirectObdClearRequest(
        request: CompletableDeferred<DtcClearOutcome>,
        beforeWrite: (Obd2) -> Unit,
    ): Boolean = mutex.withLock {
        val owner = obd ?: return@withLock false
        clearRequests.enqueue(request, owner, beforeWrite)
    }

    internal suspend fun claimDirectObdClearRequest(request: CompletableDeferred<DtcClearOutcome>): Obd2? = mutex.withLock {
        val owner = clearRequests.claim(request) ?: return@withLock null
        if (obd === owner) owner as? Obd2 else {
            clearRequests.complete(request, DtcClearOutcome.NOT_SENT)
            null
        }
    }

    /** Call while holding [mutex], immediately before unpublishing a session's client/OBD handle. */
    internal suspend fun retireQueuedClearRequest(owner: Any) {
        clearRequests.retireQueued(owner)
        if (owner === commandSessionHandle) {
            commandSessionToken?.let(commandQueue::retire)
            commandSessionHandle = null
            commandSessionToken = null
        }
    }
    internal suspend fun clearRequestBeforeWrite(request: CompletableDeferred<DtcClearOutcome>): ((Obd2) -> Unit)? =
        clearRequests.beforeWrite(request)
    internal fun clearRequestPhase(request: CompletableDeferred<DtcClearOutcome>): Mode04RequestSlot.Phase = clearRequests.phase(request)
    internal suspend fun completeClearRequest(request: CompletableDeferred<DtcClearOutcome>, outcome: DtcClearOutcome) =
        clearRequests.complete(request, outcome)
    internal suspend fun abandonQueuedClearRequest(request: CompletableDeferred<DtcClearOutcome>): Boolean =
        clearRequests.abandonQueued(request)

    /** Atomically transfers the queued Learning request to the SSM session owner. */
    internal suspend fun takeLearningRecovery(): LearningRecoveryRequest? = mutex.withLock {
        takeLearningRecoveryLocked()
    }

    /** Call only while holding [mutex]; a stale request must never clear a newer mailbox entry. */
    internal fun takeLearningRecoveryLocked(): LearningRecoveryRequest? =
        learningRecovery.also { learningRecovery = null }

    /** Clears only the exact request being retired; a newer request may already occupy the mailbox. */
    internal suspend fun clearLearningRecovery(request: LearningRecoveryRequest): Boolean = mutex.withLock {
        if (learningRecovery !== request) return@withLock false
        learningRecovery = null
        true
    }

    /**
     * Execute one SSM operation in the process-wide FIFO lane. The shared mutex remains an
     * interop barrier while legacy polling/TCU/Mode04 callers are migrated in later slices.
     * Call [EcuCommandContext.markTransportStarted] at the exact first-write boundary.
     */
    internal suspend fun <T> executeSsmCommand(
        kind: EcuCommandKind,
        timeoutMs: Long = 30_000L,
        expectedClient: SsmClient? = null,
        allowUnpublished: Boolean = false,
        operation: suspend EcuCommandContext.(SsmClient) -> T,
    ): EcuCommandResult<T> {
        require(timeoutMs > 0L)
        require(expectedClient != null) { "an exact SSM client is required" }
        val session = mutex.withLock {
            val current = client
            if ((!allowUnpublished && current !== expectedClient) ||
                (allowUnpublished && current != null && current !== expectedClient)
            ) return@withLock null
            val token = if (commandSessionHandle === expectedClient) {
                checkNotNull(commandSessionToken)
            } else {
                commandSessionToken?.let(commandQueue::retire)
                val fresh = commandQueue.newSessionToken()
                commandQueue.activate(fresh)
                commandSessionHandle = expectedClient
                commandSessionToken = fresh
                fresh
            }
            expectedClient to token
        } ?: return EcuCommandResult.NotSent

        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        return commandQueue.submit(EcuCommand(session.second, kind, deadlineNanos) {
            mutex.withLock {
                if (session.first !== expectedClient ||
                    (!allowUnpublished && client !== session.first) ||
                    (allowUnpublished && client != null && client !== session.first)
                ) {
                    throw CancellationException("SSM session changed before queued ECU command")
                }
                ensureActiveBeforeTransport()
                // Observe the existing send marker. A queued or declined operation has not paused polling.
                val pause = when (kind) {
                    EcuCommandKind.READ, EcuCommandKind.LEARNING, EcuCommandKind.WRITE -> expectedClient.onDiagnosticStart
                    else -> null
                }
                if (pause == null) operation(session.first)
                else operation(EcuCommandContext(
                    ensureActive = { ensureActiveBeforeTransport() },
                    markStarted = { markTransportStarted(); pause() },
                ), session.first)
            }
        })
    }

    /**
     * A multi-step session transaction that must own the FIFO lane while acquiring/releasing the shared lock itself.
     * Used only for owner-driven hand-offs that detach the SSM client before completing (for example CAN SSM → OBD Mode 04).
     */
    internal suspend fun <T> executeSsmOwnerTransaction(
        kind: EcuCommandKind,
        timeoutMs: Long = 120_000L,
        expectedClient: SsmClient,
        operation: suspend EcuCommandContext.(SsmClient) -> T,
    ): EcuCommandResult<T> {
        require(timeoutMs > 0L)
        val token = mutex.withLock {
            if (client !== expectedClient) return@withLock null
            if (commandSessionHandle === expectedClient) checkNotNull(commandSessionToken)
            else {
                commandSessionToken?.let(commandQueue::retire)
                commandQueue.newSessionToken().also { fresh ->
                    commandQueue.activate(fresh)
                    commandSessionHandle = expectedClient
                    commandSessionToken = fresh
                }
            }
        } ?: return EcuCommandResult.NotSent
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        // This entry is a FIFO reservation: the session-owner coroutine executes the hand-off body,
        // while the queue worker holds the lane until the owner-side transport operation has unwound.
        return commandQueue.submitReserved(EcuCommand(token, kind, deadlineNanos) {
            mutex.withLock {
                if (client !== expectedClient) throw CancellationException("SSM session changed before queued transaction")
                ensureActiveBeforeTransport()
            }
            operation(expectedClient)
        })
    }

    /** Queue one OBD operation in the same FIFO as SSM; allowUnpublished is reserved for the session's initial init. */
    internal suspend fun <T> executeObdCommandResult(
        kind: EcuCommandKind,
        timeoutMs: Long = 30_000L,
        expectedObd: Obd2,
        allowUnpublished: Boolean = false,
        operation: suspend EcuCommandContext.(Obd2) -> T,
    ): EcuCommandResult<T> {
        require(timeoutMs > 0L)
        val token = mutex.withLock {
            if ((!allowUnpublished && obd !== expectedObd) ||
                (allowUnpublished && (obd != null || obdOwner != null || client != null))
            ) return@withLock null
            if (commandSessionHandle === expectedObd) checkNotNull(commandSessionToken)
            else {
                commandSessionToken?.let(commandQueue::retire)
                commandQueue.newSessionToken().also { fresh ->
                    commandQueue.activate(fresh)
                    commandSessionHandle = expectedObd
                    commandSessionToken = fresh
                }
            }
        } ?: return EcuCommandResult.NotSent
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        val result = commandQueue.submit(EcuCommand(token, kind, deadlineNanos) {
            mutex.withLock {
                if ((!allowUnpublished && obd !== expectedObd) ||
                    (allowUnpublished && (obd != null || obdOwner != null || client != null))
                ) throw CancellationException("OBD session changed before queued command")
                ensureActiveBeforeTransport()
                operation(expectedObd)
            }
        })
        currentCoroutineContext().ensureActive()
        return result
    }

    /** OBD multi-step transaction whose body owns the mutex at each exact write boundary. */
    internal suspend fun <T> executeObdTransaction(
        kind: EcuCommandKind,
        timeoutMs: Long = 60_000L,
        expectedObd: Obd2,
        operation: suspend EcuCommandContext.(Obd2) -> T,
    ): EcuCommandResult<T> {
        require(timeoutMs > 0L)
        val token = mutex.withLock {
            if (obd !== expectedObd) return@withLock null
            if (commandSessionHandle === expectedObd) checkNotNull(commandSessionToken)
            else {
                commandSessionToken?.let(commandQueue::retire)
                commandQueue.newSessionToken().also { fresh ->
                    commandQueue.activate(fresh)
                    commandSessionHandle = expectedObd
                    commandSessionToken = fresh
                }
            }
        } ?: return EcuCommandResult.NotSent
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        val result = commandQueue.submit(EcuCommand(token, kind, deadlineNanos) {
            mutex.withLock {
                if (obd !== expectedObd) throw CancellationException("OBD session changed before queued transaction")
                ensureActiveBeforeTransport()
            }
            operation(expectedObd)
        })
        currentCoroutineContext().ensureActive()
        return result
    }

    /** Serialize adapter-level OBD discovery/init that happens before an Obd2 handle exists. */
    internal suspend fun <T> executeDetachedBootstrap(
        kind: EcuCommandKind,
        timeoutMs: Long = 30_000L,
        operation: suspend EcuCommandContext.() -> T,
    ): EcuCommandResult<T> {
        require(timeoutMs > 0L)
        val bootstrapOwner = Any()
        val token = mutex.withLock {
            if (client != null || obd != null) return@withLock null
            commandSessionToken?.let(commandQueue::retire)
            commandQueue.newSessionToken().also { fresh ->
                commandQueue.activate(fresh)
                commandSessionHandle = bootstrapOwner
                commandSessionToken = fresh
            }
        } ?: return EcuCommandResult.NotSent
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        val result = commandQueue.submit(EcuCommand(token, kind, deadlineNanos) {
            mutex.withLock {
                if (client != null || obd != null) throw CancellationException("diagnostic session published during OBD bootstrap")
                ensureActiveBeforeTransport()
            }
            operation()
        })
        currentCoroutineContext().ensureActive()
        return result
    }

    /** Compatibility adapter for ordinary SSM calls: nullable ECU replies stay nullable; lifecycle/transport failures throw. */
    internal suspend fun <T> executeSsmCommandOrThrow(
        kind: EcuCommandKind,
        timeoutMs: Long = 30_000L,
        expectedClient: SsmClient? = null,
        allowUnpublished: Boolean = false,
        operation: suspend EcuCommandContext.(SsmClient) -> T,
    ): T? {
        val result = executeSsmCommand(kind, timeoutMs, expectedClient, allowUnpublished, operation)
        currentCoroutineContext().ensureActive()
        return when (result) {
            is EcuCommandResult.Completed -> result.value
            EcuCommandResult.NotSent -> throw CancellationException("ECU session retired before command transport")
            is EcuCommandResult.OutcomeUnknown -> throw result.cause ?: java.io.IOException("ECU command outcome unknown")
            is EcuCommandResult.Failed -> throw result.cause
        }
    }

    /** Polling callers keep NotSent/OutcomeUnknown distinct from an ECU's ordinary nullable reply. */
    internal suspend fun <T> executeSsmCommandResult(
        kind: EcuCommandKind,
        timeoutMs: Long = 30_000L,
        expectedClient: SsmClient? = null,
        allowUnpublished: Boolean = false,
        operation: suspend EcuCommandContext.(SsmClient) -> T,
    ): EcuCommandResult<T> {
        val result = executeSsmCommand(kind, timeoutMs, expectedClient, allowUnpublished, operation)
        currentCoroutineContext().ensureActive()
        return result
    }

    /** One DTC snapshot is one queued command, pinned to the exact published SSM client across all chunks. */
    internal suspend fun readSsmBatch(
        expectedClient: SsmClient,
        chunks: List<IntArray>,
        dest: Int,
        sessionIsCurrent: () -> Boolean,
    ): List<ByteArray>? = when (val result = executeSsmCommand(
        kind = EcuCommandKind.READ,
        expectedClient = expectedClient,
    ) { current ->
        if (!sessionIsCurrent()) return@executeSsmCommand null
        val answers = ArrayList<ByteArray>(chunks.size)
        for (addresses in chunks) {
            if (!sessionIsCurrent()) return@executeSsmCommand null
            markTransportStarted()
            val bytes = current.read(addresses, dest) ?: return@executeSsmCommand null
            answers += bytes
        }
        answers.takeIf { sessionIsCurrent() }
    }) {
        is EcuCommandResult.Completed -> result.value
        EcuCommandResult.NotSent, is EcuCommandResult.OutcomeUnknown, is EcuCommandResult.Failed -> null
    }

    /** Queue a K-line retry only while a CAN client is published; the session owner performs the actual bus switch. */
    suspend fun requestLearningRecovery(init: EcuInit): LearnedValues.Result? {
        val request = LearningRecoveryRequest(init, CompletableDeferred())
        val queued = mutex.withLock {
            if (client?.transport?.isCan != true || learningRecovery != null) false
            else {
                learningRecovery = request
                true
            }
        }
        if (!queued) return null
        return awaitLearningRecovery(request, LEARNING_RECOVERY_TIMEOUT_MS)
    }

    /** Kept separate so the timeout/cancellation ownership can be exercised without a 30-second test. */
    internal suspend fun awaitLearningRecovery(
        request: LearningRecoveryRequest,
        timeoutMs: Long,
    ): LearnedValues.Result? = try {
        withTimeoutOrNull(timeoutMs) { request.result.await() }
    } finally {
        withContext(NonCancellable) {
            if (!request.result.isCompleted) request.result.cancel()
            mutex.withLock { if (learningRecovery === request) learningRecovery = null }
        }
    }
}

package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.LearnedValues
import com.o2z.subidash.light.ssm.Obd2
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ui.DtcClearOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Shared publication and request hand-off for session-owned diagnostic clients. */
object EcuLink {
    val mutex = Mutex()
    @Volatile var client: SsmClient? = null
    /** Service instance that published [client]; an old service must never close a replacement's session. */
    @Volatile var clientOwner: EcuService? = null
    data class LearningRecoveryRequest(val init: EcuInit, val result: CompletableDeferred<LearnedValues.Result?>)
    /** One Learning retry queued for the session owner; never close or replace [client] from the UI. */
    @Volatile var learningRecovery: LearningRecoveryRequest? = null
    /** Set instead of [client] while the car is read over standard OBD-II. */
    @Volatile var obd: Obd2? = null
    /** Identity owner prevents an old service's finally block from clearing a replacement session's OBD handle. */
    @Volatile var obdOwner: EcuService? = null

    /**
     * A request for the usual scanner's «стереть коды» (OBD-II mode 04) while the car is read over SSM: the polling loop
     * takes it between two reads, leaves SSM for a moment, asks mode 04 and goes back (see EcuService.obdClearOnce).
     */
    private val clearRequests = Mode04RequestSlot()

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
    internal suspend fun retireQueuedClearRequest(owner: Any) { clearRequests.retireQueued(owner) }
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

    suspend fun <T> use(block: (SsmClient) -> T): T? = mutex.withLock {
        val current = client ?: return@withLock null
        try {
            block(current)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
    }

    /** Destructive callers must see unexpected failures; null means only that no client was published. */
    suspend fun <T> useForWrite(block: (SsmClient) -> T): T? = mutex.withLock {
        val current = client ?: return@withLock null
        block(current)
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

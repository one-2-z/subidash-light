package com.o2z.subidash.light.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Unique, immutable identity for one published diagnostic session. */
class EcuSessionToken internal constructor(val id: Long) {
}

enum class EcuCommandKind {
    READ,
    INITIALIZE,
    LEARNING,
    STREAM_START,
    STREAM_STOP,
    POLL,
    TCU_READ,
    WRITE,
    MODE04,
}

sealed interface EcuCommandResult<out T> {
    data class Completed<T>(val value: T) : EcuCommandResult<T>
    data object NotSent : EcuCommandResult<Nothing>
    data class OutcomeUnknown(val cause: Throwable? = null) : EcuCommandResult<Nothing>
    data class Failed(val cause: Throwable) : EcuCommandResult<Nothing>
}

class EcuCommandQueueFullException : IllegalStateException("ECU command queue is full")

/**
 * A command deadline is an absolute value from the queue's monotonic clock. The operation must
 * call [EcuCommandContext.markTransportStarted] immediately before its first transport write.
 */
class EcuCommand<T>(
    val session: EcuSessionToken,
    val kind: EcuCommandKind,
    val deadlineNanos: Long,
    val operation: suspend EcuCommandContext.() -> T,
)

class EcuCommandContext internal constructor(
    private val ensureActive: suspend () -> Unit,
    private val markStarted: suspend () -> Unit,
) {
    suspend fun ensureActiveBeforeTransport() = ensureActive()
    suspend fun markTransportStarted() = markStarted()
}

/**
 * FIFO, single-consumer transport lane. Queue lifecycle is tied to the injected scope, but the
 * worker itself is shielded from parent cancellation so a marked transport call retains the lane
 * until it physically returns. The deadline watcher uses a separate dispatcher for the same reason.
 */
class EcuCommandQueue(
    scope: CoroutineScope,
    dispatcher: CoroutineDispatcher,
    private val nowNanos: () -> Long = System::nanoTime,
    private val awaitDeadline: suspend (deadlineNanos: Long, nowNanos: () -> Long) -> Unit =
        { deadline, clock ->
            while (true) {
                val remaining = deadline - clock()
                if (remaining <= 0L) break
                delay((remaining / 1_000_000L).coerceAtLeast(1L))
            }
        },
    timerDispatcher: CoroutineDispatcher = Dispatchers.Default,
    capacity: Int = DEFAULT_CAPACITY,
) {
    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    private val activeToken = AtomicReference<EcuSessionToken?>(null)
    private val retiredTokens = ConcurrentHashMap.newKeySet<EcuSessionToken>()
    private val lifecycleLock = Any()
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)
    private val shutdownSignal = CompletableDeferred<Unit>()
    private val commands = Channel<Entry<*>>(capacity)
    private val entries = ConcurrentHashMap.newKeySet<Entry<*>>()
    private val commandDispatcher = dispatcher
    private val workerScope = CoroutineScope(SupervisorJob() + dispatcher)
    private val timerScope = CoroutineScope(SupervisorJob() + timerDispatcher)
    private val worker: Job = workerScope.launch {
        try {
            for (entry in commands) {
                try {
                    entry.process()
                } catch (cancelled: CancellationException) {
                    entry.finishCancellation()
                } catch (failure: Throwable) {
                    entry.finishFailure(failure)
                }
            }
        } finally {
            while (true) {
                val pending = commands.tryReceive().getOrNull() ?: break
                pending.finishNotSent()
            }
            entries.forEach { it.finishWorkerStopped() }
            workerScope.cancel()
        }
    }

    init {
        scope.coroutineContext[Job]?.invokeOnCompletion { close() }
    }

    fun newSessionToken(): EcuSessionToken = EcuSessionToken(TOKEN_IDS.incrementAndGet())

    /** Activation and retirement are serialized with the transport-start marker. */
    fun activate(token: EcuSessionToken) = synchronized(lifecycleLock) {
        check(!closed.get()) { "queue is closed" }
        check(token !in retiredTokens) { "a retired session token cannot be reactivated" }
        val previous = activeToken.getAndSet(token)
        if (previous != null && previous !== token) {
            retiredTokens.add(previous)
            entries.filter { it.sessionToken() === previous }.forEach { it.retireBeforeTransport() }
        }
    }

    /** Queued and pre-marker work is completed NotSent immediately; marked work retains the lane. */
    fun retire(token: EcuSessionToken) = synchronized(lifecycleLock) {
        retiredTokens.add(token)
        activeToken.compareAndSet(token, null)
        entries.filter { it.sessionToken() === token }.forEach { it.retireBeforeTransport() }
    }

    suspend fun <T> submit(command: EcuCommand<T>): EcuCommandResult<T> {
        val entry = Entry(command)
        if (!enqueue(command, entry)) return EcuCommandResult.NotSent
        return try {
            entry.result.await()
        } catch (cancelled: CancellationException) {
            entry.cancelCaller()
            if (entry.transportStarted()) EcuCommandResult.OutcomeUnknown() else EcuCommandResult.NotSent
        }
    }

    /**
     * Enqueues one ordinary bounded FIFO entry, but runs its operation in the submitting caller's
     * coroutine context after the entry reaches the head. The worker waits for that owner operation
     * to physically finish, including blocking calls that cannot be interrupted by cancellation.
     *
     * After the transport marker, cancellation/deadline completes this caller with OutcomeUnknown
     * while the worker keeps the lane until the owner operation returns. Before the marker, the
     * owner job is cancelled and joined before the reservation releases the lane.
     */
    suspend fun <T> submitReserved(command: EcuCommand<T>): EcuCommandResult<T> {
        val ownerContext = currentCoroutineContext()
        val permit = CompletableDeferred<EcuCommandContext>()
        val ownerResult = CompletableDeferred<Result<T>>()
        val bridge = EcuCommand(
            session = command.session,
            kind = command.kind,
            deadlineNanos = command.deadlineNanos,
        ) {
            val context = this
            permit.complete(context)
            // Keep the worker's execution alive even when the bridge is cancelled. The submitter
            // completes ownerResult only after an unmarked owner operation has physically stopped.
            withContext(kotlinx.coroutines.NonCancellable) {
                ownerResult.await().getOrThrow()
            }
        }
        val entry = Entry(bridge)
        if (!enqueue(bridge, entry)) return EcuCommandResult.NotSent

        var ownerJob: Job? = null
        return try {
            val first = kotlinx.coroutines.selects.select<ReservationEvent<T>> {
                permit.onAwait { ReservationEvent.Granted(it) }
                entry.result.onAwait { ReservationEvent.Finished(it) }
            }
            when (first) {
                is ReservationEvent.Finished -> return first.result
                is ReservationEvent.Granted -> {
                    // Strip only Job: dispatcher and caller thread-context elements are retained.
                    val ownerJobRoot = SupervisorJob()
                    val ownerScope = CoroutineScope(ownerContext.minusKey(Job) + ownerJobRoot)
                    ownerJob = ownerScope.launch {
                        ownerResult.complete(runCatching { command.operation(first.context) })
                    }
                    ownerJob.invokeOnCompletion { cause ->
                        if (cause != null) ownerResult.complete(Result.failure(cause))
                        ownerJobRoot.cancel()
                    }
                }
            }
            val result = entry.result.await()
            if (result is EcuCommandResult.OutcomeUnknown) {
                // The caller owns the surrounding session lifecycle. Do not let it tear down the
                // transport while the detached owner operation is still inside blocking I/O.
                withContext(kotlinx.coroutines.NonCancellable) { ownerJob?.join() }
            }
            result
        } catch (cancelled: CancellationException) {
            entry.cancelCaller()
            if (entry.transportStarted()) {
                withContext(kotlinx.coroutines.NonCancellable) { ownerJob?.join() }
                EcuCommandResult.OutcomeUnknown()
            } else {
                withContext(kotlinx.coroutines.NonCancellable) {
                    ownerJob?.cancel()
                    ownerJob?.join()
                    ownerResult.complete(Result.failure(cancelled))
                }
                EcuCommandResult.NotSent
            }
        } finally {
            // A pre-marker timeout/retirement can complete the entry without cancelling this
            // caller. Stop any owner work before allowing the worker's bridge to finish.
            if (entry.result.isCompleted && !entry.transportStarted()) {
                withContext(kotlinx.coroutines.NonCancellable) {
                    ownerJob?.cancel()
                    ownerJob?.join()
                    ownerResult.complete(Result.failure(CancellationException("reservation ended before transport")))
                }
            }
        }
    }

    private fun <T> enqueue(command: EcuCommand<T>, entry: Entry<T>): Boolean = synchronized(lifecycleLock) {
        if (closed.get() || command.session in retiredTokens || activeToken.get() !== command.session) return@synchronized false
        entries.add(entry)
        entry.result.invokeOnCompletion {
            entries.remove(entry)
            entry.cancelDeadline()
        }
        entry.startDeadline()
        if (commands.trySend(entry).isFailure) {
            entry.result.complete(EcuCommandResult.Failed(EcuCommandQueueFullException()))
        }
        true
    }

    fun close() = synchronized(lifecycleLock) {
        if (closed.compareAndSet(false, true)) {
            activeToken.getAndSet(null)?.let(retiredTokens::add)
            shutdownSignal.complete(Unit)
            commands.close()
            entries.forEach { it.shutdownForQueue() }
            timerScope.cancel()
        }
    }

    private inner class Entry<T>(private val command: EcuCommand<T>) {
        val result = CompletableDeferred<EcuCommandResult<T>>()
        private val stateLock = Any()
        private var callerCancelled = false
        private var started = false
        private val callerCancellation = CompletableDeferred<Unit>()
        private val retiredBeforeStart = CompletableDeferred<Unit>()
        private val timeoutSignal = CompletableDeferred<Unit>()
        @Volatile private var deadlineJob: Job? = null

        fun startDeadline() {
            deadlineJob = timerScope.launch {
                awaitDeadline(command.deadlineNanos, nowNanos)
                synchronized(lifecycleLock) {
                    synchronized(stateLock) {
                        if (!result.isCompleted) {
                            if (started) result.complete(EcuCommandResult.OutcomeUnknown())
                            else result.complete(EcuCommandResult.NotSent)
                            timeoutSignal.complete(Unit)
                        }
                    }
                }
            }
            if (result.isCompleted) deadlineJob?.cancel()
        }

        fun cancelDeadline() { deadlineJob?.cancel() }

        fun sessionToken(): EcuSessionToken = command.session
        fun transportStarted(): Boolean = synchronized(stateLock) { started }

        fun cancelCaller() = synchronized(lifecycleLock) {
            synchronized(stateLock) { callerCancelled = true }
            callerCancellation.complete(Unit)
            if (!transportStarted()) result.complete(EcuCommandResult.NotSent)
        }

        fun retireBeforeTransport() = synchronized(stateLock) {
            if (!started) {
                result.complete(EcuCommandResult.NotSent)
                retiredBeforeStart.complete(Unit)
            }
        }

        private suspend fun ensureCanStartTransport() {
            currentCoroutineContext().ensureActive()
            synchronized(lifecycleLock) {
                synchronized(stateLock) {
                    if (callerCancelled) throw CancellationException("command caller cancelled before transport")
                    if (result.isCompleted) throw CancellationException("command completed before transport")
                    if (closed.get() || command.session in retiredTokens || activeToken.get() !== command.session) {
                        throw CancellationException("command session retired before transport")
                    }
                    if (nowNanos() >= command.deadlineNanos) throw CommandDeadlineReached()
                }
            }
        }

        private suspend fun markTransport() {
            currentCoroutineContext().ensureActive()
            synchronized(lifecycleLock) {
                synchronized(stateLock) {
                    if (callerCancelled) throw CancellationException("command caller cancelled before transport")
                    if (result.isCompleted) throw CancellationException("command completed before transport")
                    if (closed.get() || command.session in retiredTokens || activeToken.get() !== command.session) {
                        throw CancellationException("command session retired before transport")
                    }
                    if (nowNanos() >= command.deadlineNanos) throw CommandDeadlineReached()
                    started = true
                }
            }
        }

        suspend fun process() {
            val admitted = synchronized(lifecycleLock) {
                if (result.isCompleted || closed.get() || command.session in retiredTokens ||
                    activeToken.get() !== command.session || nowNanos() >= command.deadlineNanos
                ) {
                    result.complete(EcuCommandResult.NotSent)
                    false
                } else true
            }
            if (!admitted) return

            coroutineScope {
                val execution: Deferred<Result<T>> = async(commandDispatcher, start = CoroutineStart.DEFAULT) {
                    runCatching {
                        command.operation(
                            EcuCommandContext(
                                ensureActive = { ensureCanStartTransport() },
                                markStarted = { markTransport() },
                            ),
                        )
                    }
                }
                val event = try {
                    select<CommandEvent<T>> {
                        execution.onAwait { CommandEvent.Finished(it) }
                        timeoutSignal.onAwait { CommandEvent.TimedOut }
                        callerCancellation.onAwait { CommandEvent.CallerCancelled }
                        retiredBeforeStart.onAwait { CommandEvent.Retired }
                        shutdownSignal.onAwait { CommandEvent.Shutdown }
                    }
                } catch (cancelled: CancellationException) {
                    settleCancellation(execution)
                    return@coroutineScope
                }

                when (event) {
                    is CommandEvent.Finished -> {
                        if (nowNanos() >= command.deadlineNanos) {
                            if (transportStarted()) result.complete(EcuCommandResult.OutcomeUnknown())
                            else result.complete(EcuCommandResult.NotSent)
                        } else {
                            result.complete(event.result.toCommandResult(transportStarted()))
                        }
                    }
                    CommandEvent.TimedOut -> settleTimeout(execution)
                    CommandEvent.CallerCancelled -> settleCancellation(execution)
                    CommandEvent.Retired -> settleCancellation(execution)
                    CommandEvent.Shutdown -> settleShutdown(execution)
                }
            }
        }

        private suspend fun settleTimeout(execution: Deferred<Result<T>>) {
            if (transportStarted()) {
                result.complete(EcuCommandResult.OutcomeUnknown())
                execution.join()
            } else {
                execution.cancel()
                execution.join()
                result.complete(EcuCommandResult.NotSent)
            }
        }

        private suspend fun settleCancellation(execution: Deferred<Result<T>>) {
            if (transportStarted()) {
                result.complete(EcuCommandResult.OutcomeUnknown())
                execution.join()
            } else {
                execution.cancel()
                execution.join()
                result.complete(EcuCommandResult.NotSent)
            }
        }

        private suspend fun settleShutdown(execution: Deferred<Result<T>>) {
            if (transportStarted()) {
                result.complete(EcuCommandResult.OutcomeUnknown())
                execution.join()
            } else {
                execution.cancel()
                execution.join()
                result.complete(EcuCommandResult.NotSent)
            }
        }

        fun finishNotSent() {
            result.complete(EcuCommandResult.NotSent)
        }

        fun finishCancellation() {
            result.complete(if (transportStarted()) EcuCommandResult.OutcomeUnknown() else EcuCommandResult.NotSent)
        }

        fun finishFailure(failure: Throwable) {
            result.complete(if (transportStarted()) EcuCommandResult.OutcomeUnknown(failure) else EcuCommandResult.Failed(failure))
        }

        fun finishWorkerStopped() {
            result.complete(if (transportStarted()) EcuCommandResult.OutcomeUnknown() else EcuCommandResult.NotSent)
        }

        fun shutdownForQueue() = synchronized(stateLock) {
            if (started) result.complete(EcuCommandResult.OutcomeUnknown())
            else {
                result.complete(EcuCommandResult.NotSent)
                retiredBeforeStart.complete(Unit)
            }
        }

        private fun Result<T>.toCommandResult(started: Boolean): EcuCommandResult<T> =
            fold(
                onSuccess = { EcuCommandResult.Completed(it) },
                onFailure = { failure ->
                    when (failure) {
                        is CancellationException -> if (started) EcuCommandResult.OutcomeUnknown(failure) else EcuCommandResult.NotSent
                        is CommandDeadlineReached -> if (started) EcuCommandResult.OutcomeUnknown(failure) else EcuCommandResult.NotSent
                        else -> if (started) EcuCommandResult.OutcomeUnknown(failure) else EcuCommandResult.Failed(failure)
                    }
                },
            )
    }

    private sealed interface CommandEvent<out T> {
        data class Finished<T>(val result: Result<T>) : CommandEvent<T>
        data object TimedOut : CommandEvent<Nothing>
        data object CallerCancelled : CommandEvent<Nothing>
        data object Retired : CommandEvent<Nothing>
        data object Shutdown : CommandEvent<Nothing>
    }

    private sealed interface ReservationEvent<out T> {
        data class Granted(val context: EcuCommandContext) : ReservationEvent<Nothing>
        data class Finished<T>(val result: EcuCommandResult<T>) : ReservationEvent<T>
    }

    private class CommandDeadlineReached : CancellationException("command deadline reached before transport")

    companion object {
        const val DEFAULT_CAPACITY = 64
        private val TOKEN_IDS = AtomicLong(0L)
    }
}

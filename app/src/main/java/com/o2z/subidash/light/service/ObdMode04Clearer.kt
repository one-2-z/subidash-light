package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.Obd2
import com.o2z.subidash.light.ssm.ObdLink
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.ui.DtcClearOutcome
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Performs one temporary OBD-II Mode 04 operation while the owning SSM session is paused. */
internal object ObdMode04Clearer {
    internal const val DEFAULT_TIMEOUT_MS = 30_000L

    /** Distinguishes queue certainty cancellation from ordinary caller cancellation. */
    internal class OwnerQueueCancellation(cause: CancellationException) : CancellationException(cause.message) {
        init { initCause(cause) }
    }

    /** A K-line hand-off has no passive observer once the SSM receive owner is detached. */
    internal fun mode04TransportBlockReason(ssmIsCan: Boolean, obdIsCan: Boolean? = null): String? = when {
        !ssmIsCan -> "Стирание через K-line запрещено: во время OBD hand-off нет пассивного наблюдателя линии"
        obdIsCan == false -> obdTransportBlockReason()
        else -> null
    }

    internal fun requireCanObd(obd: Obd2) {
        obdTransportBlockReason(obd.link.isCan)?.let {
            throw com.o2z.subidash.light.ui.DtcResetBlockedException(it)
        }
    }

    private fun obdTransportBlockReason(): String =
        "Стирание через OBD K-line запрещено: пассивное наблюдение линии не поддерживается"

    private fun obdTransportBlockReason(obdIsCan: Boolean): String? =
        if (obdIsCan) null else obdTransportBlockReason()

    /** Check transport observability, run the potentially blocking safety read, then recheck line ownership at the write edge. */
    internal fun finalGateWithPassiveRecheck(
        ssmIsCan: Boolean,
        isPassive: () -> Boolean,
        safetyGate: (Obd2) -> Unit,
    ): (Obd2) -> Unit = { obd ->
        mode04TransportBlockReason(ssmIsCan, obd.link.isCan)?.let {
            throw com.o2z.subidash.light.ui.DtcResetBlockedException(it)
        }
        safetyGate(obd)
        if (isPassive()) throw com.o2z.subidash.light.ui.DtcResetBlockedException(
            "На K-линии обнаружен другой диагностический прибор; отправка команды запрещена",
        )
    }

    suspend fun clear(
        open: (() -> ObdLink?)?,
        beforeWrite: (Obd2) -> Unit,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        ensureActiveBeforeWrite: suspend () -> Unit = {},
    ): DtcClearOutcome {
        require(timeoutMs > 0L)
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        var clearStarted = false
        val outcome = try {
            withTimeoutOrNull(timeoutMs) {
                clearWithinDeadline(open, deadlineNanos, beforeWrite, ensureActiveBeforeWrite) { clearStarted = true }
            }
        } catch (_: DeadlineExceeded) {
            null
        } catch (_: OwnerQueueCancellation) {
            // The owner queue may cancel after the SSM hand-off marker but before Mode 04 itself.
            // Do not send the destructive command; the outer queue still reports hand-off certainty separately.
            return if (clearStarted) DtcClearOutcome.UNKNOWN else DtcClearOutcome.NOT_SENT
        }
        // The ECU may have accepted Mode 04 even when its synchronous request returned after the deadline.
        return outcome ?: if (clearStarted) DtcClearOutcome.UNKNOWN else DtcClearOutcome.NOT_SENT
    }

    private class DeadlineExceeded : CancellationException()

    private suspend fun checkDeadline(deadlineNanos: Long) {
        currentCoroutineContext().ensureActive()
        if (deadlineNanos - System.nanoTime() <= 0L) throw DeadlineExceeded()
    }

    private suspend fun clearWithinDeadline(
        open: (() -> ObdLink?)?,
        deadlineNanos: Long,
        beforeWrite: (Obd2) -> Unit,
        ensureActiveBeforeWrite: suspend () -> Unit,
        onClearStarted: () -> Unit,
    ): DtcClearOutcome {
        // The USB adapter may need a moment after SSM lets go of it: try to open the OBD-II link up to three times.
        var found: ObdLink? = null
        for (attempt in 1..3) {
            checkDeadline(deadlineNanos)
            found = if (open != null) {
                runCatchingExceptCancellation { open() }
                    .onFailure { SsmTrace.log("clear codes: open try $attempt: $it") }
                    .getOrNull()
            } else null
            try {
                checkDeadline(deadlineNanos)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                runCatching { found?.close() }
                throw cancelled
            }
            if (found != null) break
            SsmTrace.log("clear codes: no OBD-II link (try $attempt of 3)")
            if (attempt < 3) delay(700)
        }
        val link = found ?: run {
            SsmTrace.log("clear codes: giving up, no OBD-II link after 3 tries")
            return DtcClearOutcome.NOT_SENT
        }
        return try {
            val obd = Obd2(link)
            EcuLink.mutex.withLock {
                checkDeadline(deadlineNanos)
                val initialized = runCatchingExceptCancellation { obd.init() }.getOrDefault(false)
                checkDeadline(deadlineNanos)
                if (!initialized) {
                    SsmTrace.log("clear codes: OBD-II init failed")
                    DtcClearOutcome.NOT_SENT
                } else {
                    // init() is synchronous: a cancelled caller must not send mode 04 after that call returns.
                    checkDeadline(deadlineNanos)
                    ensureActiveBeforeWrite()
                    try {
                        beforeWrite(obd)
                    } catch (blocked: com.o2z.subidash.light.ui.DtcResetBlockedException) {
                        SsmTrace.log("clear codes: safety interlock: ${blocked.reason}", keep = true)
                        return@withLock DtcClearOutcome.NOT_SENT
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        SsmTrace.log("clear codes: final safety check failed: $failure", keep = true)
                        return@withLock DtcClearOutcome.NOT_SENT
                    }
                    checkDeadline(deadlineNanos)
                    // Recheck the FIFO command's cancellation/deadline after safety reads and at the write edge.
                    ensureActiveBeforeWrite()
                    onClearStarted()
                    val accepted = runCatchingExceptCancellation { obd.clearDtcs() }.getOrDefault(false)
                    // A synchronous request can overrun the deadline; observe it before reporting its result.
                    checkDeadline(deadlineNanos)
                    SsmTrace.log("clear codes: mode 04 ${if (accepted) "accepted" else "refused"}")
                    if (accepted) DtcClearOutcome.ACCEPTED else DtcClearOutcome.UNKNOWN
                }
            }
        } finally {
            runCatching { link.close() }
        }
    }
}

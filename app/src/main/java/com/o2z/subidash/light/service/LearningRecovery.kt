package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.LINK_LOSS_MS
import com.o2z.subidash.light.ssm.EcuInit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.min

internal const val LEARNING_RECOVERY_TIMEOUT_MS = 30_000L

/** The dashboard hold while a session temporarily leaves CAN to read Learning on K-line. */
internal class LearningDetourHold(
    private val klinePhaseMs: Long = 12_000L,
    private val canRestorePhaseMs: Long = 15_000L,
    private val maxTotalMs: Long = 35_000L,
    private val failureGraceMs: Long = LINK_LOSS_MS,
) {
    enum class Phase { IDLE, KLINE, CAN_RESTORE, COMPLETE, FAILED }

    var phase: Phase = Phase.IDLE
        private set
    /** Session-owned restoration remains required even if the UI waiter's Deferred times out or is cancelled. */
    var requiresCanRestore: Boolean = false
        private set
    private var hardDeadlineMs = 0L

    /** Start conservatively: even a slow synchronous adapter open gets the bounded overall window. */
    fun begin(nowMs: Long): Long {
        phase = Phase.KLINE
        requiresCanRestore = false
        hardDeadlineMs = nowMs + maxTotalMs
        return hardDeadlineMs
    }

    /** Called after the K-line init has returned; the initial hard window also covers a slow blocking init. */
    fun klineReady(nowMs: Long): Long = phaseDeadline(Phase.KLINE, nowMs, klinePhaseMs)

    /** Learning's cancellation/progress checks keep a slow but active read from expiring its phase window. */
    fun klineProgress(nowMs: Long): Long = phaseDeadline(Phase.KLINE, nowMs, klinePhaseMs)

    /** Always attempt to restore CAN after a started detour, even if the K-line read failed or was cancelled. */
    fun beginCanRestore(nowMs: Long): Long {
        requiresCanRestore = true
        return phaseDeadline(Phase.CAN_RESTORE, nowMs, maxTotalMs)
    }

    /** Refresh on each session-loop retry while CAN is being reopened and initialized. */
    fun canRestoreProgress(nowMs: Long): Long = phaseDeadline(Phase.CAN_RESTORE, nowMs, canRestorePhaseMs)

    /** The caller releases the hold only after the ECU session has published CONNECTED again. */
    fun complete(): Long {
        phase = Phase.COMPLETE
        requiresCanRestore = false
        return 0L
    }

    /** A bounded grace on failure; never extend beyond the hard overall deadline. */
    fun fail(nowMs: Long): Long {
        if (phase == Phase.IDLE || phase == Phase.COMPLETE || phase == Phase.FAILED) return 0L
        phase = Phase.FAILED
        requiresCanRestore = false
        return min(nowMs + failureGraceMs, hardDeadlineMs)
    }

    private fun phaseDeadline(next: Phase, nowMs: Long, durationMs: Long): Long {
        if (phase == Phase.IDLE || phase == Phase.COMPLETE || phase == Phase.FAILED) return 0L
        phase = next
        return min(nowMs + durationMs, hardDeadlineMs)
    }
}

/** ROM and SSM identity must both match; a ROM match alone is not enough to merge snapshots. */
internal fun sameLearningEcu(expected: EcuInit, actual: EcuInit): Boolean =
    expected.romId.equals(actual.romId, ignoreCase = true) &&
        expected.ssmId.equals(actual.ssmId, ignoreCase = true)

/** A matching identity on K-line is not proof that the original CAN session was restored. */
internal fun restoredLearningCanMatches(isCan: Boolean, expected: EcuInit, actual: EcuInit): Boolean =
    isCan && sameLearningEcu(expected, actual)

/** A synchronous adapter open cannot be interrupted; if its waiter was cancelled while blocked, close on return. */
internal suspend fun <T> openLearningRecoveryResource(
    request: CompletableDeferred<*>,
    open: () -> T,
    close: (T) -> Unit,
): T {
    currentCoroutineContext().ensureActive()
    request.ensureActive()
    val resource = open()
    try {
        currentCoroutineContext().ensureActive()
        request.ensureActive()
    } catch (cancelled: CancellationException) {
        runCatching { close(resource) }
        throw cancelled
    }
    return resource
}

/** Session shutdown must resolve every request state, including a request already moved out of the shared queue. */
internal fun completeLearningRecoveryRequests(vararg requests: EcuLink.LearningRecoveryRequest?) {
    val completed = mutableListOf<EcuLink.LearningRecoveryRequest>()
    requests.filterNotNull().forEach { request ->
        if (completed.none { it === request }) {
            request.result.complete(null)
            completed += request
        }
    }
}

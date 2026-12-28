package com.o2z.subidash.light.ui

import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.CanEcu
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.service.EcuLink
import com.o2z.subidash.light.service.ObdMode04Clearer
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.TcuReset
import com.o2z.subidash.light.ssm.TcuSnapshot
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.SsmExchangeResult
import com.o2z.subidash.light.ssm.Obd2
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A safety interlock block is separate from the transport outcome and carries a user-readable reason. */
class DtcResetBlockedException(val reason: String) : IllegalStateException(reason)

/** Run the final safety check and ECU write in one non-suspending block under the transport lock. */
internal suspend fun <T> withDtcResetWriteLock(
    mutex: Mutex,
    block: () -> T,
): T = mutex.withLock(action = block)

enum class DtcResetKind { OBD_MODE_04, SSM_ECU, SSM_TCU }

enum class DtcClearOutcome { ACCEPTED, REJECTED, NOT_SENT, UNKNOWN }

/** Observable lifecycle of the service-owned OBD mode 04 hand-off. */
enum class DtcClearRequestPhase { QUEUED, EXECUTING, COMPLETED, UNKNOWN }

fun dtcClearRequestPhase(completed: Boolean, stillQueued: Boolean): DtcClearRequestPhase = when {
    completed -> DtcClearRequestPhase.COMPLETED
    stillQueued -> DtcClearRequestPhase.QUEUED
    else -> DtcClearRequestPhase.EXECUTING
}

fun dtcMode04Outcome(accepted: Boolean?): DtcClearOutcome =
    if (accepted == true) DtcClearOutcome.ACCEPTED else DtcClearOutcome.UNKNOWN

fun dtcClearOutcome(result: SsmExchangeResult): DtcClearOutcome = when (result) {
    is SsmExchangeResult.Reply -> if (result.bytes.size == 1 && result.bytes[0] == 0x40.toByte())
        DtcClearOutcome.ACCEPTED else DtcClearOutcome.REJECTED
    is SsmExchangeResult.EcuRefused -> DtcClearOutcome.REJECTED
    is SsmExchangeResult.AdapterRefused -> DtcClearOutcome.NOT_SENT
    is SsmExchangeResult.NoResponse -> if (result.reason in setOf(
        SsmExchangeResult.NoResponseReason.PASSIVE,
        SsmExchangeResult.NoResponseReason.STREAM_BUSY,
        SsmExchangeResult.NoResponseReason.ADAPTER_NO_ACK,
    )) DtcClearOutcome.NOT_SENT else DtcClearOutcome.UNKNOWN
    else -> DtcClearOutcome.UNKNOWN
}

/** Inputs to the reset interlock, kept pure so every boundary can be unit-tested without an ECU or Android runtime. */
data class DtcResetSafetyState(
    val kind: DtcResetKind,
    val demo: Boolean = false,
    val connected: Boolean = false,
    val sharedLine: Boolean = false,
    val otherTester: Boolean = false,
    val linkCan: Boolean = false,
    val sample: EcuSnapshot = EcuSnapshot(),
    val tcu: TcuSnapshot? = null,
    val physicalParkConfirmed: Boolean = false,
)

object DtcResetSafety {
    const val MAX_SAMPLE_AGE_MS = EcuSnapshot.HOT_AGE_MS.toLong()
    const val MAX_RANGE_AGE_MS = 3_000L

    /** Null means the requested reset is safe to attempt; otherwise this is the reason shown to the driver. */
    fun blockReason(
        state: DtcResetSafetyState,
        nowMs: Long,
        elapsedNowMs: Long,
    ): String? {
        if (state.demo) return "Сброс недоступен в демо-режиме"
        if (state.linkCan) return "Сброс недоступен для Link CAN"
        if (!state.connected) return "Нет связи с автомобилем"
        if (state.sharedLine) return "K-линия отмечена как общая с другим прибором; отправка команд запрещена"
        if (state.otherTester) return "На K-линии обнаружен другой диагностический прибор; дождитесь, пока он освободит линию"

        val sample = state.sample
        val sampleFresh = sample.sampleElapsedMs > 0L && elapsedNowMs >= sample.sampleElapsedMs &&
            elapsedNowMs - sample.sampleElapsedMs <= MAX_SAMPLE_AGE_MS
        if (!sampleFresh) return "Нет свежих данных автомобиля; дождитесь обновления скорости и оборотов"
        if (sample.ages != null && (
                sample.ageMs(EcuParams.SPEED) > MAX_SAMPLE_AGE_MS ||
                    sample.ageMs(EcuParams.RPM_H, EcuParams.RPM_L) > MAX_SAMPLE_AGE_MS
            )) return "Нет свежих данных автомобиля; дождитесь обновления скорости и оборотов"
        val speed = sample.speedKmh ?: return "Скорость неизвестна; сброс заблокирован до получения свежих данных"
        if (speed > 0) return "Автомобиль движется; остановитесь перед сбросом"

        if (state.kind != DtcResetKind.OBD_MODE_04) {
            val rpm = sample.rpm ?: return "Обороты двигателя неизвестны; сброс SSM заблокирован до получения свежих данных"
            if (rpm > 0) return "Заглушите двигатель, оставив зажигание включённым"
        }

        if (state.kind == DtcResetKind.SSM_TCU) {
            val range = TcuReset.freshRangeAtElapsed(state.tcu, elapsedNowMs, MAX_RANGE_AGE_MS)
                ?: return "Нет свежего ответа селектора АКПП; дождитесь обновления положения"
            if (range !in setOf("P/N", "P")) return "Переведите селектор АКПП в P; положение N не подтверждает безопасную парковку"
            if (!state.physicalParkConfirmed) return "Подтвердите, что селектор физически установлен в P и стояночный тормоз включён"
        }
        return null
    }
}

/**
 * The codes screen's two resets, in one place. Thin: it only picks the existing [DtcRepo] call and tells the code watch to
 * look again; the USB and SSM/OBD-II work stays in [DtcRepo] and the polling service.
 *
 * - [resetCodesOnly]: what any scan tool's «clear codes» does (OBD-II mode 04): the codes and the check engine light, the
 *   adjustments stay. Button «Сбросить ошибки».
 * - [resetEcuAndCodes]: SSM's clear memory: the codes and the adjustments with them (on the engine unit its learned
 *   values too); over OBD-II, where there is no SSM, it is the same mode 04. Button «Сброс ЭБУ» (on the gearbox tab
 *   «Сброс блока АКПП», [dest] = [SsmClient.TCU]).
 */
class ResetDtcUseCase(private val dispatcher: CoroutineDispatcher = Dispatchers.IO) {
    /** Only a positive mode 04 response confirms success; a missing response leaves the result unknown. */
    suspend fun resetCodesOnly(onPhase: (DtcClearRequestPhase) -> Unit = {}): DtcClearOutcome = withContext(dispatcher) {
        requireSafe(DtcResetKind.OBD_MODE_04)
        val blockedReason = AtomicReference<String?>(null)
        val outcome = DtcRepo.clearCodes(onPhase, finalObdMode04Gate(DtcResetKind.OBD_MODE_04, false, blockedReason))
        blockedReason.get()?.let { throw DtcResetBlockedException(it) }
        com.o2z.subidash.light.service.CodeWatch.ask()
        outcome
    }

    /** SSM requires the echoed clear byte; OBD-II requires a positive mode 04 response. */
    suspend fun resetEcuAndCodes(dest: Int = SsmClient.ECU, physicalParkConfirmed: Boolean = false): DtcClearOutcome = withContext(dispatcher) {
        val obdMode = Repo.obdMode.value
        val kind = when {
            obdMode -> DtcResetKind.OBD_MODE_04
            dest == SsmClient.TCU -> DtcResetKind.SSM_TCU
            else -> DtcResetKind.SSM_ECU
        }
        requireSafe(kind, physicalParkConfirmed)
        val blockedReason = AtomicReference<String?>(null)
        val outcome = if (obdMode) {
            DtcRepo.clearObd(beforeWrite = finalObdMode04Gate(kind, physicalParkConfirmed, blockedReason))
        } else {
            DtcRepo.clear(dest) { requireSafe(kind, physicalParkConfirmed) }
        }
        blockedReason.get()?.let { throw DtcResetBlockedException(it) }
        com.o2z.subidash.light.service.CodeWatch.ask()
        outcome
    }

    /** Both direct OBD and the service-owned SSM→OBD detour require CAN; K-line has no passive observer here. */
    private fun finalObdMode04Gate(
        kind: DtcResetKind,
        physicalParkConfirmed: Boolean,
        blockedReason: AtomicReference<String?>,
    ): (Obd2) -> Unit = { obd ->
        try {
            ObdMode04Clearer.requireCanObd(obd)
            requireSafe(kind, physicalParkConfirmed, obd.readSpeedKmh(), hasFreshObdSpeed = true)
        } catch (blocked: DtcResetBlockedException) {
            blockedReason.set(blocked.reason)
            throw blocked
        }
    }

    /** Read all safety inputs again here, after the user has confirmed and immediately before touching the transport. */
    private fun requireSafe(
        kind: DtcResetKind,
        physicalParkConfirmed: Boolean = false,
        freshObdSpeed: Int? = null,
        hasFreshObdSpeed: Boolean = false,
    ) {
        val now = System.currentTimeMillis()
        val elapsedNow = android.os.SystemClock.elapsedRealtime()
        val state = DtcResetSafetyState(
            kind = kind,
            demo = Repo.demoOn.value || Repo.linkDemo.value,
            connected = Repo.link.value == LinkState.CONNECTED && !Repo.adapterReleased.value,
            sharedLine = Repo.settings.lineShared,
            otherTester = EcuLink.client?.transport?.passive == true,
            linkCan = CanEcu.active,
            sample = Repo.live.value.let { sample ->
                if (hasFreshObdSpeed) return@let sample.copy(
                    speedKmh = freshObdSpeed,
                    sampleElapsedMs = elapsedNow,
                    ages = null,
                )
                // The snapshot timestamp advances when any PID answers. Do not let that make a cached speed look fresh.
                if (Repo.obdMode.value && EcuLink.obd?.isPidFresh(0x0D, elapsedNow, DtcResetSafety.MAX_SAMPLE_AGE_MS) != true)
                    sample.copy(speedKmh = null)
                else sample
            },
            tcu = Repo.tcu.value,
            physicalParkConfirmed = physicalParkConfirmed,
        )
        DtcResetSafety.blockReason(state, now, elapsedNow)?.let { throw DtcResetBlockedException(it) }
    }
}

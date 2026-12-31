package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.LockState
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.ssm.TcuParams
import com.o2z.subidash.light.ssm.TcuSnapshot
import kotlinx.coroutines.sync.withLock
import kotlin.math.roundToInt

/** Owns TCU address discovery/retry state and the torque-converter lock-up calculation for one ECU service. */
internal class TcuSessionPoller(private val watch: TelemetryWatch) {
    private var addresses: IntArray? = null
    private var nextTryMs = 0L
    private var misses = 0
    private var answered = false
    private var atfOnly = false
    private var noForwardRange = false
    private var lockSlipSinceMs = 0L
    private var engineRpm: Int? = null
    private var engineAtMs = -1L
    private var pending: TcuSnapshot? = null

    /** Called before the ECU frame is logged. Only an actual RPM pair can close the interval. */
    suspend fun engineFrame(client: SsmClient, rpm: Int?, receivedMs: Long) {
        if (rpm == null || receivedMs <= engineAtMs || EcuLink.client !== client) return
        val before = engineRpm
        val start = engineAtMs
        engineAtMs = receivedMs
        engineRpm = rpm
        val sample = pending ?: return
        if (receivedMs < sample.sampleElapsedMs) return
        pending = null
        val aligned = alignedRpm(start, before ?: return, sample.sampleElapsedMs, receivedMs, rpm) ?: return
        if (aligned == sample.converterRpm) return
        EcuLink.mutex.withLock {
            if (EcuLink.client !== client || Repo.tcu.value !== sample) return@withLock
            val updated = refine(sample, aligned)
            if (updated.lock != LockState.SLIPPING && !isSlipping(updated, aligned, updated.slipPct)) {
                lockSlipSinceMs = 0L
            }
            Repo.tcu.value = updated
            Repo.tcuHistory.replaceLast(sample, updated)
        }
    }

    /** Reset the TCU discovery/retry state when a new engine ECU session is initialized. */
    fun resetForEcuSession() {
        addresses = null
        misses = 0
        answered = false
        noForwardRange = false
        nextTryMs = 0L
        engineRpm = null
        engineAtMs = -1L
        pending = null
        lockSlipSinceMs = 0L
    }

    suspend fun poll(client: SsmClient, now: Long, stats: PollStats) {
        var readAddresses = addresses
        if (readAddresses == null) {
            if (now < nextTryMs) return
            val initResult = EcuLink.executeSsmCommandResult(
                kind = EcuCommandKind.INITIALIZE,
                expectedClient = client,
            ) {
                markTransportStarted()
                client.init(SsmClient.TCU)
            }
            val init = when (initResult) {
                is EcuCommandResult.Completed -> initResult.value
                EcuCommandResult.NotSent -> return
                is EcuCommandResult.OutcomeUnknown -> {
                    initResult.cause?.let { throw it }
                    return
                }
                is EcuCommandResult.Failed -> throw initResult.cause
            }
            if (init == null) {
                // MY1999–2000 (Impreza GC/GF, Forester SF, Legacy BE/BH early): the engine already speaks SSM2 on K-line,
                // the TCU still the old SSM1 on its own line; FreeSSM can't read those either.
                val current = EcuLink.mutex.withLock {
                    if (EcuLink.client !== client) false else {
                        Repo.tcuStatus.value = if (answered) QUIET else "Блок АКПП не отвечает по SSM. На Subaru 1999–2000 годов (Impreza GC/GF, Forester SF, " +
                            "ранние Legacy BE/BH) он работает по старому протоколу SSM1 на другой линии, через K-line его не прочитать " +
                            "(FreeSSM тоже не видит). У механики блока нет, а через часть Bluetooth-адаптеров он недоступен (надёжнее KKL-кабель)"
                        true
                    }
                }
                if (!current) return
                nextTryMs = now + 60_000
                return
            }
            val published = EcuLink.mutex.withLock {
                if (EcuLink.client !== client) false else {
                    Repo.tcuInit.value = init
                    Repo.tcuStatus.value = "АКПП: ROM ${init.romId}"
                    true
                }
            }
            if (!published) throw kotlinx.coroutines.CancellationException("TCU init belongs to a retired ECU session")
            watch.setup(init)
            atfOnly = Repo.settings.tcuAtfOnly
            readAddresses = tcuList(init)
            addresses = readAddresses
        }
        if (readAddresses.isEmpty()) return
        val expectedInit = Repo.tcuInit.value ?: return
        if (Repo.settings.tcuAtfOnly != atfOnly) {
            atfOnly = Repo.settings.tcuAtfOnly
            readAddresses = tcuList(expectedInit)
            addresses = readAddresses
        }
        val readResult = EcuLink.executeSsmCommandResult(
            kind = EcuCommandKind.TCU_READ,
            expectedClient = client,
        ) {
            if (!sessionCurrent(client, expectedInit)) {
                throw kotlinx.coroutines.CancellationException("TCU watch belongs to a stale SSM init")
            }
            markTransportStarted()
            client.read(readAddresses, SsmClient.TCU)?.let { bytes ->
                val received = android.os.SystemClock.elapsedRealtime()
                TcuParams.decode(readAddresses, bytes, System.currentTimeMillis(), expectedInit, received) to bytes
            }
        }
        val reading = when (readResult) {
            is EcuCommandResult.Completed -> readResult.value
            EcuCommandResult.NotSent -> return
            is EcuCommandResult.OutcomeUnknown -> {
                readResult.cause?.let { throw it }
                return
            }
            is EcuCommandResult.Failed -> throw readResult.cause
        }
        val accepted = EcuLink.mutex.withLock {
            if (!sessionCurrent(client, expectedInit)) false
            else {
                if (reading == null) {
                    misses++
                    // 1.0-beta2 added switch byte 0x6A; some ECUs list it but refuse requests containing it.
                    when (tcuMiss(misses, answered, TcuParams.FWD in readAddresses)) {
                        TcuMiss.DROP_FWD -> {
                            noForwardRange = true
                            misses = 0
                            addresses = readAddresses.filter { it != TcuParams.FWD }.toIntArray()
                            SsmTrace.log("TCU: no answer with 0x6A, reading without it")
                        }
                        TcuMiss.BACK_OFF -> {
                            misses = 0
                            addresses = null
                            nextTryMs = now + EcuService.TCU_RETRY_MS
                            Repo.tcu.value = null
                            Repo.tcuStatus.value = QUIET
                            SsmTrace.log("TCU: ${EcuService.TCU_MISSES_MAX} requests unanswered, values cleared, init again in ${EcuService.TCU_RETRY_MS / 1000} s")
                        }
                        TcuMiss.NONE -> Unit
                    }
                } else {
                    misses = 0
                    answered = true
                }
                true
            }
        }
        if (!accepted || reading == null) return
        val (decoded, raw) = reading
        // The ticked ones this read lacks only: 0x51 and 0x6D were read twice a turn before.
        watch.pollAlongside(client, readAddresses, raw)
        EcuLink.mutex.withLock {
            if (!sessionCurrent(client, expectedInit)) return@withLock
            publish(decoded)
            if (decoded.atfC != null) stats.atfReading(decoded.sampleElapsedMs)
        }
    }

    /** The caller holds the ECU mutex and has checked the TCU identity. */
    internal fun publish(decoded: TcuSnapshot) {
        val snapshot = lockUp(decoded, engineRpm, decoded.sampleElapsedMs)
        pending = snapshot.takeIf { it.turbineRpm != null && engineRpm != null }
        Repo.tcu.value = snapshot
        Repo.tcuHistory.add(snapshot)
    }

    private fun sessionCurrent(client: SsmClient, expected: EcuInit): Boolean {
        val current = Repo.tcuInit.value ?: return false
        return EcuLink.client === client &&
            current.ssmId.equals(expected.ssmId, ignoreCase = true) &&
            current.romId.equals(expected.romId, ignoreCase = true) &&
            current.capabilities.contentEquals(expected.capabilities)
    }

    /** What to read from the transmission: all it has, or ATF and selector only. */
    private fun tcuList(init: EcuInit): IntArray {
        val all = TcuParams.supported(init).filter { !noForwardRange || it != TcuParams.FWD }.toIntArray()
        if (!atfOnly) return all
        return all.filter {
            it == TcuParams.ATF_OLD || it == TcuParams.ATF_NEW || it == TcuParams.RANGE || it == TcuParams.GEAR ||
                (it == TcuParams.FWD && TcuParams.manualSwitch(init))
        }.toIntArray()
    }

    /** Converter slip from engine/turbine speed and lock-up command; the warning window survives ECU polling rounds. */
    fun lockUp(tcu: TcuSnapshot, rpm: Int?, now: Long): TcuSnapshot {
        val slip = slipPercent(tcu, rpm)
        val slipping = isSlipping(tcu, rpm, slip)
        if (!slipping) lockSlipSinceMs = 0L else if (lockSlipSinceMs == 0L) lockSlipSinceMs = now
        val lock = LockState.of(tcu.lockUpPct, slip, if (lockSlipSinceMs == 0L) 0L else now - lockSlipSinceMs)
        if (lock == LockState.SLIPPING && Repo.settings.feature("atf")) {
            Alerts.raise(
                "lockSlip", "Блокировка гидротрансформатора сильно буксует: проскальзывание %.0f %% при команде %.0f %%. Коробка греется и изнашивается, не нагружайте машину и проверьте ATF и ошибки АКПП"
                    .format(slip, tcu.lockUpPct), Alerts.Level.DANGER, 30 * 60_000L,
            )
        }
        return tcu.copy(slipPct = slip, lock = lock, converterRpm = rpm)
    }

    companion object {
        internal fun alignedRpm(start: Long, before: Int, at: Long, end: Long, after: Int): Int? {
            if (end - start !in 1L..2000L || at !in start..end) return null
            return (before + (after - before) * ((at - start).toDouble() / (end - start))).roundToInt()
        }

        private fun isSlipping(tcu: TcuSnapshot, rpm: Int?, slip: Float?) =
            (tcu.lockUpPct ?: 0f) > 60f && (slip ?: 0f) > 10f && (rpm ?: 0) > 1200

        private fun slipPercent(tcu: TcuSnapshot, rpm: Int?): Float? =
            if (rpm != null && rpm > 800 && tcu.turbineRpm != null) (rpm - tcu.turbineRpm) * 100f / rpm else null

        /** Refinement is not a second lock-up observation. Never cancel an alarm or fire another one here. */
        internal fun refine(sample: TcuSnapshot, rpm: Int): TcuSnapshot {
            val slip = slipPercent(sample, rpm)
            val lock = if (sample.lock == LockState.SLIPPING) sample.lock else LockState.of(sample.lockUpPct, slip, 0L)
            return sample.copy(converterRpm = rpm, slipPct = slip, lock = lock)
        }

        private const val QUIET = "Блок АКПП перестал отвечать, пробую снова"

        internal fun tcuMiss(misses: Int, answered: Boolean, fwdInList: Boolean): TcuMiss = when {
            !answered && misses >= 2 && fwdInList -> TcuMiss.DROP_FWD
            misses >= EcuService.TCU_MISSES_MAX -> TcuMiss.BACK_OFF
            else -> TcuMiss.NONE
        }
    }
}

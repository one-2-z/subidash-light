package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.LockState
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.ssm.TcuParams
import com.o2z.subidash.light.ssm.TcuSnapshot
import kotlinx.coroutines.sync.withLock

/** Owns TCU address discovery/retry state and the torque-converter lock-up calculation for one ECU service. */
internal class TcuSessionPoller(private val watch: TelemetryWatch) {
    private var addresses: IntArray? = null
    private var nextTryMs = 0L
    private var misses = 0
    private var answered = false
    private var atfOnly = false
    private var noForwardRange = false
    private var lockSlipSinceMs = 0L

    /** Reset the TCU discovery/retry state when a new engine ECU session is initialized. */
    fun resetForEcuSession() {
        addresses = null
        misses = 0
        answered = false
        noForwardRange = false
        nextTryMs = 0L
    }

    suspend fun poll(client: SsmClient, now: Long) {
        var readAddresses = addresses
        if (readAddresses == null) {
            if (now < nextTryMs) return
            val init = EcuLink.mutex.withLock { client.init(SsmClient.TCU) }
            if (init == null) {
                // MY1999–2000 (Impreza GC/GF, Forester SF, Legacy BE/BH early): the engine already speaks SSM2 on K-line,
                // the TCU still the old SSM1 on its own line; FreeSSM can't read those either.
                Repo.tcuStatus.value = if (answered) QUIET else "Блок АКПП не отвечает по SSM. На Subaru 1999–2000 годов (Impreza GC/GF, Forester SF, " +
                    "ранние Legacy BE/BH) он работает по старому протоколу SSM1 на другой линии, через K-line его не прочитать " +
                    "(FreeSSM тоже не видит). У механики блока нет, а через часть Bluetooth-адаптеров он недоступен (надёжнее KKL-кабель)"
                nextTryMs = now + 60_000
                return
            }
            Repo.tcuInit.value = init
            watch.setup(init)
            atfOnly = Repo.settings.tcuAtfOnly
            readAddresses = tcuList(init)
            addresses = readAddresses
            Repo.tcuStatus.value = "АКПП: ROM ${init.romId}"
        }
        if (readAddresses.isEmpty()) return
        if (Repo.settings.tcuAtfOnly != atfOnly) {
            atfOnly = Repo.settings.tcuAtfOnly
            readAddresses = tcuList(Repo.tcuInit.value ?: return)
            addresses = readAddresses
        }
        val raw = EcuLink.mutex.withLock { client.read(readAddresses, SsmClient.TCU) }
        if (raw == null) {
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
            return
        }
        misses = 0
        answered = true
        // The ticked ones this read lacks only: 0x51 and 0x6D were read twice a turn before.
        watch.pollAlongside(client, readAddresses, raw)
        val snapshot = lockUp(TcuParams.decode(readAddresses, raw, now, Repo.tcuInit.value), Repo.live.value.rpm, now)
        Repo.tcu.value = snapshot
        Repo.tcuHistory.add(snapshot)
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
        val slip = tcu.turbineRpm?.let { turbine -> if (rpm != null && rpm > 800) (rpm - turbine) * 100f / rpm else null }
        val slipping = (tcu.lockUpPct ?: 0f) > 60f && (slip ?: 0f) > 10f && (rpm ?: 0) > 1200
        if (!slipping) lockSlipSinceMs = 0L else if (lockSlipSinceMs == 0L) lockSlipSinceMs = now
        val lock = LockState.of(tcu.lockUpPct, slip, if (lockSlipSinceMs == 0L) 0L else now - lockSlipSinceMs)
        if (lock == LockState.SLIPPING && Repo.settings.feature("atf")) {
            Alerts.raise(
                "lockSlip", "Блокировка гидротрансформатора сильно буксует: проскальзывание %.0f %% при команде %.0f %%. Коробка греется и изнашивается, не нагружайте машину и проверьте ATF и ошибки АКПП"
                    .format(slip, tcu.lockUpPct), Alerts.Level.DANGER, 30 * 60_000L,
            )
        }
        return tcu.copy(slipPct = slip, lock = lock)
    }

    companion object {
        private const val QUIET = "Блок АКПП перестал отвечать, пробую снова"

        internal fun tcuMiss(misses: Int, answered: Boolean, fwdInList: Boolean): TcuMiss = when {
            !answered && misses >= 2 && fwdInList -> TcuMiss.DROP_FWD
            misses >= EcuService.TCU_MISSES_MAX -> TcuMiss.BACK_OFF
            else -> TcuMiss.NONE
        }
    }
}

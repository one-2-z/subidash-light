package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.ReadAges
import com.o2z.subidash.light.ssm.TcuSnapshot
import com.o2z.subidash.light.ssm.SsmExchangeResult
import com.o2z.subidash.light.ui.DtcResetKind
import com.o2z.subidash.light.ui.DtcResetSafety
import com.o2z.subidash.light.ui.DtcResetSafetyState
import com.o2z.subidash.light.ui.DtcClearOutcome
import com.o2z.subidash.light.ui.DtcClearRequestPhase
import com.o2z.subidash.light.ui.dtcClearRequestPhase
import com.o2z.subidash.light.ui.dtcClearOutcome
import com.o2z.subidash.light.ui.dtcMode04Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

class ResetDtcSafetyTest {
    private val now = 20_000L

    private fun safe(
        kind: DtcResetKind = DtcResetKind.SSM_ECU,
        sample: EcuSnapshot = EcuSnapshot(timeMs = now, rpm = 0, speedKmh = 0),
        tcu: TcuSnapshot? = TcuSnapshot(timeMs = now, range = "P/N"),
        physicalParkConfirmed: Boolean = true,
    ) = DtcResetSafetyState(
        kind = kind,
        demo = false,
        connected = true,
        sharedLine = false,
        otherTester = false,
        linkCan = false,
        sample = sample,
        tcu = tcu,
        physicalParkConfirmed = physicalParkConfirmed,
    )

    @Test fun ssmEngineClearRequiresFreshKnownStationaryEngineData() {
        assertNull(DtcResetSafety.blockReason(safe(), now))
        assertEquals(
            "Автомобиль движется; остановитесь перед сбросом",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now, rpm = 0, speedKmh = 1)), now),
        )
        assertEquals(
            "Заглушите двигатель, оставив зажигание включённым",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now, rpm = 1, speedKmh = 0)), now),
        )
        assertEquals(
            "Скорость неизвестна; сброс заблокирован до получения свежих данных",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now, rpm = 0, speedKmh = null)), now),
        )
        assertEquals(
            "Обороты двигателя неизвестны; сброс SSM заблокирован до получения свежих данных",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now, rpm = null, speedKmh = 0)), now),
        )
    }

    @Test fun obdMode04RequiresFreshKnownStationarySpeedButAllowsRunningEngine() {
        val running = safe(
            kind = DtcResetKind.OBD_MODE_04,
            sample = EcuSnapshot(timeMs = now, rpm = 850, speedKmh = 0),
        )
        assertNull(DtcResetSafety.blockReason(running, now))
        assertNull(
            DtcResetSafety.blockReason(running.copy(sample = EcuSnapshot(timeMs = now, rpm = null, speedKmh = 0)), now),
        )
        assertEquals(
            "Автомобиль движется; остановитесь перед сбросом",
            DtcResetSafety.blockReason(running.copy(sample = EcuSnapshot(timeMs = now, rpm = 850, speedKmh = 2)), now),
        )
        assertEquals(
            "Скорость неизвестна; сброс заблокирован до получения свежих данных",
            DtcResetSafety.blockReason(running.copy(sample = EcuSnapshot(timeMs = now, rpm = 850, speedKmh = null)), now),
        )
    }

    @Test fun staleOrFutureSamplesAreRejected() {
        assertEquals(
            "Нет свежих данных автомобиля; дождитесь обновления скорости и оборотов",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now - DtcResetSafety.MAX_SAMPLE_AGE_MS - 1, rpm = 0, speedKmh = 0)), now),
        )
        assertEquals(
            "Нет свежих данных автомобиля; дождитесь обновления скорости и оборотов",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now + 1, rpm = 0, speedKmh = 0)), now),
        )
        val addresses = intArrayOf(EcuParams.SPEED, EcuParams.RPM_H, EcuParams.RPM_L)
        assertEquals(
            "Нет свежих данных автомобиля; дождитесь обновления скорости и оборотов",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(
                timeMs = now, rpm = 0, speedKmh = 0,
                ages = ReadAges(addresses, intArrayOf(3_001, 0, 0)),
            )), now),
        )
        assertEquals(
            "Нет свежих данных автомобиля; дождитесь обновления скорости и оборотов",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(
                timeMs = now, rpm = 0, speedKmh = 0,
                ages = ReadAges(addresses, intArrayOf(0, 3_001, 1_500)),
            )), now),
        )
        assertNull(DtcResetSafety.blockReason(safe(sample = EcuSnapshot(
            timeMs = now, rpm = 0, speedKmh = 0,
            ages = ReadAges(addresses, intArrayOf(
                DtcResetSafety.MAX_SAMPLE_AGE_MS.toInt(),
                DtcResetSafety.MAX_SAMPLE_AGE_MS.toInt(),
                DtcResetSafety.MAX_SAMPLE_AGE_MS.toInt(),
            )),
        )), now))
        // Stream snapshots do not carry per-address ages; retain the common snapshot timestamp policy.
        assertNull(DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now, rpm = 0, speedKmh = 0)), now))
    }

    @Test fun demoDisconnectedSharedLineAndLinkCanAreBlocked() {
        val base = safe()
        assertEquals("Сброс недоступен в демо-режиме", DtcResetSafety.blockReason(base.copy(demo = true), now))
        assertEquals("Нет связи с автомобилем", DtcResetSafety.blockReason(base.copy(connected = false), now))
        assertEquals(
            "K-линия отмечена как общая с другим прибором; отправка команд запрещена",
            DtcResetSafety.blockReason(base.copy(sharedLine = true), now),
        )
        assertEquals(
            "На K-линии обнаружен другой диагностический прибор; дождитесь, пока он освободит линию",
            DtcResetSafety.blockReason(base.copy(otherTester = true), now),
        )
        assertEquals("Сброс недоступен для Link CAN", DtcResetSafety.blockReason(base.copy(linkCan = true), now))
    }

    @Test fun tcuClearRequiresFreshPnAndExplicitPhysicalParkConfirmation() {
        val tcu = safe(kind = DtcResetKind.SSM_TCU)
        assertNull(DtcResetSafety.blockReason(tcu, now))
        assertNull(DtcResetSafety.blockReason(tcu.copy(tcu = TcuSnapshot(timeMs = now, range = "P")), now))
        assertEquals(
            "Подтвердите, что селектор физически установлен в P и стояночный тормоз включён",
            DtcResetSafety.blockReason(tcu.copy(physicalParkConfirmed = false), now),
        )
        assertEquals(
            "Нет свежего ответа селектора АКПП; дождитесь обновления положения",
            DtcResetSafety.blockReason(tcu.copy(tcu = null), now),
        )
        assertEquals(
            "Нет свежего ответа селектора АКПП; дождитесь обновления положения",
            DtcResetSafety.blockReason(tcu.copy(tcu = TcuSnapshot(timeMs = now - DtcResetSafety.MAX_RANGE_AGE_MS - 1, range = "P/N")), now),
        )
        assertEquals(
            "Переведите селектор АКПП в P; положение N не подтверждает безопасную парковку",
            DtcResetSafety.blockReason(tcu.copy(tcu = TcuSnapshot(timeMs = now, range = "N")), now),
        )
        assertEquals(
            "Переведите селектор АКПП в P; положение N не подтверждает безопасную парковку",
            DtcResetSafety.blockReason(tcu.copy(tcu = TcuSnapshot(timeMs = now, range = "D")), now),
        )
    }

    @Test fun ssmClearPreservesAcceptedRefusedNotSentAndUnknownOutcomes() {
        assertEquals(DtcClearOutcome.ACCEPTED, dtcClearOutcome(SsmExchangeResult.Reply(byteArrayOf(0x40))))
        assertEquals(DtcClearOutcome.REJECTED, dtcClearOutcome(SsmExchangeResult.Reply(byteArrayOf(0x41))))
        assertEquals(DtcClearOutcome.REJECTED, dtcClearOutcome(SsmExchangeResult.EcuRefused(0xB8, 0x31)))
        assertEquals(DtcClearOutcome.NOT_SENT, dtcClearOutcome(SsmExchangeResult.AdapterRefused(null, "busy")))
        assertEquals(DtcClearOutcome.NOT_SENT, dtcClearOutcome(
            SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.PASSIVE),
        ))
        assertEquals(DtcClearOutcome.UNKNOWN, dtcClearOutcome(
            SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT),
        ))
        assertEquals(DtcClearOutcome.UNKNOWN, dtcClearOutcome(SsmExchangeResult.Malformed("bad echo")))
        assertEquals(DtcClearOutcome.UNKNOWN, dtcClearOutcome(SsmExchangeResult.TransportFailure(IOException("lost"))))
    }

    @Test fun mode04MissingOrNegativeTransportResultIsUnknownRatherThanAnEcuRefusal() {
        assertEquals(DtcClearOutcome.ACCEPTED, dtcMode04Outcome(true))
        assertEquals(DtcClearOutcome.UNKNOWN, dtcMode04Outcome(false))
        assertEquals(DtcClearOutcome.UNKNOWN, dtcMode04Outcome(null))
    }

    @Test fun mode04RequestPhaseDistinguishesQueuedExecutingAndCompleted() {
        assertEquals(DtcClearRequestPhase.QUEUED, dtcClearRequestPhase(completed = false, stillQueued = true))
        assertEquals(DtcClearRequestPhase.EXECUTING, dtcClearRequestPhase(completed = false, stillQueued = false))
        assertEquals(DtcClearRequestPhase.COMPLETED, dtcClearRequestPhase(completed = true, stillQueued = false))
        assertEquals(DtcClearRequestPhase.COMPLETED, dtcClearRequestPhase(completed = true, stillQueued = true))
    }
}

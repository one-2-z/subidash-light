package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.ReadAges
import com.o2z.subidash.light.ssm.TcuSnapshot
import com.o2z.subidash.light.ssm.SsmExchangeResult
import com.o2z.subidash.light.ssm.Obd2
import com.o2z.subidash.light.ssm.ObdLink
import com.o2z.subidash.light.ui.DtcResetKind
import com.o2z.subidash.light.ui.DtcResetSafety
import com.o2z.subidash.light.ui.DtcResetSafetyState
import com.o2z.subidash.light.ui.DtcClearOutcome
import com.o2z.subidash.light.ui.DtcClearRequestPhase
import com.o2z.subidash.light.ui.dtcClearRequestPhase
import com.o2z.subidash.light.ui.dtcClearOutcome
import com.o2z.subidash.light.ui.dtcMode04Outcome
import com.o2z.subidash.light.ui.DtcResetBlockedException
import com.o2z.subidash.light.ui.withDtcResetWriteLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import com.o2z.subidash.light.ui.directObdClearWithDeadline

class ResetDtcSafetyTest {
    private val now = 20_000L

    private class ClearTestLink(private val clearDelayMs: Long = 0L) : ObdLink {
        override val name = "test"
        override val isCan = true
        override fun request(req: ByteArray): List<ByteArray>? {
            if (req[0] == 0x04.toByte() && clearDelayMs > 0) Thread.sleep(clearDelayMs)
            return listOf(byteArrayOf(0x44))
        }
        override fun close() = Unit
    }

    private fun testObd(delayMs: Long = 0L): Obd2 = Obd2(ClearTestLink(delayMs))

    private class SpeedTestLink(speed: Int?) : ObdLink {
        var replies: List<ByteArray>? = speed?.let { listOf(byteArrayOf(0x41, 0x0D, it.toByte())) }
        override val name = "speed-test"
        override val isCan = true
        override fun request(req: ByteArray): List<ByteArray>? = when {
            req.contentEquals(byteArrayOf(0x01, 0x00)) -> listOf(byteArrayOf(0x41, 0x00, 0x80.toByte(), 0x08, 0, 0))
            req.contentEquals(byteArrayOf(0x01, 0x0D)) -> replies
            else -> null
        }
        override fun close() = Unit
    }

    @Test fun finalSpeedReadUsesARealFreshPidRatherThanCachedSnapshot() {
        val now = 50_000L
        val stopped = Obd2(SpeedTestLink(0)) { now }
        assertEquals(true, stopped.init())
        assertEquals(0, stopped.readSpeedKmh())
        assertEquals(true, stopped.isPidFresh(0x0D, now, DtcResetSafety.MAX_SAMPLE_AGE_MS))

        val moving = Obd2(SpeedTestLink(12)) { now }
        assertEquals(true, moving.init())
        assertEquals(12, moving.readSpeedKmh())
    }

    @Test fun missingSpeedPidCannotSatisfyTheFinalSafetyRead() {
        val obd = Obd2(SpeedTestLink(null)) { 50_000L }
        assertEquals(true, obd.init())
        assertEquals(null, obd.readSpeedKmh())
        assertEquals(false, obd.isPidFresh(0x0D, 50_000L, DtcResetSafety.MAX_SAMPLE_AGE_MS))
    }

    @Test fun finalSpeedReadRejectsOtherPidsTruncationAndDisagreementEvenWithACachedZero() = runBlocking {
        val stopped = byteArrayOf(0x41, 0x0D, 0)
        val moving = byteArrayOf(0x41, 0x0D, 12)
        val rpm = byteArrayOf(0x41, 0x0C, 0x0B, 0xB8.toByte())
        val link = SpeedTestLink(0)
        var elapsed = now
        val obd = Obd2(link) { elapsed }
        assertTrue(obd.init())
        assertEquals(0, obd.readSpeedKmh())
        elapsed += 100L
        for (reply in listOf(
            null, emptyList(), listOf(rpm), listOf(byteArrayOf(0x41, 0x0D)),
            listOf(byteArrayOf(0x42, 0x0D, 0)), listOf(stopped + moving),
            listOf(stopped, rpm), listOf(moving, stopped), listOf(stopped, moving),
        )) {
            link.replies = reply
            val result = directObdClearWithDeadline(
                mutex = Mutex(), expected = obd, current = { obd },
                beforeWrite = {
                    val speed = it.readSpeedKmh()
                    assertNull(speed)
                    val sample = EcuSnapshot(timeMs = now, sampleElapsedMs = elapsed, speedKmh = speed)
                    DtcResetSafety.blockReason(safe(DtcResetKind.OBD_MODE_04, sample), now, elapsed)
                        ?.let { reason -> throw DtcResetBlockedException(reason) }
                },
                clear = { throw AssertionError("Mode 04 must not be sent") },
                onClearStarted = { throw AssertionError("Unexpected write boundary") },
            )
            assertEquals(DtcClearOutcome.NOT_SENT, result)
            assertEquals(false, obd.isPidFresh(0x0D, elapsed, 0))
        }
        link.replies = listOf(stopped, stopped.copyOf())
        assertEquals(0, obd.readSpeedKmh())
        assertTrue(obd.isPidFresh(0x0D, elapsed, 0))
    }

    @Test fun directMode04DeadlineWhileWaitingForMutexReturnsNotSent() = runBlocking {
        val obd = testObd()
        val mutex = Mutex(locked = true)
        val started = AtomicBoolean(false)

        val result = directObdClearWithDeadline(
            timeoutMs = 20,
            mutex = mutex,
            expected = obd,
            current = { obd },
            beforeWrite = {},
            clear = { it.clearDtcs() },
            onClearStarted = { started.set(true) },
        )

        assertEquals(DtcClearOutcome.NOT_SENT, result)
        assertEquals(false, started.get())
        mutex.unlock()
    }

    @Test fun directMode04SynchronousOverrunReturnsUnknownAfterCallReturns() = runBlocking {
        val obd = testObd(delayMs = 80)
        val started = AtomicBoolean(false)

        val result = directObdClearWithDeadline(
            timeoutMs = 20,
            mutex = Mutex(),
            expected = obd,
            current = { obd },
            beforeWrite = {},
            clear = { it.clearDtcs() },
            onClearStarted = { started.set(true) },
        )

        assertEquals(DtcClearOutcome.UNKNOWN, result)
        assertEquals(true, started.get())
    }

    @Test fun directMode04CancellationDuringSynchronousCallRemainsUnknown() = runBlocking {
        val obd = testObd(delayMs = 100)
        val started = AtomicBoolean(false)
        val operation = async(Dispatchers.Default) {
            directObdClearWithDeadline(
                timeoutMs = 5_000,
                mutex = Mutex(),
                expected = obd,
                current = { obd },
                beforeWrite = {},
                clear = { it.clearDtcs() },
                onClearStarted = { started.set(true) },
            )
        }

        while (!started.get()) delay(1)
        operation.cancel()
        try {
            operation.await()
            throw AssertionError("Cancellation should propagate after the synchronous request returns")
        } catch (_: kotlinx.coroutines.CancellationException) {
            assertEquals(true, started.get())
        }
    }

    @Test fun directMode04SessionReplacementDoesNotInvokeClear() = runBlocking {
        val expected = testObd()
        val replacement = testObd()
        val started = AtomicBoolean(false)

        val result = directObdClearWithDeadline(
            timeoutMs = 1_000,
            mutex = Mutex(),
            expected = expected,
            current = { replacement },
            beforeWrite = {},
            clear = { it.clearDtcs() },
            onClearStarted = { started.set(true) },
        )

        assertEquals(DtcClearOutcome.NOT_SENT, result)
        assertEquals(false, started.get())
    }

    @Test fun directMode04RunsFinalSafetyGateUnderTheTransportLockBeforeClear() = runBlocking {
        val obd = testObd()
        val mutex = Mutex()
        val order = mutableListOf<String>()

        val result = directObdClearWithDeadline(
            timeoutMs = 1_000,
            mutex = mutex,
            expected = obd,
            current = { obd },
            beforeWrite = {
                assertEquals(true, mutex.isLocked)
                order += "safety"
            },
            clear = { order += "clear"; it.clearDtcs() },
            onClearStarted = { order += "started" },
        )

        assertEquals(DtcClearOutcome.ACCEPTED, result)
        assertEquals(listOf("safety", "started", "clear"), order)
    }

    private fun safe(
        kind: DtcResetKind = DtcResetKind.SSM_ECU,
        sample: EcuSnapshot = EcuSnapshot(timeMs = now, sampleElapsedMs = now, rpm = 0, speedKmh = 0),
        tcu: TcuSnapshot? = TcuSnapshot(timeMs = now, sampleElapsedMs = now, range = "P/N"),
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
        assertNull(DtcResetSafety.blockReason(safe(), now, now))
        assertEquals(
            "Автомобиль движется; остановитесь перед сбросом",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now, sampleElapsedMs = now, rpm = 0, speedKmh = 1)), now, now),
        )
        assertEquals(
            "Заглушите двигатель, оставив зажигание включённым",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now, sampleElapsedMs = now, rpm = 1, speedKmh = 0)), now, now),
        )
        assertEquals(
            "Скорость неизвестна; сброс заблокирован до получения свежих данных",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now, sampleElapsedMs = now, rpm = 0, speedKmh = null)), now, now),
        )
        assertEquals(
            "Обороты двигателя неизвестны; сброс SSM заблокирован до получения свежих данных",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now, sampleElapsedMs = now, rpm = null, speedKmh = 0)), now, now),
        )
    }

    @Test fun obdMode04RequiresFreshKnownStationarySpeedButAllowsRunningEngine() {
        val running = safe(
            kind = DtcResetKind.OBD_MODE_04,
            sample = EcuSnapshot(timeMs = now, sampleElapsedMs = now, rpm = 850, speedKmh = 0),
        )
        assertNull(DtcResetSafety.blockReason(running, now, now))
        assertNull(
            DtcResetSafety.blockReason(running.copy(sample = EcuSnapshot(timeMs = now, sampleElapsedMs = now, rpm = null, speedKmh = 0)), now, now),
        )
        assertEquals(
            "Автомобиль движется; остановитесь перед сбросом",
            DtcResetSafety.blockReason(running.copy(sample = EcuSnapshot(timeMs = now, sampleElapsedMs = now, rpm = 850, speedKmh = 2)), now, now),
        )
        assertEquals(
            "Скорость неизвестна; сброс заблокирован до получения свежих данных",
            DtcResetSafety.blockReason(running.copy(sample = EcuSnapshot(timeMs = now, sampleElapsedMs = now, rpm = 850, speedKmh = null)), now, now),
        )
    }

    @Test fun staleOrFutureSamplesAreRejected() {
        assertEquals(
            "Нет свежих данных автомобиля; дождитесь обновления скорости и оборотов",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now, sampleElapsedMs = now - DtcResetSafety.MAX_SAMPLE_AGE_MS - 1, rpm = 0, speedKmh = 0)), now, now),
        )
        assertEquals(
            "Нет свежих данных автомобиля; дождитесь обновления скорости и оборотов",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now, sampleElapsedMs = now + 1, rpm = 0, speedKmh = 0)), now, now),
        )
        val addresses = intArrayOf(EcuParams.SPEED, EcuParams.RPM_H, EcuParams.RPM_L)
        assertEquals(
            "Нет свежих данных автомобиля; дождитесь обновления скорости и оборотов",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(
                timeMs = now, sampleElapsedMs = now, rpm = 0, speedKmh = 0,
                ages = ReadAges(addresses, intArrayOf(3_001, 0, 0)),
            )), now, now),
        )
        assertEquals(
            "Нет свежих данных автомобиля; дождитесь обновления скорости и оборотов",
            DtcResetSafety.blockReason(safe(sample = EcuSnapshot(
                timeMs = now, sampleElapsedMs = now, rpm = 0, speedKmh = 0,
                ages = ReadAges(addresses, intArrayOf(0, 3_001, 1_500)),
            )), now, now),
        )
        assertNull(DtcResetSafety.blockReason(safe(sample = EcuSnapshot(
            timeMs = now, sampleElapsedMs = now, rpm = 0, speedKmh = 0,
            ages = ReadAges(addresses, intArrayOf(
                DtcResetSafety.MAX_SAMPLE_AGE_MS.toInt(),
                DtcResetSafety.MAX_SAMPLE_AGE_MS.toInt(),
                DtcResetSafety.MAX_SAMPLE_AGE_MS.toInt(),
            )),
        )), now, now))
        // Stream snapshots do not carry per-address ages; retain the common snapshot timestamp policy.
        assertNull(DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now - 1_000_000, sampleElapsedMs = now, rpm = 0, speedKmh = 0)), now, now))
        assertNull(DtcResetSafety.blockReason(safe(sample = EcuSnapshot(timeMs = now + 1_000_000, sampleElapsedMs = now, rpm = 0, speedKmh = 0)), now, now))
    }

    @Test fun demoDisconnectedSharedLineAndLinkCanAreBlocked() {
        val base = safe()
        assertEquals("Сброс недоступен в демо-режиме", DtcResetSafety.blockReason(base.copy(demo = true), now, now))
        assertEquals("Нет связи с автомобилем", DtcResetSafety.blockReason(base.copy(connected = false), now, now))
        assertEquals(
            "K-линия отмечена как общая с другим прибором; отправка команд запрещена",
            DtcResetSafety.blockReason(base.copy(sharedLine = true), now, now),
        )
        assertEquals(
            "На K-линии обнаружен другой диагностический прибор; дождитесь, пока он освободит линию",
            DtcResetSafety.blockReason(base.copy(otherTester = true), now, now),
        )
        assertEquals("Сброс недоступен для Link CAN", DtcResetSafety.blockReason(base.copy(linkCan = true), now, now))
    }

    @Test fun tcuClearRequiresFreshPnAndExplicitPhysicalParkConfirmation() {
        val tcu = safe(kind = DtcResetKind.SSM_TCU)
        assertNull(DtcResetSafety.blockReason(tcu, now, now))
        assertNull(DtcResetSafety.blockReason(tcu.copy(tcu = TcuSnapshot(timeMs = now, sampleElapsedMs = now, range = "P")), now, now))
        assertEquals(
            "Подтвердите, что селектор физически установлен в P и стояночный тормоз включён",
            DtcResetSafety.blockReason(tcu.copy(physicalParkConfirmed = false), now, now),
        )
        assertEquals(
            "Нет свежего ответа селектора АКПП; дождитесь обновления положения",
            DtcResetSafety.blockReason(tcu.copy(tcu = null), now, now),
        )
        assertEquals(
            "Нет свежего ответа селектора АКПП; дождитесь обновления положения",
            DtcResetSafety.blockReason(tcu.copy(tcu = TcuSnapshot(
                timeMs = now - DtcResetSafety.MAX_RANGE_AGE_MS - 1,
                sampleElapsedMs = now - DtcResetSafety.MAX_RANGE_AGE_MS - 1,
                range = "P/N",
            )), now, now),
        )
        assertEquals(
            "Нет свежего ответа селектора АКПП; дождитесь обновления положения",
            DtcResetSafety.blockReason(tcu.copy(tcu = TcuSnapshot(timeMs = now, range = "P/N")), now, now),
        )
        assertEquals(
            "Переведите селектор АКПП в P; положение N не подтверждает безопасную парковку",
            DtcResetSafety.blockReason(tcu.copy(tcu = TcuSnapshot(timeMs = now, sampleElapsedMs = now, range = "N")), now, now),
        )
        assertEquals(
            "Переведите селектор АКПП в P; положение N не подтверждает безопасную парковку",
            DtcResetSafety.blockReason(tcu.copy(tcu = TcuSnapshot(timeMs = now, sampleElapsedMs = now, range = "D")), now, now),
        )
    }

    @Test fun resetRechecksSafetyAfterWaitingForTransportMutex() = runBlocking {
        val mutex = Mutex(locked = true)
        var state = safe()
        var wrote = false
        var blockedReason: String? = null
        val attempt = launch {
            try {
                withDtcResetWriteLock(mutex) {
                    DtcResetSafety.blockReason(state, now, now)?.let { throw DtcResetBlockedException(it) }
                    wrote = true
                }
            } catch (blocked: DtcResetBlockedException) {
                blockedReason = blocked.reason
            }
        }

        yield() // The reset is now waiting for the transport lock.
        state = state.copy(sample = EcuSnapshot(timeMs = now, sampleElapsedMs = now, rpm = 0, speedKmh = 3))
        mutex.unlock()
        attempt.join()

        assertEquals(false, wrote)
        assertEquals("Автомобиль движется; остановитесь перед сбросом", blockedReason)
    }

    @Test fun resetDoesNotWriteWhenBoundarySampleIsStaleOrUnknown() = runBlocking {
        val stale = safe(sample = EcuSnapshot(
            timeMs = now,
            sampleElapsedMs = now - DtcResetSafety.MAX_SAMPLE_AGE_MS - 1,
            rpm = 0,
            speedKmh = 0,
        ))
        val unknown = safe(sample = EcuSnapshot(timeMs = now, sampleElapsedMs = now, rpm = 0, speedKmh = null))

        for (state in listOf(stale, unknown)) {
            var wrote = false
            try {
                withDtcResetWriteLock(Mutex()) {
                    DtcResetSafety.blockReason(state, now, now)?.let { throw DtcResetBlockedException(it) }
                    wrote = true
                }
            } catch (_: DtcResetBlockedException) {
                // Expected: unknown or stale vehicle data must stop the write.
            }
            assertEquals(false, wrote)
        }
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

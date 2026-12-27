package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.IsoTpChannel
import com.o2z.subidash.light.ssm.IsoTpTransmitResult
import com.o2z.subidash.light.ssm.SsmExchangeResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IsoTpChannelTest {
    private class FakeIsoTp(timeoutMs: Long = 1500) {
        var nowNanos = 0L
        val sent = ArrayList<ByteArray>()
        val received = ArrayDeque<ByteArray>()
        val sleepsMicros = ArrayList<Long>()
        var advanceOnReceiveNanos = 0L
        var transmitAllowed = true
        var transmitFailureOnFirst: Exception? = null
        var transmitFailureAfterFirst: Exception? = null
        var receiveFailure: Exception? = null
        val channel = IsoTpChannel(
            transmit = { _, data, deadline ->
                if (sent.isEmpty() && transmitFailureOnFirst != null) throw transmitFailureOnFirst!!
                if (sent.isNotEmpty() && transmitFailureAfterFirst != null) throw transmitFailureAfterFirst!!
                when {
                    nowNanos >= deadline -> IsoTpTransmitResult.TIMEOUT
                    !transmitAllowed -> IsoTpTransmitResult.NO_ACK
                    else -> { sent += data; IsoTpTransmitResult.SENT }
                }
            },
            receive = { _, deadline ->
                receiveFailure?.let { throw it }
                if (nowNanos >= deadline) null
                else {
                    nowNanos += advanceOnReceiveNanos
                    if (nowNanos >= deadline) null else received.removeFirstOrNull()
                }
            },
            nowNanos = { nowNanos },
            sleepMicros = { micros -> sleepsMicros += micros; nowNanos += micros * 1000L },
            timeoutMs = timeoutMs,
        )

        fun sf(vararg data: Int) = byteArrayOf(data.size.toByte()) + data.map { it.toByte() }.toByteArray() + ByteArray(7 - data.size)
        fun fc(blockSize: Int = 0, stMin: Int = 0) = byteArrayOf(0x30, blockSize.toByte(), stMin.toByte(), 0, 0, 0, 0, 0)
        fun cf(sequence: Int, vararg data: Int) = byteArrayOf((0x20 or sequence).toByte()) + data.map { it.toByte() }.toByteArray() + ByteArray(7 - data.size)
    }

    private val tx = 0x7E0
    private val rx = 0x7E8

    @Test fun rejectsEmptyAndOverlongRequestsBeforeSending() {
        val f = FakeIsoTp()
        assertNull(f.channel.exchange(tx, rx, byteArrayOf()))
        assertNull(f.channel.exchange(tx, rx, ByteArray(0x1000)))
        assertTrue(f.sent.isEmpty())
    }

    @Test fun sendsSingleFrameAndReturnsSingleFrameResponse() {
        val f = FakeIsoTp()
        f.received += f.sf(0xE8, 0x80)
        assertArrayEquals(byteArrayOf(0xE8.toByte(), 0x80.toByte()), f.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))
        assertArrayEquals(byteArrayOf(0x01, 0xA8.toByte()), f.sent.single())
    }

    @Test fun capturedTwentyNineAddressA8BatchUsesIsoTp89ByteRequestAnd30ByteResponse() {
        val f = FakeIsoTp()
        f.received += f.fc() // ECU grants transmission of the request's Consecutive Frames
        val response = byteArrayOf(0xE8.toByte()) + ByteArray(29) { (it + 1).toByte() }
        f.received += byteArrayOf(0x10, 0x1E) + response.copyOfRange(0, 6)
        f.received += f.cf(1, *response.copyOfRange(6, 13).map { it.toInt() and 0xFF }.toIntArray())
        f.received += f.cf(2, *response.copyOfRange(13, 20).map { it.toInt() and 0xFF }.toIntArray())
        f.received += f.cf(3, *response.copyOfRange(20, 27).map { it.toInt() and 0xFF }.toIntArray())
        f.received += f.cf(4, *response.copyOfRange(27, 30).map { it.toInt() and 0xFF }.toIntArray())
        val request = ByteArray(89).also {
            it[0] = 0xA8.toByte()
            it[1] = 0x00
            for (i in 0 until 29) it[2 + i * 3 + 2] = (i + 1).toByte()
        }

        assertArrayEquals(response, f.channel.exchange(tx, rx, request))
        assertEquals(14, f.sent.size) // request FF + 12 CFs + tester FC for the ECU response
        assertArrayEquals(byteArrayOf(0x10, 0x59, 0xA8.toByte(), 0x00, 0x00, 0x00, 0x01, 0x00), f.sent.first())
        assertEquals((1..12).toList(), f.sent.subList(1, 13).map { it[0].toInt() and 0x0F })
        assertArrayEquals(byteArrayOf(0x30, 0x00, 0x00), f.sent.last().copyOfRange(0, 3))
    }

    @Test fun rejectsMalformedSingleFrameLength() {
        val f = FakeIsoTp()
        f.received += byteArrayOf(0x05, 0xE8.toByte(), 0x80.toByte())
        assertNull(f.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))

        val oversized = FakeIsoTp()
        oversized.received += ByteArray(9).also { it[0] = 0x02; it[1] = 0xE8.toByte(); it[2] = 0x80.toByte() }
        assertNull(oversized.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))
    }

    @Test fun rejectsShortFlowControlAndOverflow() {
        val short = FakeIsoTp()
        short.received += byteArrayOf(0x30, 0)
        assertNull(short.channel.exchange(tx, rx, ByteArray(8) { it.toByte() }))

        val overflow = FakeIsoTp()
        overflow.received += byteArrayOf(0x32, 0, 0)
        assertNull(overflow.channel.exchange(tx, rx, ByteArray(8) { it.toByte() }))

        val oversized = FakeIsoTp()
        oversized.received += ByteArray(9).also { it[0] = 0x30; it[1] = 0; it[2] = 0 }
        assertNull(oversized.channel.exchange(tx, rx, ByteArray(8) { it.toByte() }))
    }

    @Test fun repeatedFlowControlWaitIsCapped() {
        val f = FakeIsoTp()
        repeat(IsoTpChannel.MAX_FC_WAIT_FRAMES + 1) { f.received += f.fc(stMin = 0).copyOf().also { it[0] = 0x31 } }
        assertNull(f.channel.exchange(tx, rx, ByteArray(8) { it.toByte() }))
        assertEquals(1, f.sent.size) // only the First Frame; no unbounded CF loop
    }

    @Test fun exactlyTheConfiguredWaitCountCanStillBeFollowedByCts() {
        val f = FakeIsoTp()
        repeat(IsoTpChannel.MAX_FC_WAIT_FRAMES) { f.received += f.fc().also { it[0] = 0x31 } }
        f.received += f.fc()
        f.received += f.sf(0xE8, 0x80)
        assertArrayEquals(byteArrayOf(0xE8.toByte(), 0x80.toByte()), f.channel.exchange(tx, rx, ByteArray(8) { it.toByte() }))
        assertEquals(2, f.sent.size) // FF and the one CF after CTS
    }

    @Test fun flowControlWaitUsesTheOriginalTransactionDeadline() {
        val f = FakeIsoTp(timeoutMs = 10)
        f.advanceOnReceiveNanos = 6_000_000L
        repeat(2) { f.received += f.fc().also { it[0] = 0x31 } }
        assertNull(f.channel.exchange(tx, rx, ByteArray(8) { it.toByte() }))
        assertEquals(1, f.sent.size)
        assertEquals(1, f.received.size)
    }

    @Test fun decodesSubMillisecondStMinAndHonoursBlockSize() {
        val f = FakeIsoTp()
        f.received += f.fc(blockSize = 2, stMin = 0xF1)
        f.received += f.fc(blockSize = 0, stMin = 0xF1)
        f.received += f.sf(0xE8, 0x80)
        val body = ByteArray(21) { it.toByte() }.also { it[0] = 0xA8.toByte() }
        assertArrayEquals(byteArrayOf(0xE8.toByte(), 0x80.toByte()), f.channel.exchange(tx, rx, body))
        assertEquals(listOf(0x21, 0x22, 0x23), f.sent.drop(1).map { it[0].toInt() and 0xFF })
        assertEquals(listOf(100L, 100L), f.sleepsMicros)
    }

    @Test fun rejectsReservedStMinValues() {
        for (reserved in listOf(0x80, 0xF0, 0xFA, 0xFF)) {
            val f = FakeIsoTp()
            f.received += f.fc(stMin = reserved)
            assertNull("STmin %02X".format(reserved), f.channel.exchange(tx, rx, ByteArray(8) { it.toByte() }))
        }
    }

    @Test fun decodesMillisecondAndUpperSubMillisecondStMinValues() {
        for ((stMin, expectedMicros) in listOf(0x7F to 127_000L, 0xF9 to 900L)) {
            val f = FakeIsoTp()
            f.received += f.fc(stMin = stMin)
            f.received += f.sf(0xE8, 0x80)
            val body = ByteArray(15) { it.toByte() }.also { it[0] = 0xA8.toByte() }
            assertArrayEquals(byteArrayOf(0xE8.toByte(), 0x80.toByte()), f.channel.exchange(tx, rx, body))
            assertEquals(listOf(expectedMicros), f.sleepsMicros)
        }
    }

    @Test fun stMinDelayCannotCarryTransmissionPastTheTransactionDeadline() {
        val f = FakeIsoTp(timeoutMs = 1)
        f.received += f.fc(stMin = 0x7F)
        val body = ByteArray(15) { it.toByte() }.also { it[0] = 0xA8.toByte() }
        assertNull(f.channel.exchange(tx, rx, body))
        assertEquals(2, f.sent.size) // FF and first CF only; the 127 ms pacing delay exhausts the 1 ms budget
        assertTrue(f.sleepsMicros.isEmpty()) // do not sleep beyond the remaining transaction budget
    }

    @Test fun rejectsInvalidFirstFrameLengthsAndTruncation() {
        val short = FakeIsoTp()
        short.received += byteArrayOf(0x10)
        assertNull(short.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))

        val zeroExtended = FakeIsoTp()
        zeroExtended.received += ByteArray(8).also { it[0] = 0x10; it[1] = 0 }
        assertNull(zeroExtended.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))

        val tooShort = FakeIsoTp()
        tooShort.received += byteArrayOf(0x10, 0x08, 1, 2, 3, 4, 5)
        assertNull(tooShort.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))

        val oversized = FakeIsoTp()
        oversized.received += ByteArray(9).also { it[0] = 0x10; it[1] = 0x08 }
        assertNull(oversized.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))
    }

    @Test fun rejectsWrongAndEmptyConsecutiveFrames() {
        val wrong = FakeIsoTp()
        wrong.received += byteArrayOf(0x10, 0x0E, 1, 2, 3, 4, 5, 6)
        wrong.received += wrong.cf(2, 7, 8, 9, 10, 11, 12, 13)
        assertNull(wrong.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))

        val empty = FakeIsoTp()
        empty.received += byteArrayOf(0x10, 0x08, 1, 2, 3, 4, 5, 6)
        empty.received += byteArrayOf(0x21)
        assertNull(empty.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))

        val shortNonFinal = FakeIsoTp()
        shortNonFinal.received += byteArrayOf(0x10, 0x0F, 1, 2, 3, 4, 5, 6)
        shortNonFinal.received += byteArrayOf(0x21, 7)
        assertNull(shortNonFinal.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))

        val truncatedFinal = FakeIsoTp()
        truncatedFinal.received += byteArrayOf(0x10, 0x08, 1, 2, 3, 4, 5, 6)
        truncatedFinal.received += byteArrayOf(0x21, 7)
        assertNull(truncatedFinal.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))

        val oversized = FakeIsoTp()
        oversized.received += byteArrayOf(0x10, 0x08, 1, 2, 3, 4, 5, 6)
        oversized.received += ByteArray(9).also { it[0] = 0x21 }
        assertNull(oversized.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))
    }

    @Test fun acceptsAValidShortFinalConsecutiveFrame() {
        val f = FakeIsoTp()
        f.received += byteArrayOf(0x10, 0x08, 1, 2, 3, 4, 5, 6)
        f.received += byteArrayOf(0x21, 7, 8)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8), f.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))
    }

    @Test fun consecutiveFrameSequenceWrapsFromFToZero() {
        val f = FakeIsoTp()
        val length = 6 + 17 * 7
        f.received += byteArrayOf(0x10, length.toByte()) + ByteArray(6) { it.toByte() }
        for (i in 0 until 17) f.received += f.cf((i + 1) and 0x0F, *IntArray(7) { (i + it) and 0xFF })
        val result = f.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte()))
        val expected = ByteArray(length)
        for (i in 0 until 6) expected[i] = i.toByte()
        for (frame in 0 until 17) for (offset in 0 until 7) {
            val index = 6 + frame * 7 + offset
            if (index < length) expected[index] = (frame + offset).toByte()
        }
        assertArrayEquals(expected, result)
        assertArrayEquals(byteArrayOf(0x30, 0, 0), f.sent[1])
    }

    @Test fun transmitConsecutiveFrameSequenceAlsoWrapsFromFToZero() {
        val f = FakeIsoTp()
        f.received += f.fc()
        f.received += f.sf(0xE8, 0x80)
        val body = ByteArray(6 + 17 * 7) { it.toByte() }.also { it[0] = 0xA8.toByte() }
        assertArrayEquals(byteArrayOf(0xE8.toByte(), 0x80.toByte()), f.channel.exchange(tx, rx, body))
        val sequences = f.sent.drop(1).map { it[0].toInt() and 0x0F }
        assertEquals((1..15).toList() + listOf(0, 1), sequences)
    }

    @Test fun pendingThenPositiveUsesSameTransactionDeadline() {
        val f = FakeIsoTp()
        f.received += f.sf(0x7F, 0xA8, 0x78)
        f.received += f.sf(0xE8, 0x80)
        assertArrayEquals(byteArrayOf(0xE8.toByte(), 0x80.toByte()), f.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))
    }

    @Test fun aRequestTheEcuNeverAnsweredIsOrdinarySilenceAndDoesNotRetire() {
        // A healthy CAN car lets a request pass in silence now and then and answers the next one at once (an OpenPort
        // field trace of 0.62: six such timeouts in 42 s). Retiring on each tore the session down every time.
        val single = FakeIsoTp()
        var retired = false
        val result = single.channel.exchangeDetailed(tx, rx, byteArrayOf(0xA8.toByte()), onIncomplete = { retired = true })
        assertEquals(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT), result)
        assertFalse(retired)

        // the block read of that trace: the flow control came, every frame went out, then nothing
        val block = FakeIsoTp()
        block.received += block.fc()
        retired = false
        assertNull(block.channel.exchange(tx, rx, ByteArray(140) { it.toByte() }, onIncomplete = { retired = true }))
        assertEquals(21, block.sent.size) // the First Frame and its 20 Consecutive Frames, all sent
        assertFalse(retired)
    }

    @Test fun aResponseThatBeganAndDidNotFinishSignalsTransportRetirement() {
        // The First Frame came and the rest never did: more of it may still be on its way
        val stopped = FakeIsoTp()
        stopped.received += byteArrayOf(0x10, 0x0E, 1, 2, 3, 4, 5, 6)
        var retired = false
        val result = stopped.channel.exchangeDetailed(tx, rx, byteArrayOf(0xA8.toByte()), onIncomplete = { retired = true })
        assertEquals(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT), result)
        assertTrue(retired)
    }

    @Test fun aRequestThatCouldNotBeSentWholeSignalsTransportRetirement() {
        // The First Frame is on the bus and the ECU waits for the rest: the stream's state is not known any more
        val f = FakeIsoTp()
        var retired = false
        assertNull(f.channel.exchange(tx, rx, ByteArray(15) { it.toByte() }, onIncomplete = { retired = true }))
        assertTrue(retired)
        assertEquals(1, f.sent.size) // the First Frame only
    }

    @Test fun unacknowledgedInitialTransmitDoesNotRetireTheTransport() {
        val f = FakeIsoTp().also { it.transmitAllowed = false }
        var retired = false
        val result = f.channel.exchangeDetailed(tx, rx, byteArrayOf(0xA8.toByte()), onIncomplete = { retired = true })
        assertEquals(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.ADAPTER_NO_ACK), result)
        assertFalse(retired)
        assertTrue(f.sent.isEmpty())
    }

    @Test fun noFinalResponseHasATimeoutOutcome() {
        val f = FakeIsoTp()
        val result = f.channel.exchangeDetailed(tx, rx, byteArrayOf(0xA8.toByte()))
        assertEquals(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT), result)
    }

    @Test fun malformedIsoTpFrameHasAMalformedOutcome() {
        val f = FakeIsoTp()
        f.received += byteArrayOf(0x05, 0xE8.toByte(), 0x80.toByte())
        val result = f.channel.exchangeDetailed(tx, rx, byteArrayOf(0xA8.toByte()))
        assertTrue(result is SsmExchangeResult.Malformed)
    }

    @Test fun terminalNrcIsACompleteExchangeButMalformedNegativeIsNot() {
        val refused = FakeIsoTp()
        refused.received += refused.sf(0x7F, 0xA8, 0x12)
        var retired = false
        val refusal = refused.channel.exchangeDetailed(tx, rx, byteArrayOf(0xA8.toByte()), onIncomplete = { retired = true })
        assertTrue(refusal is SsmExchangeResult.EcuRefused && refusal.sid == 0xA8 && refusal.nrc == 0x12)
        assertFalse(retired)

        val malformed = FakeIsoTp()
        malformed.received += malformed.sf(0x7F, 0xA8)
        assertNull(malformed.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte()), onIncomplete = { retired = true }))
        assertTrue(retired)
    }

    @Test fun pendingWithoutFinalResponseIsDistinctAndRetiresTransport() {
        val pending = FakeIsoTp(timeoutMs = 10)
        pending.received += pending.sf(0x7F, 0xA8, 0x78)
        var retired = false
        val result = pending.channel.exchangeDetailed(tx, rx, byteArrayOf(0xA8.toByte()), onIncomplete = { retired = true })
        assertEquals(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.PENDING_TIMEOUT), result)
        assertTrue(retired)
    }

    @Test fun exceptionAfterRequestStartSignalsRetirementAndIsRethrown() {
        val receiveFailure = FakeIsoTp().also { it.receiveFailure = java.io.IOException("RX failed") }
        var retired = false
        val rxError = runCatching {
            receiveFailure.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte()), onIncomplete = { retired = true })
        }.exceptionOrNull()
        assertEquals("RX failed", rxError?.message)
        assertTrue(retired)

        val consecutiveFailure = FakeIsoTp().also {
            it.received += it.fc()
            it.transmitFailureAfterFirst = IllegalStateException("CF failed")
        }
        retired = false
        val txError = runCatching {
            consecutiveFailure.channel.exchange(tx, rx, ByteArray(8) { it.toByte() }, onIncomplete = { retired = true })
        }.exceptionOrNull()
        assertEquals("CF failed", txError?.message)
        assertTrue(retired)
    }

    @Test fun exceptionBeforeAnyRequestFrameDoesNotSignalIncomplete() {
        val f = FakeIsoTp().also { it.transmitFailureOnFirst = IllegalStateException("initial TX failed") }
        var retired = false
        val error = runCatching {
            f.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte()), onIncomplete = { retired = true })
        }.exceptionOrNull()
        assertEquals("initial TX failed", error?.message)
        assertFalse(retired)
    }

    @Test fun repeatedPendingCannotResetTheTransactionDeadline() {
        val f = FakeIsoTp(timeoutMs = 10)
        f.advanceOnReceiveNanos = 6_000_000L
        repeat(3) { f.received += f.sf(0x7F, 0xA8, 0x78) }
        assertNull(f.channel.exchange(tx, rx, byteArrayOf(0xA8.toByte())))
        assertEquals(2, f.received.size) // the receive callback stops at the original 10 ms deadline
    }
}

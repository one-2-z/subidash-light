package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmExchangeResult
import com.o2z.subidash.light.ssm.SsmTransport
import com.o2z.subidash.light.ssm.KLineTransport
import com.o2z.subidash.light.ssm.allowsReadRetry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.IOException

class SsmExchangeTest {
    private class ScriptedKLine(
        private val responses: List<List<ByteArray>>,
        pendingTimeoutMs: Long = KLineTransport.KLINE_PENDING_TIMEOUT_MS,
        responseTimeoutMs: Long = 2000L,
    ) : KLineTransport(pendingTimeoutMs, responseTimeoutMs) {
        override val name = "scripted K-line"
        var sends = 0

        override fun writeRaw(packet: ByteArray) {
            val frames = responses.getOrNull(sends).orEmpty().fold(ByteArray(0)) { all, body -> all + frame(body) }
            sends++
            onBytes(packet + frames)
        }

        private fun frame(body: ByteArray): ByteArray {
            val result = byteArrayOf(0x80.toByte(), 0xF0.toByte(), SsmClient.ECU.toByte(), body.size.toByte()) + body + 0
            result[result.lastIndex] = KLineTransport.checksum(result, result.lastIndex)
            return result
        }

        override fun close() {}
    }

    private class LateResponseKLine : KLineTransport(pendingTimeoutMs = 100L, responseTimeoutMs = 20L) {
        override val name = "late-response K-line"
        var sends = 0

        override fun writeRaw(packet: ByteArray) {
            sends++
            if (sends == 1) {
                onBytes(packet)
            } else {
                onBytes(packet + frame(byteArrayOf(0xE8.toByte(), 0x66)))
            }
        }

        fun deliverLateFrame() = onBytes(frame(byteArrayOf(0xE8.toByte(), 0x55)))

        private fun frame(body: ByteArray): ByteArray {
            val result = byteArrayOf(0x80.toByte(), 0xF0.toByte(), SsmClient.ECU.toByte(), body.size.toByte()) + body + 0
            result[result.lastIndex] = KLineTransport.checksum(result, result.lastIndex)
            return result
        }

        override fun close() {}
    }

    private class StreamStopKLine : KLineTransport() {
        override val name = "stream-stop K-line"
        val stopSent = java.util.concurrent.CountDownLatch(1)

        override fun writeRaw(packet: ByteArray) {
            val body = packet.copyOfRange(4, packet.lastIndex)
            if (body.size >= 2 && body[0] == 0xA8.toByte() && body[1] == 0x00.toByte()) stopSent.countDown()
            onBytes(packet)
        }

        override fun close() {}
    }

    private class Scripted(
        private val outcomes: ArrayDeque<SsmExchangeResult>,
        override val maxReadAddrs: Int = 64,
    ) : SsmTransport {
        override val name = "scripted"
        override val isCan = true
        var calls = 0

        override fun exchange(dest: Int, body: ByteArray): ByteArray? =
            throw AssertionError("SsmClient should use the typed exchange API")

        override fun exchangeDetailed(dest: Int, body: ByteArray): SsmExchangeResult {
            calls++
            return outcomes.removeFirst()
        }

        override fun close() {}
    }

    /** A pre-typed transport exercises the additive default adapter exactly as existing fakes do. */
    private class Legacy(
        private val response: ByteArray? = null,
        override val lastNrc: Int? = null,
    ) : SsmTransport {
        override val name = "legacy"
        override val isCan = true
        override fun exchange(dest: Int, body: ByteArray): ByteArray? = response
        override fun close() {}
    }

    private val eight = IntArray(8) { it + 1 }

    @Test fun explicitEcuRefusalIsReturnedAndNeverRetriedOrSplit() {
        val refused = SsmExchangeResult.EcuRefused(0xA8, 0x12)
        val transport = Scripted(ArrayDeque(listOf(refused)))
        val result = SsmClient(transport).readDetailed(eight)
        assertEquals(refused, result)
        assertEquals(1, transport.calls)
    }

    @Test fun legacyNullMapsToUnknownButLegacyNrcRemainsTerminal() {
        val unknown = Legacy().exchangeDetailed(SsmClient.ECU, byteArrayOf(0xA8.toByte()))
        assertEquals(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.UNKNOWN), unknown)
        assertTrue(unknown.allowsReadRetry())

        val refused = Legacy(lastNrc = 0x12).exchangeDetailed(SsmClient.ECU, byteArrayOf(0xA8.toByte()))
        assertTrue(refused is SsmExchangeResult.EcuRefused && refused.nrc == 0x12)
        assertTrue(!refused.allowsReadRetry())
    }

    @Test fun malformedReadPayloadIsNotTreatedAsSilence() {
        val transport = Scripted(ArrayDeque(listOf(SsmExchangeResult.Reply(byteArrayOf(0xE8.toByte())))))
        val result = SsmClient(transport).readDetailed(eight)
        assertTrue(result is SsmExchangeResult.Malformed)
        assertEquals(1, transport.calls)
    }

    @Test fun passiveAndAdapterNoAckOutcomesDoNotTriggerReadRetry() {
        for (reason in listOf(
            SsmExchangeResult.NoResponseReason.PASSIVE,
            SsmExchangeResult.NoResponseReason.ADAPTER_NO_ACK,
        )) {
            val expected = SsmExchangeResult.NoResponse(reason)
            val transport = Scripted(ArrayDeque(listOf(expected)))
            assertEquals(expected, SsmClient(transport).readDetailed(eight))
            assertEquals(1, transport.calls)
        }
    }

    @Test fun timeoutRetriesAPreviouslyProvenChunkOnce() {
        val values = byteArrayOf(0xE8.toByte()) + ByteArray(8) { (it + 1).toByte() }
        val transport = Scripted(ArrayDeque(listOf(
            SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT),
            SsmExchangeResult.Reply(values),
        )))
        val client = SsmClient(transport).also { it.presetReadLimit(8) }
        assertArrayEquals(ByteArray(8) { (it + 1).toByte() }, client.read(eight))
        assertEquals(2, transport.calls)
    }

    @Test fun splitReadDiscardsEarlierChunksWhenALaterChunkFails() {
        val firstChunk = SsmExchangeResult.Reply(byteArrayOf(0xE8.toByte()) + ByteArray(10) { (it + 1).toByte() })
        val failure = SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT)
        val transport = Scripted(ArrayDeque(listOf(firstChunk, failure, failure)), maxReadAddrs = 10)
        val result = SsmClient(transport).readDetailed(IntArray(20) { it + 1 })
        assertEquals(failure, result)
        assertTrue(result !is SsmExchangeResult.Reply)
        assertEquals(3, transport.calls) // the proven second chunk gets its one permitted retry, then fails atomically
    }

    @Test fun transportIoFailureIsPreservedByNullableCompatibilityApi() {
        val error = IOException("USB write failed")
        val transport = Scripted(ArrayDeque(listOf(SsmExchangeResult.TransportFailure(error))))
        val result = SsmClient(transport).readDetailed(eight)
        assertTrue(result is SsmExchangeResult.TransportFailure)
        val compatibilityTransport = Scripted(ArrayDeque(listOf(SsmExchangeResult.TransportFailure(error))))
        val thrown = runCatching { SsmClient(compatibilityTransport).read(eight) }.exceptionOrNull()
        assertSame(error, thrown)
    }

    @Test fun legacyKLineExchangeStillReturnsRawNegativePayload() {
        val negative = byteArrayOf(0x7F, 0xA8.toByte(), 0x12)
        val transport = ScriptedKLine(listOf(listOf(negative)))
        assertArrayEquals(negative, transport.exchange(SsmClient.ECU, byteArrayOf(0xA8.toByte())))
    }

    @Test fun kLinePendingAndFinalFramesInOneReadReturnTheFinalPayload() {
        val pending = byteArrayOf(0x7F, 0xA8.toByte(), 0x78)
        val final = byteArrayOf(0xE8.toByte(), 0x55)
        val transport = ScriptedKLine(listOf(listOf(pending, final)))
        val result = transport.exchangeDetailed(SsmClient.ECU, byteArrayOf(0xA8.toByte()))
        assertTrue(result is SsmExchangeResult.Reply)
        assertArrayEquals(final, (result as SsmExchangeResult.Reply).bytes)
        assertEquals(1, transport.sends)
    }

    @Test fun kLinePendingTimeoutIsDistinctAndRetiresTransport() {
        val pending = byteArrayOf(0x7F, 0xA8.toByte(), 0x78)
        val transport = ScriptedKLine(listOf(listOf(pending)), pendingTimeoutMs = 25L)
        val result = transport.exchangeDetailed(SsmClient.ECU, byteArrayOf(0xA8.toByte()))
        assertEquals(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.PENDING_TIMEOUT), result)
        assertTrue(transport.retired)
    }

    @Test fun ordinaryKLineTimeoutQuarantinesLateFramesWithoutRetiringSilentLine() {
        val transport = ScriptedKLine(emptyList(), responseTimeoutMs = 20L)
        val result = transport.exchangeDetailed(SsmClient.ECU, byteArrayOf(0xA8.toByte()))
        assertEquals(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT), result)
        assertTrue(!transport.retired)
    }

    @Test fun delayedKLineResponseDuringQuarantineCannotCrossIntoNextRead() {
        val transport = LateResponseKLine()
        assertEquals(
            SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT),
            transport.exchangeDetailed(SsmClient.ECU, byteArrayOf(0xA8.toByte())),
        )
        // Simulate the previous ECU reply arriving after the timeout but before the next request begins.
        transport.deliverLateFrame()
        val result = transport.exchangeDetailed(SsmClient.ECU, byteArrayOf(0xA8.toByte()))
        assertTrue(result is SsmExchangeResult.Reply)
        assertArrayEquals(byteArrayOf(0xE8.toByte(), 0x66), (result as SsmExchangeResult.Reply).bytes)
        assertEquals(2, transport.sends)
    }

    @Test fun cancellationDuringKLinePendingWaitRetiresTransportAndPropagates() {
        val pending = byteArrayOf(0x7F, 0xA8.toByte(), 0x78)
        val transport = ScriptedKLine(listOf(listOf(pending)), pendingTimeoutMs = 5000L)
        var outcome: Throwable? = null
        val thread = Thread {
            outcome = runCatching { transport.exchangeDetailed(SsmClient.ECU, byteArrayOf(0xA8.toByte())) }.exceptionOrNull()
        }
        thread.start()
        Thread.sleep(40L)
        thread.interrupt()
        thread.join(2000L)
        assertTrue(!thread.isAlive)
        assertTrue(outcome is java.util.concurrent.CancellationException)
        assertTrue(transport.retired)
    }

    @Test fun cancellationWhileStoppingKLineStreamRetiresTransportAndPropagates() {
        val transport = StreamStopKLine()
        assertTrue(transport.startStream(SsmClient.ECU, byteArrayOf(0xA8.toByte(), 0x01)) {})
        var outcome: Throwable? = null
        val thread = Thread { outcome = runCatching { transport.stopStream() }.exceptionOrNull() }
        thread.start()
        assertTrue(transport.stopSent.await(2, java.util.concurrent.TimeUnit.SECONDS))
        thread.interrupt()
        thread.join(2000L)
        assertTrue(!thread.isAlive)
        assertTrue(outcome is java.util.concurrent.CancellationException)
        assertTrue(transport.retired)
    }
}

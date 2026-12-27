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
        override val isCan: Boolean = true,
    ) : SsmTransport {
        override val name = "scripted"
        var calls = 0
        val sentBodies = mutableListOf<ByteArray>()

        override fun exchange(dest: Int, body: ByteArray): ByteArray? =
            throw AssertionError("SsmClient should use the typed exchange API")

        override fun exchangeDetailed(dest: Int, body: ByteArray): SsmExchangeResult {
            calls++
            sentBodies += body.copyOf()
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

    private class LegacySequence(
        private val responses: ArrayDeque<ByteArray?>,
        override val isCan: Boolean = false,
        override val lastNrc: Int? = null,
    ) : SsmTransport {
        override val name = "legacy sequence"
        var calls = 0
        override fun exchange(dest: Int, body: ByteArray): ByteArray? {
            calls++
            return responses.removeFirst()
        }
        override fun close() {}
    }

    private val eight = IntArray(8) { it + 1 }

    private val validInit = SsmExchangeResult.Reply(
        byteArrayOf(0xFF.toByte(), 0xA0.toByte(), 0xB0.toByte(), 0xC0.toByte(), 1, 2, 3, 4, 5),
    )

    @Test fun kLineInitRetriesTimeoutAndOtherSafeMissesOnce() {
        for (reason in listOf(
            SsmExchangeResult.NoResponseReason.TIMEOUT,
            SsmExchangeResult.NoResponseReason.ECU_SILENT,
            SsmExchangeResult.NoResponseReason.UNKNOWN,
        )) {
            val miss = SsmExchangeResult.NoResponse(reason)
            val transport = Scripted(ArrayDeque(listOf(miss, validInit)), isCan = false)
            assertTrue("$reason", SsmClient(transport).init() != null)
            assertEquals("$reason", 2, transport.calls)
        }
    }

    @Test fun legacyKLineNullWithoutNrcMapsToUnknownAndRetriesInitOnce() {
        val transport = LegacySequence(ArrayDeque(listOf(null, validInit.bytes)))
        assertTrue(SsmClient(transport).init() != null)
        assertEquals(2, transport.calls)
    }

    @Test fun legacyKLineNullWithNrcRemainsTerminalDuringInit() {
        val transport = LegacySequence(ArrayDeque(listOf(null, validInit.bytes)), lastNrc = 0x12)
        assertEquals(null, SsmClient(transport).init())
        assertEquals(1, transport.calls)
    }

    @Test fun kLineInitDoesNotRetryTerminalOrUnsafeOutcomes() {
        val refused = SsmExchangeResult.EcuRefused(0xBF, 0x12)
        val outcomes = listOf(
            refused,
            SsmExchangeResult.AdapterRefused(9, "adapter refused"),
            SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.PASSIVE),
            SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.STREAM_BUSY),
            SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.ADAPTER_NO_ACK),
            SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.PENDING_TIMEOUT),
        )
        for (expected in outcomes) {
            val transport = Scripted(ArrayDeque(listOf(expected)), isCan = false)
            assertEquals(expected, SsmClient(transport).initDetailed())
            assertEquals(1, transport.calls)
        }
        // a corrupt frame is asked again on the K-line only: over CAN it is final
        val corrupt = SsmExchangeResult.Malformed("K-line response checksum mismatch")
        val canTransport = Scripted(ArrayDeque(listOf(corrupt, validInit)), isCan = true)
        assertEquals(corrupt, SsmClient(canTransport).initDetailed())
        assertEquals(1, canTransport.calls)
    }

    @Test fun kLineInitAsksOnceMoreAfterACorruptFrame() {
        // as it always did before the typed outcomes: the unit answered, the line garbled its frame
        val corrupt = SsmExchangeResult.Malformed("K-line response checksum mismatch")
        val transport = Scripted(ArrayDeque(listOf(corrupt, validInit)), isCan = false)
        assertTrue(SsmClient(transport).init() != null)
        assertEquals(2, transport.calls)
    }

    @Test fun initRejectsMalformedPositiveIdentityWithoutRetry() {
        for (malformed in listOf(
            SsmExchangeResult.Reply(byteArrayOf(0xFF.toByte(), 1, 2)),
            SsmExchangeResult.Reply(byteArrayOf(0xE8.toByte(), 1, 2, 3, 4, 5, 6, 7, 8)),
        )) {
            val transport = Scripted(ArrayDeque(listOf(malformed, validInit)), isCan = false)
            val result = SsmClient(transport).initDetailed()
            assertTrue(result is SsmExchangeResult.Malformed)
            assertEquals(1, transport.calls)
        }
    }

    @Test fun canInitDoesNotUseKLineSilentEcuRetry() {
        val miss = SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT)
        val transport = Scripted(ArrayDeque(listOf(miss, validInit)), isCan = true)
        assertEquals(miss, SsmClient(transport).initDetailed())
        assertEquals(1, transport.calls)
    }

    @Test fun canInitAcceptsTheEaIdentityPrefix() {
        val validCan = SsmExchangeResult.Reply(
            byteArrayOf(0xEA.toByte(), 0xA0.toByte(), 0xB0.toByte(), 0xC0.toByte(), 1, 2, 3, 4, 5),
        )
        val transport = Scripted(ArrayDeque(listOf(validCan)), isCan = true)
        assertTrue(SsmClient(transport).init() != null)
        assertEquals(1, transport.calls)
    }

    @Test fun initCompatibilityProjectionStillThrowsTheOriginalTransportIOException() {
        val error = IOException("init USB write failed")
        val transport = Scripted(ArrayDeque(listOf(SsmExchangeResult.TransportFailure(error))), isCan = false)
        val thrown = runCatching { SsmClient(transport).init() }.exceptionOrNull()
        assertSame(error, thrown)
        assertEquals(1, transport.calls)
    }

    @Test fun b8WriteRequiresAnExactF8EchoAndIsNeverRetried() {
        val accepted = Scripted(ArrayDeque(listOf(SsmExchangeResult.Reply(byteArrayOf(0xF8.toByte(), 0x20)))))
        val acceptedResult = SsmClient(accepted).writeDetailed(0x60, 0x20)
        assertTrue(acceptedResult is SsmExchangeResult.Reply)
        assertArrayEquals(byteArrayOf(0x20), (acceptedResult as SsmExchangeResult.Reply).bytes)
        assertEquals(1, accepted.calls)

        for (payload in listOf(byteArrayOf(0xF8.toByte()), byteArrayOf(0xF8.toByte(), 0x20, 0x00))) {
            val malformed = Scripted(ArrayDeque(listOf(SsmExchangeResult.Reply(payload))))
            assertTrue(SsmClient(malformed).writeDetailed(0x60, 0x20) is SsmExchangeResult.Malformed)
            assertEquals(1, malformed.calls)
        }

        val refusal = SsmExchangeResult.EcuRefused(0xB8, 0x12)
        val refused = Scripted(ArrayDeque(listOf(refusal)))
        assertSame(refusal, SsmClient(refused).writeDetailed(0x60, 0x20))
        assertEquals(1, refused.calls)

        val error = IOException("B8 USB write failed")
        val failed = Scripted(ArrayDeque(listOf(SsmExchangeResult.TransportFailure(error))))
        assertSame(error, (SsmClient(failed).writeDetailed(0x60, 0x20) as SsmExchangeResult.TransportFailure).error)
        val compatibility = Scripted(ArrayDeque(listOf(SsmExchangeResult.TransportFailure(error))))
        assertSame(error, runCatching { SsmClient(compatibility).write(0x60, 0x20) }.exceptionOrNull())
        assertEquals(1, compatibility.calls)
    }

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

    @Test fun singleAddressA8BodyMatchesTheCapturedActiveObdRegisterVector() {
        val transport = Scripted(
            ArrayDeque(listOf(SsmExchangeResult.Reply(byteArrayOf(0xE8.toByte(), 0x52)))),
        )
        val result = SsmClient(transport).readDetailed(intArrayOf(0x000113))

        assertArrayEquals(byteArrayOf(0x52), (result as SsmExchangeResult.Reply).bytes)
        assertArrayEquals(
            byteArrayOf(0xA8.toByte(), 0x00, 0x00, 0x01, 0x13),
            transport.sentBodies.single(),
        )
    }

    @Test fun multiAddressA8BodyKeepsThreeBigEndianBytesPerAddress() {
        val transport = Scripted(
            ArrayDeque(listOf(SsmExchangeResult.Reply(byteArrayOf(0xE8.toByte(), 0x52, 0x53)))),
        )
        val result = SsmClient(transport).readDetailed(intArrayOf(0x000113, 0x000114))

        assertArrayEquals(byteArrayOf(0x52, 0x53), (result as SsmExchangeResult.Reply).bytes)
        assertArrayEquals(
            byteArrayOf(0xA8.toByte(), 0x00, 0x00, 0x01, 0x13, 0x00, 0x01, 0x14),
            transport.sentBodies.single(),
        )
    }

    @Test fun capturedTwentyNineAddressA8BatchKeepsWireOrderAndE8Positions() {
        // SubiDash 0.62 CAN trace, ROM 6202154007. The source log's adapter header is
        // contradictory, so this is a protocol regression vector, not proof of live provenance.
        val addresses = intArrayOf(
            0x000008, 0x00000E, 0x00000F, 0x000010, 0x000011, 0x000012, 0x000013,
            0x000014, 0x000015, 0x00001C, 0x000020, 0x000022, 0x000023, 0x000024,
            0x000009, 0x00000A, 0x000046, 0x000030, 0x000029, 0x00000D, 0x00003C,
            0x00003A, 0x0000FA, 0x00010D, 0x000028, 0x0000F9, 0x000199, 0x000113,
            0x000065,
        )
        val values = ByteArray(addresses.size) { (it + 1).toByte() }
        val transport = Scripted(
            ArrayDeque(listOf(SsmExchangeResult.Reply(byteArrayOf(0xE8.toByte()) + values))),
        )

        val result = SsmClient(transport).readDetailed(addresses)

        assertTrue(result is SsmExchangeResult.Reply)
        assertArrayEquals(values, (result as SsmExchangeResult.Reply).bytes)
        val request = transport.sentBodies.single()
        assertEquals(89, request.size) // ISO-TP First Frame declares 0x59 bytes
        assertArrayEquals(byteArrayOf(0xA8.toByte(), 0x00, 0x00, 0x00, 0x08), request.copyOfRange(0, 5))
        assertArrayEquals(byteArrayOf(0x00, 0x01, 0x13), request.copyOfRange(2 + 27 * 3, 2 + 28 * 3))
        assertArrayEquals(byteArrayOf(0x00, 0x00, 0x65), request.copyOfRange(2 + 28 * 3, request.size))
    }

    @Test fun a8ReadRejectsAnExtraE8SuffixAndKeepsRawByteOrder() {
        val extra = Scripted(
            ArrayDeque(listOf(SsmExchangeResult.Reply(byteArrayOf(0xE8.toByte(), 0x11, 0x22, 0x33)))),
        )
        assertTrue(SsmClient(extra).readDetailed(intArrayOf(0x08, 0x09)) is SsmExchangeResult.Malformed)
        assertEquals(1, extra.calls)

        val ordered = Scripted(
            ArrayDeque(listOf(SsmExchangeResult.Reply(byteArrayOf(0xE8.toByte(), 0x01, 0x13)))),
        )
        val reply = SsmClient(ordered).readDetailed(intArrayOf(0x08, 0x09)) as SsmExchangeResult.Reply
        assertArrayEquals(byteArrayOf(0x01, 0x13), reply.bytes)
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

    @Test fun aCorruptKLineFrameIsAskedOnceMoreLikeASilentOne() {
        val values = byteArrayOf(0xE8.toByte()) + ByteArray(8) { (it + 1).toByte() }
        val corrupt = SsmExchangeResult.Malformed("K-line response checksum mismatch")
        // a read the unit has answered as many addresses before
        val kline = Scripted(ArrayDeque(listOf(corrupt, SsmExchangeResult.Reply(values))), isCan = false)
        val client = SsmClient(kline).also { it.presetReadLimit(8) }
        assertArrayEquals(ByteArray(8) { (it + 1).toByte() }, client.read(eight))
        assertEquals(2, kline.calls)

        // the first long request: nothing says the unit takes that many, so it is not asked twice
        val unproven = Scripted(ArrayDeque(listOf(corrupt, SsmExchangeResult.Reply(values))), isCan = false)
        assertEquals(corrupt, SsmClient(unproven).readDetailed(eight))
        assertEquals(1, unproven.calls)

        // and it is no evidence of a request-size limit: two in a row teach nothing, no shorter requests follow
        val sixteen = IntArray(16) { it + 1 }
        val stubborn = Scripted(ArrayDeque(listOf(corrupt, corrupt)), isCan = false)
        val again = SsmClient(stubborn)
        assertEquals(corrupt, again.readDetailed(sixteen))
        assertEquals(corrupt, again.readDetailed(sixteen))
        assertEquals(0, again.ecuReadLimit)
        assertEquals(2, stubborn.calls)
    }

    @Test fun aCorruptCanFrameIsFinal() {
        val values = byteArrayOf(0xE8.toByte()) + ByteArray(8) { (it + 1).toByte() }
        val corrupt = SsmExchangeResult.Malformed("CAN response checksum mismatch")
        val transport = Scripted(ArrayDeque(listOf(corrupt, SsmExchangeResult.Reply(values))))
        val client = SsmClient(transport).also { it.presetReadLimit(8) }
        assertEquals(corrupt, client.readDetailed(eight))
        assertEquals(1, transport.calls)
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

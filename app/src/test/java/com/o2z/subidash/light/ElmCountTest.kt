package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.Elm327
import com.o2z.subidash.light.ssm.ElmCanTransport
import com.o2z.subidash.light.ssm.ElmKLineTransport
import com.o2z.subidash.light.ssm.ElmTimeout
import com.o2z.subidash.light.ssm.KLineTransport
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmExchangeResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream

class ElmCountTest {
    /** An ELM327 on the other end of the streams: [answer] gives the reply to each command line. */
    private class FakeElm(val answer: (String) -> String?) {
        val sent = ArrayList<String>()
        private val out = ArrayDeque<Int>()
        private val line = StringBuilder()
        val input = object : InputStream() {
            override fun read(): Int = out.removeFirstOrNull() ?: -1
            override fun available() = out.size
        }
        val output = object : OutputStream() {
            override fun write(b: Int) {
                if (b == '\r'.code) {
                    val cmd = line.toString(); line.clear(); sent += cmd
                    answer(cmd)?.let { a -> (if ('>' in a) a else "$a\r>").forEach { out.addLast(it.code) } }
                } else line.append(b.toChar())
            }
        }
        val elm = Elm327(input, output, Closeable { })
        fun transport(
            pendingTimeoutMs: Long = ElmCanTransport.PENDING_RESPONSE_TIMEOUT_MS,
            commandTimeoutMs: Long = 3000L,
        ) = ElmCanTransport(elm, pendingTimeoutMs, commandTimeoutMs)
    }

    private val read08 = byteArrayOf(0xA8.toByte(), 0, 0, 0, 0x08)
    private val e880 = byteArrayOf(0xE8.toByte(), 0x80.toByte())

    private fun klineFrame(dest: Int, body: ByteArray): ByteArray {
        val frame = byteArrayOf(0x80.toByte(), 0xF0.toByte(), dest.toByte(), body.size.toByte()) + body + 0
        frame[frame.lastIndex] = KLineTransport.checksum(frame, frame.lastIndex)
        return frame
    }

    private fun reads(f: FakeElm) = f.sent.filter { it.startsWith("A8") }

    @Test fun theCountIsSentAndKept() {
        val f = FakeElm { if (it.startsWith("A8")) "E880" else "OK" }
        val t = f.transport()
        assertArrayEquals(e880, t.exchange(0x10, read08))
        assertArrayEquals(e880, t.exchange(0x10, read08))
        assertEquals(listOf("A800000008 1", "A800000008 1"), reads(f))
    }

    @Test fun aRefusedCountIsDroppedForGood() {
        val f = FakeElm { if (it == "A800000008 1") "?" else if (it.startsWith("A8")) "E880" else "OK" }
        val t = f.transport()
        assertArrayEquals(e880, t.exchange(0x10, read08))
        assertArrayEquals(e880, t.exchange(0x10, read08))
        assertEquals(listOf("A800000008 1", "A800000008", "A800000008"), reads(f))
    }

    @Test fun noDataOnlyWithTheCountDropsIt() {
        val f = FakeElm { if (it == "A800000008 1") "NO DATA" else if (it.startsWith("A8")) "E880" else "OK" }
        val t = f.transport()
        assertArrayEquals(e880, t.exchange(0x10, read08))
        t.exchange(0x10, read08)
        assertEquals(listOf("A800000008 1", "A800000008", "A800000008"), reads(f))
    }

    @Test fun aSilentEcuLeavesTheCountToTryAgain() {
        val f = FakeElm { if (it.startsWith("A8")) "NO DATA" else "OK" }
        val t = f.transport()
        assertNull(t.exchange(0x10, read08))
        assertNull(t.exchange(0x10, read08))
        assertEquals(listOf("A800000008 1", "A800000008", "A800000008 1", "A800000008"), reads(f))
    }

    @Test fun longerRequestsGoWithoutIt() {
        val f = FakeElm { if (it.startsWith("A8")) "E880" else if (it.startsWith("BF")) "0:E8A21010|1:0F" else "OK" }
        val t = f.transport()
        t.exchange(0x10, byteArrayOf(0xBF.toByte(), 0x40))
        assertEquals("BF40", f.sent.last())
    }

    @Test fun aCloneThatHangsOnTheCountIsAskedOnceMoreWithoutIt() {
        // As it always was: one address, a read, harmless to repeat. Retiring here reconnected the adapter for good,
        // every new connection hanging on the digit again.
        val f = FakeElm { if (it == "A800000008 1") null else if (it.startsWith("A8")) "E880" else "OK" }
        val t = f.transport(commandTimeoutMs = 10L)
        assertArrayEquals(e880, t.exchange(0x10, read08))
        assertArrayEquals(e880, t.exchange(0x10, read08))
        assertTrue(!t.retired)
        assertEquals(listOf("A800000008 1", "A800000008", "A800000008"), reads(f))
    }

    @Test fun responsePendingWaitsForLaterOutputWithoutResendingTheRequest() {
        val f = FakeElm { if (it.startsWith("A8")) "7FA878\r>E880\r>" else "OK" }
        assertArrayEquals(e880, f.transport().exchange(0x10, read08))
        // The final response is collected from a later prompt; the ECU request is sent only once.
        assertEquals(listOf("A800000008 1"), reads(f))
    }

    @Test fun responsePendingAndFinalCanShareOnePrompt() {
        val f = FakeElm { if (it.startsWith("A8")) "7FA878\rE880" else "OK" }
        assertArrayEquals(e880, f.transport().exchange(0x10, read08))
        assertEquals(listOf("A800000008 1"), reads(f))
    }

    @Test fun responsePendingSkipsUnparseableAdapterPromptsUntilFinalFrame() {
        val f = FakeElm { if (it.startsWith("A8")) "7FA878\r>SEARCHING...\r>NO DATA\r>E880\r>" else "OK" }
        assertArrayEquals(e880, f.transport().exchange(0x10, read08))
        assertEquals(listOf("A800000008 1"), reads(f))
    }

    @Test fun pendingTimeoutRetiresTransportToPreventLateFrameCrossover() {
        val f = FakeElm { if (it.startsWith("A8")) "7FA878" else "OK" }
        val t = f.transport(pendingTimeoutMs = 0)
        assertTrue(runCatching { t.exchange(0x10, read08) }.exceptionOrNull() is ElmTimeout)
        assertTrue(runCatching { t.exchange(0x10, read08) }.exceptionOrNull() is ElmTimeout)
        assertEquals(listOf("A800000008 1"), reads(f))
    }

    @Test fun malformedPendingFollowUpAlsoRetiresTransport() {
        val f = FakeElm { if (it.startsWith("A8")) "7FA878\r>7FA8\r>" else "OK" }
        val t = f.transport()
        assertTrue(runCatching { t.exchange(0x10, read08) }.exceptionOrNull() is ElmTimeout)
        assertTrue(runCatching { t.exchange(0x10, read08) }.exceptionOrNull() is ElmTimeout)
        assertEquals(listOf("A800000008 1"), reads(f))
    }

    @Test fun terminalNegativeResponseIsRejected() {
        val f = FakeElm { if (it.startsWith("A8")) "7FA812" else "OK" }
        assertNull(f.transport().exchange(0x10, read08))
        assertEquals(listOf("A800000008 1"), reads(f))
    }

    @Test fun explicitNoDataIsNotRetriedAsAnUnknownLegacyNull() {
        val f = FakeElm { if (it.startsWith("A8")) "NO DATA" else "OK" }
        val result = f.transport().exchangeDetailed(0x10, read08)
        assertEquals(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.ECU_SILENT), result)
    }

    @Test fun elmPendingTimeoutRemainsAUseRetiredTransportFailure() {
        val f = FakeElm { if (it.startsWith("A8")) "7FA878" else "OK" }
        val transport = f.transport(pendingTimeoutMs = 0)
        val result = transport.exchangeDetailed(0x10, read08)
        assertTrue(result is SsmExchangeResult.TransportFailure)
        assertTrue(transport.retired)
        assertTrue(runCatching { transport.exchange(0x10, read08) }.exceptionOrNull() is ElmTimeout)
        assertEquals(listOf("A800000008 1"), reads(f))
    }

    @Test fun explicitElmCommandRefusalIsTypedSeparatelyFromNoData() {
        val f = FakeElm { if (it.startsWith("A8")) "?" else "OK" }
        val result = f.transport().exchangeDetailed(0x10, read08)
        assertTrue(result is SsmExchangeResult.AdapterRefused)
    }

    @Test fun elmKLinePreservesRawNegativeResponseForLegacyExchange() {
        val dest = SsmClient.ECU
        val negative = byteArrayOf(0x7F, 0xA8.toByte(), 0x12)
        val f = FakeElm { if (it.startsWith("05A8")) Elm327.hex(klineFrame(dest, negative)) else "OK" }
        assertArrayEquals(negative, ElmKLineTransport(f.elm).exchange(dest, read08))
    }

    @Test fun elmKLineWaitsForFinalResponseAfterPendingWithoutResending() {
        val dest = SsmClient.ECU
        val pending = Elm327.hex(klineFrame(dest, byteArrayOf(0x7F, 0xA8.toByte(), 0x78)))
        val final = Elm327.hex(klineFrame(dest, e880))
        val f = FakeElm { if (it.startsWith("05A8")) "$pending\r>$final\r>" else "OK" }
        val result = ElmKLineTransport(f.elm).exchangeDetailed(dest, read08)
        assertTrue(result is SsmExchangeResult.Reply)
        assertArrayEquals(e880, (result as SsmExchangeResult.Reply).bytes)
        assertEquals(1, f.sent.count { it.startsWith("05A8") })
    }

    @Test fun interruptedPendingWaitRestoresThreadInterruptAndCancels() {
        val f = FakeElm { "OK" }
        val thread = Thread.currentThread()
        thread.interrupt()
        try {
            // Exercise the same bounded reader used after NRC 0x78 without sending another request.
            val error = runCatching { f.elm.awaitUnsolicited(System.nanoTime() + 1_000_000_000L) }.exceptionOrNull()
            assertTrue(error is java.util.concurrent.CancellationException)
            assertTrue(thread.isInterrupted)
        } finally {
            Thread.interrupted() // do not leak the interrupt flag into the test runner
        }
    }

    @Test fun elmCanCommandTimeoutRetiresInsteadOfRetryingAnUncertainRequest() {
        // The count is taken already: a later missing prompt is not the clone of the first probe, nothing is resent.
        var asks = 0
        val f = FakeElm { if (it.startsWith("A8")) { asks++; if (asks == 1) "E880" else null } else "OK" }
        val transport = f.transport(commandTimeoutMs = 10L)
        assertArrayEquals(e880, transport.exchange(SsmClient.ECU, read08))
        val result = transport.exchangeDetailed(SsmClient.ECU, read08)
        assertTrue(result is SsmExchangeResult.TransportFailure)
        assertTrue(transport.retired)
        assertTrue(transport.exchangeDetailed(SsmClient.ECU, read08) is SsmExchangeResult.TransportFailure)
        assertEquals(listOf("A800000008 1", "A800000008 1"), reads(f))
    }

    @Test fun aSilentAdapterOnBothTriesRetiresTheTransport() {
        val f = FakeElm { if (it.startsWith("A8")) null else "OK" }
        val transport = f.transport(commandTimeoutMs = 10L)
        val result = transport.exchangeDetailed(SsmClient.ECU, read08)
        assertTrue(result is SsmExchangeResult.TransportFailure)
        assertTrue(transport.retired)
        assertTrue(transport.exchangeDetailed(SsmClient.ECU, read08) is SsmExchangeResult.TransportFailure)
        assertEquals(listOf("A800000008 1", "A800000008"), reads(f))
    }

    @Test fun elmKLineHeaderSetupTimeoutIsNotClassifiedAsEcuSilence() {
        val f = FakeElm { if (it.startsWith("ATSH")) null else "OK" }
        val transport = ElmKLineTransport(f.elm, commandTimeoutMs = 10L)
        val result = transport.exchangeDetailed(SsmClient.ECU, read08)
        assertTrue(result is SsmExchangeResult.TransportFailure)
        assertTrue(transport.retired)
        assertTrue(f.sent.none { it.startsWith("05A8") })
    }

    @Test fun elmKLineCancellationDuringPendingWaitRetiresAndPropagates() {
        val dest = SsmClient.ECU
        val pending = Elm327.hex(klineFrame(dest, byteArrayOf(0x7F, 0xA8.toByte(), 0x78)))
        val f = FakeElm { if (it.startsWith("05A8")) pending else "OK" }
        val transport = ElmKLineTransport(f.elm)
        var outcome: Throwable? = null
        val thread = Thread {
            outcome = runCatching { transport.exchangeDetailed(dest, read08) }.exceptionOrNull()
        }
        thread.start()
        Thread.sleep(40L)
        thread.interrupt()
        thread.join(2000L)
        assertTrue(!thread.isAlive)
        assertTrue(outcome is java.util.concurrent.CancellationException)
        assertTrue(transport.retired)
        assertEquals(1, f.sent.count { it.startsWith("05A8") })
    }
}

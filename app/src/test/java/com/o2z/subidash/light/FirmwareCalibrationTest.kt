package com.o2z.subidash.light

import com.o2z.subidash.light.flash.*
import com.o2z.subidash.light.service.EcuLink
import com.o2z.subidash.light.ssm.Obd2
import com.o2z.subidash.light.ssm.ObdLink
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.*
import org.junit.Test

class FirmwareCalibrationTest {
    private class Link(override val isCan: Boolean) : ObdLink {
        override val name = "OBD test"
        val calls = mutableListOf<Int>()
        val responses = mutableMapOf<Int, List<ByteArray>>()
        override fun request(req: ByteArray): List<ByteArray>? {
            assertEquals(2, req.size)
            assertEquals(9, req[0].toInt())
            val pid = req[1].toInt()
            assertTrue(pid == 4 || pid == 6)
            calls += pid
            return responses[pid]
        }
        override fun close() = error("the diagnostic service owns this link")
    }

    private fun onLink(can: Boolean, test: suspend Link.(Obd2) -> Unit) = runBlocking<Unit> {
        val link = Link(can)
        val obd = Obd2(link) { 0L }
        val old = EcuLink.mutex.withLock { EcuLink.obd.also { EcuLink.obd = obd } }
        try {
            link.test(obd)
        } finally {
            EcuLink.mutex.withLock {
                EcuLink.retireQueuedClearRequest(obd)
                EcuLink.obd = old
            }
        }
    }

    private suspend fun refuse(problem: UsbProblem, block: suspend () -> Unit) {
        try {
            block()
            fail("expected $problem")
        } catch (e: UsbIdentificationFailure) {
            assertEquals(problem, e.problem)
        }
    }

    @Test fun canReadsOnlyCalibrationIdsAndNumbersAndKeepsIndependentCounts() = onLink(true) { obd ->
        responses[4] = listOf(byteArrayOf(0x49, 4, 2) + "DEMOA001".toByteArray().copyOf(16) +
            "DEMOB002".padEnd(16).toByteArray())
        responses[6] = listOf(byteArrayOf(0x49, 6, 1, 0x11, 0x22, 0x33, 0x44))
        val result = readCalibrations(obd) { true }
        assertEquals(listOf("DEMOA001", "DEMOB002"), result.ids)
        assertEquals(listOf("11223344"), result.cvns)
        assertEquals(listOf(4, 6), calls)
    }

    @Test fun kLineOrdersNumberedFragmentsAndRejectsDuplicatesAndHoles() = onLink(false) { obd ->
        val chunks = "DEMOA001".padEnd(16).chunked(4).mapIndexed { i, text ->
            byteArrayOf(0x49, 4, (i + 1).toByte()) + text.toByteArray()
        }
        responses[4] = chunks.reversed()
        val result = readCalibrations(obd) { true }
        assertEquals(listOf("DEMOA001"), result.ids)
        assertTrue(result.cvns.isEmpty())
        for (bad in listOf(chunks.drop(1), chunks.take(3) + listOf(chunks[1]))) {
            responses[4] = bad
            refuse(UsbProblem.BAD_ID) { readCalibrations(obd) { true } }
        }
    }

    @Test fun missingRepliesWrongPidBadCountAndInvalidTextNeverGiveAnIdentity() = onLink(true) { obd ->
        refuse(UsbProblem.NO_REPLY) { readCalibrations(obd) { true } }
        for (bad in listOf(byteArrayOf(0x49, 4, 1), byteArrayOf(0x49, 2, 1) + ByteArray(16),
            byteArrayOf(0x49, 4, 2) + ByteArray(16) { 65 }, byteArrayOf(0x49, 4, 1) + ByteArray(16) { 1 })) {
            responses[4] = listOf(bad)
            refuse(UsbProblem.BAD_ID) { readCalibrations(obd) { true } }
        }
    }

    @Test fun detachmentAfterTheFirstRequestSuppressesTheSecond() = onLink(false) { obd ->
        refuse(UsbProblem.CHANGED) { readCalibrations(obd) { calls.isEmpty() } }
        assertEquals(listOf(4), calls)
        val replacement = Obd2(this) { 0L }
        refuse(UsbProblem.CHANGED) { readCalibrations(replacement) { true } }
        assertEquals(listOf(4), calls)
    }
}

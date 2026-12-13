package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmTransport
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** An engine unit answering a block read (A0) as told, remembering what it was asked. */
private class BlockEcu(private val answer: (Int) -> ByteArray?) : SsmTransport {
    override val name = "fake"
    override val isCan = true
    val asked = ArrayList<List<Int>>()
    override fun exchange(dest: Int, body: ByteArray): ByteArray? {
        asked += body.map { it.toInt() and 0xFF }
        return answer(body[5].toInt() and 0xFF)
    }
    override fun close() {}
}

class ReadBlockTest {
    /** The block the Learning tab falls back to for the axes of a 2007 Legacy (ROM 52421A4007): four bytes at 0x0C6818. */
    @Test fun asksForABlockTheWaySsmTakesIt() {
        val ecu = BlockEcu { n -> byteArrayOf(0xE0.toByte()) + ByteArray(n + 1) { (it + 1).toByte() } }
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), SsmClient(ecu).readBlock(0x0C6818, 4))
        assertEquals(listOf(0xA0, 0x00, 0x0C, 0x68, 0x18, 0x03), ecu.asked[0])
        assertArrayEquals(
            byteArrayOf(0xA0.toByte(), 0x00, 0xFF.toByte(), 0x2C, 0x10, 0x1F),
            SsmClient.blockBody(0xFF2C10, 32),
        )
    }

    /** A refusal, another answer than a block, a short one, or more than a byte can count: nothing. */
    @Test fun anythingButTheBlockAskedForIsNothing() {
        val four = 0x0C6818
        assertNull(SsmClient(BlockEcu { null }).readBlock(four, 4)) // no answer
        assertNull(SsmClient(BlockEcu { byteArrayOf(0x7F.toByte(), 0xA0.toByte(), 0x12) }).readBlock(four, 4)) // refused
        assertNull(SsmClient(BlockEcu { n -> byteArrayOf(0xE8.toByte()) + ByteArray(n + 1) }).readBlock(four, 4)) // not a block
        assertNull(SsmClient(BlockEcu { byteArrayOf(0xE0.toByte(), 0x40.toByte()) }).readBlock(four, 4)) // shorter than asked
        val never = BlockEcu { null }
        assertNull(SsmClient(never).readBlock(four, 0))
        assertNull(SsmClient(never).readBlock(four, 257))
        assertEquals(0, never.asked.size)
    }
}

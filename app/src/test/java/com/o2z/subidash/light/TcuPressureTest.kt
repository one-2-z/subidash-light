package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.*
import com.o2z.subidash.light.ssm.TcuPressure.Status
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class TcuPressureTest {
    private class Bus : SsmTransport {
        override val name = "pressure test"
        override val isCan = false
        override fun close() = Unit
        val flags = ByteArray(40).apply {
            this[21] = 1
            this[25] = 1
            this[26] = 0xE0.toByte()
        }
        var line = TcuReset.Line(tcu = EcuInit("A21021", "1234567890", flags.copyOf()), rpm = 0,
            speedKmh = 0, sampleFresh = true, range = "P/N")
        val client = SsmClient(this)
        var rom = 0x90
        val memory = mutableMapOf(TcuParams.RANGE to 1)
        val writes = mutableListOf<Pair<Int, Int>>()
        var backup: TcuAdjustmentSnapshot? = null
        var saveOk = true
        var ack: (Int) -> ByteArray? = { byteArrayOf(0xF8.toByte(), it.toByte()) }
        var retain = true
        var lost = false

        override fun exchange(dest: Int, body: ByteArray): ByteArray? {
            val cmd = body[0].toInt() and 255
            if (cmd != 0xA8) assertEquals(SsmClient.TCU, dest)
            return when (cmd) {
                0xBF -> byteArrayOf(-1, 0xA2.toByte(), 0x10, 0x21, 0x12, 0x34, 0x56, 0x78, rom.toByte()) + flags
                0xA8 -> {
                    if (lost) throw IOException("disconnected")
                    byteArrayOf(0xE8.toByte()) + ByteArray((body.size - 2) / 3) { index ->
                        val addr = body[index * 3 + 4].toInt() and 255
                        if (dest == SsmClient.ECU) assertTrue(addr in listOf(EcuParams.SPEED, EcuParams.RPM_H, EcuParams.RPM_L))
                        (memory[addr] ?: if (addr in 0x72..0x7F) 100 else 0).toByte()
                    }
                }
                0xB8 -> {
                    assertNotNull(backup)
                    val addr = body[3].toInt() and 255
                    val value = body[4].toInt() and 255
                    assertArrayEquals(SsmClient.writeBody(addr, value), body)
                    writes += addr to value
                    if (retain) memory[addr] = value
                    ack(value)
                }
                else -> error("unexpected command")
            }
        }

        fun read() = TcuPressure.Reading.read(client, line)
        fun plan() = read()!!.let { it.review(it.original + mapOf(0x72 to 90, 0x79 to 110, 0x7B to 101))!! }
        fun send(edit: TcuPressure.Edit, confirm: Boolean = true, parked: Boolean = true, clock: () -> Long = { 100L }) {
            runBlocking {
                edit.apply(confirm, parked, { line }, {
                    assertTrue(writes.isEmpty())
                    backup = TcuAdjustmentSnapshot.decode(it.encode())
                    saveOk
                }, {}, clock)
            }
        }
    }

    @Test fun onlyListedPressuresAreEditableWithoutClearMemory2() {
        val b = Bus()
        assertEquals(TcuReset.Block.NO_CM2, TcuReset.block(b.line))
        val ecu = EcuInit("A21002", "DEADBEEF00", byteArrayOf(1, 0x80.toByte()))
        assertTrue(TcuPressure.engineChannels(ecu, b.line.tcu))
        assertFalse(TcuPressure.engineChannels(ecu, ecu))
        assertFalse(TcuPressure.engineChannels(null, b.line.tcu))
        assertFalse(TcuPressure.engineChannels(ecu.copy(capabilities = byteArrayOf(1)), b.line.tcu))
        assertFalse(TcuPressure.engineChannels(ecu.copy(capabilities = byteArrayOf(0, -1)), b.line.tcu))
        val r = b.read()!!
        assertEquals(listOf(0x72) + (0x79..0x7F), r.original.keys.toList())
        assertEquals("-10 %", TcuPressure.value(r.fields.first(), 90))
        assertEquals("0.20 kgf", TcuPressure.value(r.fields.last(), 110).replace(',', '.'))
        assertEquals((0x73..0x78).toList(), TcuPressure.definitions(EcuInit("A11020", "1234567890", ByteArray(0))).map { it.addrLow })
        assertNull(r.review(r.original))
        assertNull(r.review(r.original - 0x72))
        for (change in listOf(0x72 to 89, 0x79 to 111, 0x80 to 99, 0x60 to 100, 0x73 to 100))
            assertNull(r.review(r.original + change))
        b.memory[0x79] = 0
        assertNull(b.read())
        b.memory.clear()
        b.flags[21] = 0
        b.line = b.line.copy(tcu = b.line.tcu!!.copy(capabilities = b.flags.copyOf()))
        val readonly = b.read()!!
        assertNull(readonly.review(readonly.original + (0x72 to 101)))
        assertTrue(b.writes.isEmpty())
    }

    @Test fun cancellationMissingPhysicalCheckAndUnsafeStatesSendNothing() {
        val b = Bus()
        val good = b.line
        val cancelled = b.plan()
        b.send(cancelled, confirm = false)
        b.send(cancelled)
        b.send(b.plan(), parked = false)
        for (state in listOf(good.copy(demo = true), good.copy(obd = true), good.copy(elm = true),
            good.copy(shared = true), good.copy(otherTester = true), good.copy(connected = false), good.copy(tcu = null),
            good.copy(sampleFresh = false), good.copy(speedKmh = null), good.copy(rpm = null), good.copy(rpm = 1),
            good.copy(speedKmh = 1), good.copy(range = null), good.copy(range = "D"),
            good.copy(tcu = good.tcu!!.copy(ssmId = "A11020")))) {
            val edit = b.plan()
            b.line = state
            b.send(edit)
            b.line = good
        }
        assertTrue(b.writes.isEmpty())
        assertNull(b.backup)
    }

    @Test fun directIdentityFlagsValuesParkSignalEngineAndStorageAreMandatory() {
        for (mutate in listOf<Bus.() -> Unit>(
            { rom++ }, { flags[1] = 1 }, { memory[0x7C] = 99 }, { saveOk = false },
            { memory[TcuParams.RANGE] = 0 }, { memory[TcuParams.RANGE] = 3 }, { memory[TcuParams.RANGE] = 4 },
            { memory[EcuParams.RPM_L] = 1 }, { memory[EcuParams.SPEED] = 1 },
        )) {
            val b = Bus()
            val edit = b.plan()
            b.mutate()
            b.send(edit)
            assertTrue(b.writes.isEmpty())
        }
        val b = Bus()
        var time = 10L
        b.send(b.plan(), clock = { time.also { time += 1501L } })
        assertTrue(b.writes.isEmpty())
    }

    @Test fun durableFactoryBaselineThenChangedBytesOnceAndVerified() {
        val b = Bus()
        val plan = b.plan()
        b.send(plan)
        b.send(plan)
        assertEquals(listOf(0x72 to 90, 0x79 to 110, 0x7B to 101), b.writes)
        assertTrue(b.backup!!.matches(b.line.tcu!!))
        assertEquals(listOf(0x72) + (0x79..0x7F), b.backup!!.addresses)
        assertEquals(List(8) { 100 }, b.backup!!.values)
        assertEquals(List(3) { Status.VERIFIED }, plan.results.values.toList())
    }

    @Test fun partialRefusalTimeoutMalformedEchoLostReadAndMismatchNeverRetry() {
        for ((status, response) in listOf(
            Status.REFUSED to byteArrayOf(0x7F, 0xB8.toByte(), 0x31),
            Status.UNKNOWN to null, Status.UNKNOWN to byteArrayOf(0xF8.toByte(), 109),
            Status.UNKNOWN to byteArrayOf(0xF8.toByte(), 110, 0),
        )) {
            val b = Bus()
            val edit = b.plan()
            b.ack = { if (b.writes.size == 1) byteArrayOf(0xF8.toByte(), it.toByte()) else response }
            b.send(edit)
            b.send(edit)
            assertEquals(2, b.writes.size)
            assertEquals(listOf(Status.VERIFIED, status, Status.NOT_SENT), edit.results.values.toList())
            assertEquals(100, b.backup!!.values.first())
        }
        for (lost in listOf(false, true)) {
            val b = Bus()
            val edit = b.plan()
            b.retain = false
            b.ack = { b.lost = lost; byteArrayOf(0xF8.toByte(), it.toByte()) }
            b.send(edit)
            assertEquals(1, b.writes.size)
            assertEquals(if (lost) Status.UNKNOWN else Status.MISMATCH, edit.results.values.first())
        }
    }

    @Test fun changedConditionsBetweenWritesStopTheSeries() {
        val b = Bus()
        val plan = b.plan()
        b.ack = { b.memory[TcuParams.RANGE] = 4; byteArrayOf(0xF8.toByte(), it.toByte()) }
        b.send(plan)
        assertEquals(1, b.writes.size)
        assertEquals(listOf(Status.VERIFIED, Status.NOT_SENT, Status.NOT_SENT), plan.results.values.toList())
    }
}

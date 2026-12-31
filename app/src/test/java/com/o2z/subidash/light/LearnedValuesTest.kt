package com.o2z.subidash.light

import com.o2z.subidash.light.service.FuelCalc
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.LearnedValues
import com.o2z.subidash.light.ssm.RrExpr
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmExchangeResult
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.ssm.SsmTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject
import java.io.IOException

class LearnedValuesTest {
    /**
     * An ECU that answers A8 reads from a memory map (unset bytes read 0), in chunks like a K-line cable; with
     * [blocks] it answers A0 too (an area some units give only whole).
     */
    private class FakeEcu(val mem: Map<Int, Int>, val limit: Int = Int.MAX_VALUE, val silent: (Int) -> Boolean = { false },
                          override val maxReadAddrs: Int = 64, val tick: () -> Unit = {}, val blocks: Boolean = false,
                          val can: Boolean = false, val refused: (Int) -> Boolean = { false }) : SsmTransport {
    override val name = "test"
    override val isCan = can
        override var lastNrc: Int? = null
        var reads = 0
        var blockAsks = 0
        var blockReads = 0
        override fun exchange(dest: Int, body: ByteArray): ByteArray? {
            lastNrc = null
            if (body[0] == 0xA0.toByte()) {
                blockAsks++
                if (!blocks || body.size != 6) return null
                blockReads++
                val a = ((body[2].toInt() and 0xFF) shl 16) or ((body[3].toInt() and 0xFF) shl 8) or (body[4].toInt() and 0xFF)
                val k = (body[5].toInt() and 0xFF) + 1
                return ByteArray(1 + k) { i -> if (i == 0) 0xE0.toByte() else (mem[a + i - 1] ?: 0).toByte() }
            }
            if (body[0] != 0xA8.toByte()) return null
            reads++
            tick()
            val n = (body.size - 2) / 3
            if (n > limit) return null
            for (i in 0 until n) {
                val o = 2 + i * 3
                val address = ((body[o].toInt() and 0xFF) shl 16) or ((body[o + 1].toInt() and 0xFF) shl 8) or (body[o + 2].toInt() and 0xFF)
                if (refused(address)) { lastNrc = 0x12; return null }
                if (silent(address)) return null
            }
            return ByteArray(1 + n) { i ->
                if (i == 0) 0xE8.toByte() else {
                    val o = 2 + (i - 1) * 3
                    val a = ((body[o].toInt() and 0xFF) shl 16) or ((body[o + 1].toInt() and 0xFF) shl 8) or (body[o + 2].toInt() and 0xFF)
                    (mem[a] ?: 0).toByte()
                }
            }
        }
        override fun close() {}
    }

    /** A physical-link failure at one requested address; later exchanges are counted to prove the client stops. */
    private class FailingTransport(private val delegate: FakeEcu, private val failAddress: Int) : SsmTransport by delegate {
        var calls = 0
        override fun exchange(dest: Int, body: ByteArray): ByteArray? = delegate.exchange(dest, body)
        override fun exchangeDetailed(dest: Int, body: ByteArray): SsmExchangeResult {
            calls++
            if (body[0] == 0xA8.toByte()) {
                val count = (body.size - 2) / 3
                for (i in 0 until count) {
                    val o = 2 + i * 3
                    val address = ((body[o].toInt() and 0xFF) shl 16) or
                        ((body[o + 1].toInt() and 0xFF) shl 8) or (body[o + 2].toInt() and 0xFF)
                    if (address == failAddress) return SsmExchangeResult.TransportFailure(IOException("scripted USB disconnect"))
                }
            }
            return delegate.exchangeDetailed(dest, body)
        }
    }

    /** The first answer to a read of more than [many] addresses comes back with its checksum off. */
    private class CorruptFirst(private val delegate: FakeEcu, private val many: Int) : SsmTransport by delegate {
        var corrupted = 0
        override fun exchangeDetailed(dest: Int, body: ByteArray): SsmExchangeResult {
            if (body[0] == 0xA8.toByte() && (body.size - 2) / 3 > many && corrupted == 0) {
                corrupted++
                return SsmExchangeResult.Malformed("K-line response checksum mismatch")
            }
            return delegate.exchangeDetailed(dest, body)
        }
    }

    private fun MutableMap<Int, Int>.float(addr: Int, v: Float) {
        val b = java.lang.Float.floatToIntBits(v)
        for (k in 0 until 4) this[addr + k] = (b shr (24 - 8 * k)) and 0xFF
    }

    private fun param(id: String, addr: Int, len: Int, storage: String, expr: String) = RrParam(
        id = id, kind = RrParam.Kind.EXT, target = 1, name = id, nameEn = id, desc = "", addr = addr, len = len, bit = -1,
        units = "", format = "0.00", storage = storage, expr = RrExpr.parse(expr), deps = emptyList(), conversions = emptyMap(),
    )

    private val init = EcuInit("A00000", "4B04505207", ByteArray(0))

    /** A2UI000A (32-bit): addresses from the RomRaider logger and SubaruDefs, the FLKC table 0x14 after IAM. */
    @Test fun reads32bitTable() {
        val iam = 0xFF2538
        val mem = HashMap<Int, Int>()
        mem.float(iam, 0.875f)
        val trims = listOf(-5.0f, -4.5f, -1.2f, -2.9f)
        val trimAddrs = listOf(0xFF24B4, 0xFF24BC, 0xFF24C4, 0xFF24CC)
        trimAddrs.forEachIndexed { i, a -> mem.float(a, trims[i] / 100f) }
        listOf(5.6f, 9.0f, 40.0f).forEachIndexed { i, v -> mem.float(806548 + i * 4, v) }
        listOf(1.15f, 1.5f, 1.9f, 4.0f).forEachIndexed { i, v -> mem.float(821924 + i * 4, v) }
        listOf(2000f, 2800f, 3600f, 4400f, 5200f, 6000f).forEachIndexed { i, v -> mem.float(821940 + i * 4, v) }
        // row 3 (3600 rpm), column 3 (1.90 g/rev): cell 18; each float is followed by its check copy
        mem.float(iam + 0x14 + 18 * 8, -1.05f)
        mem.float(iam + 0x14 + 18 * 8 + 4, 1.05f) // the copy must not be taken for the next cell
        val params = mapOf(
            "E31" to param("E31", iam, 4, "float", "x"),
            "E44" to param("E44", trimAddrs[0], 4, "float", "x*100"),
            "E45" to param("E45", trimAddrs[1], 4, "float", "x*100"),
            "E46" to param("E46", trimAddrs[2], 4, "float", "x*100"),
            "E47" to param("E47", trimAddrs[3], 4, "float", "x*100"),
        )
        val axes = LearnedValues.Axes(
            "A2UI000A", 32,
            LearnedValues.Axis(806548, 3, "float", 1.0), LearnedValues.Axis(821940, 6, "float", 1.0),
            LearnedValues.Axis(821924, 4, "float", 1.0),
        )
        val r = LearnedValues.read(SsmClient(FakeEcu(mem)), init, params, axes)
        assertEquals(0.875, r.iam!!, 1e-6)
        assertEquals(listOf(0.0, 5.6, 9.0, 40.0), r.afStarts!!.map { Math.round(it * 100) / 100.0 })
        assertEquals(1, r.afBanks.size)
        r.afBanks[0].forEachIndexed { i, v -> assertEquals(trims[i].toDouble(), v!!, 1e-4) }
        assertEquals(listOf(0.0, 2000.0, 2800.0, 3600.0, 4400.0, 5200.0, 6000.0), r.rpmStarts)
        val t = assertNotNull(r.flkc).let { r.flkc!! }
        assertEquals(7, t.size)
        assertEquals(5, t[0].size)
        assertEquals(-1.05, t[3][3], 1e-6)
        assertEquals(0.0, t[3][4], 0.0)
        assertEquals(1, t.flatten().count { it != 0.0 })
    }

    /** A 16-bit ECU: IAM is a raw byte (16 = full), the table a byte per cell 2 bytes after it. */
    /** What a definition's address holds when it is other memory: NaN. No value, no axis, and still a reading. */
    @Test fun nanIsNoValueAndNoAxis() {
        val mem = HashMap<Int, Int>()
        mem.float(0xFF2538, Float.NaN)
        mem.float(0xFF24B4, Float.NEGATIVE_INFINITY); mem.float(0xFF24BC, -4.5f / 100f)
        mem.float(0xFF24C4, Float.POSITIVE_INFINITY); mem.float(0xFF24CC, -2.9f / 100f)
        mem.float(806548, Float.NaN); mem.float(806552, 9.0f); mem.float(806556, 40.0f)
        listOf(2000f, 2800f, 3600f, 4400f, 5200f, 6000f).forEachIndexed { i, v -> mem.float(821940 + i * 4, v) }
        listOf(1.15f, 1.5f, 1.9f, 4.0f).forEachIndexed { i, v -> mem.float(821924 + i * 4, v) }
        val params = mapOf(
            "E31" to param("E31", 0xFF2538, 4, "float", "x"),
            "E44" to param("E44", 0xFF24B4, 4, "float", "x*100"), "E45" to param("E45", 0xFF24BC, 4, "float", "x*100"),
            "E46" to param("E46", 0xFF24C4, 4, "float", "x*100"), "E47" to param("E47", 0xFF24CC, 4, "float", "x*100"),
        )
        val axes = LearnedValues.Axes(
            "A2UI000A", 32,
            LearnedValues.Axis(806548, 3, "float", 1.0), LearnedValues.Axis(821940, 6, "float", 1.0),
            LearnedValues.Axis(821924, 4, "float", 1.0),
        )
        val r = LearnedValues.read(SsmClient(FakeEcu(mem)), init, params, axes)
        assertEquals(null, r.iam)
        // the trims go through a float: compared to 1e-4, not exactly
        r.afBanks[0].zip(listOf(null, -4.5, null, -2.9)).forEach { (got, want) ->
            if (want == null) assertEquals(null, got) else assertEquals(want, got!!, 1e-4)
        }
        assertEquals(null, r.afStarts)
        assertEquals(listOf(0.0, 2000.0, 2800.0, 3600.0, 4400.0, 5200.0, 6000.0), r.rpmStarts)
    }

    /** The definitions send a 2008 Legacy 2.5i AT to other memory; its firmware keeps the learning where E2TB102L's does. */
    @Test fun learningAddressesMovedToWhereTheFirmwareKeepsThem() {
        val p = mapOf(
            "E31" to param("E31", 0xFF2E28, 4, "float", "x"), "E44" to param("E44", 0xFF2D8C, 4, "float", "x*100"),
            "E45" to param("E45", 0xFF2D94, 4, "float", "x*100"), "E47" to param("E47", 0xFF2DA4, 4, "float", "x*100"),
        )
        val f = LearnedValues.learningAt("5242164007", p)
        assertEquals(0xFF2BFC, f["E31"]!!.addr)
        assertEquals(0xFF2B64, f["E44"]!!.addr)
        assertEquals(0xFF2B6C, f["E45"]!!.addr)
        assertEquals(0xFF2B7C, f["E47"]!!.addr)
        assertEquals(p, LearnedValues.learningAt("6202154007", p))
    }

    @Test fun reads16bitTable() {
        val iam = 0x2010
        val mem = HashMap<Int, Int>()
        mem[iam] = 16
        for (i in 0 until 8 * 8) mem[iam + 2 + i] = 128 // 128 × 0.3515625 − 45 = 0
        mem[iam + 2 + 9] = 125 // row 1, column 1: −1.05°
        for (i in 0 until 7) { val v = ((i + 1) * 1000 / 0.1953125).toInt(); mem[0x3000 + i * 2] = v shr 8; mem[0x3001 + i * 2] = v and 0xFF }
        for (i in 0 until 7) { val v = ((i + 1) * 0.5 / 6.103515625e-05).toInt(); mem[0x4000 + i * 2] = v shr 8; mem[0x4001 + i * 2] = v and 0xFF }
        val params = mapOf(
            "E1" to param("E1", iam, 1, "", "x"),
            "E12" to param("E12", 0x2100, 1, "", "(x*.3515625)-45"),
        )
        val axes = LearnedValues.Axes("TEST16", 16, null,
            LearnedValues.Axis(0x3000, 7, "uint16", 0.1953125), LearnedValues.Axis(0x4000, 7, "uint16", 6.103515625e-05))
        val r = LearnedValues.read(SsmClient(FakeEcu(mem)), init, params, axes)
        assertEquals(1.0, r.iam!!, 1e-9)
        assertNotNull("rpm=${r.rpmStarts} load=${r.loadStarts} axes=${r.axesError} flkc=${r.flkcError}", r.flkc)
        val t = r.flkc!!
        assertEquals(8, t.size)
        assertEquals(8, t[0].size)
        assertEquals(-1.0546875, t[1][1], 1e-9)
        assertEquals(0.0, t[0][0], 1e-9)
        assertEquals(1000.0, r.rpmStarts!![1], 0.2)
    }

    /** No MAF (an early ECU answering 0xFFFF there): the fuel comes from the injectors. */
    @Test fun fuelWithoutMaf() {
        val lh = FuelCalc.litersPerHour(EcuSnapshot(rpm = 700, injPwMs = 2.6f), 1.0)
        assertEquals(0.73, lh, 0.05) // NA flow by default: 700 rpm × 2.0 ms × 260 cc/min
        assertEquals("inj", FuelCalc.source)
        assertEquals(0.0, FuelCalc.litersPerHour(EcuSnapshot(rpm = 700), 1.0), 0.0)
        assertEquals(0.0, FuelCalc.litersPerHour(EcuSnapshot(rpm = 700, injPwMs = 65.28f), 1.0), 0.0) // 0xFF
    }

    /** A ROM that lists E173: the FLKC table starts there, not 0x14 after IAM. */
    @Test fun flkcStartFromE173WhenPresent() {
        val iam = 0xFF2538
        val flkcAt = iam - 512
        val mem = HashMap<Int, Int>()
        mem.float(iam, 0.875f)
        listOf(2000f, 2800f, 3600f, 4400f, 5200f, 6000f).forEachIndexed { i, v -> mem.float(821940 + i * 4, v) }
        listOf(1.15f, 1.5f, 1.9f, 4.0f).forEachIndexed { i, v -> mem.float(821924 + i * 4, v) }
        mem.float(flkcAt + 18 * 8, -2.0f)
        mem.float(iam + 0x14 + 18 * 8, -9.0f) // the old guess must not be read
        val params = mapOf(
            "E31" to param("E31", iam, 4, "float", "x"),
            "E173" to param("E173", flkcAt, 4, "float", "x"),
        )
        val axes = LearnedValues.Axes(
            "X", 32, null, LearnedValues.Axis(821940, 6, "float", 1.0), LearnedValues.Axis(821924, 4, "float", 1.0),
        )
        val t = LearnedValues.read(SsmClient(FakeEcu(mem)), init, params, axes).flkc!!
        assertEquals(-2.0, t[3][3], 1e-6)
        assertEquals(1, t.flatten().count { it != 0.0 })
    }

    private fun table16(): Triple<Map<Int, Int>, Map<String, RrParam>, LearnedValues.Axes> {
        val iam = 0x2010
        val mem = HashMap<Int, Int>()
        mem[iam] = 16
        for (i in 0 until 8 * 8) mem[iam + 2 + i] = 128
        mem[iam + 2 + 9] = 125
        for (i in 0 until 7) { val v = ((i + 1) * 1000 / 0.1953125).toInt(); mem[0x3000 + i * 2] = v shr 8; mem[0x3001 + i * 2] = v and 0xFF }
        for (i in 0 until 7) { val v = ((i + 1) * 0.5 / 6.103515625e-05).toInt(); mem[0x4000 + i * 2] = v shr 8; mem[0x4001 + i * 2] = v and 0xFF }
        val params = mapOf("E1" to param("E1", iam, 1, "", "x"), "E12" to param("E12", 0x2100, 1, "", "(x*.3515625)-45"))
        val axes = LearnedValues.Axes("TEST16", 16, null,
            LearnedValues.Axis(0x3000, 7, "uint16", 0.1953125), LearnedValues.Axis(0x4000, 7, "uint16", 6.103515625e-05))
        return Triple(mem, params, axes)
    }

    @Test fun flkcReadFallsBackToSmallChunks() {
        val (mem, params, axes) = table16()
        for (limit in listOf(16, 4)) {
            val r = LearnedValues.read(SsmClient(FakeEcu(mem, limit)), init, params, axes)
            val t = assertNotNull(r.flkc).let { r.flkc!! }
            assertEquals("limit $limit", 8, t.size)
            assertEquals(-1.0546875, t[1][1], 1e-9)
            assertEquals(1.0, r.iam!!, 1e-9)
        }
    }

    /** A garbled frame on the K-line is one lost answer, as a silent one: the list is asked in parts, the axis is not lost. */
    @Test fun aCorruptFrameOnTheKLineCostsNoAxis() {
        val (mem, params, axes) = table16()
        val kline = CorruptFirst(FakeEcu(mem), many = 4)
        val r = LearnedValues.read(SsmClient(kline), init, params, axes)
        assertEquals(1, kline.corrupted)
        assertNotNull(r.rpmStarts)
        assertNotNull(r.flkc)

        // over CAN it is final
        val can = CorruptFirst(FakeEcu(mem, can = true), many = 4)
        val c = LearnedValues.read(SsmClient(can), init, params, axes)
        assertEquals(1, can.corrupted)
        assertNull(c.rpmStarts)
        assertNull(c.flkc)
    }

    /** One address that doesn't answer (a second bank, a parameter from a neighbouring ROM) costs that cell, not the whole reading. */
    @Test fun oneSilentAddressCostsOnlyThatValue() {
        val (mem, params, axes) = table16()
        val withAf = params + mapOf(
            "E13" to param("E13", 0x2200, 1, "", "x"), "E14" to param("E14", 0x2201, 1, "", "x"),
            "E15" to param("E15", 0x2202, 1, "", "x"), "E16" to param("E16", 0x2203, 1, "", "x"),
        )
        val m = HashMap(mem); for (k in 0 until 4) m[0x2200 + k] = 10 + k
        val r = LearnedValues.read(SsmClient(FakeEcu(m, silent = { it == 0x2201 })), init, withAf, axes)
        assertEquals(1.0, r.iam!!, 1e-9)
        assertEquals(listOf(10.0, null, 12.0, 13.0), r.afBanks[0])
        assertEquals(1, r.missed)
        assertEquals(-1.0546875, r.flkc!![1][1], 1e-9)
    }

    @Test fun learningUsesTheE1ConversionUnitsOnceAndRejectsInvalidCounts() {
        val (mem, params, axes) = table16()
        val e1 = params.getValue("E1")
        fun read(raw: Int, p: RrParam) = LearnedValues.read(
            SsmClient(FakeEcu(mem + (e1.addr to raw))), init, params + ("E1" to p), axes,
        ).iam
        assertEquals(0.0625, read(1, e1.copy(units = "raw ecu value"))!!, 1e-9)
        assertEquals(0.5, read(8, e1.copy(units = "multiplier", expr = RrExpr.parse("x/16")))!!, 1e-9)
        assertNull(read(255, e1))
    }

    @Test fun silentIamKeepsTheRest() {
        val (mem, params, axes) = table16()
        val iamAddr = params.getValue("E1").addr
        val withAf = params + mapOf(
            "E13" to param("E13", 0x2200, 1, "", "x"), "E14" to param("E14", 0x2201, 1, "", "x"),
            "E15" to param("E15", 0x2202, 1, "", "x"), "E16" to param("E16", 0x2203, 1, "", "x"),
        )
        val m = HashMap(mem); for (k in 0 until 4) m[0x2200 + k] = 10 + k
        val r = LearnedValues.read(SsmClient(FakeEcu(m, silent = { it == iamAddr })), init, withAf, axes)
        assertEquals(null, r.iam)
        assertEquals(listOf(10.0, 11.0, 12.0, 13.0), r.afBanks[0])
        assertEquals(1, r.missed)
    }

    @Test fun nothingAnswersIsStillSaid() {
        val (mem, params, axes) = table16()
        val e = runCatching { LearnedValues.read(SsmClient(FakeEcu(mem, silent = { true })), init, params, axes) }.exceptionOrNull()
        assertEquals("ЭБУ не ответил", e?.message)
    }

    @Test fun cancellationAfterAReadStopsFurtherLearningRequests() {
        val (mem, params, axes) = table16()
        val ecu = FakeEcu(mem)
        val error = runCatching {
            LearnedValues.read(SsmClient(ecu), init, params, axes, checkCancelled = {
                if (ecu.reads > 0) throw java.util.concurrent.CancellationException("test cancellation")
            })
        }.exceptionOrNull()
        assertEquals(true, error is java.util.concurrent.CancellationException)
        assertEquals(1, ecu.reads)
    }

    @Test fun cancellationDuringFlkcReadIsNotConvertedToPartialResult() {
        val (mem, params, axes) = table16()
        val ecu = FakeEcu(mem)
        val error = runCatching {
            LearnedValues.read(SsmClient(ecu), init, params, axes, checkCancelled = {
                if (ecu.reads >= 4) throw java.util.concurrent.CancellationException("FLKC cancellation")
            })
        }.exceptionOrNull()
        assertEquals(true, error is java.util.concurrent.CancellationException)
        assertEquals(4, ecu.reads)
    }

    @Test fun axisTransportFailureKeepsIamAndStopsFurtherEcuRequests() {
        val (mem, params, axes) = table16()
        val transport = FailingTransport(FakeEcu(mem), failAddress = 0x3000)
        val result = LearnedValues.read(SsmClient(transport), init, params, axes)

        assertEquals(1.0, result.iam!!, 1e-9)
        assertNull(result.rpmStarts)
        assertNull(result.loadStarts)
        assertNull(result.flkc)
        assertTrue(result.axesError!!.contains("Связь с адаптером"))
        assertTrue(result.transportError!!.contains("Связь с адаптером"))
        assertEquals(2, transport.calls) // IAM succeeded; RPM failed; load and FLKC are not sent.

        val restored = LearnedValues.Result.fromJson(result.toJson())
        assertEquals(result.transportError, restored.transportError)
    }

    @Test fun afTransportFailureKeepsIamAndDoesNotContinueWithAxes() {
        val (mem, params, axes) = table16()
        val withAf = params + mapOf(
            "E13" to param("E13", 0x2200, 1, "", "x"), "E14" to param("E14", 0x2201, 1, "", "x"),
            "E15" to param("E15", 0x2202, 1, "", "x"), "E16" to param("E16", 0x2203, 1, "", "x"),
        )
        val transport = FailingTransport(FakeEcu(mem), failAddress = 0x2200)
        val result = LearnedValues.read(SsmClient(transport), init, withAf, axes)

        assertEquals(1.0, result.iam!!, 1e-9)
        assertEquals(listOf(listOf(null, null, null, null)), result.afBanks)
        assertEquals(1, result.missed)
        assertTrue(result.transportError!!.contains("Связь с адаптером"))
        assertEquals(2, transport.calls) // IAM then first A/F group; no retry or later axis reads.
    }

    @Test fun transportFailureBeforeAnyLearningValueRemainsAFailure() {
        val (mem, params, axes) = table16()
        val transport = FailingTransport(FakeEcu(mem), failAddress = 0x2010)
        val error = runCatching { LearnedValues.read(SsmClient(transport), init, params, axes) }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(1, transport.calls)
    }

    @Test fun explicitCanRefusalIsNotRetriedAsARequestSizeMiss() {
        val mem = table16().first
        val ecu = FakeEcu(mem, can = true, refused = { it == 0x3000 })
        assertNull(SsmClient(ecu).read(intArrayOf(0x3000)))
        assertEquals(1, ecu.reads)
        assertEquals(0x12, ecu.lastNrc)
    }

    @Test fun learningMarksAnExplicitCanNrc12ForOwnerMediatedRecovery() {
        val (mem, params, axes) = table16()
        val ecu = FakeEcu(mem, can = true, refused = { it in 0x3000..0x300C })
        val result = LearnedValues.read(SsmClient(ecu), init, params, axes)
        assertEquals(true, result.canRefused)
        assertEquals(1.0, result.iam!!, 1e-9)
        assertNull(result.rpmStarts)
        assertNull(result.flkc)
    }

    /** Over CAN the K-line detour is asked for only when something the reading needs was refused. */
    @Test fun aRefusalOfOnlyTheSpareValuesIsNoReasonForTheKlineDetour() {
        val (mem, params, axes) = table16()
        // the second A/F bank, when the first one is there too
        val secondBank = mapOf("E62" to 0x2300, "E63" to 0x2301, "E64" to 0x2302, "E65" to 0x2303)
        val firstBank = mapOf("E13" to 0x2200, "E14" to 0x2201, "E15" to 0x2202, "E16" to 0x2203)
        val m = HashMap(mem); for ((id, a) in secondBank + firstBank) m[a] = 20
        val secondOnly = FakeEcu(m, can = true, refused = { it in 0x2300..0x2303 })
        val r = LearnedValues.read(SsmClient(secondOnly), init, params + firstBank.mapValues { (id, a) -> param(id, a, 1, "", "x") } +
            secondBank.mapValues { (id, a) -> param(id, a, 1, "", "x") }, axes)
        assertEquals(listOf(20.0, 20.0, 20.0, 20.0), r.afBanks[0])
        assertEquals(listOf(null, null, null, null), r.afBanks[1])
        assertNotNull(r.flkc)
        assertEquals(false, r.canRefused)

        // the first bank refused: that is a reason
        val firstRefused = FakeEcu(m, can = true, refused = { it in 0x2200..0x2203 })
        val f = LearnedValues.read(SsmClient(firstRefused), init, params + firstBank.mapValues { (id, a) -> param(id, a, 1, "", "x") }, axes)
        assertEquals(true, f.canRefused)
    }

    /** The table read at a guessed address (0x14 after a 32-bit IAM, no E173) is no reason either; at its own it is. */
    @Test fun aRefusalOfTheGuessedTableIsNoReasonForTheKlineDetour() {
        val iam = 0xFF2538
        val mem = HashMap<Int, Int>()
        mem.float(iam, 0.875f)
        listOf(2000f, 2800f, 3600f).forEachIndexed { i, v -> mem.float(821940 + i * 4, v) }
        listOf(1.15f, 1.9f, 4.0f).forEachIndexed { i, v -> mem.float(821924 + i * 4, v) }
        val base = param("E31", iam, 4, "float", "x")
        val axes = LearnedValues.Axes("X", 32, null, LearnedValues.Axis(821940, 3, "float", 1.0), LearnedValues.Axis(821924, 3, "float", 1.0))
        val guessed = FakeEcu(mem, can = true, refused = { it > iam + 4 })
        val g = LearnedValues.read(SsmClient(guessed), init, mapOf("E31" to base), axes)
        assertNull(g.flkc)
        assertEquals(false, g.canRefused)

        val own = FakeEcu(mem, can = true, refused = { it > iam + 4 })
        val o = LearnedValues.read(SsmClient(own), init, mapOf("E31" to base, "E173" to param("E173", iam + 512, 4, "float", "x")), axes)
        assertNull(o.flkc)
        assertEquals(true, o.canRefused)
    }

    @Test fun allLearningScalarsRefusedWithCanNrc12StillReturnRecoveryHint() {
        val (mem, params, axes) = table16()
        val iam = params.getValue("E1").addr
        val ecu = FakeEcu(mem, can = true, refused = { it == iam })
        val result = LearnedValues.read(SsmClient(ecu), init, params, axes)
        assertEquals(true, result.canRefused)
        assertNull(result.iam)
        assertNotNull(result.flkc)
    }

    @Test fun klineRecoveryFillsMissingValuesWithoutReplacingTheOriginalSnapshot() {
        val can = LearnedValues.Result(
            romId = "RECOVERY", cal = null, timeMs = 10L, iam = null,
            afStarts = listOf(0.0, 5.0), afBanks = listOf(listOf(1.0, null)),
            rpmStarts = listOf(0.0, 1000.0), loadStarts = listOf(0.0, 0.5), flkc = null,
            flkcError = "CAN refused", missed = 2, canRefused = true,
        )
        val kline = LearnedValues.Result(
            romId = "RECOVERY", cal = "CAL", timeMs = 20L, iam = 0.8,
            afStarts = listOf(0.0, 5.0), afBanks = listOf(listOf(2.0, 3.0)),
            rpmStarts = listOf(0.0, 1000.0), loadStarts = listOf(0.0, 0.5), flkc = listOf(listOf(-0.35)),
        )
        val merged = LearnedValues.mergeRecovery(can, kline)
        assertEquals(10L, merged.timeMs)
        assertEquals(0.8, merged.iam!!, 1e-9)
        assertEquals(listOf(1.0, 3.0), merged.afBanks.single())
        assertEquals(listOf(listOf(-0.35)), merged.flkc)
        assertEquals(0, merged.missed)
        assertEquals(false, merged.canRefused)
    }

    @Test fun klineRecoveryDoesNotMixIncompatibleAfAxes() {
        val can = LearnedValues.Result(
            romId = "SHAPE", cal = null, timeMs = 1L, iam = 0.9,
            afStarts = listOf(0.0, 5.0), afBanks = listOf(listOf(1.0, null)),
            rpmStarts = null, loadStarts = null, flkc = null,
        )
        val kline = LearnedValues.Result(
            romId = "SHAPE", cal = "CAL", timeMs = 2L, iam = 0.8,
            afStarts = listOf(0.0, 5.0, 10.0), afBanks = listOf(listOf(2.0, 3.0, 4.0)),
            rpmStarts = listOf(0.0, 1000.0), loadStarts = listOf(0.0, 0.5), flkc = listOf(listOf(-0.35)),
        )
        val merged = LearnedValues.mergeRecovery(can, kline)
        assertEquals(listOf(0.0, 5.0), merged.afStarts)
        assertEquals(listOf(1.0, null), merged.afBanks.single())
        assertEquals(0.9, merged.iam!!, 1e-9)
        assertEquals(listOf(listOf(-0.35)), merged.flkc)
    }

    @Test fun flkcFailureKeepsIamAndAf() {
        val (mem, params, axes) = table16()
        val withAf = params + mapOf(
            "E13" to param("E13", 0x2200, 1, "", "x"), "E14" to param("E14", 0x2201, 1, "", "x"),
            "E15" to param("E15", 0x2202, 1, "", "x"), "E16" to param("E16", 0x2203, 1, "", "x"),
        )
        val m = HashMap(mem); for (k in 0 until 4) m[0x2200 + k] = 10 + k
        val ecu = FakeEcu(m, silent = { it in 0x2012..0x2051 }) // the table's cells never answer
        val r = LearnedValues.read(SsmClient(ecu), init, withAf, axes)
        assertEquals(1.0, r.iam!!, 1e-9)
        assertEquals(listOf(10.0, 11.0, 12.0, 13.0), r.afBanks[0])
        assertEquals(null, r.flkc)
        assertEquals(true, r.flkcError!!.contains("FLKC"))
    }

    @Test fun flkc32bitReadFallsBackToSmallChunks() {
        val iam = 0xFF2538
        val mem = HashMap<Int, Int>()
        mem.float(iam, 0.875f)
        listOf(2000f, 2800f, 3600f, 4400f, 5200f, 6000f).forEachIndexed { i, v -> mem.float(821940 + i * 4, v) }
        listOf(1.15f, 1.5f, 1.9f, 4.0f).forEachIndexed { i, v -> mem.float(821924 + i * 4, v) }
        mem.float(iam + 0x14 + 18 * 8, -1.05f)
        val params = mapOf("E31" to param("E31", iam, 4, "float", "x"))
        val axes = LearnedValues.Axes("X", 32, null, LearnedValues.Axis(821940, 6, "float", 1.0), LearnedValues.Axis(821924, 4, "float", 1.0))
        for (limit in listOf(16, 4)) {
            val t = LearnedValues.read(SsmClient(FakeEcu(mem, limit)), init, params, axes).flkc!!
            assertEquals("limit $limit", -1.05, t[3][3], 1e-6)
            assertEquals(1, t.flatten().count { it != 0.0 })
        }
    }

    @Test fun fallbackSkipsStepsThatRepeatTheSameRequest() {
        val (mem, params, axes) = table16()
        var hits = 0
        // one address per frame (an ELM327): the smaller steps would send the very same request again
        val one = FakeEcu(mem, silent = { (it in 0x2012..0x2051).also { dead -> if (dead) hits++ } }, maxReadAddrs = 1)
        assertEquals(null, LearnedValues.read(SsmClient(one), init, params, axes).flkc)
        assertEquals(1, hits)
    }

    @Test fun readStopsAfterItsDeadline() {
        val (mem, params, axes) = table16()
        var now = 0L
        val ecu = FakeEcu(mem, limit = 4, maxReadAddrs = 4, tick = { now += 3000 })
        val r = LearnedValues.read(SsmClient(ecu), init, params, axes) { now }
        assertEquals(1.0, r.iam!!, 1e-9)
        assertEquals(null, r.flkc)
        assertEquals(true, r.flkcError!!.contains("FLKC"))
        assertEquals(true, ecu.reads <= 6) // IAM and the first axis, then nothing more
    }

    @Test fun timeoutMidTableIsReportedAsTimeoutNotAsSilence() {
        val (mem, params, axes) = table16()
        var now = 0L
        val ecu = FakeEcu(mem, limit = 4, tick = { now += 500 }) // the axes fit, the table runs out of time in its small chunks
        val r = LearnedValues.read(SsmClient(ecu), init, params, axes) { now }
        assertEquals(null, r.flkc)
        assertEquals(true, r.flkcError!!.contains("времени"))
        assertEquals(false, r.flkcError!!.contains("не ответил"))
    }

    /** The 2007 Legacy (ROM 52421A4007, cal E2TB102L): what its firmware has where the definition puts the axes and the logger IAM. */
    private fun legacy2007(): Triple<Map<Int, Int>, Map<String, RrParam>, LearnedValues.Axes> {
        val iam = 0xFF2BFC
        val mem = HashMap<Int, Int>()
        mem.float(iam, 1.0f)
        val trims = listOf(0xFF2B64, 0xFF2B6C, 0xFF2B74, 0xFF2B7C)
        listOf(-3.25f, -1.5f, 0.75f, 2.0f).forEachIndexed { i, v -> mem.float(trims[i], v / 100f) }
        listOf(4.5f, 10f, 22f, 60f, -40f, -30f, 0f, 0f).forEachIndexed { i, v -> mem.float(0x0C6818 + i * 4, v) }
        listOf(1300f, 1800f, 2400f, 2800f, 3200f, 3600f, 4400f, -7f).forEachIndexed { i, v -> mem.float(0x0CB5A4 + i * 4, v) }
        listOf(0.68f, 0.85f, 1f, 1.2f, 1.5f, 1.7f, 1.9f, 1300f).forEachIndexed { i, v -> mem.float(0x0CB588 + i * 4, v) }
        mem.float(iam + 0x14 + 9 * 8, -0.35f)
        mem.float(iam + 0x14 + 9 * 8 + 4, 0.35f) // the check copy must not be taken for the next cell
        val params = mapOf("E31" to param("E31", iam, 4, "float", "x")) +
            trims.indices.associate { "E4${it + 4}" to param("E4${it + 4}", trims[it], 4, "float", "x*100") }
        val axes = LearnedValues.Axes(
            "E2TB102L", 32,
            LearnedValues.Axis(0x0C6818, 8, "float", 1.0, auto = true), LearnedValues.Axis(0x0CB5A4, 8, "float", 1.0, auto = true),
            LearnedValues.Axis(0x0CB588, 8, "float", 1.0, auto = true),
        )
        return Triple(mem, params, axes)
    }

    /** That car's axes sit in the calibration, which the unit refuses address by address while its RAM (IAM, the trims,
     *  the FLKC table) answers: the axes come as blocks, the rest as before. */
    @Test fun axesRefusedAddressByAddressAreReadAsABlock() {
        val (mem, params, axes) = legacy2007()
        val trims = listOf(-3.25, -1.5, 0.75, 2.0)
        for (max in listOf(1, 64)) { // one address per request (an ELM327), and a cable that takes the whole list
            val ecu = FakeEcu(mem, silent = { it < 0x100000 }, maxReadAddrs = max, blocks = true)
            val r = LearnedValues.read(SsmClient(ecu), init, params, axes)
            assertEquals("max $max", 1.0, r.iam!!, 1e-6)
            r.afBanks[0].forEachIndexed { i, v -> assertEquals("max $max", trims[i], v!!, 1e-4) }
            assertEquals(listOf(0.0, 4.5, 10.0, 22.0, 60.0), r.afStarts!!.map { Math.round(it * 100) / 100.0 })
            assertEquals(listOf(0.0, 1300.0, 1800.0, 2400.0, 2800.0, 3200.0, 3600.0, 4400.0), r.rpmStarts)
            assertEquals(listOf(0.0, 0.68, 0.85, 1.0, 1.2, 1.5, 1.7, 1.9), r.loadStarts!!.map { Math.round(it * 100) / 100.0 })
            val t = assertNotNull(r.flkc).let { r.flkc!! }
            assertEquals(8, t.size)
            assertEquals(8, t[0].size)
            assertEquals("max $max", -0.35, t[1][1], 1e-6)
            assertEquals(3, ecu.blockReads) // one per axis
        }
    }

    /** The table is refused address by address as well: its blocks bring the cells and leave the check copy after each out. */
    @Test fun tableRefusedAddressByAddressIsReadAsABlock() {
        val (mem, params, axes) = legacy2007()
        val from = 0xFF2BFC + 0x14
        val ecu = FakeEcu(mem, silent = { it < 0x100000 || it in from until from + 512 }, maxReadAddrs = 1, blocks = true)
        val t = LearnedValues.read(SsmClient(ecu), init, params, axes).flkc!!
        assertEquals(-0.35, t[1][1], 1e-6)
        assertEquals(1, t.flatten().count { it != 0.0 })
        assertEquals(3 + 512 / 32, ecu.blockReads) // three axes, sixteen of the table
    }

    /** What A8 gives is not asked for again: the usual reading sends no block request at all. */
    @Test fun nothingIsReadAsABlockWhileA8Answers() {
        val (mem, params, axes) = table16()
        for (max in listOf(1, 4, 64)) {
            val ecu = FakeEcu(mem, maxReadAddrs = max, blocks = true)
            assertNotNull(LearnedValues.read(SsmClient(ecu), init, params, axes).flkc)
            assertEquals("max $max", 0, ecu.blockAsks)
        }
    }

    /** The unit gives no blocks either: one ask per list, and what was read before stays. */
    @Test fun aListRefusedAsABlockIsAskedOnce() {
        val (mem, params, axes) = table16()
        val ecu = FakeEcu(mem, silent = { it in 0x3000..0x400E }, maxReadAddrs = 1) // both axes dead, no A0
        val r = LearnedValues.read(SsmClient(ecu), init, params, axes)
        assertEquals(1.0, r.iam!!, 1e-9)
        assertEquals(null, r.rpmStarts)
        assertEquals(null, r.loadStarts)
        assertEquals(null, r.flkc)
        assertEquals(2, ecu.blockAsks)
        assertEquals(true, r.axesError!!.contains("FLKC")) // said so: not «no grid in the definitions»
        assertEquals(null, r.flkcError)
    }

    /** The attempts at the addresses took the time there was: no block is asked for past it. */
    @Test fun noBlockIsAskedForPastTheDeadline() {
        val (mem, params, axes) = table16()
        var now = 0L
        val ecu = FakeEcu(mem, silent = { it in 0x3000..0x400E }, maxReadAddrs = 1, blocks = true, tick = { now += 5000 })
        val r = LearnedValues.read(SsmClient(ecu), init, params, axes) { now }
        assertEquals(1.0, r.iam!!, 1e-9)
        assertEquals(null, r.rpmStarts)
        assertEquals(0, ecu.blockAsks)
        assertEquals(true, r.flkcError!!.contains("времени"))
        assertEquals(null, r.axesError) // out of time is said, not «not given»
    }

    /** Other memory where the table was guessed to lie (a denormal, not a number, 123.456): not shown as learned corrections. */
    @Test fun otherMemoryIsNotShownAsTheTable() {
        val (mem, params, axes) = legacy2007()
        val m = HashMap(mem)
        val from = 0xFF2BFC + 0x14
        listOf(1, 0x7FC00000, 0x42F6E979).forEachIndexed { i, bits ->
            for (k in 0 until 4) m[from + i * 8 + k] = (bits shr (24 - 8 * k)) and 0xFF
        }
        val r = LearnedValues.read(SsmClient(FakeEcu(m)), init, params, axes)
        assertEquals(1.0, r.iam!!, 1e-6)
        assertEquals(4, r.afBanks[0].size)
        assertEquals(null, r.flkc)
        assertEquals(true, r.flkcError!!.contains("FLKC"))
        assertEquals(true, r.flkcError!!.contains("подтверждён"))
        assertEquals(null, r.axesError)
    }

    /** Corrections as large as they get are a table: shown. */
    @Test fun largeCorrectionsAreStillTheTable() {
        val (mem, params, axes) = legacy2007()
        val m = HashMap(mem)
        val from = 0xFF2BFC + 0x14
        listOf(-4.05f, 1.05f, -0.35f).forEachIndexed { i, v -> m.float(from + (i + 1) * 8, v) }
        val r = LearnedValues.read(SsmClient(FakeEcu(m)), init, params, axes)
        assertEquals(null, r.flkcError)
        assertEquals(4, r.flkc!!.flatten().count { it != 0.0 })
    }

    /** The bytes come but don't rise like an axis (a definition without its length): said so too, the other axis stays. */
    @Test fun axesThatDoNotRiseAreSaidSo() {
        val (mem, params, axes) = legacy2007()
        val m = HashMap(mem)
        for (a in 0x0CB5A4 until 0x0CB5A4 + 32) m.remove(a)
        val r = LearnedValues.read(SsmClient(FakeEcu(m)), init, params, axes)
        assertEquals(listOf(0.0, 0.68, 0.85, 1.0, 1.2, 1.5, 1.7, 1.9), r.loadStarts!!.map { Math.round(it * 100) / 100.0 })
        assertEquals(null, r.rpmStarts)
        assertEquals(true, r.axesError!!.contains("похожи"))
        assertEquals(null, r.flkc)
        assertEquals(null, r.flkcError)
    }

    /** The result stays in the exchange log, out of the polling's way: what came and what didn't, for the developer's report. */
    @Test fun theResultStaysInTheExchangeLog() {
        val (mem, params, axes) = legacy2007()
        SsmTrace.clear()
        LearnedValues.read(SsmClient(FakeEcu(mem, silent = { it < 0x100000 }, maxReadAddrs = 1)), init, params, axes)
        val refused = SsmTrace.lines().lines().first { it.contains("learning: done") }
        assertEquals(true, refused.contains("IAM 1.00, A/F 1 bank(s), af none, rpm none, load none, FLKC none: axes not given"))
        SsmTrace.clear()
        LearnedValues.read(SsmClient(FakeEcu(mem, silent = { it < 0x100000 }, maxReadAddrs = 1, blocks = true)), init, params, axes)
        val whole = SsmTrace.lines().lines().first { it.contains("learning: done") }
        assertEquals(true, whole.contains("rpm 1300.00-4400.00 (7), load 0.68-1.90 (7), FLKC 8 wide, 8 rows, min -0.35"))
    }

    /**
     * The 2007 Legacy over an ELM327 (its car, 2026-12-12): the CAN fallback uses the four A/F limits from its stock image because its axes
     * cannot be read over CAN. By K-line the same unit supplies those same four limits from its axes block.
     */
    @Test fun axesOfARomThatGivesNoCalibrationAreItsStockRoms() {
        val (mem, params, axes) = legacy2007()
        val car = EcuInit("A21002", "52421A4007", ByteArray(0))
        val ecu = FakeEcu(mem, maxReadAddrs = 1, can = true)
        val r = LearnedValues.read(SsmClient(ecu), car, params, axes)
        assertEquals("E2TB102L", r.cal)
        assertEquals(listOf(0.0, 4.5, 10.0, 22.0, 60.0), r.afStarts)
        assertEquals(listOf(0.0, 1300.0, 1800.0, 2400.0, 2800.0, 3200.0, 3600.0, 4400.0), r.rpmStarts)
        assertEquals(listOf(0.0, 0.68, 0.85, 1.0, 1.2, 1.5, 1.7, 1.9), r.loadStarts!!.map { Math.round(it * 100) / 100.0 })
        assertEquals(1.0, r.iam!!, 1e-6)
        assertEquals(null, r.axesError)
        assertEquals(null, r.flkcError)
        val t = r.flkc!!
        assertEquals(8, t.size)
        assertEquals(8, t[0].size)
        assertEquals(-0.35, t[1][1], 1e-6)
        assertEquals(0, ecu.blockAsks)
        // by K-line the axes are the unit's own
        val k = LearnedValues.read(SsmClient(FakeEcu(mem, maxReadAddrs = 1)), car, params, axes)
        assertEquals(listOf(0.0, 4.5, 10.0, 22.0, 60.0), k.afStarts!!.map { Math.round(it * 100) / 100.0 })
        assertEquals(-0.35, k.flkc!![1][1], 1e-6)
    }

    @Test fun requiredAxisCanRefusalIsNotHiddenByOptionalSecondBankRefusal() {
        val (mem, baseParams, axes) = legacy2007()
        val params = baseParams + (0 until 4).associate { i ->
            "E${62 + i}" to param("E${62 + i}", 0x2200 + i, 1, "", "x")
        }
        val ecu = FakeEcu(
            mem,
            can = true,
            refused = { it == 0x2200 || it == axes.rpm!!.addr },
        )

        val result = LearnedValues.read(SsmClient(ecu), init, params, axes)

        assertTrue("the required RPM-axis NRC 0x12 must request the owning session's K-line recovery", result.canRefused)
        assertEquals(2, result.afBanks.size)
        assertNull(result.afBanks[1][0]) // the optional E62 bank remains a partial value, not a recovery trigger
    }

    /**
     * The other car (a tuned ROM 6202154007, E2SB001K; its car, 2026-12-13): over CAN 7F A8 12 to the learning RAM, IAM comes from the
     * gauge's address. The axes are the ones its car gave by K-line (rpm to 6400), not asked for, and the table is read in the RAM at
     * IAM + 0x14, where its image has it.
     */
    @Test fun axesOfTheOtherCarOverCanAreTheOnesItsCarGave() {
        val iam = 0xFF2518
        val mem = HashMap<Int, Int>()
        mem.float(iam, 0.5f)
        mem.float(iam + 0x14 + 9 * 8, -0.35f)
        val trims = listOf(0xFF2498, 0xFF24A0, 0xFF24A8, 0xFF24B0)
        val params = mapOf("P90" to param("P90", iam, 4, "float", "x"), "E31" to param("E31", iam, 4, "float", "x")) +
            trims.indices.associate { "E4${it + 4}" to param("E4${it + 4}", trims[it], 4, "float", "x*100") }
        val ecu = FakeEcu(mem, silent = { trims.contains(it) }, maxReadAddrs = 1, can = true)
        val r = LearnedValues.read(SsmClient(ecu), EcuInit("A21002", "6202154007", ByteArray(0)), params, null)
        assertEquals(0.5, r.iam!!, 1e-6)
        assertEquals(listOf(0.0, 4.5, 10.0, 22.0), r.afStarts)
        assertEquals(listOf(0.0, 1300.0, 1800.0, 2400.0, 2800.0, 3200.0, 3600.0, 6400.0), r.rpmStarts)
        assertEquals(listOf(0.0, 0.68, 0.85, 1.0, 1.2, 1.5, 1.7, 1.9), r.loadStarts!!.map { Math.round(it * 100) / 100.0 })
        assertEquals(null, r.axesError)
        assertEquals(null, r.flkcError)
        assertEquals(-0.35, r.flkc!![1][1], 1e-6)
    }

    /** What the adapter said to the last try stays in the log: a report keeps seconds of polling only. */
    @Test fun theLastFramesStayWithARefusedBlock() {
        val (mem, params, axes) = legacy2007()
        SsmTrace.clear()
        SsmTrace.log(">> A0000C68181F")
        SsmTrace.log("<< NO DATA")
        LearnedValues.read(SsmClient(FakeEcu(mem, silent = { it in 0x0C6818..0x0C6837 }, maxReadAddrs = 1)), init, params, axes)
        val line = SsmTrace.lines().lines().first { it.contains("learning: last frames:") }
        assertEquals(true, line.contains(">> A0000C68181F | << NO DATA"))
        SsmTrace.clear()
    }

    @Test fun savedResultKeepsPartialReadDiagnosticsAndOldSnapshotsStillLoad() {
        val result = LearnedValues.Result(
            romId = "5242164007", cal = "E2TB102L", timeMs = 1234L, iam = 0.75,
            afStarts = listOf(0.0, 4.5, 10.0), afBanks = listOf(listOf(0.1, null)),
            rpmStarts = null, loadStarts = null, flkc = null,
            flkcError = "FLKC не ответил", missed = 3, axesError = "Оси не прочитаны",
        )
        val restored = LearnedValues.Result.fromJson(JSONObject(result.toJson().toString()))
        assertEquals(result.romId, restored.romId)
        assertEquals(result.flkcError, restored.flkcError)
        assertEquals(result.axesError, restored.axesError)
        assertEquals(3, restored.missed)

        // Snapshots written before the diagnostic fields existed remain readable.
        val old = LearnedValues.Result.fromJson(JSONObject("""{"rom":"OLDROM","cal":"","t":1,"af":[]}"""))
        assertEquals("OLDROM", old.romId)
        assertNull(old.flkcError)
        assertNull(old.axesError)
        assertEquals(0, old.missed)
    }

    @Test fun resultJsonNeverSerializesNaNOrInfinity() {
        val result = LearnedValues.Result(
            romId = "FINITE-CHECK", cal = null, timeMs = 1L, iam = Double.NaN,
            afStarts = listOf(0.0, Double.POSITIVE_INFINITY),
            afBanks = listOf(listOf(0.1, Double.NEGATIVE_INFINITY)),
            rpmStarts = listOf(0.0, 1000.0), loadStarts = listOf(0.0, 0.5),
            flkc = listOf(listOf(Double.NaN, 0.0)),
        )
        val json = result.toJson().toString()
        assertFalse(json.contains("NaN"))
        assertFalse(json.contains("Infinity"))
        val restored = LearnedValues.Result.fromJson(JSONObject(json))
        assertNull(restored.iam)
        assertNull(restored.afStarts)
        assertEquals(0.1, restored.afBanks[0][0]!!, 0.0001)
        assertNull(restored.afBanks[0][1])
        assertNull(restored.flkc)
    }

    @Test fun readerTreatsMalformedNonFiniteJsonNumbersAsMissingValues() {
        val malformed = JSONObject()
            .put("rom", "NONFINITE-LEGACY")
            .put("cal", "")
            .put("t", 1L)
            .put("iam", "NaN")
            .put("afStarts", org.json.JSONArray().put(0.0).put("Infinity"))
            .put("af", org.json.JSONArray().put(org.json.JSONArray().put(0.1).put("-Infinity")))
            .put("rpm", org.json.JSONArray().put(0.0).put("NaN"))
            .put("load", org.json.JSONArray().put(0.0).put(0.5))
            .put("flkc", org.json.JSONArray().put(org.json.JSONArray().put("NaN")))
        val restored = LearnedValues.Result.fromJson(malformed)
        assertNull(restored.iam)
        assertNull(restored.afStarts)
        assertNull(restored.rpmStarts)
        assertEquals(listOf(0.0, 0.5), restored.loadStarts)
        assertNull(restored.afBanks[0][1])
        assertNull(restored.flkc)
    }
}

package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.RrExpr
import com.o2z.subidash.light.ssm.RrParam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.File

class ForesterSfMafTest {
    private val sf = "1904400505"
    private val addresses = intArrayOf(0x0E, 0x0F, 0x13, 0x14)
    // 741 rpm, MAF word 833 from CarPulse beta40's 22611AG380 example.
    private val idle = byteArrayOf(0x0B, 0x95.toByte(), 0x03, 0x41)

    @Test fun onlyTheExactInitRomChangesTheSsmWord() {
        fun read(rom: String?, raw: ByteArray = idle) =
            EcuParams.decode(addresses, raw, 0L, elapsedNow = 0L, romId = rom)

        val car = read(sf)
        assertEquals(3.178f, car.mafGs!!, 0.001f)
        assertEquals(0.257f, car.loadGRev!!, 0.001f)
        assertEquals(155.26f, read(sf, byteArrayOf(0x4B, 0, 0x9E.toByte(), 0xFC.toByte())).mafGs!!, 0.01f)
        assertNull(read(sf, idle.copyOf(3)).mafGs)
        for (other in listOf("1904400506", "19044005", "6202154007", null)) {
            assertEquals(8.33f, read(other).mafGs!!, 0.001f)
        }
    }

    @Test fun loggerAndLoadUseTheSameScaleWithoutChangingTheBaseOrAnOverride() {
        val base = RomRaider.parseBase(File("src/main/assets/romraider_ssm.json").readText()).first
            .filter { it.id in setOf("P8", "P12", "P200") }
        fun available(rom: String, defs: List<RrParam> = base) = RomRaider.availableBaseFrom(
            EcuInit("A00000", rom, byteArrayOf(-1, -1)), false, "stock", defs, emptyMap(), emptySet(),
        )
        val all = available(sf)
        val values = RomRaider.decode(all, addresses, idle, all)
        assertEquals(3.178, values.getValue("P12"), 0.001)
        assertEquals(0.257, values.getValue("P200"), 0.001)
        val grams = all.single { it.id == "P12" }.conversions.getValue("g/s")
        assertEquals(250.0, grams.eval(65535.0) { _, _ -> null }!!, 1e-6)

        val legacy = available("6202154007")
        assertEquals(8.33, RomRaider.decode(legacy, addresses, idle, legacy).getValue("P12"), 1e-6)
        val formula = checkNotNull(RrExpr.parse("x*250/65535"))
        val own = base.single { it.id == "P12" }.copy(expr = formula, conversions = mapOf("g/s" to formula))
        assertSame(own, available(sf, RomRaider.resolveForRom(base, listOf(own))).single { it.id == "P12" })
    }
}

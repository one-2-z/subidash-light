package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.RrParam
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Replays individual raw bytes recorded in the 2026-12-21 ActiveOBD HCI capture through SubiDash decoders.
 * The source profile is CapturedSsmProfile6202154007.java in the separate REA evidence workspace.
 * These tests establish decoder behavior for those bytes; they do not prove ActiveOBD executes its descriptor
 * formula fields, assign the 7E1 endpoint, or transfer the 6202154007 capture to another ROM.
 */
class CapturedSsmDecoderComparisonTest {
    private val base by lazy { RomRaider.parseBase(File("src/main/assets/romraider_ssm.json").readText()) }

    private fun rr(id: String, raw: Int): Double {
        val p = base.first.single { it.id == id }
        require(p.kind == RrParam.Kind.STD && p.len == 1 && p.bit < 0) { "$id is not a single-byte standard parameter" }
        return RomRaider.decode(listOf(p), intArrayOf(p.addr), byteArrayOf(raw.toByte()), base.first).getValue(id)
    }

    @Test fun sharedStandardDecodersMatchTheCapturedSingleByteSamples() {
        val addresses = intArrayOf(
            EcuParams.COOLANT,
            EcuParams.AF_LEARN,
            EcuParams.TIMING,
            EcuParams.INTAKE,
            EcuParams.PEDAL,
            EcuParams.ALT_DUTY,
        )
        val snapshot = EcuParams.decode(
            addresses,
            byteArrayOf(0x57, 0x92.toByte(), 0x9B.toByte(), 0x3B, 0x00, 0x00),
            now = 1L,
        )

        assertEquals(47, snapshot.coolantC)
        assertEquals(14.0625f, snapshot.afLearnPct!!, 0.0001f)
        assertEquals(13.5f, snapshot.timingDeg!!, 0.0001f)
        assertEquals(19, snapshot.intakeC)
        assertEquals(0f, snapshot.pedalPct!!, 0f)
        assertEquals(0f, snapshot.altDutyPct!!, 0f)

        // RomRaider's bundled standard definitions independently decode the same captured bytes.
        assertEquals(snapshot.coolantC!!.toDouble(), rr("P2", 0x57), 0.0)
        assertEquals(snapshot.afLearnPct!!.toDouble(), rr("P4", 0x92), 0.0001)
        assertEquals(snapshot.timingDeg!!.toDouble(), rr("P10", 0x9B), 0.0001)
        assertEquals(snapshot.intakeC!!.toDouble(), rr("P11", 0x3B), 0.0)
        assertEquals(snapshot.pedalPct!!.toDouble(), rr("P30", 0x00), 0.0001)
        assertEquals(snapshot.altDutyPct!!.toDouble(), rr("P46", 0x00), 0.0)
    }

    @Test fun capturedRangeEndpointsDecodeThroughRomRaiderStandardDefinitions() {
        // The raw values are the observed minima/maxima in the capture, not generated test vectors.
        assertEquals(64.0, rr("P2", 0x68), 0.0)       // 7E0 / 000008: 57..68
        assertEquals(21.5, rr("P10", 0xAB), 0.0)     // 7E0 / 000011: 9B..AB
        assertEquals(42.0, rr("P122", 0x52), 0.0)    // 7E0 / 000113: 52..62
        assertEquals(58.0, rr("P122", 0x62), 0.0)
    }

    @Test fun capturedCollisionCandidatesRemainDistinctAndUnresolved() {
        // 7E0 / 0000D0: both candidates share the address, but only P89's conversion matches the
        // descriptor-derived arithmetic. This test deliberately does not select either candidate.
        assertEquals(-50.0, rr("P65", 0x40), 0.0)
        assertEquals(0.0, rr("P89", 0x40), 0.0)
        assertEquals(0.3125, rr("P89", 0x44), 0.000001)

        // 7E0 / 0000F9: both definitions decode the byte to 1.0 but carry different meanings/units.
        assertEquals(1.0, rr("P90", 0x10), 0.0)
        assertEquals(1.0, rr("P153", 0x10), 0.0)
    }

    @Test fun remainingSingleByteCaptureMatchesDecodeWithoutEndpointPromotion() {
        assertEquals(0.0, rr("P82", 0x00), 0.0)       // 7E0 / 00010A
        assertEquals(1.0, rr("P127", 0x01), 0.0)     // 7E0 / 00011E
        assertEquals(0.0, rr("P91", 0x80), 0.0)      // 7E0 / 000199

        // 7E1 / 00001C is a captured direct address match, but its endpoint role remains UNKNOWN.
        assertEquals(13.92, rr("P17", 0xAE), 0.000001)
        val battery = EcuParams.decode(intArrayOf(EcuParams.BATTERY), byteArrayOf(0xAE.toByte()), now = 1L)
        assertEquals(13.92f, battery.batteryV!!, 0.000001f)
    }

    @Test fun mafCaptureIsNotDecodedAsTheRomRaidersTwoByteParameter() {
        val p12 = base.first.single { it.id == "P12" }
        assertEquals(0x13, p12.addr)
        assertEquals(2, p12.len)
        assertEquals(listOf(0x13, 0x14), p12.addresses.toList())
        // The capture has 7E0/13 = 01 and 7E0/14 = F8 as separate single-address samples.
        // No paired two-byte response is established, so there is intentionally no MAF value assertion.
    }
}

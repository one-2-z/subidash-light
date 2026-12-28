package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.ReadAges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EcuSnapshotFreshnessTest {
    @Test fun multiByteSignalsUseTheOldestConstituentByte() {
        val ages = ReadAges(
            intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L, EcuParams.COOLANT),
            intArrayOf(400, 1_700, 6_000),
        )
        assertEquals(1_700, ages.of(EcuParams.RPM_H, EcuParams.RPM_L))
        assertEquals(6_000, ages.oldest)
    }

    @Test fun staleFastValuesAreRemovedButSlowTemperatureCanRemain() {
        val sample = EcuSnapshot(
            rpm = 2_500,
            mafGs = 55f,
            mapKpa = 160f,
            coolantC = 92,
            ages = ReadAges(
                intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L, EcuParams.MAF_H, EcuParams.MAF_L, EcuParams.MAP, EcuParams.COOLANT),
                intArrayOf(600, 1_600, 200, 1_700, 4_000, 6_500),
            ),
        )

        val current = sample.withoutOldValues()
        assertNull(current.rpm)
        assertNull(current.mafGs)
        assertNull(current.mapKpa)
        assertEquals(92, current.coolantC)
    }

    @Test fun streamSnapshotsWithoutAnAgeMapAreUnchanged() {
        val sample = EcuSnapshot(rpm = 2_000, coolantC = 88)
        assertEquals(sample, sample.withoutOldValues())
    }

    @Test fun decodeKeepsWallTimeAndMonotonicExpiryTimeSeparately() {
        val sample = EcuParams.decode(
            intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L),
            byteArrayOf(0x0B, 0xB8.toByte()),
            now = 1_700_000_000_000L,
            elapsedNow = 42_000L,
        )
        assertEquals(1_700_000_000_000L, sample.timeMs)
        assertEquals(42_000L, sample.sampleElapsedMs)
    }
}

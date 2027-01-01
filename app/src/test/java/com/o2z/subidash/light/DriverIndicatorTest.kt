package com.o2z.subidash.light

import android.os.BatteryManager
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.ReadAges
import com.o2z.subidash.light.ui.DeviceCharge
import com.o2z.subidash.light.ui.ShiftCue
import org.junit.Assert.*
import org.junit.Test

class DriverIndicatorTest {
    @Test fun levelRequiresRealBatteryAndValidScale() {
        val charging = BatteryManager.BATTERY_STATUS_CHARGING
        assertEquals(DeviceCharge(75, true), DeviceCharge.read(true, 3, 4, charging))
        assertEquals(DeviceCharge(0, false), DeviceCharge.read(true, 0, 100, BatteryManager.BATTERY_STATUS_DISCHARGING))
        assertNull(DeviceCharge.read(false, 100, 100, charging))
        assertNull(DeviceCharge.read(true, -1, 100, charging))
        assertNull(DeviceCharge.read(true, 0, 0, charging))
        assertNull(DeviceCharge.read(true, 101, 100, charging))
    }

    @Test fun barAndFlashFollowTheSameThreshold() {
        fun read(rpm: Int, threshold: Int = 6000) =
            ShiftCue.from(EcuSnapshot(rpm = rpm, sampleElapsedMs = 2000), threshold, 2000)
        assertNull(read(4200))
        assertEquals(0.5f, read(5100)!!.progress, 0.001f)
        assertFalse(read(5999)!!.flash)
        assertTrue(read(6000)!!.flash)
        assertEquals(1f, read(6500)!!.progress)
        assertNull(read(6000, 9000))
    }

    @Test fun olderRpmByteControlsExpiryEvenWhenOtherSensorsAreStillLive() {
        val addresses = intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L)
        val sample = EcuSnapshot(rpm = 6000, sampleElapsedMs = 3000, ages = ReadAges(addresses, intArrayOf(0, 1000)))
        val expiry = 2000L + EcuSnapshot.HOT_AGE_MS + 1
        assertEquals(expiry, ShiftCue.from(sample, 6000, expiry - 1)!!.expiresAt)
        assertNull(ShiftCue.from(sample, 6000, expiry))
        assertNull(ShiftCue.from(sample.copy(ages = ReadAges(addresses, intArrayOf(0))), 6000, 3000))
        assertNull(ShiftCue.from(sample.copy(sampleElapsedMs = 0), 6000, 3000))
        assertNull(ShiftCue.from(sample.copy(rpm = null), 6000, 3000))
    }
}

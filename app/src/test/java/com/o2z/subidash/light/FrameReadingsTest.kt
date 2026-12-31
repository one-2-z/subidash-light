package com.o2z.subidash.light

import com.o2z.subidash.light.service.*
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.TcuSnapshot
import org.junit.Assert.*
import org.junit.Test

class FrameReadingsTest {
    @Test fun sameClockTickAndPartialPairDoNotTurnCachedBytesIntoSamples() {
        val poll = SlowPoll()
        val read = intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L, EcuParams.MAF_H, EcuParams.MAF_L, EcuParams.KNOCK)
        poll.fill(read, read, byteArrayOf(50, 0, 20, 0, 124), 1000L)
        val bytes = poll.fill(read, read.copyOf(4), byteArrayOf(50, 0, 21), 1000L)
        val live = EcuParams.decode(read, bytes, 1000L, ages = poll.ages(read, 1001L), elapsedNow = 1001L).withoutOldValues()
        assertEquals(3200, live.rpm)
        assertNotNull(live.loadGRev)
        assertEquals(-2f, live.knockDeg)
        val frame = FrameReadings(live.thisFrame(), mapOf("E39" to 0.0), null, emptyMap(), null)
        val guard = frame.guardValues(GuardState(fbkc = 0f, flkc = -2f), mapOf("fbkc" to "E39", "flkc" to "E41"))
        val row = LogRow(frame.engine, null, frame.fuelRate(live, 3.0), null, guard)
        val keys = listOf("rpm", "load_grev", "maf_gs", "knock_deg", "fbkc_deg", "flkc_deg", "fuel_lh")
        val columns = keys.map { key -> LogColumns.all.single { it.key == key } }
        assertEquals(listOf("3200", "", "", "", "0.00", "", ""), csvCells(row, columns, emptyList(), frame.ecu, emptySet()))
        assertNotNull(live.mafGs)
    }

    @Test fun transmissionMeasurementAppearsOnlyOnceAndRefinementDoesNotRenewIt() {
        val frames = IndependentSamples()
        val sample = TcuSnapshot(timeMs = 100, sampleElapsedMs = 50, atfC = 70)
        assertEquals(sample, frames.takeTcu(sample, 2600))
        assertNull(frames.takeTcu(sample.copy(gear = 3), 2600))
        assertNull(frames.takeTcu(sample.copy(sampleElapsedMs = 51), 2601))
        assertNotNull(frames.takeTcu(sample.copy(sampleElapsedMs = 52, timeMs = 2601), 2601))
    }
}

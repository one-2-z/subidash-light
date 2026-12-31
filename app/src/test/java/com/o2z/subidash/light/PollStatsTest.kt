package com.o2z.subidash.light

import com.o2z.subidash.light.service.PollStats
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PollStatsTest {
    private val lines = mutableListOf<String>()
    private val stats = PollStats { lines += it }
    private val read = intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L, EcuParams.COOLANT, EcuParams.KNOCK)
    private val sample = EcuSnapshot(rpm = 1200, coolantC = 72)
    private fun plan(mode: PollStats.Mode = PollStats.Mode.STREAM) = stats.plan(0, mode, read, intArrayOf())

    @Test fun repeatedMissesAreOneDropAndOnlyAFrameRecoversIt() {
        plan()
        stats.streamStarted()
        stats.frame(100, sample)
        stats.miss(1600)
        stats.miss(3100)
        stats.streamStarted()
        stats.miss(4600)
        stats.frame(4700, sample)
        stats.frame(4800, sample)
        stats.finish(5000)
        val line = lines.single()
        assertTrue(line, "timeout=3" in line && "restarts=1" in line)
        assertTrue(line, "drops=1 diagPauses=0 stops=1 recovered=1" in line)
    }

    @Test fun theFirstAnswerAndSuccessfulBaseRetriesAreNotRecoveries() {
        plan()
        stats.miss(1500)
        stats.frame(1600, sample)
        stats.miss(3100, retryingBase = true)
        stats.plan(3150, PollStats.Mode.ROTATING, read, intArrayOf(5))
        stats.frame(3200, sample)
        stats.miss(3300, retryingBase = true)
        stats.frame(3400, sample)
        stats.finish(3500)
        assertEquals(2, lines.size)
        assertTrue("timeout=2" in lines.first())
        assertTrue("noReply=1" in lines.last())
        assertTrue(lines.all { "drops=0" in it && "recovered=0" in it })
        assertTrue("stops=0" in lines.first() && "stops=1" in lines.last())
    }

    @Test fun oneGapSpansMinutesRestartsAndPlanChanges() {
        plan()
        stats.frame(500, sample)
        stats.miss(60_000)
        stats.streamStarted()
        stats.miss(60_200)
        stats.plan(60_300, PollStats.Mode.PLAIN, read, intArrayOf())
        stats.miss(60_400)
        stats.frame(60_500, sample)
        stats.finish(61_000)
        assertEquals(3, lines.size)
        assertTrue("drops=1 diagPauses=0 stops=0 recovered=0" in lines[0])
        assertTrue("drops=0 diagPauses=0 stops=0 recovered=0" in lines[1])
        assertTrue("drops=0 diagPauses=0 stops=1 recovered=1" in lines[2])
    }

    @Test fun lossAtDisconnectDoesNotCountAsAStopOrRecoverInAnotherSession() {
        plan()
        stats.streamStarted()
        stats.frame(100, sample)
        stats.lost()
        stats.lost()
        stats.finish(200)
        stats.finish(300)
        stats.plan(400, PollStats.Mode.STREAM, read, intArrayOf())
        stats.streamStarted()
        stats.frame(500, sample)
        stats.finish(600)
        assertEquals(2, lines.size)
        assertTrue("drops=1 diagPauses=0 stops=0 recovered=0" in lines.first())
        assertTrue("drops=0 diagPauses=0 stops=1 recovered=0" in lines.last())
        assertTrue("restarts=0" in lines.last())
    }

    @Test fun diagnosticPausesDoNotImplyLossOrRecovery() {
        plan(PollStats.Mode.ROTATING)
        stats.frame(100, sample)
        repeat(4) { stats.diagnosticPause() }
        stats.frame(1000, sample)
        stats.diagnosticPause()
        stats.frame(2000, sample)
        stats.finish(2100)
        val line = lines.single()
        assertTrue(line, "drops=0 diagPauses=2 stops=1 recovered=0" in line)
        assertTrue(line, "noReply=0 timeout=0" in line)
    }

    @Test fun measuredRateIncludesSilenceAndP95UsesNearestRank() {
        plan()
        stats.frame(100, sample)
        repeat(18) { stats.frame(200L + it * 100, sample) }
        stats.frame(2200, sample)
        stats.frame(3200, sample)
        stats.miss(5000)
        stats.finish(10_000)
        val line = lines.single()
        assertTrue(line, "rpm=21/2.10/300" in line && "timeout=1" in line)
        assertTrue(line, "p23=0/0.00/-" in line && "frames=21" in line)
    }

    @Test fun cachedBytesAndIncompletePairsDoNotIncreaseTheRate() {
        plan(PollStats.Mode.ROTATING)
        stats.frame(100, sample, read)
        stats.frame(200, sample, intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L))
        stats.frame(300, sample, intArrayOf(EcuParams.RPM_L))
        stats.miss(800)
        stats.finish(1000)
        val line = lines.single()
        assertTrue(line, "rpm=2/2.00/100" in line && "coolant=1/1.00/-" in line)
        assertTrue(line, "noReply=1" in line && "timeout=0" in line)
    }

    @Test fun countConflationAndRestartsSeparatelyFromRefusals() {
        plan()
        val frames = Channel<Int>(Channel.CONFLATED, onUndeliveredElement = { stats.discard() })
        stats.streamStarted()
        frames.trySend(1)
        frames.trySend(2)
        assertEquals(2, frames.tryReceive().getOrNull())
        stats.frame(100, sample)
        stats.streamStarted()
        stats.refused()
        stats.finish(1000)
        val line = lines.single()
        assertTrue(line, "discarded=1 refused=1 restarts=1" in line && "timeout=0" in line)
    }

    @Test fun minuteBoundaryRetainsGapsAndDoesNotCountFiveSecondsAsTooLong() {
        plan()
        stats.atfReading(54_000)
        stats.atfReading(59_000)
        stats.frame(60_000, sample)
        stats.atfReading(64_001)
        stats.frame(65_000, sample)
        stats.finish(70_000)
        assertEquals(2, lines.size)
        assertTrue(lines.first(), "atfOver5s=0" in lines.first() && "atf=2/0.03/5000" in lines.first())
        assertTrue(lines.last(), "atfOver5s=1" in lines.last() && "atf=1/0.10/5001" in lines.last())
        assertTrue(lines.last(), "rpm=1/0.10/5000" in lines.last())
    }

    @Test fun watchChangesSplitWindowsEvenWithEqualAddressCounts() {
        plan(PollStats.Mode.PLAIN)
        stats.frame(100, sample)
        stats.plan(500, PollStats.Mode.PLAIN, read.copyOf(), intArrayOf())
        assertTrue(lines.isEmpty())
        stats.plan(1000, PollStats.Mode.PLAIN, read, intArrayOf(1))
        stats.frame(1500, sample)
        stats.plan(2000, PollStats.Mode.PLAIN, read, intArrayOf(2))
        stats.frame(2600, sample)
        stats.finish(3000)
        stats.finish(3500)
        assertEquals(3, lines.size)
        assertEquals(3, lines.map { it.substringAfter("plan=").substringBefore(" ") }.distinct().size)
        assertTrue(lines.all { "rpm=1/1.00/-" in it })
    }

    @Test fun boundedPercentilesDoNotTruncateFrequencyCounts() {
        plan()
        repeat(3000) { stats.frame(it * 10L, sample) }
        stats.finish(30_000)
        assertTrue(lines.single(), "rpm=3000/100.00/~10" in lines.single())
    }
}

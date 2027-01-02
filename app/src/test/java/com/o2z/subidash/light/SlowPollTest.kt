package com.o2z.subidash.light

import com.o2z.subidash.light.service.SlowPoll
import com.o2z.subidash.light.ssm.EcuParams
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SlowPollTest {
    /** VWBNW9VF's list (JDM Legacy GT 2008 over a Bluetooth ELM327), in its order. */
    private val read = intArrayOf(
        0x08, 0x0E, 0x0F, 0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x1C, 0x20, 0x22, 0x23, 0x24, 0x09, 0x0A, 0x46, 0x30,
        0x29, 0x0D, 0x3C, 0x3A, 0xFA, 0xF9, 0x199, 0x65, 0x28,
    )
    private val prio = read.filter { it in SlowPoll.PRIORITY }

    private fun answer(asked: IntArray, round: Int) = ByteArray(asked.size) { (asked[it] + round).toByte() }

    @Test fun priorityGetsAnExtraTurnWithoutStarvingTheTailOrSplittingAFormula() {
        val list = intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L, 1000, 1001, 2000, 3000, 4000, 5000, 6000)
        val p = SlowPoll(slice = 1)
        p.watch(listOf(setOf(1001, 3000), setOf(3000, 5000)), setOf(1001, 4000))
        p.fill(list, list, answer(list, 0))
        val counts = mutableMapOf<Int, Int>()
        repeat(25) { round ->
            val ask = p.plan(list)
            p.rollbackPlan()
            assertArrayEquals(ask, p.plan(list))
            assertEquals(1000 in ask, 1001 in ask)
            assertEquals(1001 in ask, 3000 in ask)
            assertEquals(3000 in ask, 5000 in ask)
            assertTrue(EcuParams.RPM_H in ask && EcuParams.RPM_L in ask)
            assertEquals(list.filter { it in ask }, ask.toList())
            ask.forEach { counts[it] = (counts[it] ?: 0) + 1 }
            p.fill(list, ask, answer(ask, round))
        }
        assertTrue(list.all { counts.getValue(it) >= 5 })
        assertTrue(counts.getValue(1000) > counts.getValue(6000))
        assertTrue(counts.getValue(4000) > counts.getValue(6000))
        p.watch(emptyList(), emptySet())
        repeat(10) { assertTrue(p.plan(list).size <= 4) }
    }

    @Test fun theFirstRoundReadsEverything() {
        val p = SlowPoll()
        assertArrayEquals(read, p.plan(read))
    }

    @Test fun laterRoundsAskThePriorityAndASlice() {
        val p = SlowPoll()
        p.fill(read, read, answer(read, 0))
        val ask = p.plan(read)
        assertTrue(prio.all { it in ask })
        val rest = ask.filter { it !in SlowPoll.PRIORITY }
        assertTrue("${rest.size}", rest.size in SlowPoll.SLICE..SlowPoll.SLICE + 2)
        assertTrue("${ask.size}", ask.size <= prio.size + SlowPoll.SLICE + 2 && ask.size < read.size * 3 / 4)
        // in the list's own order
        assertEquals(read.filter { it in ask }, ask.toList())
    }

    @Test fun everyAddressComesRoundAndValuesStayInBetween() {
        val p = SlowPoll()
        p.fill(read, read, answer(read, 0))
        val fresh = HashMap<Int, Int>()
        for (round in 1..p.rounds(read)) {
            val ask = p.plan(read)
            val all = p.fill(read, ask, answer(ask, round))
            ask.forEach { fresh[it] = round }
            read.forEachIndexed { i, a -> assertEquals((a + (fresh[a] ?: 0)).toByte(), all[i]) }
        }
        assertTrue(read.all { it in fresh })
    }

    @Test fun twoByteValuesAreAskedTogether() {
        val p = SlowPoll(slice = 1)
        val list = intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L, 0x100, 0x101, 0x200)
        p.fill(list, list, ByteArray(list.size))
        repeat(4) {
            val ask = p.plan(list)
            assertEquals(0x100 in ask, 0x101 in ask)
        }
    }

    @Test fun aShortListIsReadWhole() {
        val p = SlowPoll()
        val list = intArrayOf(EcuParams.RPM_H, EcuParams.RPM_L, EcuParams.COOLANT, EcuParams.BATTERY)
        p.fill(list, list, ByteArray(list.size))
        assertArrayEquals(list, p.plan(list))
        assertEquals(1, p.rounds(list))
    }

    @Test fun anAddressNewToTheListIsReadAtOnce() {
        val p = SlowPoll()
        p.fill(read, read, answer(read, 0))
        val more = read + 0x300
        assertArrayEquals(more, p.plan(more))
    }

    @Test fun mixtureAndTimingComeEveryRound() {
        val p = SlowPoll()
        p.fill(read, read, answer(read, 0))
        val ask = p.plan(read)
        assertTrue(EcuParams.AF_SENSOR in ask && EcuParams.TIMING in ask)
    }

    @Test fun iamAndTheRomsOwnPedalValuesComeEveryRound() {
        val p = SlowPoll()
        val iam = 0xFF7F00
        val fbkc = intArrayOf(0xFF8000, 0xFF8001, 0xFF8002, 0xFF8003)
        val list = read + intArrayOf(iam) + fbkc
        p.alsoEvery = (fbkc + iam).toSet()
        p.fill(list, list, ByteArray(list.size))
        repeat(5) {
            val ask = p.plan(list)
            assertTrue("IAM must be polled every short round", iam in ask)
            assertTrue(fbkc.all { it in ask })
        }
    }

    @Test fun aLostRoundLeavesNothingOld() {
        val p = SlowPoll()
        p.fill(read, read, answer(read, 0))
        p.plan(read)
        p.forget()
        assertArrayEquals(read, p.plan(read))
    }

    @Test fun aListGoingBackAndForthStillComesRound() {
        val p = SlowPoll()
        val more = read + intArrayOf(0x500)
        p.fill(more, more, ByteArray(more.size))
        val seen = HashSet<Int>()
        repeat(20) { i -> seen += p.plan(if (i % 2 == 0) more else read).toList() }
        assertTrue(read.all { it in seen })
    }

    @Test fun theTransmissionKeepsItsPaceInTime() {
        val p = SlowPoll()
        p.fill(read, read, answer(read, 0))
        p.plan(read)
        assertTrue(p.shortRounds(read) in 1..2)
    }

    @Test fun cachedBytesKeepTheirOriginalReadAge() {
        val p = SlowPoll(slice = 1)
        p.fill(read, read, answer(read, 0), nowMs = 1_000L)
        val ask = p.plan(read)
        val coldNotAsked = read.first { it !in p.askedLast }
        val freshAsked = ask.first()
        p.fill(read, ask, answer(ask, 10), nowMs = 3_000L)

        assertEquals(0, p.ages(read, 3_000L).of(freshAsked))
        assertEquals(2_000, p.ages(read, 3_000L).of(coldNotAsked))
    }

    @Test fun aNotSentSliceRollsBackAndTheNextAttemptAsksTheSameAddresses() {
        val p = SlowPoll(slice = 1)
        p.fill(read, read, answer(read, 0), nowMs = 1_000L)
        val previousAsked = p.askedLast.copyOf()
        val previousPriorityAge = p.ages(read, 2_000L).of(read.first())

        val notSent = p.plan(read)
        p.rollbackPlan()

        assertArrayEquals(previousAsked, p.askedLast)
        assertEquals(previousPriorityAge, p.ages(read, 2_000L).of(read.first()))
        val retry = p.plan(read)
        assertArrayEquals("a command rejected before transport must not consume its slice", notSent, retry)

        p.fill(read, retry, answer(retry, 1), nowMs = 3_000L)
        assertTrue("a completed retry commits the cursor", !notSent.contentEquals(p.plan(read)))
    }

    @Test fun forgettingALostRoundForgetsItsReadTimesToo() {
        val p = SlowPoll()
        p.fill(read, read, answer(read, 0), nowMs = 1_000L)
        p.plan(read)
        p.forget()
        assertArrayEquals(read, p.plan(read))
        assertEquals(read.size, p.askedLast.size)
        p.fill(read, read, answer(read, 1), nowMs = 4_000L)
        assertEquals(0, p.ages(read, 4_000L).oldest)
    }

    @Test fun klineModeUsesALargerColdSliceButKeepsTheHotSet() {
        val p = SlowPoll(slice = SlowPoll.KLINE_SLICE)
        val list = read + IntArray(24) { 0x400 + it * 2 } + intArrayOf(0x500, 0x501)
        p.fill(list, list, ByteArray(list.size), nowMs = 1_000L)
        p.alsoEvery = intArrayOf(0x500, 0x501).toSet()
        val ask = p.plan(list)
        assertTrue(SlowPoll.PRIORITY.all { it in ask })
        assertTrue(setOf(0x500, 0x501).all { it in ask })
        assertTrue(ask.size < list.size)
        assertTrue(ask.count { it !in SlowPoll.PRIORITY && it !in p.alsoEvery } in SlowPoll.KLINE_SLICE..SlowPoll.KLINE_SLICE + 1)
    }

    @Test fun cachedValueHoldTracksTheMeasuredFullTurn() {
        val p = SlowPoll(slice = 1)
        val list = read + IntArray(30) { 0x600 + it * 2 }
        // A synthetic clock makes this measure fill-to-fill time, not the duration of plan-to-fill transport.
        val firstAt = 1_000_000_000_000L
        p.fill(list, list, ByteArray(list.size), nowMs = firstAt)
        val ask = p.plan(list)
        p.fill(list, ask, ByteArray(ask.size), nowMs = firstAt + 2_000L)
        assertTrue(p.expectedAgeMs(list) > SlowPoll.DEFAULT_VALUE_AGE_MS)
        assertEquals(p.expectedAgeMs(list), p.ages(list, firstAt + 2_000L).expectedAgeMs.toLong())
    }
}

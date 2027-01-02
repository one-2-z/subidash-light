package com.o2z.subidash.light.rom

import org.junit.Assert.*
import org.junit.Test

class RomKnockTest {
    private val rpm = doubleArrayOf(1000.0, 2000.0, 3000.0)
    private val load = doubleArrayOf(0.4, 1.2)
    private val binding = RomBinding("ROM", "a".repeat(64), "c".repeat(64))
    private val pull = RomPull(10, 2000.0, 0.4, -1.0, 30.0, 14.6, "FBKC")
    private val axes = RomKnock.axes(rpm, "RPM", load, "g/rev")!!

    @Test fun wrongUnitsNonNumericOrAmbiguousAxesAreRejected() {
        assertNull(RomKnock.axes(load, "g", rpm, "rpm"))
        assertNull(RomKnock.axes(rpm, "rpm", load, "%"))
        assertNull(RomKnock.axes(rpm, "rpm", doubleArrayOf(1.0, Double.NaN), "g/rev"))
        assertNull(RomKnock.axes(rpm, "rpm", doubleArrayOf(1.0, 1.0), "g/rev"))
        assertNull(RomKnock.axes(doubleArrayOf(1.0, 3.0, 2.0), "rpm", load, "g/rev"))
    }

    @Test fun nearestCellUsesDisplayOrderForBothOrientationsAndNeverClampsOutliers() {
        val events = listOf(pull, pull.copy(rpm = 1500.0), pull.copy(rpm = 3000.0, load = 1.2),
            pull.copy(rpm = 999.0), pull.copy(load = 1.21), pull.copy(load = null), pull.copy(bump = true))
        val direct = axes.map(binding, events, true)
        assertEquals(setOf(0, 1, 5), direct.cells.keys)
        assertEquals(3, direct.mapped)
        assertEquals(2, direct.outside)
        assertEquals(2, direct.incomplete)
        val reverse = RomKnock.axes(load.reversedArray(), "г/об", rpm.reversedArray(), "об/мин")!!
        val mapped = reverse.map(binding, events, true)
        assertEquals(setOf(0, 3), mapped.cells.keys)
        assertEquals(2, mapped.cells.getValue(3).count)
    }

    @Test fun aDeeperLegacyEventDoesNotBorrowAFRorBoostFromItsNeighbour() {
        val old = pull.copy(time = 20, degrees = -4.0, boostKpa = null, afr = null)
        val cell = axes.map(binding, listOf(pull, old), true).cells.getValue(1)
        assertEquals(2, cell.count)
        assertSame(old, cell.deepest)
    }

    @Test fun oneIdWithDifferentCalibrationsAndOldLogsNeverMix() {
        val matched = pull.copy(romId = "ROM", imageHash = binding.imageHash, definitionHash = binding.definitionHash)
        val events = listOf(pull, matched, matched.copy(imageHash = "b".repeat(64)),
            matched.copy(definitionHash = "d".repeat(64)), matched.copy(romId = "OTHER"))
        val tagged = axes.map(binding, events, false)
        assertSame(matched, tagged.cells.getValue(1).deepest)
        assertEquals(4, tagged.incompatible)
        val legacy = axes.map(binding, events, true)
        assertSame(pull, legacy.cells.getValue(1).deepest)
        assertEquals(4, legacy.incompatible)
    }
}

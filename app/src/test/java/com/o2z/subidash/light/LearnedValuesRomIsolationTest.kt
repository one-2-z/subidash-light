package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.LearnedValues
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LearnedValuesRomIsolationTest {
    private fun result(romId: String) = LearnedValues.Result(
        romId = romId,
        cal = null,
        timeMs = 1L,
        iam = 1.0,
        afStarts = null,
        afBanks = emptyList(),
        rpmStarts = null,
        loadStarts = null,
        flkc = null,
    )

    @Test
    fun persistedLearningFromAnotherRomIsNotShown() {
        assertNull(LearnedValues.onlyForRom(result("6202154007"), "52421A4007"))
    }

    @Test
    fun persistedLearningForCurrentRomRemainsAvailable() {
        assertNotNull(LearnedValues.onlyForRom(result("52421A4007"), "52421A4007"))
    }

    @Test
    fun lastReadingRemainsAvailableWhenRomIdentityIsUnknown() {
        assertNotNull(LearnedValues.onlyForRom(result("52421A4007"), null))
    }
}

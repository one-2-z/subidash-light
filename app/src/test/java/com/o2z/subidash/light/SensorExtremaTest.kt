package com.o2z.subidash.light

import com.o2z.subidash.light.ui.SensorExtrema
import org.junit.Assert.*
import org.junit.Test

class SensorExtremaTest {
    @Test fun undoIncludesExtremesReachedSinceTheReset() {
        val e = SensorExtrema()
        e.include(mapOf("A" to 1.0, "B" to 20.0, "C" to Double.NaN))
        e.reset()
        assertTrue(e.canUndo)
        assertTrue(e.mins.isEmpty())
        e.include(mapOf("A" to 2.0, "B" to 15.0, "D" to 3.0))
        e.undo()
        assertFalse(e.canUndo)
        assertEquals(mapOf("A" to 1.0, "B" to 15.0, "D" to 3.0), e.mins)
        assertEquals(mapOf("A" to 2.0, "B" to 20.0, "D" to 3.0), e.maxs)
        assertFalse(SensorExtrema().canUndo)
    }
}

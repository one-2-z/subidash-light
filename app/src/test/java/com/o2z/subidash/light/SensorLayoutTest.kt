package com.o2z.subidash.light

import com.o2z.subidash.light.ui.*
import org.junit.Assert.*
import org.junit.Test

class SensorLayoutTest {
    @Test fun spacingIsReducedBeforeTextThenTextStopsAtFloor() {
        fun layout(height: Float) = sensorLayout(800f, height, 4, false, 1f, 16f, 1f)
        val loose = layout(480f)
        val snug = layout(328f)
        val tight = layout(296f)
        val overflow = layout(120f)
        assertTrue(loose.padding > snug.padding)
        assertEquals(loose.numberSp, snug.numberSp, 0.01f)
        assertTrue(snug.numberSp > tight.numberSp)
        assertEquals(2f, tight.padding, 0.01f)
        assertEquals(16f, overflow.numberSp, 0.01f)
    }

    @Test fun shortScreenSplitAndLargeTypeStackWithReadableMinimum() {
        for (scale in listOf(1f, 1.5f)) {
            val table = sensorLayout(420f, 310f, 40, false, 1f, 18f, scale)
            assertTrue(table.stacked)
            assertTrue(table.numberSp >= 18f)
            val tiles = sensorLayout(800f, 480f, 6, true, 1f, 18f, scale)
            assertTrue(tiles.columns in 1..3)
            assertTrue(tiles.numberSp >= 18f)
        }
        assertFalse(sensorLayout(800f, 480f, 3, false, 1f, 18f, 1f).stacked)
        assertEquals(1, sensorLayout(200f, 0f, 0, true, 2.5f, 24f, 1.5f).columns)
    }

    @Test fun pinchIsBoundedAndEachPanelRemembersItsOwnScale() {
        val options = listOf(true, false)
        assertEquals(4, options.flatMap { tiles -> options.map { sensorZoomKey(tiles, it) } }.distinct().size)
        assertEquals(1f, sensorZoom(Float.NaN))
        assertEquals(0.65f, sensorZoom(0.1f))
        assertEquals(2.5f, sensorZoom(5f))
        val large = sensorLayout(800f, 480f, 6, true, 2f, 16f, 1f)
        val small = sensorLayout(800f, 480f, 6, true, 1f, 16f, 1f)
        assertTrue(large.columns < small.columns)
        assertTrue(large.numberSp > small.numberSp)
    }

    @Test fun barOmitsStaleOrConstantReadingAndClampsEdges() {
        assertNull(rangePosition(null, 0.0, 2.0))
        assertNull(rangePosition(1.0, 1.0, 1.0))
        assertNull(rangePosition(Double.NaN, 1.0, 2.0))
        assertEquals(0f, rangePosition(-2.0, 0.0, 2.0))
        assertEquals(0.5f, rangePosition(0.0, -2.0, 2.0))
        assertEquals(1f, rangePosition(3.0, 0.0, 2.0))
    }
}

package com.o2z.subidash.light

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Gauge design ids live in the settings: one used twice hides the later design behind the first. */
class GaugeStyleIdsTest {
    private val src = File("src/main/java/com/o2z/subidash/light/ui/Gauges.kt").readText()
    private val ids = Regex("""DialStyle\(\s*"([a-z0-9_]+)"""").findAll(src).map { it.groupValues[1] }.toList()

    @Test fun everyIdOnce() {
        assertTrue(ids.isNotEmpty())
        assertEquals(emptyList<String>(), ids.groupBy { it }.filter { it.value.size > 1 }.keys.toList())
    }
}

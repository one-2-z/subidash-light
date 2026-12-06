package com.o2z.subidash.light

import com.o2z.subidash.light.data.HomeLayout
import com.o2z.subidash.light.data.TileCfg
import org.junit.Assert.*
import org.junit.Test

/** 0.57-ui.3: a card's width goes in half columns; the saved text stays compatible ("2" or "2.5"). */
class HalfColumnTest {
    @Test fun halfColumnRoundTrips() {
        val text = HomeLayout.board.format(listOf(TileCfg("coolant", true, 2, "", null, true), TileCfg("boost", true, 1)))
        assertTrue(text, text.contains("coolant:1:2.5:"))
        assertTrue(text, text.contains("boost:1:1:"))
        val back = HomeLayout.parse(text).first { it.id == "coolant" }
        assertEquals(2, back.span); assertTrue(back.half); assertEquals(2.5f, back.width, 0.001f)
        assertFalse(HomeLayout.parse(text).first { it.id == "boost" }.half)
    }

    @Test fun oldWholeColumnTextReadsAsBefore() {
        val t = HomeLayout.parse("coolant:1:3::").first { it.id == "coolant" }
        assertEquals(3, t.span); assertFalse(t.half)
    }

    @Test fun sixSingleCardsFitOneRow() {
        assertEquals(6, HomeLayout.COLUMNS)
        val rows = HomeLayout.rows((1..6).map { TileCfg("c$it", true) }, HomeLayout.COLUMNS)
        assertEquals(listOf(6), rows.map { it.size })
    }

    @Test fun halfWidthCardsPackIntoRows() {
        val rows = HomeLayout.rows(listOf(TileCfg("a", true, 2, "", null, true), TileCfg("b", true, 2, "", null, true)), 5)
        assertEquals(1, rows.size) // 2.5 + 2.5 fills one row of five
    }
}

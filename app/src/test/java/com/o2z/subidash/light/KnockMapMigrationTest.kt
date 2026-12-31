package com.o2z.subidash.light

import com.o2z.subidash.light.data.KnockCell
import com.o2z.subidash.light.data.KnockMap
import com.o2z.subidash.light.service.KnockMigration
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KnockMapMigrationTest {
    @get:Rule val tmp = TemporaryFolder()
    private val since = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse("2026-01-01 09:00:00")!!.time
    private val old = """{"since":$since,"cells":[[52,4,1,-2],[100,2,0,-3.504],[101,0,1,0]]}"""
    private fun journal(vararg rows: String): File = tmp.newFile().apply {
        writeText("time,duration_s,max_pull_deg,rpm,load_g_rev,throttle_pct,speed_kmh,coolant_c,timing_deg\n" +
            rows.joinToString("\n") { "2026-01-01 $it,80,90,95,10" })
    }

    @Test fun upperRowsAppearOnlyForRecordedLoadsAndIncludeTheirLowerEdge() {
        var map = KnockMap()
        assertEquals(9, map.visibleRows(true))
        for ((offset, edge) in listOf(2.4f, 2.8f, 3.2f, 3.6f, 4f).withIndex()) {
            val row = 8 + offset
            assertEquals(row * 12, KnockMap.indexOf(1000, edge))
            assertEquals((row - 1) * 12, KnockMap.indexOf(1000, edge - 0.001f))
            map = map.add(1000, edge, -2f, atShift = offset == 2)
            assertEquals(row + 1, map.visibleRows(true))
        }
        assertEquals(6, map.visibleRows(false))
        assertEquals(KnockCell(4, 1, -2f), map.displayedCell(5, 0, 6))
        assertEquals(155, KnockMap.indexOf(7200, 5f))
    }

    @Test fun fullJournalRedistributesOnlyOldTopBandOnceAndKeepsExactPeak() {
        val file = journal("08:59:59,1,-6,3200,4.00", "09:00:05,1,-3.50,3200,3.60",
            "09:00:15,1,-2,3350,2.45", "09:00:25,1,-1,3550,4.20")
        val saved = KnockMigration.upgrade(old, file)!!
        val map = KnockMap.fromJson(saved)
        assertEquals(since, map.sinceMs)
        assertTrue(map.legacy.isEmpty())
        assertEquals(KnockCell(4, 1, -2f), map.cells[52])
        assertEquals(KnockCell(1, 0, -3.504f), map.cell(11, 4))
        assertEquals(KnockCell(1, 0, -2f), map.cell(8, 4))
        assertEquals(KnockCell(0, 1, 0f), map.cell(12, 5))
        assertEquals(6, map.total)
        assertEquals(2, map.shiftTotal)
        assertNull(KnockMigration.upgrade(saved, file))
        assertEquals(map, KnockMap.fromJson(map.toJson()))
    }

    @Test fun truncatedJournalPreservesUnprovenCellApartEvenAfterNewPullsAndRestart() {
        val file = journal("09:00:05,1,-3.50,3200,3.60", "09:00:25,1,-1,3550,3.20")
        val map = KnockMap.fromJson(KnockMigration.upgrade(old, file)!!)
        assertEquals(mapOf(4 to KnockCell(2, 0, -3.504f)), map.legacy)
        assertNull(map.cell(11, 4))
        assertEquals(1, map.cell(10, 5)?.shift)
        assertEquals(11, map.visibleRows(true))
        val next = KnockMap.fromJson(map.add(3200, 2.41f, -1f, false).toJson())
        assertEquals(1, next.cell(8, 4)?.count)
        assertEquals(7, next.total)
        assertEquals(2, next.shiftTotal)
        assertEquals(-3.504f, next.worstDeg)
        assertNull(KnockMigration.upgrade(next.toJson(), file))
    }

    @Test fun oldJournalKeepsDatesSecondsAndUnfilteredSamples() {
        val file = journal("09:00:01,0.5,-4,3200,0.44", "09:00:11,1,-1,3200,0.45", "09:00:21,2,-1,3200,")
        val data = com.o2z.subidash.light.ui.readLog(file)
        assertEquals("2026-01-01 09:00:11", data.knockDates!![1])
        assertEquals("с", data.series.single { it.key == "duration_s" }.unit)
        val load = data.series.single { it.key == "load_g_rev" }.v
        assertEquals(listOf(true, false, false), load.map { com.o2z.subidash.light.data.KnockEvent.isLowLoad(it) })
        assertEquals(3, data.t.size)
    }

    @Test fun missingDuplicateConflictingAndAmbiguousShiftRecordsCannotCreateOrMoveEvents() {
        val first = "09:00:05,1,-3.50,3200,3.60"
        val second = "09:00:15,1,-1,3200,4.00"
        for (file in listOf(tmp.newFile(), journal(first, first), journal(second, "09:00:25,1,-2,3200,2.90"),
            journal(first, second, "09:00:25,1,-2,3200,2.90"), journal(first, "bad,1,-1,3200,2.90"))) {
            val map = KnockMap.fromJson(KnockMigration.upgrade(old, file)!!)
            assertEquals(2, map.legacy[4]?.count)
            assertEquals(6, map.total)
            assertEquals(2, map.shiftTotal)
            assertEquals(9, map.visibleRows(true))
        }
        val mixed = """{"since":$since,"cells":[[100,1,1,-3.5]]}"""
        val map = KnockMap.fromJson(KnockMigration.upgrade(mixed, journal(first, second))!!)
        assertEquals(KnockCell(1, 1, -3.5f), map.legacy[4])
        assertTrue(map.cells.isEmpty())
    }
}

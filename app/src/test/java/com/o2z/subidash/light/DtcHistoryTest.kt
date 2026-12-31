package com.o2z.subidash.light

import com.o2z.subidash.light.data.DtcCheck
import com.o2z.subidash.light.data.DtcHistory
import com.o2z.subidash.light.data.DtcEvent
import com.o2z.subidash.light.service.DtcSelection
import com.o2z.subidash.light.service.LogScrub
import com.o2z.subidash.light.service.LogUpload
import com.o2z.subidash.light.service.ManualReport
import com.o2z.subidash.light.data.DtcKind
import com.o2z.subidash.light.data.DtcLog
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ui.DtcDef
import com.o2z.subidash.light.ui.DtcRepo
import org.junit.Assert.*
import org.junit.Test

class DtcHistoryTest {
    private val engine = DtcKind.ECU_CURRENT
    private fun check(vararg codes: String) = DtcCheck(engine, codes.toSet())

    @Test fun equalCountsStillShowReplacementAndRecurrenceAcrossRestarts() {
        val a = DtcLog().update(check("P0301"), 100).update(check("P0301"), 200)
        val b = DtcLog.decode(a.encode()).update(check("P0302"), 300)
        val first = b.events.single { it.code == "P0301" }
        assertEquals(100L, first.first)
        assertEquals(200L, first.last)
        assertEquals(300L, first.gone)
        assertNull(b.events.single { it.code == "P0302" }.gone)
        val c = b.update(check("P0301"), 400)
        assertEquals(3, c.events.size)
        assertEquals(400L, c.events.single { it.gone == null }.first)
        assertEquals(c, c.update(check(), 350))
        assertEquals(c, DtcLog.decode(c.encode()))
    }

    @Test fun aCurrentScanCannotEndAnotherUnitsOrAnotherModesEvent() {
        var log = DtcLog()
        for (kind in DtcKind.entries) log = log.update(DtcCheck(kind, setOf("P0123")), 100)
        log = log.update(check(), 200)
        assertEquals(engine, log.events.single { it.gone != null }.kind)
        assertEquals(DtcKind.entries.size - 1, log.events.count { it.gone == null })
    }

    @Test fun reportKeepsOnlySelectedOccurrencesWithTheirUnitBankAndScanTimes() {
        val rows = listOf(
            DtcEvent(engine, "P0123", 9000, 9000),
            DtcEvent(DtcKind.OBD_PENDING, "P0456", 7000, 8000),
            DtcEvent(DtcKind.TCU_MEMORY, "P0123", 4000, 5000),
            DtcEvent(DtcKind.ECU_MEMORY, "P0123", 4000, 5000),
            DtcEvent(engine, "P0123", 1000, 2000, 3000),
        )
        val initial = DtcSelection(rows)
        assertTrue(initial.picked().isEmpty())
        val selection = initial.toggle(4).toggle(0).toggle(2).toggle(1).toggle(0)
        val section = ManualReport(emptyList(), "", selection.picked()).section()
        val time = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.US)
        fun at(ms: Long) = time.format(java.util.Date(ms))
        val expected = listOf(
            "DTC history (3)",
            "ECU OBD-II P0456  pending  first=${at(7000)}  last=${at(8000)}",
            "TCU SSM P0123  stored  first=${at(4000)}  last=${at(5000)}",
            "ECU SSM P0123  current  first=${at(1000)}  last=${at(2000)}  absent on scan=${at(3000)}",
        ).joinToString("\n", postfix = "\n")
        assertEquals(expected, LogScrub.scrub(section, emptySet()))
        val preview = LogUpload.prepare("system", section, "trace", emptySet())
        assertEquals("system\n$expected\n\ntrace", preview.text)
        val payload = java.util.zip.GZIPInputStream(preview.gz.inputStream()).bufferedReader().use { it.readText() }
        assertEquals(preview.text, payload)
    }

    @Test fun noVinIsSessionOnlyAndDifferentVehiclesHaveDifferentStorageKeys() {
        val vin = "A".repeat(16) + "1"
        val key = DtcHistory.carKey(vin)
        assertNotNull(key)
        assertEquals(key, DtcHistory.carKey(vin.lowercase()))
        assertNotEquals(key, DtcHistory.carKey(vin.dropLast(1) + "2"))
        assertFalse(key!!.contains(vin))
        assertNull(DtcHistory.carKey(""))
        assertNull(DtcHistory.carKey("0".repeat(17)))
        assertNull(DtcHistory.carKey("unknown"))
    }

    private val defs = listOf(DtcDef("P0301", "", 1, 3, 0), DtcDef("P0302", "", 2, 4, 1))
    private fun scan(vararg bytes: Int, currentOnly: Boolean = true) =
        DtcRepo.decodeSsm(defs, SsmClient.ECU, currentOnly, listOf(bytes.map { it.toByte() }.toByteArray()))

    @Test fun shortMissingAndUnsupportedBytesDoNotProveDisappearance() {
        assertNull(scan(0))
        assertNull(scan(0, 0, 0))
        assertNull(DtcRepo.decodeSsm(defs, SsmClient.ECU, true, emptyList()))
        assertNull(DtcRepo.decodeSsm(emptyList(), SsmClient.ECU, true, emptyList()))
        val a = DtcLog().update(scan(1, 0)!!.checks.single(), 100)
        val b = a.update(scan(255, 2)!!.checks.single(), 200)
        assertEquals(setOf("P0301", "P0302"), b.events.filter { it.gone == null }.map { it.code }.toSet())
        val c = b.update(scan(0, 2)!!.checks.single(), 300)
        assertEquals("P0301", c.events.single { it.gone != null }.code)
    }

    @Test fun periodicAndManualSsmAgreeAndMemoryRemainsSeparate() {
        val full = scan(1, 0, 0, 2, currentOnly = false)!!
        val quick = scan(1, 0)!!
        assertEquals(1, quick.count)
        assertEquals(quick.checks.single(), full.checks.single { it.kind == engine })
        assertEquals(setOf("P0302"), full.checks.single { it.kind == DtcKind.ECU_MEMORY }.codes)
        assertTrue(full.hits.single { it.memorized }.def.code == "P0302")
        val tcu = DtcRepo.decodeSsm(defs, SsmClient.TCU, true, listOf(byteArrayOf(1, 0)))!!
        assertEquals(DtcKind.TCU_CURRENT, tcu.checks.single().kind)
    }

    @Test fun unknownBitsAreDistinctAndDoNotInflateTheExistingIconCount() {
        val scan = scan(6, 0)!!
        assertEquals(0, scan.count)
        assertEquals(2, scan.checks.single().codes.size)
        assertFalse("???" in scan.checks.single().codes)
    }

    @Test fun oldClosedEventsAreBoundedWithoutDroppingOpenCodes() {
        var log = DtcLog()
        for (i in 1L..250L) log = log.update(check("P1234", "P$i"), i)
        assertEquals(200, log.events.count { it.gone != null })
        assertEquals(1L, log.events.single { it.code == "P1234" }.first)
        assertEquals(250L, log.events.single { it.code == "P1234" }.last)
        assertEquals(DtcLog(), DtcLog.decode("invalid"))
    }
}

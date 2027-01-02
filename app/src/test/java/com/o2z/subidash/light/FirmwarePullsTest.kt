package com.o2z.subidash.light

import com.o2z.subidash.light.data.KnockStats
import com.o2z.subidash.light.rom.FirmwarePulls
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class FirmwarePullsTest {
    @get:Rule val temp = TemporaryFolder()
    private val header = "time,duration_s,max_pull_deg,rpm,load_g_rev,throttle_pct,speed_kmh,coolant_c,timing_deg"
    private val row = "2026-01-02 12:00:00,1,-1.50,2100,0.70,12,34,80,13"

    @Test fun snapshotKeepsMigratedRowsAndDoesNotAlterTheFile() {
        val file = File(temp.newFolder("logs"), "knock.csv")
        file.writeText(header + ",bump,shock_g,boost_kpa,afr,knock_source\n" + row + "\n" +
            row.replace("01-02", "01-03") + ",0,,21.50,13.1,FBKC\n")
        val bytes = file.readBytes()
        val periods = FirmwarePulls.read(temp.root, KnockStats())
        assertEquals(listOf("2026-01-03", "2026-01-02"), periods.map { it.date })
        assertTrue(periods.all { it.manual })
        val event = periods.first().events.single()
        assertEquals("FBKC", event.source)
        assertEquals(21.5, event.boostKpa!!, 0.0)
        assertEquals(13.1, event.afr!!, 0.0)
        val old = periods.last().events.single()
        assertNull(old.boostKpa)
        assertNull(old.afr)
        assertArrayEquals(bytes, file.readBytes())
    }

    @Test fun handlesOldHeadersAndRejectsUnknownUnits() {
        assertEquals(1, FirmwarePulls.parse(header, sequenceOf(row)).size)
        val tagged = FirmwarePulls.parse(header + ",rom_id,rom_sha256,definition_sha256",
            sequenceOf(row + ",A,hash,xml")).single()
        assertEquals("A", tagged.romId)
        assertEquals("hash", tagged.imageHash)
        assertEquals("xml", tagged.definitionHash)
        assertThrows(IOException::class.java) {
            FirmwarePulls.parse(header.replace("load_g_rev", "load_pct"), sequenceOf(row))
        }
    }
}

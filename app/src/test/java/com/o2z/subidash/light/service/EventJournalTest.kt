package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.BatteryEvent
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ui.copyLog
import com.o2z.subidash.light.ui.CSV_CHANGED
import com.o2z.subidash.light.ui.indexLog
import com.o2z.subidash.light.ui.readPage
import com.o2z.subidash.light.ui.writeWindow
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.io.StringWriter
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EventJournalTest {
    @get:Rule val folder = TemporaryFolder()
    private val battery = EventJournal.BATTERY
    private val knock = EventJournal.KNOCK
    private fun event() = BatteryEvent(100000L, "resting", 12.6, 0.0, "parked_h=3.5")

    private fun rows(journal: EventJournal, extra: Int = 1): File =
        folder.newFile(journal.filename).apply {
            bufferedWriter().use { w ->
                w.write("time,value\n")
                for (i in 1..journal.keep + extra) w.write("$i,12\n")
            }
        }

    private fun noTemp() = assertFalse(folder.root.listFiles()!!.any { it.name.startsWith(".journal-") })

    @Test fun shortRowsHonorBothLimitsAndExactBoundaryIsANoop() {
        assertEquals(5000, battery.keep)
        assertEquals(2000, knock.keep)
        for (journal in EventJournal.entries) {
            val file = rows(journal)
            assertTrue(file.length() < journal.keep * 80L)
            assertTrue(journal.trim(file))
            assertEquals(listOf("time,value") + (2..journal.keep + 1).map { "$it,12" }, file.readLines())
            assertFalse(journal.trim(file) { error("unexpected rewrite") })
        }
        noTemp()
    }

    @Test fun missingEmptyHeaderOnlyAndShortFilesStayUntouched() {
        val file = File(folder.root, battery.filename)
        assertFalse(battery.trim(file))
        assertFalse(file.exists())
        for (data in listOf("", "time,volts\n", "time,volts\n123,12", "x".repeat(100_000))) {
            file.writeText(data)
            assertFalse(battery.trim(file))
            assertEquals(data, file.readText())
        }
        noTemp()
    }

    @Test fun byteBoundariesCrLfBlankLinesAndUnterminatedTailArePreserved() {
        val file = folder.newFile(knock.filename)
        val head = "\uFEFFвремя,событие\r\n"
        val tail = (1..knock.keep).joinToString("\r\n\r\n") { "$it,удар" + if (it == 111) "я".repeat(80000) else "" }
        file.writeText(head + "0,старое\r\n" + tail)
        assertTrue(knock.trim(file))
        assertEquals(head + tail, file.readText())
        knock.change { EventJournal.appendRow(file, "ignored", "новое,событие") }
        assertEquals(head + tail + "\nновое,событие\n", file.readText())
        noTemp()
    }

    @Test fun onlyTailIsNeededEvenWhenTheOldestRowExceedsTheHeap() {
        val file = folder.newFile(battery.filename)
        val head = "time,volts\n"
        val tail = (1..battery.keep).joinToString("\n", postfix = "\n") { "$it,12" }
        // Seek over a sparse region instead of allocating a large test string.
        RandomAccessFile(file, "rw").use {
            it.writeBytes(head)
            it.seek(300L * 1024 * 1024)
            it.writeBytes("0,12\n")
            it.writeBytes(tail)
        }
        assertTrue(battery.trim(file))
        assertEquals(head + tail, file.readText())
        println("JVM heap limit " + Runtime.getRuntime().maxMemory())
    }

    @Test fun actualBatteryAppendWhileStagingForcesFreshTailWithoutBlockingWriter() {
        val file = folder.newFile(battery.filename)
        BatteryMonitor.appendCsv(file, event())
        val header = file.bufferedReader().use { it.readLine() }
        file.appendText((1..battery.keep).joinToString("\n", postfix = "\n") { "$it,old" })
        val worker = Executors.newSingleThreadExecutor()
        try {
            var attempts = 0
            assertTrue(battery.trim(file) { temp ->
                if (++attempts == 1) worker.submit { BatteryMonitor.appendCsv(file, event()) }.get(5, TimeUnit.SECONDS)
                temp.outputStream()
            })
            assertEquals(2, attempts)
            val lines = file.readLines()
            assertEquals(header, lines.first())
            assertEquals(battery.keep + 1, lines.size)
            assertEquals("2,old", lines[1])
            assertTrue(lines.last().contains(",resting,12.60,0,3.5,"))
            noTemp()
        } finally {
            worker.shutdownNow()
        }
    }

    @Test fun liveKnockMigrationAndAppendWinOverAnOldSnapshot() {
        val previous = Repo.knock.value
        val worker = Executors.newSingleThreadExecutor()
        try {
            val file = folder.newFile(knock.filename)
            file.writeText("time,duration_s,max_pull_deg,rpm,load_g_rev,throttle_pct,speed_kmh,coolant_c,timing_deg\n" +
                (1..knock.keep + 1).joinToString("\n", postfix = "\n") { "$it,old" })
            val watch = KnockWatch(file, { _, _ -> null }, { null to null }, false)
            var attempts = 0
            assertTrue(knock.trim(file) { temp ->
                if (++attempts == 1) worker.submit {
                    watch.process(EcuSnapshot(timeMs = 10000, rpm = 2500, knockDeg = -3f))
                    watch.reset(10500)
                }.get(5, TimeUnit.SECONDS)
                temp.outputStream()
            })
            val lines = file.readLines()
            assertEquals(2, attempts)
            assertEquals(knock.keep + 1, lines.size)
            assertTrue(lines.first().endsWith(",boost_kpa,afr,knock_source"))
            assertEquals("3,old", lines[1])
            assertTrue(lines.last().contains(",0.5,-3.00,2500,"))
            noTemp()
        } finally {
            worker.shutdownNow()
            Repo.knock.value = previous
        }
    }

    @Test fun repeatedAppendsDeferCleanupAndKeepEveryEvent() {
        val file = rows(knock)
        val old = file.readText()
        var attempts = 0
        assertFalse(knock.trim(file) { temp ->
            knock.change { EventJournal.appendRow(file, "ignored", "new,${++attempts}") }
            temp.outputStream()
        })
        assertEquals(2, attempts)
        assertEquals(old + "new,1\nnew,2\n", file.readText())
        noTemp()
    }

    @Test fun deletionAndSameLengthReplacementCannotBeUndoneByCleanup() {
        val file = rows(knock)
        val replacement = file.readText().replace(",12", ",34")
        var attempts = 0
        assertTrue(knock.trim(file) { temp ->
            if (++attempts == 1) knock.change { file.writeText(replacement) }
            temp.outputStream()
        })
        assertEquals(2, attempts)
        assertEquals("2,34", file.readLines()[1])
        file.appendText("last,34\n")
        assertFalse(knock.trim(file) { temp ->
            knock.change { assertTrue(file.delete()) }
            temp.outputStream()
        })
        assertFalse(file.exists())
        noTemp()
    }

    @Test fun failedOpenWriteCloseOrMigrationPreserveAllOriginalBytes() {
        val file = rows(knock)
        val before = file.readBytes()
        for (phase in listOf("open", "write", "close", "migration")) {
            val error = runCatching {
                if (phase == "migration") {
                    knock.change { EventJournal.rewrite(file) { it.writeText("bad"); throw IOException("failure") } }
                } else knock.trim(file) { temp ->
                    if (phase == "open") throw SecurityException("denied")
                    object : FilterOutputStream(temp.outputStream()) {
                        override fun write(b: ByteArray, off: Int, len: Int) {
                            out.write(b, off, len)
                            if (phase == "write") throw IOException("ENOSPC")
                        }
                        override fun close() {
                            super.close()
                            if (phase == "close") throw IOException("close")
                        }
                    }
                }
            }.exceptionOrNull()
            assertTrue(phase, error is IOException || error is SecurityException)
            assertArrayEquals(before, file.readBytes())
            noTemp()
        }
    }

    @Test fun twoBatteryUpgradesKeepBothArchivesAndOneCurrentHeader() {
        val file = folder.newFile(battery.filename)
        for (i in 1..2) {
            file.writeText("old,volts\n$i,12\n")
            BatteryMonitor.appendCsv(file, event())
        }
        val saved = folder.root.listFiles()!!.filter { it != file }.map { it.readText() }.sorted()
        assertEquals(listOf("old,volts\n1,12\n", "old,volts\n2,12\n"), saved)
        BatteryMonitor.appendCsv(file, event())
        assertEquals(3, file.readLines().size)
        assertTrue(file.readLines().first().startsWith("datetime,type,volts,extra,"))
        noTemp()
    }

    @Test fun exportDefersReplacementUntilTheSnapshotIsClosed() = runBlocking {
        val file = rows(battery)
        file.appendText("tail,12\n".repeat(12000))
        val bytes = file.readBytes()
        val out = object : ByteArrayOutputStream() {
            override fun write(b: ByteArray, off: Int, len: Int) {
                if (size() == 0) assertFalse(battery.trim(file))
                super.write(b, off, len)
            }
        }
        copyLog(file, out)
        assertArrayEquals(bytes, out.toByteArray())
        assertTrue(battery.trim(file))
        assertEquals(1 + battery.keep, file.readLines().size)
        noTemp()
    }

    @Test fun windowPinsOneVersionAndAllowsAppendsBetweenHeaderAndData() {
        val file = rows(knock)
        val index = indexLog(file)
        fun append() = knock.change { EventJournal.appendRow(file, "ignored", "new,34") }
        append()
        assertEquals(knock.keep + 1, index.readPage(0).t.size)
        val worker = Executors.newSingleThreadExecutor()
        val text = StringWriter()
        try {
            val writer = object : BufferedWriter(text) {
                var lines = 0
                override fun newLine() {
                    super.newLine()
                    if (++lines == 1) {
                        assertFalse(knock.trim(file))
                        worker.submit { append() }.get(5, TimeUnit.SECONDS)
                    }
                }
            }
            writer.use { index.writeWindow(index.pages.single(), 0..1, it) }
        } finally {
            worker.shutdownNow()
        }
        assertEquals(listOf("time,value", "1,12", "2,12"), text.toString().trimEnd().lines())
        assertTrue(knock.trim(file))
        repeat(5) { append() }
        assertTrue(file.length() > index.length)
        assertEquals(CSV_CHANGED, assertThrows(IOException::class.java) { index.readPage(0) }.message)
    }

    @Test fun deleteOrHeaderMigrationInvalidatesOldOffsetsEvenAfterRegrowth() {
        val file = rows(battery, extra = 0)
        for (delete in listOf(false, true)) {
            val index = indexLog(file)
            val replacement = file.readText().replace(",12", ",3456") + "new,1234\n"
            if (delete) {
                assertTrue(battery.delete(file))
                file.writeText(replacement)
            } else battery.change { EventJournal.rewrite(file) { it.writeText(replacement) } }
            assertTrue(file.length() > index.length)
            val out = StringWriter()
            val error = assertThrows(IOException::class.java) {
                out.buffered().use { index.writeWindow(index.pages.single(), 0..1, it) }
            }
            assertEquals(CSV_CHANGED, error.message)
            assertEquals("", out.toString())
        }
    }
}

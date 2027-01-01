package com.o2z.subidash.light

import com.o2z.subidash.light.service.LogDirs
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The detailed logs go to a folder per car (its ECU's ROM ID); the first lines of a file say which car it is. */
class LogDirsTest {
    @Test fun theFolderIsTheRomId() {
        assertEquals("6202154007", LogDirs.folderFor("6202154007"))
        assertEquals("52521A4007", LogDirs.folderFor(" 52521a4007 "))
        // nothing a file system dislikes gets into a name
        assertEquals("AB12", LogDirs.folderFor("ab/12:"))
        assertEquals(LogDirs.NO_ECU, LogDirs.folderFor(null))
        assertEquals(LogDirs.NO_ECU, LogDirs.folderFor(""))
        assertEquals(LogDirs.NO_ECU, LogDirs.folderFor("  /: "))
    }

    @Test fun sameSecondRotationPreservesEveryFileAndItsDatePrefix() {
        val dir = kotlin.io.path.createTempDirectory("rotation").toFile()
        try {
            val stamp = "2026-12-03_19-37-12"
            val files = (1..3).map { n -> LogDirs.createCsv(dir, stamp).apply { writeText("row $n") } }
            assertEquals(listOf("$stamp.csv", "${stamp}_2.csv", "${stamp}_3.csv"), files.map { it.name })
            assertEquals(listOf("row 1", "row 2", "row 3"), files.map { it.readText() })
            assertEquals("03.12.2026 19:37 · 2", com.o2z.subidash.light.ui.logLabel(files[1].name))
        } finally { dir.deleteRecursively() }
    }

    @Test fun theFirstLinesNameTheCar() {
        assertEquals(listOf("# ROM ID: 6202154007"), LogDirs.preface("6202154007", null, null))
        assertEquals(listOf("# ROM ID: 6202154007", "# VIN: JF1BL5KX08G000001", "# Car: JDM Legacy 2.5i AT"),
            LogDirs.preface("6202154007", " JF1BL5KX08G000001 ", "JDM Legacy 2.5i AT"))
        assertEquals(listOf("# ROM ID: -"), LogDirs.preface(null, "", ""))
        // a name over two lines stays one line
        assertEquals(1, LogDirs.preface("1", null, "a\nb").count { it.startsWith("# Car:") })
        assertEquals("# Car: a b", LogDirs.preface("1", null, "a\nb").last())
        assertTrue(LogDirs.preface("6202154007", "V", "C").all { LogDirs.isComment(it) })
    }

    @Test fun theGearboxLineIsLastAndOnlyForAtOrMt() {
        assertTrue(LogDirs.preface("6202154007", null, null, "mt").contains("# Gearbox: mt"))
        assertTrue(LogDirs.preface("6202154007", null, null, "at").contains("# Gearbox: at"))
        // after the car's lines, before the table's header
        assertEquals(listOf("# ROM ID: 6202154007", "# VIN: V", "# Car: C", "# Gearbox: mt"), LogDirs.preface("6202154007", "V", "C", "mt"))
        // spaces and capitals of a value are mended
        assertEquals("# Gearbox: at", LogDirs.preface("1", null, null, " AT ").last())
        // none, empty or something else: no line
        for (g in listOf(null, "", " ", "cvt", "manual")) assertTrue(LogDirs.preface("1", "V", "C", g).none { it.startsWith("# Gearbox") })
        assertTrue(LogDirs.preface("1", null, null).none { it.startsWith("# Gearbox") })
        assertTrue(LogDirs.preface("1", "V", "C", "mt").all { LogDirs.isComment(it) })
    }

    @Test fun onlyThePrefaceIsAComment() {
        assertTrue(LogDirs.isComment("# ROM ID: 1"))
        // the header and the rows of a table, and another program's header that begins with the sign, are not
        assertFalse(LogDirs.isComment("Time,rpm,speed_kmh,epoch_ms"))
        assertFalse(LogDirs.isComment("#,Time,RPM"))
        assertFalse(LogDirs.isComment("0,850,0,1767000000000"))
    }

    @Test fun theLogsOfEveryCarAndTheOldOnesAreFound() {
        val root = File.createTempFile("logs", "").apply { delete(); mkdirs() }
        try {
            File(root, "2026-11-01_10-00-00.csv").writeText("old")           // flat, from before the folders
            File(root, "battery.csv").writeText("journal")
            File(root, "ssm_trace.txt").writeText("trace")
            File(root, "6202154007").mkdirs()
            File(root, "6202154007/2026-12-03_19-37-12.csv").writeText("a")
            File(root, "52521A4007").mkdirs()
            File(root, "52521A4007/2026-12-02_08-00-00.csv").writeText("b")
            File(root, "no-ecu").mkdirs()                                    // nothing in it
            assertEquals(listOf("52521A4007", "6202154007", "no-ecu"), LogDirs.carFolders(root).map { it.name })
            val names = LogDirs.csvFiles(root).map { it.name }.sorted()
            assertEquals(listOf("2026-11-01_10-00-00.csv", "2026-12-02_08-00-00.csv", "2026-12-03_19-37-12.csv", "battery.csv"), names)
            LogDirs.dropEmptyFolders(root)
            assertEquals(listOf("52521A4007", "6202154007"), LogDirs.carFolders(root).map { it.name })
            // a folder with a file in it stays, even a file that is no CSV
            File(root, "6202154007/2026-12-03_19-37-12.csv").delete()
            File(root, "6202154007/note.txt").writeText("x")
            LogDirs.dropEmptyFolders(root)
            assertTrue(File(root, "6202154007").exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun theLoggerWritesTheCarFirstAndTheButtonsAreWired() {
        val dir = File("src/main/java/com/o2z/subidash/light")
        val svc = File(dir, "service/EcuService.kt").readText().replace("\r\n", "\n")
        // the logger lives in its own file since the extraction from EcuService.kt
        val logger = File(dir, "service/CsvLogger.kt").readText().replace("\r\n", "\n")
        // the lines of the car, then the header of the table
        assertTrue(logger.indexOf("LogDirs.preface(") in 1 until logger.indexOf("LogColumns.header("))
        assertTrue(svc.contains("LogDirs.dirFor(this, rom)"))
        // The sensor metadata and car identity come from the service. CsvRecordersTest exercises both outputs.
        assertTrue(svc.contains("Repo.ecuInit.value?.romId"))
        // the gearbox of the settings reaches the preface
        assertTrue(svc.contains("EcuIds.car(this, it) }, layout.gearbox,"))
        assertTrue(logger.contains("LogDirs.preface(romId, vin, car, gearbox)"))
        assertTrue(svc.contains("CsvRecorders(Repo.recording, Repo.logFile, Repo.episodeFile"))
        assertTrue(svc.contains("recorders.close()"))
        // logs stay local: saving/sharing is available, developer upload is not
        val view = File(dir, "ui/LogViewer.kt").readText()
        assertFalse(view.contains("IconTap(Lucide.Send"))
        assertFalse(view.contains("if (!writing) Chip(\"Отправить разработчику\""))
        // CsvRecordersTest exercises the flush and byte boundary for both recorders.
        assertTrue(view.contains("LogExports.run(file)"))
        assertTrue(view.contains("saveLog(ctx, file.name) { copyLog(file, it) }"))
        assertTrue(view.contains("withContext(Dispatchers.IO) { copyLogToDownloads("))
        assertTrue(view.contains("shareLogCopy(file,"))
        assertTrue(view.contains("MediaStore.Downloads.IS_PENDING, 1"))
        assertTrue(view.contains("MediaStore.Downloads.IS_PENDING, 0"))
        assertTrue(view.contains("resolver.delete(uri,"))
    }
}

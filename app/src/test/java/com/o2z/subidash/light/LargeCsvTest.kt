package com.o2z.subidash.light

import com.o2z.subidash.light.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.CheckedInputStream
import java.util.zip.CRC32

class LargeCsvTest {
    @get:Rule val folder = TemporaryFolder()

    private val epoch = 1_763_200_000_000L
    private fun row(i: Int) = "${100 * i},${800 + i % 5000},${epoch + 100 * i}"

    private fun log(): File = folder.newFile("trip.csv").apply {
        bufferedWriter().use { out ->
            out.appendLine("Time,rpm,epoch_ms")
            repeat(400_050) { out.appendLine(row(it)) }
        }
    }

    private fun checksum(file: File): Long {
        val crc = CRC32()
        CheckedInputStream(file.inputStream(), crc).use { input ->
            val buffer = ByteArray(8192)
            while (input.read(buffer) != -1) Unit
        }
        return crc.value
    }

    @Test fun fullLogIncludesBothEndsAndMiddle() {
        val file = log()
        val before = checksum(file)
        val data = readLog(file)
        assertEquals(400_050, data.t.size)
        for (i in listOf(0, 200_025, 399_999, 400_000, 400_049)) {
            assertEquals(i / 10.0, data.t[i], 0.0)
            assertEquals((800 + i % 5000).toFloat(), data.engineRpm!![i], 0f)
        }
        assertEquals(before, checksum(file))
    }

    private fun checkTrip(first: Int, count: Int) {
        val file = log()
        val before = checksum(file)
        val data = readLog(file, reportFromRow = first)
        assertEquals(count, data.t.size)
        assertEquals(epoch + 100 * first, data.startMs)
        val part = requireNotNull(data.csvWindow(data.t.indices))
        assertEquals(0.0, part.start, 0.0)
        assertEquals((count - 1) / 10.0, part.end, 0.0)
        assertEquals((first until 400_050).map(::row), part.rows)
        repeat(count) { i ->
            assertEquals(i / 10.0, data.t[i], 0.0)
            assertEquals((800 + (first + i) % 5000).toFloat(), data.engineRpm!![i], 0f)
        }
        assertEquals(before, checksum(file))
    }

    @Test fun tripAcrossOldLimit() = checkTrip(399_990, 60)
    @Test fun tripBeyondOldLimit() = checkTrip(400_000, 50)

    @Test fun seekAndExportBeyondTheLimitWithoutChangingTheRecording() {
        val file = log()
        val before = checksum(file)
        val index = indexLog(file, budget = 1_000_000)
        assertTrue(index.pages.size > 1)
        assertEquals(400_050, index.endRow)
        for (n in listOf(0, index.pages.size / 2, index.pages.lastIndex)) {
            val page = index.pages[n]
            val data = index.readPage(n)
            assertEquals(page.count, data.t.size)
            assertEquals(epoch, data.startMs)
            assertEquals(page.first / 10.0, data.t.first(), 0.0)
            assertEquals((page.first + page.count - 1) / 10.0, data.t.last(), 0.0)
            assertEquals((page.count - 1) / 10.0, data.duration, 1e-9)
            assertEquals((800 + page.first % 5000).toFloat(), data.engineRpm!!.first(), 0f)
        }
        val page = index.pages.last()
        val part = folder.newFile("tail.csv")
        part.bufferedWriter().use { index.writeWindow(page, (400_000 - page.first) until page.count, it) }
        assertEquals(listOf("Time,rpm,epoch_ms") + (400_000..400_049).map(::row), part.readLines())
        assertEquals(4.9, readLog(part).duration, 0.0)
        assertEquals(before, checksum(file))
    }

    @Test fun pagedReportKeepsTheTripOriginAndExactRows() {
        val file = folder.newFile("paged.csv")
        file.bufferedWriter().use { out ->
            out.appendLine("Time,rpm,epoch_ms")
            repeat(150) { out.appendLine(row(it)) }
        }
        val index = indexLog(file, reportFromRow = 30, budget = 3_000)
        assertTrue(index.pages.size > 1)
        val data = index.readPage(index.pages.lastIndex)
        val part = requireNotNull(data.csvWindow(data.t.indices))
        assertEquals((index.pages.last().first - 30) / 10.0, part.start, 0.0)
        assertEquals(11.9, part.end, 0.0)
        assertEquals(row(149), part.rows.last())
        assertEquals(epoch + 3000, data.startMs)
        assertThrows(java.io.IOException::class.java) { index.readWhole(emptyMap()) }
    }

    @Test fun oneRowNumberingForMetadataGapsReportAndScissors() {
        val file = folder.newFile("metadata.csv")
        val preface = listOf("# Gearbox: mt", "# Датчики", "Time,rpm,epoch_ms")
        val lines = preface + listOf(row(0), "", "incomplete", "\"one,field\"", row(1),
            "# break", "", "one", row(2), row(3))
        file.writeText("\uFEFF" + lines.joinToString("\r\n"))
        val index = indexLog(file, reportFromRow = 1)
        val data = index.readPage(0)
        assertEquals("mt", data.gearbox)
        assertEquals(3, data.t.size)
        assertFalse(data.connectSamples(0, 1, false))
        assertTrue(data.connectSamples(1, 2, false))
        assertEquals((1..3).map(::row), data.csvWindow(0..2)!!.rows)
        val part = folder.newFile("samples.csv")
        part.bufferedWriter().use { index.writeWindow(index.pages.single(), 0..1, it) }
        assertEquals(preface + listOf(row(1), "# break", row(2)), part.readLines())
        assertFalse(readLog(part).connectSamples(0, 1, false))
        assertTrue(readLog(file, reportFromRow = 4).t.isEmpty())
    }

    @Test fun utf8ClockAtMidnightAndQuotedFieldsSurviveBlockEdges() {
        val file = folder.newFile("midnight.csv")
        val header = "Время;RPM;Давление (bar)"
        val rows = listOf("23:59:59,950;1050;\"1,25\"", "00:00:00,050;1075;", "00:00:00,300;1090;\"1,5\"")
        val comment = "# " + "я".repeat(40_000)
        file.writeText((listOf(comment, header) + rows).joinToString("\r"))
        val index = indexLog(file)
        val data = index.readPage(0)
        assertArrayEquals(doubleArrayOf(0.0, 0.1, 0.35), data.t, 0.0)
        assertArrayEquals(floatArrayOf(125f, Float.NaN, 150f), data.series.last().v, 0f)
        val part = folder.newFile("clock.csv")
        part.bufferedWriter().use { index.writeWindow(index.pages.single(), 0..1, it) }
        assertEquals(listOf(comment, header) + rows.take(2), part.readLines())
    }

    @Test fun recordedBatteryTypesStaySeparate() {
        val file = folder.newFile("battery.csv")
        file.writeText("time,type,volts,extra\n0,resting,12.5,\n1,crank,10,450\n2,charging,14,25\n")
        val data = readLog(file)
        assertEquals(listOf("resting", "crank", "crank_s", "charging", "duty"), data.series.map { it.key })
        assertEquals(0.45f, data.series[2].v[1], 0.0001f)
        assertTrue(data.series[0].v[1].isNaN())
        assertEquals(25f, data.series.last().v[2], 0f)
    }

    @Test fun cancellationAndTruncationNeverYieldAPartialSegment() {
        val file = folder.newFile("changed.csv")
        file.writeText("Time,rpm,epoch_ms\n${row(0)}\n${row(1)}\n")
        val cancelled = kotlinx.coroutines.Job().apply { cancel() }
        assertThrows(java.util.concurrent.CancellationException::class.java) { indexLog(file, context = cancelled) }
        val index = indexLog(file)
        file.appendText(row(2) + "\n")
        assertEquals(2, index.readPage(0).t.size)
        file.writeText("Time,rpm,epoch_ms\n")
        assertThrows(java.io.IOException::class.java) { index.readPage(0) }
        assertThrows(java.io.IOException::class.java) {
            folder.newFile("partial.csv").bufferedWriter().use { index.writeWindow(index.pages.single(), 0..1, it) }
        }
    }

    @Test fun compareTwoWideLogsWithAllFiftyChannelsPopulated() {
        val keys = com.o2z.subidash.light.service.LogColumns.all.take(50).map { it.key }
        val values = (1..49).joinToString(",") { "${it + 10}.25" }
        fun wide(n: Int): LogData {
            val file = folder.newFile("wide-$n.csv")
            file.bufferedWriter().use { out ->
                out.appendLine(com.o2z.subidash.light.service.LogColumns.header(keys))
                repeat(n) { i -> out.appendLine("${100 * i},${1000 + i % 5000},$values,${epoch + 100 * i}") }
            }
            val start = System.nanoTime()
            val data = readLog(file)
            println("$n rows, ${file.length()} bytes, ${(System.nanoTime() - start) / 1_000_000} ms, heap limit ${Runtime.getRuntime().maxMemory()}")
            assertEquals(n, data.t.size)
            assertEquals(50, data.series.size)
            for (i in listOf(0, n / 2, n - 1)) {
                assertEquals(i / 10.0, data.t[i], 0.0)
                assertEquals((1000 + i % 5000).toFloat(), data.engineRpm!![i], 0f)
                assertEquals(12.25f, data.series[2].v[i], 0f)
            }
            return data
        }
        val first = wide(100_000)
        val second = wide(200_000)
        assertEquals(first.engineRpm!!.last(), second.engineRpm!!.last(), 0f)
    }
}

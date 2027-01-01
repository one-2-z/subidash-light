package com.o2z.subidash.light

import com.o2z.subidash.light.service.LogUpload
import com.o2z.subidash.light.service.ManualReport
import com.o2z.subidash.light.service.TripCsv
import com.o2z.subidash.light.ui.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LogSamplesTest {
    @Test fun onlyScheduledSamplesConnectAcrossShortBlankRowsWithinOneSession() {
        val file = File.createTempFile("sparse", ".csv")
        try {
            file.writeText("""Time,rpm,atf_c,epoch_ms
0,2000,65,1700000000000
100,2020,,1700000000100
200,2030,66,1700000000200
300,2040,,1700000000300
# ROM ID: next
400,2050,67,1700000000400
500,,,1700000000500
600,2060,68,1700000000600
700,2070,,1700000000700
3700,2080,69,1700000003700
3800,2090,,1700000003800
3900,2100,70,1700000013900
""")
            val data = readLog(file)
            val atf = data.series.single { it.key == "atf_c" }
            assertTrue(data.connectSamples(0, 2, scheduledChannel(atf.key)))
            assertFalse(data.connectSamples(0, 2, scheduledChannel("knock_deg")))
            for (start in listOf(2, 4, 6, 8)) assertFalse(data.connectSamples(start, start + 2, true))
            assertTrue(atf.v[1].isNaN())
            assertTrue(stats(atf.v, 1, 2)[0].isNaN())
            assertFalse(LogData(data.t, null, data.series).connectSamples(0, 2, true))
        } finally { file.delete() }
    }

    @Test fun boundariesAndMissingSamples() {
        val t = doubleArrayOf(0.0, 0.1, 0.2, 0.2, 0.5, 15.0)
        val v = floatArrayOf(-5f, Float.NaN, 4f, 8f, 99f, 10f)
        val window = logWindow(t, 0.1, 0.2)
        assertEquals(1..3, window)
        assertEquals(window, logWindow(t, 0.1, 0.49))
        assertArrayEquals(floatArrayOf(4f, 6f, 8f), stats(v, window.first, window.last + 1), 0f)
        assertTrue(logWindow(t, 0.3, 0.4).isEmpty())
        assertNull(cursorRow(t, 0.31, logWindow(t, 0.3, 0.4)))
        assertNull(cursorRow(t, 0.8, t.indices))
        assertTrue(v[cursorRow(t, 0.1, t.indices)!!].isNaN())
    }

    @Test fun reportUsesOnlyTheViewedRowsOfThisTrip() {
        val file = File.createTempFile("trip", ".csv")
        try {
            val recording = Any()
            val source = TripCsv(file, firstRow = 1, session = recording, sinceMs = 1000L)
            assertTrue(source.belongsTo(recording, 1000L))
            assertFalse(source.belongsTo(Any(), 1000L))
            assertFalse(source.belongsTo(recording, 900L))
            file.writeText("""# Car: private
                |Time,rpm,gps_lat,boost_kpa,epoch_ms
                |900,700,,8,900
                |1000,800,,10,1000
                |# ignored
                |incomplete
                |1100,1200,12.345678,24,1100
                |1200,1250,,25,1200
                |1200,1300,,26,1200
                |1300,1400,,27,1300
            """.trimMargin())
            val data = readLog(source.file, reportFromRow = source.firstRow)
            val rows = logWindow(data.t, 0.1, 0.2)
            file.writeText("Time,rpm,epoch_ms\n0,9999,2000\n")
            val part = requireNotNull(data.csvWindow(rows))
            val report = ManualReport(emptyList(), "", csv = part)
            val preview = LogUpload.prepare("sys", "header", "", emptySet(), manual = report).text
            assertEquals("CSV (3)\nTime,rpm,boost_kpa,epoch_ms\n1100,1200,24,1100\n" +
                "1200,1250,25,1200\n1200,1300,26,1200", preview.substringAfter("header").trim())
            assertEquals("", report.copy(csv = null).section())
            assertNull(data.csvWindow(logWindow(data.t, 0.21, 0.29)))
        } finally {
            file.delete()
        }
    }

    @Test fun comparisonRetriesTheSameFileAfterFailureAndIgnoresSupersededReads() {
        val file = File.createTempFile("retry", ".csv")
        try {
            val comparison = LogComparison()
            fun select() = ComparisonRequest.Local(file).also { comparison.select(it) }
            val first = select()
            comparison.complete(first, Result.failure(java.io.IOException("read failed")))
            assertNotNull(comparison.failure)
            assertNull(comparison.pending)

            val slow = select()
            assertNull(comparison.failure)
            val retry = select()
            comparison.complete(slow, Result.failure(java.io.IOException("late failure")))
            assertSame(retry, comparison.pending)
            assertNull(comparison.failure)

            file.writeText("Time (s),RPM\n0,800\n1,1200\n")
            comparison.complete(retry, Result.success(file.name to readLog(file)))
            assertArrayEquals(floatArrayOf(800f, 1200f), comparison.loaded!!.second.engineRpm, 0f)
            assertNull(comparison.pending)
        } finally {
            file.delete()
        }
    }

    @Test fun compareRequiresNamedClocksAndMatchingSignals() {
        val f = File.createTempFile("comparison", ".csv")
        try {
            f.writeText("Engine Speed(rpm),Boost(psi)\n800,1\n900,2\n")
            val noClock = readLog(f)
            assertFalse(noClock.hasTime)
            assertEquals(2, noClock.series.size)
            f.writeText("Time (msec),Engine Speed(rpm),Boost(psi),MAP(kPa)\n0,1000,2,115\n8,1200,3,122\n")
            val rr = readLog(f)
            assertEquals(0.008, rr.duration, 0.0)
            assertNotNull(rr.engineRpm)
            assertNull(matchingSeries(rr.series[1], listOf(rr.series.last())))
            f.writeText("time,rpm,boost_kpa,t_ms\n2026-01-01 10:00:00,1000,14,0\n2026-01-01 10:00:00,1200,21,24\n")
            val old = readLog(f)
            assertEquals(0.024, old.duration, 0.0)
            assertNotNull(old.startMs)
            assertSame(rr.series.first(), matchingSeries(old.series.first(), rr.series))
            f.writeText("Time (s);RPM;Engine Speed(rpm)\n1;900;950\nbad;950;980\n")
            assertFalse(readLog(f).hasTime)
            assertNull(readLog(f).engineRpm)
            assertEquals(0..0, logWindow(doubleArrayOf(0.3), 0.2 + 0.1, 0.4))
        } finally {
            f.delete()
        }
    }

    @Test fun clocksAndDeclaredUnits() {
        val f = File.createTempFile("viewer", ".csv")
        try {
            f.writeText("RPM,Time (s),Boost (psi),Unknown\n1000,0,10,15\n1400,30,,18\n")
            val external = readLog(f)
            assertEquals(30.0, external.duration, 0.0)
            assertEquals(1400f, external.engineRpm!![1], 0f)
            assertEquals(68.94757f, external.series[1].v[0], 0.001f)
            assertTrue(external.series[1].v[1].isNaN())
            assertFalse(comparableUnit(external.series[2].unit))
            f.writeText("Time,rpm,boost_bar,epoch_ms\n0,900,0.4,1763200000000\n8,901,,1763200000008\n")
            val own = readLog(f)
            assertEquals(0.008, own.duration, 0.0)
            assertEquals(1763200000000L, own.startMs)
            assertEquals("кПа", own.series.last().unit)
            assertEquals(40f, own.series.last().v[0], 0f)
            f.writeText("Время (мс);Обороты (об/мин);Температура [°F]\n0;800;68,0\n5;900;86,0\n")
            val other = readLog(f)
            assertEquals(0.005, other.duration, 0.0)
            assertEquals(30f, other.series[1].v[1], 0.001f)
            assertNotNull(other.engineRpm)
        } finally {
            f.delete()
        }
    }
}

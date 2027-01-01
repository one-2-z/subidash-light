package com.o2z.subidash.light

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import com.o2z.subidash.light.data.GpsFix
import com.o2z.subidash.light.data.MORE_VALUES
import com.o2z.subidash.light.data.SampleLog
import com.o2z.subidash.light.data.TripState
import com.o2z.subidash.light.service.GuardState
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.TcuSnapshot
import com.o2z.subidash.light.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LogPlotTest {
    @get:Rule val folder = TemporaryFolder()

    private data class Bucket(val x: Float, val low: Float, val high: Float, val start: Boolean)

    private fun LogData.buckets(s: LogSeries, width: Float, left: Double, right: Double): List<Bucket> {
        val rows = logWindow(t, left, right)
        return buildList {
            forEachPlotBucket(s, rows.first, rows.last + 1, left, right, width) { x, low, high, start ->
                add(Bucket(x, low, high, start))
            }
        }
    }

    @Test fun peaksInOnePixelAndFocusedRowsKeepTheirOwnValues() {
        val t = doubleArrayOf(0.0, 0.1, 0.1, 0.1, 0.2, 1.0)
        val s = LogSeries("rpm", "", "", "", floatArrayOf(10f, -20f, 11f, 80f, 7f, 4f))
        val d = LogData(t, null, listOf(s))
        assertEquals(listOf(Bucket(0f, -20f, 80f, true), Bucket(4f, 4f, 4f, false)), d.buckets(s, 4f, 0.0, 1.0))
        val rows = logWindow(t, 0.1, 0.2)
        assertEquals(11f, s.v[logCursor(t, rows, 0.1, 2)!!], 0f)
        assertEquals(listOf(Bucket(0f, -20f, 80f, true), Bucket(8f, 7f, 7f, false)), d.buckets(s, 8f, 0.1, 0.2))
        assertTrue(d.buckets(s, 8f, 0.4, 0.9).isEmpty())
        assertEquals(listOf(Bucket(0f, 4f, 4f, true)), d.buckets(s, 8f, 1.0, 2.0))
    }

    @Test fun disconnectedSegmentsAndEventsAtTheSamePixelStaySeparate() {
        val t = doubleArrayOf(0.0, 0.1, 0.2, 0.3, 0.4, 8.0, 8.1)
        val s = LogSeries("x", "", "", "", floatArrayOf(4f, Float.NaN, 9f, Float.POSITIVE_INFINITY, 5f, 2f, 3f))
        val d = LogData(t, null, listOf(s))
        assertEquals(listOf(Bucket(0f, 4f, 4f, true), Bucket(0f, 9f, 9f, true),
            Bucket(0f, 5f, 5f, true), Bucket(0f, 2f, 3f, true)), d.buckets(s, 2f, 0.0, 10.0))
        val journal = LogData(t, null, listOf(s), knockDates = List(t.size) { "" })
        assertEquals(5, journal.buckets(s, 2f, 0.0, 10.0).count { it.start })
        assertNull(logCursor(t, t.indices, 1.0, null))
    }

    @Test fun scheduledBlanksConnectOnlyWithinContinuousFrames() {
        val ms = LongArray(5) { it * 100L }
        val breaks = BooleanArray(5).apply { this[3] = true }
        val s = LogSeries("atf_c", "", "", "", floatArrayOf(1f, Float.NaN, 4f, Float.NaN, 2f))
        val t = DoubleArray(5) { ms[it] / 1000.0 }
        val d = LogData(t, null, listOf(s), continuity = LogContinuity(ms, ms, breaks, BooleanArray(5)))
        assertEquals(listOf(Bucket(0f, 1f, 4f, true), Bucket(0f, 2f, 2f, true)), d.buckets(s, 2f, 0.0, 1.0))
        assertEquals(3, LogData(t, null, listOf(s)).buckets(s, 2f, 0.0, 1.0).size)
        assertTrue(s.v[logCursor(t, t.indices, 0.1, null)!!].isNaN())
    }

    @Test fun fourLongSeriesKeepExtremaAndUseTheUnthinnedCursor() {
        val n = 400_050
        val t = DoubleArray(n) { it / 10.0 }
        val series = List(4) { j ->
            val values = FloatArray(n) { j.toFloat() }
            values[400_002] = 900f + j
            values[400_003] = -10f - j
            LogSeries("s$j", "", "", "", values)
        }
        val d = LogData(t, null, series)
        for ((j, s) in series.withIndex()) {
            val line = d.buckets(s, 1000f, 0.0, t.last())
            assertEquals(501, line.size)
            assertEquals(1, line.count { it.start })
            assertEquals(900f + j, line.maxOf { it.high }, 0f)
            assertEquals(-10f - j, line.minOf { it.low }, 0f)
            for (row in 399_950 until n) {
                assertEquals(row, logCursor(t, t.indices, t[row], null))
            }
        }
    }

    @Test fun listingKeepsCarOrderSizesAndLooseFilesAcrossRefreshes() {
        val root = folder.root
        val a = folder.newFolder("A")
        val b = folder.newFolder("B")
        folder.newFolder("empty")
        folder.newFile(".journal-in-progress")
        val loose = folder.newFile("battery.csv").apply { writeText("123") }
        val first = File(a, "a.csv").apply { writeText("1") }
        val second = File(a, "b.csv").apply { writeText("22") }
        val active = File(b, "a.csv").apply { writeText("4444") }
        for (f in listOf(first, second, active)) assertTrue(f.setLastModified(1_700_000_000_000L))
        val before = readLogListing(root) { it }
        assertEquals(4, before.count)
        assertEquals(10L, before.bytes)
        assertEquals(listOf(second, first, active, loose), before.rows.filterIsInstance<LogListRow.Item>().map { it.file })
        active.appendText("5")
        assertTrue(active.setLastModified(1_700_000_030_000L))
        assertTrue(second.delete())
        val after = readLogListing(root) { it }
        assertEquals(3, after.count)
        assertEquals(9L, after.bytes)
        assertEquals(LogListRow.Head("B", 1), after.rows.first())
        assertEquals(LogListRow.Item(active, 5L), after.rows[1])
        assertEquals(10L, before.bytes)
    }
}

class ChartHistoryTest {
    @Test fun resumedChartRepaintsOnceThenFreezesTheNewPlateau() {
        var time = 0L
        val log = SampleLog<Float>(32) { time }
        val line = ChartLines.Line("rpm", Color.Red, 32)
        val chart = ChartLines(listOf(line), 1000, 100)
        val read = listOf<(Float) -> Float?>({ it })
        fun add(v: Float) { time += 100; log.add(v) }
        fun draw() { while (ChartPainter.step(0.016f)) Unit }
        try {
            repeat(20) { add(800f) }
            chart.take(log, read)
            draw()
            val previous = chart.paintTurn.intValue
            repeat(15) { add(2000f) }
            chart.take(log, read, resumed = true)
            draw()
            val edge = time - 100
            assertEquals(edge, chart.edgeMs())
            assertEquals(2000f, line.ring.at(edge), 0f)
            assertEquals(2, chart.samples.intValue)
            assertEquals(previous + 1, chart.paintTurn.intValue)
            repeat(10) { add(2000f); chart.take(log, read); draw() }
            assertEquals(edge, chart.edgeMs())
            assertEquals(previous + 1, chart.paintTurn.intValue)
            // No samples during this stop, but the previous ten did advance the log's clock.
            chart.take(log, read, resumed = true)
            assertEquals(time - 100, chart.edgeMs())
        } finally {
            ChartPainter.drop(chart)
            SmoothDriver.drop(chart)
        }
    }

    @Test fun strictSuffixMatchesReferenceAcrossWrapClearAndTiedClocks() {
        var now = 123L
        for (capacity in listOf(1, 7, 300, 600)) {
            val log = SampleLog<Int>(capacity) { now }
            val expected = ArrayDeque<Pair<Long, Int>>()
            repeat(capacity * 3 + 5) { value ->
                if (value == capacity + 2) {
                    log.clear()
                    expected.clear()
                    now = 0L
                }
                now += value % 3
                log.add(value)
                val stamp = maxOf(now, (expected.lastOrNull()?.first ?: -1L) + 1)
                expected.addLast(stamp to value)
                if (expected.size > capacity) expected.removeFirst()
                if (value % 31 == 0 || value < 4 || value == capacity + 2) {
                    for (after in listOf(-1L, stamp, stamp + 10, stamp - 1, stamp - capacity / 2, expected.first().first)) {
                        val actual = mutableListOf<Pair<Long, Int>>()
                        log.since(after) { t, x -> actual += t to x }
                        assertEquals(expected.filter { it.first > after }, actual)
                    }
                }
            }
        }
    }

    @Test fun catchUpAfterPauseAndClearDropsOldValuesAndReadsOnlyNewOnes() {
        var now = 1000L
        val log = SampleLog<Int>(3) { now++ }
        val line = ChartLines.Line("test", Color.Red, 3)
        val chart = ChartLines(listOf(line), 1000L, 100L)
        val seen = mutableListOf<Int>()
        val read = listOf<(Int) -> Float?>({ seen += it; it.takeIf { n -> n > 0 }?.toFloat() })
        log.add(1)
        chart.take(log, read)
        chart.take(log, read)
        assertEquals(listOf(1), seen)
        assertTrue(chart.hasData.value)
        for (i in 2..6) log.add(i)
        chart.take(log, read)
        assertEquals(listOf(1, 4, 5, 6), seen)
        repeat(2) { log.add(0) }
        chart.take(log, read)
        assertTrue(chart.hasData.value)
        log.add(0)
        chart.take(log, read)
        assertFalse(chart.hasData.value)
        log.add(10)
        chart.take(log, read)
        log.clear()
        now = 2L
        log.add(0)
        chart.take(log, read)
        assertEquals(1, line.ring.size)
        assertFalse(chart.hasData.value)
        assertEquals(2L, line.ring.newestMs)
    }

    @Test fun homeMetricsShareOneFrameAndFollowAllFiveSources() {
        val live = mutableStateOf(EcuSnapshot(rpm = 750))
        val tcu = mutableStateOf<TcuSnapshot?>(null)
        val trip = mutableStateOf(TripState())
        val gps = mutableStateOf<GpsFix?>(null)
        val guard = mutableStateOf(GuardState())
        val home = homeMetricState(live, tcu, trip, gps, guard)
        val first = home.value
        fun read(id: String) = Metrics.of(id, emptyList())!!.read(home.value)
        assertEquals(750f, read("rpm"))
        assertNull(read("gear"))
        assertSame(first, home.value)
        live.value = EcuSnapshot(rpm = 1900, speedKmh = 45)
        tcu.value = TcuSnapshot(gear = 3)
        trip.value = TripState(fuelLeftL = 18.0)
        gps.value = GpsFix(1f, 270.0, 1f, 5, 1000L)
        guard.value = GuardState(fbkc = -2f)
        assertEquals(1900f, read("rpm"))
        assertEquals(3f, read("gear"))
        assertEquals(18f, read("fuelLeft"))
        assertEquals(270f, read("altitude"))
        assertEquals(-2f, read("fbkc"))
        val full = MetricCtx(live.value, tcu.value, trip.value, gps.value, guard.value,
            mapOf("P1" to 100.0), lc1Afr = 13f, lc1Lambda = 0.9f)
        for (id in MORE_VALUES) assertEquals(id, Metrics.of(id, emptyList())!!.read(full), read(id))
        tcu.value = null
        guard.value = GuardState()
        assertNull(read("gear"))
        assertNull(read("fbkc"))
    }
}

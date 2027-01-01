package com.o2z.subidash.light.service

import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import com.o2z.subidash.light.data.*
import com.o2z.subidash.light.ssm.*
import com.o2z.subidash.light.ui.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileWriter
import java.io.StringWriter
import java.io.Writer
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Stage 6.1. Assertions specify the desired behaviour, including for currently reproducible failures. */
class OptimizationAuditTest {
    @get:Rule val tmp = TemporaryFolder()
    private val rpm = LogColumns.all.single { it.key == "rpm" }
    private fun row(ms: Long, value: Int) = LogRow(EcuSnapshot(timeMs = ms, rpm = value), null, null, null, GuardState())
    private fun param() = RrParam("E9001", RrParam.Kind.EXT, 1, "Test", "Test", "", 300, 1, -1,
        "V", "0", "", RrExpr.parse("x"), emptyList(), emptyMap())

    @Test fun pollRecordRotateExportPagePlotAndReport() = runBlocking {
        val p = param()
        val selected = listOf(p)
        val watch = TelemetrySelection(RrDefinitions.from(selected), selected)
        val cache = CsvSchemaCache({ emptyMap() }) { TelemetryProvenance() }
        val choice = CsvChoice(setOf(p.id), LogColumns.all.map { it.key }.toSet() - rpm.key)
        val state = MutableStateFlow(Recording())
        val main = MutableStateFlow<String?>(null)
        val clip = MutableStateFlow<String?>(null)
        val outputs = CsvRecorders(state, main, clip, { f, episode ->
            CsvLogger(tmp.root, extras = f.layout.extras, columns = f.columns, episode = episode)
        }, { error("writer failed") })
        val base = System.currentTimeMillis() + 5000
        fun record(i: Int, session: Long = 1L) {
            val t = 100L * i
            val raw = if (i == 6) byteArrayOf() else byteArrayOf(i.toByte())
            val values = watch.decodeFresh(watch.addresses, raw, setOf(p.addr), t, 200)
            val vehicle = LogVehicle(session, "TEST", "")
            val schema = cache.resolve(CsvSchemaCache.Key(vehicle, choice, selected, emptyMap(), emptySet(), "at", 1, 1, "stock"))
            outputs.record(vehicle, true, true) {
                CsvFrame(row(base + t, 700 + i), values, choice, schema.layout, schema.columns, t)
            }
        }
        try {
            record(0)
            state.value = state.value.toggleEpisode()
            for (i in 1..11) record(i)
            val file = tmp.root.resolve(main.value!!)
            val episode = tmp.root.resolve(clip.value!!)
            val old = state.value.session
            val out = object : ByteArrayOutputStream() {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    // The copy must not hold the recorder lock during the potentially slow write.
                    val worker = Executors.newSingleThreadExecutor()
                    try {
                        worker.submit { record(12); record(13, 2) }.get(5, TimeUnit.SECONDS)
                    } finally { worker.shutdownNow() }
                    super.write(b, off, len)
                }
            }
            copyLog(file, out)
            assertNotSame(old, state.value.session)
            assertNull(clip.value)
            assertEquals(12, readLog(episode).t.size)
            assertEquals(13, readLog(file).t.size)
            val exported = tmp.newFile("export.csv").also { it.writeBytes(out.toByteArray()) }
            val index = indexLog(exported, budget = 4 * 52L)
            assertEquals(3, index.pages.size)
            val data = index.readPage(1)
            assertArrayEquals(doubleArrayOf(.4, .5, .6, .7), data.t, 0.000001)
            val series = data.series.single { it.key.startsWith(p.id) }
            assertTrue(series.v[2].isNaN())
            val rows = logWindow(data.t, .4, .7)
            val peaks = mutableListOf<Float>()
            data.forEachPlotBucket(series, rows.first, rows.last + 1, .4, .7, 500f) { _, _, hi, _ -> peaks.add(hi) }
            assertEquals(listOf(4f, 5f, 7f), peaks)
            assertEquals(2, logCursor(data.t, rows, .6, null))
            val window = tmp.newFile("window.csv")
            window.bufferedWriter().use { index.writeWindow(index.pages[1], rows, it) }
            val report = readLog(exported, reportFromRow = 4).csvWindow(0..3)!!
            assertEquals(report.rows, window.readLines().takeLast(4))
            outputs.close()
            assertNull(main.value)
        } finally {
            outputs.close()
            RrValueAge.clear(listOf(p.id))
        }
    }

    @Test fun selectedJournalRowsSurviveTrimOrExportIsRejected() {
        val j = EventJournal.KNOCK
        val file = tmp.newFile(j.filename)
        val header = "time,duration_s,max_pull_deg,rpm,load_g_rev"
        fun event(i: Int) = "2026-12-01 00:00:00,1.0,2.0,${1000 + i},0.8"
        file.bufferedWriter().use { w ->
            w.appendLine(header)
            for (i in 0..j.keep) w.appendLine(event(i))
        }
        val source = indexLog(file)
        val before = source.readPage(0).engineRpm!![0]
        assertTrue(j.trim(file))
        for (i in 1..2) j.change { EventJournal.appendRow(file, header, event(j.keep + i)) }
        assertTrue(file.length() > source.length)
        val output = StringWriter()
        try {
            output.buffered().use { source.writeWindow(source.pages.single(), 0..1, it) }
        } catch (e: java.io.IOException) {
            assertEquals(CSV_CHANGED, e.message)
            return
        }
        val after = output.toString().lines()[1].split(',')[3].toFloat()
        assertEquals("rpm in the saved window must match the plot", before, after, 0f)
    }

    @Test fun aLivePageNeverShowsHalfOfTheNextRpm() {
        val partial = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val worker = Executors.newSingleThreadExecutor()
        val logger = CsvLogger(tmp.root, columns = listOf(rpm)) { file ->
            object : Writer() {
                val delegate = FileWriter(file)
                override fun write(cbuf: CharArray, off: Int, len: Int) {
                    val text = String(cbuf, off, len)
                    if (",3456," in text) {
                        val at = text.indexOf(",3456,") + 3
                        delegate.write(text.take(at))
                        delegate.flush()
                        partial.countDown()
                        check(finish.await(5, TimeUnit.SECONDS))
                        delegate.write(text.drop(at))
                    } else delegate.write(text)
                }
                override fun flush() = delegate.flush()
                override fun close() = delegate.close()
            }
        }
        try {
            val now = System.currentTimeMillis() + 1000
            logger.write(row(now, 1200))
            assertTrue(CsvLogger.flushOpen(logger.file))
            val write = worker.submit { logger.write(row(now + 100, 3456)) }
            assertTrue(partial.await(5, TimeUnit.SECONDS))
            val shown = indexLog(logger.file).readPage(0).engineRpm!!.toList()
            finish.countDown()
            write.get(5, TimeUnit.SECONDS)
            logger.flush()
            assertEquals(listOf(1200f, 3456f), readLog(logger.file).engineRpm!!.toList())
            assertTrue("plotted RPM: $shown", shown == listOf(1200f) || shown == listOf(1200f, 3456f))
        } finally {
            finish.countDown()
            worker.shutdownNow()
            logger.close()
        }
    }

    @Test fun cancellationDuringJournalCopyReleasesAllGuards() = runBlocking {
        val j = EventJournal.BATTERY
        val f = tmp.newFile(j.filename)
        f.writeText("time,volts\n" + "2026-12-01 00:00:00,12.4\n".repeat(j.keep + 1))
        val pending = tmp.newFile("pending")
        val task = launch(start = CoroutineStart.LAZY) {
            val job = currentCoroutineContext().job
            LogExports.run(f) {
                writePendingLog(open = { object : ByteArrayOutputStream() {
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        assertFalse(j.trim(f))
                        job.cancel()
                    }
                } }, publish = { error("published after cancellation") }, discard = { pending.delete() }) { copyLog(f, it) }
            }
        }
        task.start()
        task.join()
        assertTrue(task.isCancelled)
        assertFalse(LogExports.busy(f))
        assertFalse(pending.exists())
        assertTrue(j.trim(f))
    }

    @Test fun parallelUsbEventsAndRepeatedStopLeaveNoReceiverBehind() = runBlocking {
        val d = ScreenDiscovery()
        repeat(100) {
            val waiter = launch(start = CoroutineStart.UNDISPATCHED) { d.awaitScan(true) }
            waiter.cancelAndJoin()
            coroutineScope { repeat(4) { launch(Dispatchers.Default) { repeat(100) { d.changed() } } } }
            withTimeout(1000) { d.awaitScan(true) }
            val next = launch(start = CoroutineStart.UNDISPATCHED) { d.awaitScan(true) }
            assertTrue(next.isActive)
            next.cancelAndJoin()
        }
    }

    @Test fun historyCatchUpAfterStopRepaintsANewPlateau() {
        var t = 0L
        val log = SampleLog<Float>(300) { t }
        val line = ChartLines.Line("rpm", Color.Red, 300)
        val chart = ChartLines(listOf(line), 60_000L, 600L)
        val read = listOf<(Float) -> Float?>({ it })
        fun add(v: Float) { t += 250; log.add(v) }
        try {
            repeat(260) { add(800f) }
            chart.take(log, read)
            ChartPainter.step(0.016f)
            val before = chart.samples.intValue
            val oldEdge = chart.edgeMs()
            val oldPaint = chart.paintTurn.intValue
            repeat(280) { add(2000f) } // no take() while the Activity is stopped
            chart.take(log, read)
            repeat(10) { add(2000f); chart.take(log, read); ChartPainter.step(0.016f) }
            assertEquals(2000f, line.ring.last, 0f)
            assertTrue("samples $before -> ${chart.samples.intValue}; edge $oldEdge -> ${chart.edgeMs()}; " +
                "paint $oldPaint -> ${chart.paintTurn.intValue}", chart.samples.intValue > before && chart.edgeMs() > oldEdge)
        } finally {
            ChartPainter.drop(chart)
            SmoothDriver.drop(chart)
        }
    }

    @Test fun speedWindowRemainsBoundedAfterClockRollback() {
        val field = Motion::class.java.getDeclaredField("speeds").apply { isAccessible = true }
        fun count() = (field.get(Motion) as Collection<*>).size
        val original = Repo.motion.value
        try {
            Motion.resetSession()
            val snap = EcuSnapshot(speedKmh = 60)
            val base = 1_800_000_000_000L
            repeat(100) { Motion.process(snap, null, base + it * 100) }
            val normal = count()
            repeat(6000) { Motion.process(snap, null, base - 3_600_000L + it * 100) }
            val rollback = count()
            Motion.resetSession()
            assertEquals(0, count())
            assertEquals("10 Hz, 800 ms history", normal, rollback)
        } finally { Motion.resetSession(); Repo.motion.value = original }
    }

    @Test fun lateInitializationCannotRetainDestroyedOwnerWithoutSensor() = runBlocking {
        // A service initialization already running on IO may reach Motion.start after cancel + stop.
        val ctx = object : ContextWrapper(null) {
            override fun getSystemService(name: String): Any? = null
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val cls = SharedPreferences::class.java
                return Proxy.newProxyInstance(cls.classLoader, arrayOf(cls)) { _, method, args ->
                    when (method.name) {
                        "getBoolean" -> true
                        "contains" -> false
                        else -> args?.lastOrNull()
                    }
                } as SharedPreferences
            }
        }
        val settings = Repo::class.java.getDeclaredField("settings").apply { isAccessible = true }
        val owner = Motion::class.java.getDeclaredField("owner").apply { isAccessible = true }
        val oldSettings = settings.get(Repo)
        val oldMotion = Repo.motion.value
        // Bypass the real device's display/telephony detection in Settings' constructor.
        val phone = Class.forName("com.o2z.subidash.light.MainActivityKt")
            .getDeclaredField("phoneKnown").apply { isAccessible = true }.get(null)
        val known = phone.javaClass.getDeclaredField("known").apply { isAccessible = true }
        val oldPhone = known.get(phone)
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        try {
            known.set(phone, false)
            settings.set(Repo, Settings(ctx))
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val init = scope.async {
                started.countDown()
                check(resume.await(5, TimeUnit.SECONDS))
                Motion.start(ctx, ctx)
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            scope.cancel()
            Motion.stop(ctx)
            resume.countDown()
            init.join()
            assertTrue(init.isCompleted)
            assertNotSame("Motion.owner still references the destroyed service", ctx, owner.get(Motion))
        } finally {
            resume.countDown()
            Motion.stop(ctx)
            Repo.motion.value = oldMotion
            settings.set(Repo, oldSettings)
            known.set(phone, oldPhone)
        }
    }

    @Test fun sameDefinitionReissuedByCatalogPreservesProvenance() {
        val rom = "1234567800"
        val sibling = "1234567900"
        val base = mapOf(sibling to listOf(param()))
        val watch = TelemetryWatch(ContextWrapper(null), SsmClient.ECU, false, {}, {})
        val catalog = TelemetryWatch::class.java.getDeclaredField("catalog").apply { isAccessible = true }
        val expected = TelemetryProvenance(source = TelemetrySource.ROMRAIDER_SIBLING_FALLBACK)
        val cache = CsvSchemaCache({ emptyMap() }, watch::provenanceFor)
        val old = Repo.rrPolled.value
        fun publishAndResolve(): TelemetryProvenance {
            val p = RomRaider.extendedForRom(rom, base, base.keys).single()
            val endpoint = TelemetryEndpoint.ECU
            catalog.set(watch, TelemetryEndpointCatalog(endpoint, rom, "ABCDEF",
                listOf(TelemetryCatalogEntry(endpoint, p, expected))))
            assertEquals(expected, watch.provenanceFor(p))
            cache.clear()
            Repo.rrPolled.value = listOf(p)
            return cache.resolve(CsvSchemaCache.Key(LogVehicle(1, rom, ""), CsvChoice(setOf(p.id), emptySet()),
                Repo.rrPolled.value, emptyMap(), emptySet(), "mt", 1, 1, "stock")).layout.sources.single()
        }
        try {
            assertEquals(expected, publishAndResolve())
            assertEquals(expected, publishAndResolve())
        } finally { Repo.rrPolled.value = old }
    }

    @Test fun resetOfMaximaIsNotLostToConcurrentSample() {
        val oldMotion = Repo.motion.value
        val oldValues = Repo.rrValues.value
        val reading = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val worker = Executors.newSingleThreadExecutor()
        try {
            Motion.resetSession()
            Repo.motion.value = MotionState(maxAccel = 1f)
            Repo.rrValues.value = object : AbstractMap<String, Double>() {
                override val size = 1
                override val entries: Set<Map.Entry<String, Double>>
                    get() {
                        // Motion.process has already read the old MotionState here.
                        reading.countDown()
                        check(resume.await(5, TimeUnit.SECONDS))
                        return mapOf("P172" to 0.0).entries
                    }
            }
            val sample = worker.submit { Motion.process(EcuSnapshot(), null, 1000) }
            assertTrue(reading.await(5, TimeUnit.SECONDS))
            Motion.resetMax()
            assertEquals(0f, Repo.motion.value.maxAccel, 0f)
            resume.countDown()
            sample.get(5, TimeUnit.SECONDS)
            assertEquals("sample with no acceleration restored the reset peak", 0f, Repo.motion.value.maxAccel, 0f)
        } finally {
            resume.countDown()
            worker.shutdownNow()
            Motion.resetSession()
            Repo.motion.value = oldMotion
            Repo.rrValues.value = oldValues
        }
    }

    @Test fun guardTreatsRotatingSamplesConflictsAndExpirySeparately() {
        val p = param()
        val watch = TelemetrySelection(RrDefinitions.from(listOf(p)), listOf(p))
        try {
            val read = watch.decodeFresh(watch.addresses, byteArrayOf(14), setOf(p.addr), 500L, 100L)
            val partial = watch.decodeFresh(watch.addresses, byteArrayOf(19), emptySet(), 550L, 100L)
            assertTrue(partial.isEmpty())
            val guard = GuardReadings(partial, read, emptySet(), 600L)
            assertNull(guard[p.id])
            assertEquals(14.0, guard.live(p.id)!!, 0.0)
            assertNull(GuardReadings(null, read, setOf(p.id), 600L)[p.id])
            assertNull(GuardReadings(null, read, emptySet(), 601L)[p.id])
        } finally {
            RrValueAge.clear(listOf(p.id))
        }
    }
}

package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.Recording
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ui.logLabel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class CsvRecordersTest {
    @get:Rule val folder = TemporaryFolder()
    private val control = Repo.recording
    private val previous = control.value
    private val main = MutableStateFlow<String?>(null)
    private val episode = MutableStateFlow<String?>(null)
    private val car = LogVehicle(1L, "ABC", "")
    private var generated = 0
    private var errors = 0
    private var failEpisode = false
    private val outputs = CsvRecorders(control, main, episode, { sample, clip ->
        if (clip && failEpisode) throw IOException("test")
        CsvLogger(folder.root, romId = sample.layout.vehicle.rom, gearbox = sample.layout.gearbox,
            columns = sample.columns, episode = clip)
    }, { errors++ })

    @After fun reset() {
        outputs.close()
        control.value = previous
    }

    private fun send(ms: Long, running: Boolean = true, enabled: Boolean = true, vehicle: LogVehicle = car,
                     hideRpm: Boolean = false) {
        outputs.record(vehicle, running, enabled) {
            generated++
            val rpm = if (running) 1000 + ms.toInt() else 0
            val row = LogRow(EcuSnapshot(timeMs = ms, rpm = rpm), null, null, null, GuardState())
            val columns = if (hideRpm) emptyList() else listOf(LogColumn("rpm", "", "") { it.s.rpm.toString() })
            val layout = CsvLayout(vehicle, emptyMap(), "at", columns.map { it.key }, emptyList(),
                emptyList(), 0, 0, "stock")
            CsvFrame(row, emptyMap(), CsvChoice(emptySet(), if (hideRpm) setOf("rpm") else emptySet()),
                layout, columns, ms)
        }
    }

    private fun rows(file: String) = File(folder.root, file).readLines()
        .filterNot(LogDirs::isComment).drop(1).map { it.substringAfter(',') }

    private fun toggle() { control.value = control.value.toggleEpisode() }

    @Test fun sameSamplesAndEpochWithoutInterruptingThePrimaryTrip() {
        send(1)
        val primary = main.value!!
        val trip = CsvLogger.lastTripCsv!!
        toggle()
        send(2)
        val clip = episode.value!!
        send(3)
        assertTrue(LogDirs.isEpisode(clip))
        assertFalse(LogDirs.isEpisode(primary))
        assertNotEquals(primary, clip)
        assertSame(trip, CsvLogger.lastTripCsv)
        CsvLogger.flushOpen()
        assertEquals(listOf("1002,2", "1003,3"), rows(clip))
        assertEquals(rows(primary).drop(1), rows(clip))
        toggle()
        send(4)
        assertNull(episode.value)
        assertEquals(primary, main.value)
        assertEquals(4, generated)
        outputs.close()
        assertEquals(listOf("1001,1", "1002,2", "1003,3", "1004,4"), rows(primary))
        assertEquals(2, rows(clip).size)
    }

    @Test fun ignitionWithoutAutoLoggingAndIndependentPauseAndStop() {
        send(1, false, false)
        assertEquals(0, generated)
        toggle()
        send(2, false, false)
        val clip = episode.value!!
        assertNull(main.value)
        send(3)
        val primary = main.value!!
        control.value = control.value.pause()
        send(4)
        assertEquals(primary, main.value)
        assertEquals(listOf("1003,3"), rows(primary))
        control.value = control.value.stop()
        send(5)
        assertNull(main.value)
        assertEquals(clip, episode.value)
        toggle()
        send(6)
        assertEquals(listOf("0,2", "1003,3", "1004,4", "1005,5"), rows(clip))
        assertEquals(4, generated)
    }

    @Test fun vehicleChangeAndDisconnectCloseBothAndInvalidateOldActions() {
        send(1)
        toggle()
        send(2)
        val old = control.value
        val first = main.value!!
        val clip = episode.value!!
        send(3, vehicle = car.copy(rom = "DEF"))
        assertNotEquals(first, main.value)
        assertNull(episode.value)
        assertNull(control.value.episode)
        assertFalse(control.compareAndSet(old, old.toggleEpisode()))
        assertEquals(listOf("1001,1", "1002,2"), rows(first))
        assertEquals(listOf("1002,2"), rows(clip))
        toggle()
        send(4, vehicle = car.copy(rom = "DEF"))
        val secondClip = episode.value!!
        outputs.close()
        assertNull(main.value)
        assertNull(episode.value)
        assertEquals(listOf("1004,4"), rows(secondClip))
        assertEquals(Recording(), control.value.toggleEpisode())
    }

    @Test fun quickRestartGetsNewFileAndNewHeaderWhilePrimarySettles() {
        send(1)
        toggle()
        send(2)
        val first = episode.value!!
        val primary = main.value!!
        toggle()
        toggle()
        send(3, hideRpm = true)
        val second = episode.value!!
        assertNotEquals(first, second)
        assertEquals(primary, main.value)
        outputs.close()
        assertEquals(listOf("1002,2"), rows(first))
        assertEquals(listOf("3"), rows(second))
        assertEquals(",3", rows(primary).last())
        assertEquals("01.01.2027 12:34 · Эпизод 2", logLabel("2027-01-01_12-34-56_episode_2.csv"))
    }

    @Test fun emptyColumnAndNoColumnProduceDifferentRows() {
        assertEquals("5,,15", LogColumns.line(15, 10, "", hasColumns = true))
        assertEquals("5,15", LogColumns.line(15, 10, "", hasColumns = false))
    }

    @Test fun reconnectOrVinChangeCannotInheritAnActiveEpisode() {
        send(1)
        toggle()
        send(2)
        send(3, vehicle = car.copy(session = 2))
        assertNull(control.value.episode)
        assertNull(episode.value)
        toggle()
        send(4, vehicle = car.copy(session = 2))
        send(5, vehicle = car.copy(session = 2, vin = "test"))
        assertNull(control.value.episode)
        assertNull(episode.value)
    }

    @Test fun episodeStorageFailureDoesNotStopTheMainFileOrRetryEveryFrame() {
        send(1)
        val primary = main.value!!
        failEpisode = true
        toggle()
        send(2)
        send(3)
        assertNull(episode.value)
        assertNull(control.value.episode)
        assertEquals(1, errors)
        outputs.close()
        assertEquals(listOf("1001,1", "1002,2", "1003,3"), rows(primary))
    }
}

package com.o2z.subidash.light

import com.o2z.subidash.light.service.BtPlayStep
import com.o2z.subidash.light.ui.mediaSwipe
import com.o2z.subidash.light.service.LocalMusic
import com.o2z.subidash.light.service.MusicState
import com.o2z.subidash.light.service.RadioLogos
import com.o2z.subidash.light.service.RadioState
import com.o2z.subidash.light.service.RadioWake
import com.o2z.subidash.light.service.audio.BtTrack
import com.o2z.subidash.light.service.audio.FocusStep
import com.o2z.subidash.light.service.audio.MicrontekSound
import com.o2z.subidash.light.service.audio.SinkFacts
import com.o2z.subidash.light.service.audio.SinkPlan
import com.o2z.subidash.light.service.audio.Transport
import com.o2z.subidash.light.service.audio.VolumeAction
import com.o2z.subidash.light.service.audio.awaitUpdate
import com.o2z.subidash.light.service.audio.enterPlan
import com.o2z.subidash.light.service.audio.fytTrack
import com.o2z.subidash.light.service.audio.fytTuneModes
import com.o2z.subidash.light.service.audio.fytVolumeAction
import com.o2z.subidash.light.service.audio.kickDue
import com.o2z.subidash.light.service.audio.mcuVolumeSteps
import com.o2z.subidash.light.service.audio.microntekPressSends
import com.o2z.subidash.light.service.audio.microntekSound
import com.o2z.subidash.light.service.audio.nwdSourceRequest
import com.o2z.subidash.light.service.audio.pressPlan
import com.o2z.subidash.light.service.audio.provesSoundInvisible
import com.o2z.subidash.light.service.audio.readBackConfirms
import com.o2z.subidash.light.service.audio.sessionlessKey
import com.o2z.subidash.light.service.audio.tsFingerprintOk
import com.o2z.subidash.light.service.audio.tsGridIndex
import com.o2z.subidash.light.service.audio.tuneReached
import com.o2z.subidash.light.service.audio.twMarkFrom
import com.o2z.subidash.light.service.audio.twProbeDue
import com.o2z.subidash.light.service.audio.unmuteCode
import com.o2z.subidash.light.service.audio.voiceVolumePlan
import com.o2z.subidash.light.service.btNeedsToggle
import com.o2z.subidash.light.service.btPlayCode
import com.o2z.subidash.light.service.btPlayStep
import com.o2z.subidash.light.service.btReached
import com.o2z.subidash.light.service.btStillDue
import com.o2z.subidash.light.service.btToggleDue
import com.o2z.subidash.light.service.normalizeFytMusicMetadata
import com.o2z.subidash.light.service.pickBtSession
import com.o2z.subidash.light.service.pickSession
import com.o2z.subidash.light.service.radioWakeStep
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MediaTest {
    @Test fun reasonNamesTheExceptionAndItsCause() {
        val e = javax.net.ssl.SSLHandshakeException("Handshake failed").apply {
            initCause(java.security.cert.CertPathValidatorException("Trust anchor for certification path not found."))
        }
        val r = RadioLogos.reason(e)
        assertTrue(r, r.startsWith("SSLHandshakeException: Handshake failed"))
        assertTrue(r, r.contains("CertPathValidatorException: Trust anchor for certification path not found."))
    }

    @Test fun coverSwipesUseTheSelectedPlayerInBothDirections() {
        val actions = mutableListOf<String>()
        val next = androidx.compose.runtime.mutableStateOf<(() -> Unit)?>(null)
        val prev = androidx.compose.runtime.mutableStateOf<(() -> Unit)?>(null)
        val release = { dx: Float -> mediaSwipe(dx, next.value, prev.value) }
        release(-100f)
        for (player in listOf("A", "B", "A", "Bluetooth", "fyt")) {
            next.value = { actions += "$player+" }
            prev.value = { actions += "$player-" }
            release(80f)
            release(-95f)
            release(120f)
        }
        assertEquals(listOf("A+", "A-", "B+", "B-", "A+", "A-", "Bluetooth+", "Bluetooth-", "fyt+", "fyt-"), actions)
    }

    // ---- the microphone's gate

    private val chunk = 2048 // 128 ms at 16 kHz, what the capture reads

    /** A chunk at about [dbfs], each sample also numbered through [seq] so the test can tell which audio came out. */
    private fun tone(dbfs: Double, seq: IntArray): ShortArray {
        val a = 32768.0 * Math.pow(10.0, dbfs / 20) * Math.sqrt(2.0)
        return ShortArray(chunk) { (a * Math.sin(seq[0]++ * 0.3)).toInt().toShort() }
    }

    /** A chunk of road rumble at 100 Hz, [dbfs], with a voice at 1 kHz, [voiceDb]; null = no voice. */
    private fun road(dbfs: Double, voiceDb: Double?, seq: IntArray): ShortArray {
        val a = 32768.0 * Math.pow(10.0, dbfs / 20) * Math.sqrt(2.0)
        val v = voiceDb?.let { 32768.0 * Math.pow(10.0, it / 20) * Math.sqrt(2.0) } ?: 0.0
        return ShortArray(chunk) {
            val n = seq[0]++
            (a * Math.sin(n * 2 * Math.PI * 100 / 16000) + v * Math.sin(n * 2 * Math.PI * 1000 / 16000)).toInt().toShort()
        }
    }

    // ---- native models

    // ---- the voice loaded when needed

    @Test fun stationsNamingTheFrequencyComeFirst() {
        val l = listOf(
            RadioLogos.Station("Юмор FM", ""),
            RadioLogos.Station("Радио 101.75", ""), // another frequency
            RadioLogos.Station("Хит 1101.7", ""), // not a frequency
            RadioLogos.Station("Европа Плюс Бишкек 101,7 FM", ""),
        )
        assertEquals("Европа Плюс Бишкек 101,7 FM", RadioLogos.withFreqFirst(l, "101.70").first().name)
        assertEquals("Юмор FM", RadioLogos.withFreqFirst(l, "99.90").first().name)
    }

    @Test fun trackNumbersLeaveTheName() {
        assertEquals("Highway Lights", LocalMusic.pretty(File("01 - Highway Lights.mp3")))
        assertEquals("Дождь на стекле", LocalMusic.pretty(File("2 Дождь на стекле.mp3")))
        assertEquals("Song", LocalMusic.pretty(File("03. Song.flac")))
        assertEquals("1999", LocalMusic.pretty(File("1999.mp3"))) // a title that is a number stays
        assertEquals("Intro", LocalMusic.pretty(File("Intro.mp3")))
    }

    @Test fun musicSearchNormalisesAndSwapsLayout() {
        assertEquals("ночной город", com.o2z.subidash.light.service.LocalMusic.norm("Ночной  Город!"))
        assertEquals("еж", com.o2z.subidash.light.service.LocalMusic.norm("Ёж"))
        assertEquals("subaru", com.o2z.subidash.light.service.LocalMusic.otherLayout("ыгифкг"))
        assertEquals("рок", com.o2z.subidash.light.service.LocalMusic.otherLayout("hjr"))
    }

    @Test fun coverSearchLeavesOutEditionNotes() {
        assertEquals("Queen Bohemian Rhapsody", com.o2z.subidash.light.service.Covers.term("Queen", "Bohemian Rhapsody (Remastered 2011)"))
        assertEquals("Кино Группа крови", com.o2z.subidash.light.service.Covers.term(" Кино ", "Группа крови [Live]"))
        assertEquals("Intro", com.o2z.subidash.light.service.Covers.term("", "Intro"))
        assertEquals("(Untitled)", com.o2z.subidash.light.service.Covers.term("", "(Untitled)")) // nothing but a note: kept
    }

    @Test fun fytBluetoothModuleWinsOverTheSessionOnceItSpeaks() {
        val session = BtTrack("из сессии", "исполнитель", playing = true, posMs = 5000, totalMs = 90_000, session = true)
        // nothing from the module yet: the session's, and the player says "Включите музыку" for a blank track, never "Нет трека"
        val none = fytTrack(MusicState(source = "bt"), session)
        assertEquals("из сессии", none.title)
        assertEquals("исполнитель", none.artist)
        assertEquals(true, none.playing)
        assertEquals(5000L, none.posMs)
        assertEquals(false, fytTrack(MusicState(source = "bt"), BtTrack(session = true)).session)
        // the module's words, even its pause and an empty artist; what it leaves out comes from the session
        val module = fytTrack(MusicState(source = "bt", title = "из модуля", playing = false, updatedMs = 1), session)
        assertEquals("из модуля", module.title)
        assertEquals("", module.artist)
        assertEquals(false, module.playing)
        assertEquals(90_000L, module.totalMs)
    }

    private val idle = SinkFacts(sdk = 28, session = true, playing = false, heard = false)
    private val wake = SinkPlan(FocusStep.PULSE, prepare = true, play = true)
    private val neverPulsed = Long.MAX_VALUE

    @Test fun pickDoesNotAutoplayAtBoot() {
        // whatever the phone and the sink are doing, a restored Bluetooth mode asks for nothing
        for (sdk in listOf(25, 28, 29, 34)) for (playing in listOf(false, true)) for (heard in listOf(false, true)) {
            assertEquals(SinkPlan(), enterPlan(byUser = false, SinkFacts(sdk, true, playing, heard)))
        }
        // and the second-by-second check doesn't do it behind the driver's back either
        assertFalse(kickDue(userAsked = false, playing = true, heard = false, sinceMs = neverPulsed))
        assertTrue(kickDue(userAsked = true, playing = true, heard = false, sinceMs = neverPulsed))
        assertFalse(kickDue(userAsked = true, playing = true, heard = false, sinceMs = 14_000))
        // the driver picked it: the sink is made to ask for the focus again
        assertEquals(wake, enterPlan(byUser = true, idle))
        assertEquals(wake, enterPlan(byUser = true, idle.copy(sdk = 34, playing = true)))
        // a paused phone on a newer Android: its sink asks by itself, nobody loses the focus
        assertEquals(SinkPlan(prepare = true, play = true), enterPlan(byUser = true, idle.copy(sdk = 34)))
    }

    @Test fun focusPulseCostsOtherAppsNothingWithoutAReason() {
        // no phone to play: whoever holds the focus would lose it for nothing
        assertEquals(SinkPlan(), enterPlan(byUser = true, idle.copy(session = false)))
        // the sink already sounds: the pulse would take the focus from it
        assertEquals(FocusStep.NONE, enterPlan(byUser = true, idle.copy(playing = true, heard = true)).focus)
        // another app is heard: a permanent loss never comes back to it
        assertEquals(FocusStep.NONE, enterPlan(byUser = true, idle.copy(heard = true)).focus)
        // the navigator is speaking: after the phrase, not over it
        assertEquals(FocusStep.AFTER_VOICE, enterPlan(byUser = true, idle.copy(voiceBusy = true)).focus)
        assertEquals(FocusStep.AFTER_VOICE, pressPlan(idle.copy(sdk = 34, playing = true, voiceBusy = true), neverPulsed).focus)
    }

    @Test fun silentPlayingPressRecoversInsteadOfPause() {
        val silent = idle.copy(sdk = 34, playing = true, heard = false)
        val plan = pressPlan(silent, neverPulsed)
        assertEquals(wake, plan)
        assertFalse(plan.pause)
        // heard: an ordinary pause, and a paused phone an ordinary play with the same recovery
        assertEquals(SinkPlan(pause = true), pressPlan(silent.copy(heard = true), neverPulsed))
        assertEquals(wake, pressPlan(idle, neverPulsed))
        // a unit whose sound never shows in Android's audio: the second press still has to pause
        assertEquals(SinkPlan(pause = true), pressPlan(silent, sincePulseMs = 5_000))
        assertEquals(wake, pressPlan(silent, sincePulseMs = 60_000))
    }

    private data class S(val playing: Boolean = false, val track: Boolean = false, val system: Boolean = true, val bt: Boolean = true)

    private fun pickBt(all: List<S>, a2dp: Boolean) = pickBtSession(all, { it.playing }, { it.track }, { it.system }, { a2dp })
    private fun pick(all: List<S>, a2dp: Boolean) = pickSession(all, { it.playing }, { it.track }, { it.bt }, { a2dp })

    @Test fun idleSessionOnObdIsIgnored() {
        // TS18: Android's stack sits on the OBD module, its session is there and says nothing
        val obd = S()
        assertNull(pickBt(listOf(obd), a2dp = false))
        assertNull(pick(listOf(obd), a2dp = false))
        // the same session counts once it plays, shows a track, or a phone is connected
        assertEquals(S(playing = true), pickBt(listOf(obd, S(playing = true)), a2dp = false))
        assertEquals(S(track = true), pickBt(listOf(obd, S(track = true)), a2dp = false))
        assertEquals(obd, pickBt(listOf(obd), a2dp = true))
        assertEquals(obd, pick(listOf(obd), a2dp = true))
        // a unit's own app before Android's
        assertEquals(S(system = false), pickBt(listOf(obd, S(system = false)), a2dp = true))
        // other players aren't touched by this
        val yandex = S(system = false, bt = false)
        assertEquals(yandex, pick(listOf(obd, yandex), a2dp = false))
    }

    @Test fun fytBluetoothCommandsAreExplicit() {
        assertEquals(27, btPlayCode(true))
        assertEquals(3, btPlayCode(false))
        val heard = MusicState(source = "bt", playing = true, updatedMs = 1)
        // already there counts as done: a toggle sent after it would undo it
        assertTrue(btReached(true, heard))
        assertFalse(btReached(false, heard))
        // a module that has said nothing has reached nothing
        assertFalse(btReached(false, MusicState(source = "bt")))
    }

    @Test fun fytRadioServiceComesBeforeTheActivity() {
        assertEquals(RadioWake.SERVICE, radioWakeStep(serviceThere = true, serviceUseless = false))
        assertEquals(RadioWake.ACTIVITY, radioWakeStep(serviceThere = true, serviceUseless = true))
        assertEquals(RadioWake.ACTIVITY, radioWakeStep(serviceThere = false, serviceUseless = false))
    }

    @Test fun fytExternalMusicMetadataIsBounded() {
        val normalized = normalizeFytMusicMetadata(
            title = "t".repeat(600),
            artist = "a".repeat(700),
            posMs = Long.MAX_VALUE,
            totalMs = Long.MAX_VALUE,
        )
        assertEquals(512, normalized.title.length)
        assertEquals(512, normalized.artist.length)
        assertEquals(24L * 60 * 60 * 1000, normalized.totalMs)
        assertEquals(normalized.totalMs, normalized.posMs)

        val invalid = normalizeFytMusicMetadata("title", null, -10, -1)
        assertEquals("title", invalid.title)
        assertEquals("", invalid.artist)
        assertEquals(0L, invalid.posMs)
        assertEquals(0L, invalid.totalMs)

        val beyondTrack = normalizeFytMusicMetadata("title", "artist", 90_000, 60_000)
        assertEquals(60_000L, beyondTrack.posMs)
        assertEquals(60_000L, beyondTrack.totalMs)
    }

    @Test fun microntekUnmuteNumberComesOnlyFromTheUnitsStub() {
        assertEquals(39, unmuteCode(unmute = 39, mute = 38)) // v1
        assertEquals(40, unmuteCode(unmute = 40, mute = 39)) // v2
        assertEquals(40, unmuteCode(unmute = 40, mute = null))
        assertNull(unmuteCode(unmute = null, mute = 39))
        assertNull(unmuteCode(unmute = 0, mute = null))
        assertNull(unmuteCode(unmute = 39, mute = 39))
    }

    @Test fun microntekHopIsOnlyTheFallbackOfAPick() {
        assertEquals(MicrontekSound.UNMUTED, microntekSound(byUser = true, unmuted = true, hopFree = true))
        assertEquals(MicrontekSound.UNMUTED, microntekSound(byUser = false, unmuted = true, hopFree = true))
        assertEquals(MicrontekSound.HOP, microntekSound(byUser = true, unmuted = false, hopFree = true))
        assertEquals(MicrontekSound.NONE, microntekSound(byUser = true, unmuted = false, hopFree = false))
        // at boot the stock app doesn't flash up
        assertEquals(MicrontekSound.NONE, microntekSound(byUser = false, unmuted = false, hopFree = true))
    }

    private val paused = MusicState(source = "bt", playing = false, updatedMs = 1)
    private val sounding = MusicState(source = "bt", playing = true, updatedMs = 1)

    @Test fun fytPlayAReportingModuleGetsTheExplicitCommandAndAToggleOnlyIfItDidNothing() {
        assertEquals(BtPlayStep(27, 0, true), btPlayStep(true, reported = true, toggleOnly = false, wasSource = true))
        assertEquals(BtPlayStep(3, 0, true), btPlayStep(false, reported = true, toggleOnly = false, wasSource = true))
        assertEquals(BtPlayStep(27, 0, true), btPlayStep(true, reported = true, toggleOnly = false, wasSource = false))
        // reached, or already there before the command: a toggle would undo it
        assertFalse(btNeedsToggle(true, before = paused, now = sounding))
        assertFalse(btNeedsToggle(true, before = sounding, now = paused))
        // the firmware ignored it: one toggle, then the toggle for the rest of the run with nothing after it
        assertTrue(btNeedsToggle(true, before = paused, now = paused))
        assertEquals(BtPlayStep(2, 0, false), btPlayStep(true, reported = true, toggleOnly = true, wasSource = true))
    }

    @Test fun fytPlaySilentModuleGetsTheToggleWithNoFollowUp() {
        assertEquals(BtPlayStep(2, 0, false), btPlayStep(true, reported = false, toggleOnly = false, wasSource = true))
        assertEquals(BtPlayStep(2, 0, false), btPlayStep(false, reported = false, toggleOnly = false, wasSource = true))
    }

    @Test fun fytToggleAfterASourceSwitchWaitsForTheUnitsOwnResume() {
        assertEquals(800L, btPlayStep(true, reported = false, toggleOnly = false, wasSource = false).settleMs)
        assertEquals(800L, btPlayStep(true, reported = true, toggleOnly = true, wasSource = false).settleMs)
    }

    @Test fun secondPressInsideTheWindowProvesTheSoundIsInvisible() {
        val silent = idle.copy(sdk = 34, playing = true)
        assertTrue(provesSoundInvisible(silent, sincePulseMs = 5_000))
        assertFalse(provesSoundInvisible(silent, sincePulseMs = 60_000))
        assertFalse(provesSoundInvisible(silent, neverPulsed))
        assertFalse(provesSoundInvisible(silent.copy(heard = true), sincePulseMs = 5_000))
        assertFalse(provesSoundInvisible(idle, sincePulseMs = 5_000))
        // from then on the first press pauses, and a play costs nobody the focus
        assertEquals(SinkPlan(pause = true), pressPlan(silent, neverPulsed, soundInvisible = true))
        assertEquals(SinkPlan(prepare = true, play = true), pressPlan(idle, neverPulsed, soundInvisible = true))
    }

    @Test fun keyWithoutASessionIsExplicitAndLeavesOurOwnPlayerAlone() {
        assertEquals(android.view.KeyEvent.KEYCODE_MEDIA_PLAY, sessionlessKey(Transport.PLAY, ownQueue = false))
        assertEquals(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE, sessionlessKey(Transport.PAUSE, ownQueue = false))
        assertEquals(android.view.KeyEvent.KEYCODE_MEDIA_NEXT, sessionlessKey(Transport.NEXT, ownQueue = false))
        for (t in Transport.entries) assertNull(sessionlessKey(t, ownQueue = true))
    }

    @Test fun microntekPressThatJustOpenedTheSoundSendsNoPause() {
        assertFalse(microntekPressSends(wasShut = true, playing = true, soundOpen = true))
        assertTrue(microntekPressSends(wasShut = true, playing = false, soundOpen = true))
        assertTrue(microntekPressSends(wasShut = false, playing = true, soundOpen = true))
        assertTrue(microntekPressSends(wasShut = true, playing = true, soundOpen = false))
    }

    @Test fun fytOnlyTheLatestPressOnBluetoothActsLater() {
        // play, then pause within the 2 s: the first press's check must not flip the phone back
        assertFalse(btToggleDue(true, before = paused, now = paused, press = 1, latest = 2, s0 = 3, source = 3))
        assertTrue(btToggleDue(true, before = paused, now = paused, press = 2, latest = 2, s0 = 3, source = 3))
        // the driver moved on to another source: neither a toggle nor a fallback's media key
        assertFalse(btToggleDue(true, before = paused, now = paused, press = 2, latest = 2, s0 = 3, source = 1))
        assertFalse(btStillDue(press = 2, latest = 2, s0 = 3, source = 8))
        assertFalse(btStillDue(press = 1, latest = 2, s0 = 3, source = 3))
        assertTrue(btStillDue(press = 2, latest = 2, s0 = 3, source = 3))
    }

    @Test fun fytBluetoothChecksSurviveFirmwareThatNeverReportsTheSource() {
        // appId reads 0 all along: the toggle and the fallbacks still run
        assertTrue(btStillDue(press = 2, latest = 2, s0 = 0, source = 0))
        assertTrue(btToggleDue(true, before = paused, now = paused, press = 2, latest = 2, s0 = 0, source = 0))
        // the knob moved to the radio after BT was confirmed: not any more
        assertFalse(btStillDue(press = 2, latest = 2, s0 = 3, source = 1))
    }

    @Test fun fytRadioPicksModeByType() {
        assertEquals(listOf(3), fytTuneModes("1", -1))
        assertEquals(listOf(1), fytTuneModes("3", -1))
        assertEquals(listOf(1), fytTuneModes("4", 3))
        // type unknown: both, the one that worked last first
        assertEquals(listOf(3, 1), fytTuneModes("?", -1))
        assertEquals(listOf(1, 3), fytTuneModes("", 1))
    }

    @Test fun tuneReturnsTrueOnlyOnReadBack() {
        assertFalse(tuneReached(10170, null, 15))
        assertFalse(tuneReached(10170, 9000, 15))
        assertTrue(tuneReached(10170, 10160, 15))
        assertTrue(tuneReached(1000, 1005, 9))
        assertFalse(tuneReached(1000, 1010, 9))
    }

    @Test fun voiceVolumeUsesMcuWhenFytVolumeUnknown() {
        // no ramp to the floor: a dropped burst could end louder
        assertEquals(emptyList<Int>(), mcuVolumeSteps(null, 12))
        assertEquals(emptyList<Int>(), mcuVolumeSteps(null, 0))
        assertEquals(listOf(-3), mcuVolumeSteps(15, 12))
        assertEquals(emptyList<Int>(), mcuVolumeSteps(12, 12))
        // unknown level: one step down to make the unit tell it; the stream of Android isn't touched either way
        assertEquals(VolumeAction.PROBE, fytVolumeAction(null, true))
        assertEquals(VolumeAction.RELATIVE, fytVolumeAction(15, true))
        assertEquals(VolumeAction.NOT_READY, fytVolumeAction(null, false))
        assertEquals(VolumeAction.RELATIVE, fytVolumeAction(15, false))
        assertEquals(20, voiceVolumePlan(true, 50, true, 15))
        assertEquals(8, voiceVolumePlan(false, 50, true, 15))
        assertEquals(15, voiceVolumePlan(false, 99, false, 15))
    }

    @Test fun readBackNeedsAReportAfterTheCommand() {
        // the state was already on the station: no new report, no confirmation
        assertFalse(readBackConfirms(10170, 10170, 15, reportsBefore = 4, reportsNow = 4))
        assertTrue(readBackConfirms(10170, 10170, 15, reportsBefore = 4, reportsNow = 5))
        assertFalse(readBackConfirms(10170, 9000, 15, reportsBefore = 4, reportsNow = 5))
        assertFalse(readBackConfirms(10170, null, 15, reportsBefore = 4, reportsNow = 5))
    }

    @Test fun oldTopwayFlagCountsAsAMarkWithTheCurrentTime() {
        assertEquals(0L, twMarkFrom(oldFlag = false, at = 0L, now = 500L))
        assertEquals(500L, twMarkFrom(oldFlag = true, at = 0L, now = 500L))
        assertEquals(100L, twMarkFrom(oldFlag = true, at = 100L, now = 500L))
        assertEquals(100L, twMarkFrom(oldFlag = false, at = 100L, now = 500L))
    }

    @Test fun awaitUpdateIsBoundedAndShort() = runBlocking {
        val s = MutableStateFlow(RadioState(freq = 9000))
        // no update at all: gives up at the bound
        val t0 = System.currentTimeMillis()
        assertEquals(9000, s.awaitUpdate(9000, 200, 50))
        assertTrue(System.currentTimeMillis() - t0 < 700)
        // the update comes: no waiting for the bound
        val job = launch { delay(30); s.value = RadioState(freq = 10170) }
        val t1 = System.currentTimeMillis()
        assertEquals(10170, s.awaitUpdate(9000, 5000, 60))
        assertTrue(System.currentTimeMillis() - t1 < 1500)
        job.join()
    }

    @Test fun topwayProbeRetriesAfterThirtyDays() {
        val day = 86_400_000L
        assertTrue(twProbeDue(0, 1_000_000))
        assertFalse(twProbeDue(1_000_000, 1_000_000 + 29 * day))
        assertTrue(twProbeDue(1_000_000, 1_000_000 + 30 * day))
        // the clock went back: not stuck for ever
        assertTrue(twProbeDue(5_000_000, 1_000_000))
    }

    @Test fun nwdSwitchesSourceOnlyFromAndroidOrRadioNotOftenerThanThreeSeconds() {
        assertEquals(4, nwdSourceRequest(0, true, -10_000, 0))
        assertEquals(0, nwdSourceRequest(4, false, -10_000, 0))
        assertNull(nwdSourceRequest(4, true, -10_000, 0))
        assertNull(nwdSourceRequest(2, true, -10_000, 0))
        assertNull(nwdSourceRequest(null, true, -10_000, 0))
        assertNull(nwdSourceRequest(0, true, 1000, 3999))
        assertEquals(4, nwdSourceRequest(0, true, 1000, 4000))
    }

    @Test fun tsTransactionNumbersNeedTheFingerprint() {
        assertTrue(tsFingerprintOk("com.ts.main.aidl.ITsRadioCommon", 10170))
        assertTrue(tsFingerprintOk("com.ts.x.ITsRadioCommon", 981))
        assertFalse(tsFingerprintOk("com.ts.main.aidl.ITsCommon", 10170))
        assertFalse(tsFingerprintOk(null, 10170))
        // the answer to the frequency call must look like a frequency
        assertFalse(tsFingerprintOk("com.ts.x.ITsRadioCommon", 0))
        assertFalse(tsFingerprintOk("com.ts.x.ITsRadioCommon", null))
    }

    @Test fun tsGridIndexFindsTheFrequencyOnlyExactlyOnTheGrid() {
        val grid = (8750..10800 step 10).toList()
        assertEquals(0, tsGridIndex(grid.size, 8750) { grid[it] })
        assertEquals(94, tsGridIndex(grid.size, 9690) { grid[it] })
        assertEquals(grid.size - 1, tsGridIndex(grid.size, 10800) { grid[it] })
        assertNull(tsGridIndex(grid.size, 9695) { grid[it] })
        assertNull(tsGridIndex(grid.size, 11000) { grid[it] })
        assertNull(tsGridIndex(0, 9690) { 0 })
    }
}

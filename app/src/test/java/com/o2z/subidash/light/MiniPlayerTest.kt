package com.o2z.subidash.light

import com.o2z.subidash.light.data.DriveBoard
import com.o2z.subidash.light.data.HomeLayout
import com.o2z.subidash.light.data.MyBoard
import com.o2z.subidash.light.data.playerCardOn
import com.o2z.subidash.light.service.LocalMusic
import com.o2z.subidash.light.service.MiniHold
import com.o2z.subidash.light.service.MiniSlot
import com.o2z.subidash.light.service.NowPlaying
import com.o2z.subidash.light.service.miniSlot
import com.o2z.subidash.light.service.pickNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MiniPlayerTest {
    private fun now(source: String, title: String = "Песня", playing: Boolean = true) = NowPlaying(source, title, "Группа", null, playing)

    // ---- which source

    @Test fun onlyTheSavedLocalTrackGetsItsSavedPosition() {
        val tracks = listOf(File("first.mp3"), File("last.mp3"))
        assertEquals(1 to 7200L, LocalMusic.restoreTrack(tracks, "last.mp3", 7200L))
        assertEquals(0 to 7200L, LocalMusic.restoreTrack(tracks, "first.mp3", 7200L))
        assertEquals(0 to 0L, LocalMusic.restoreTrack(tracks, "deleted.mp3", 7200L))
        assertEquals(0 to 0L, LocalMusic.restoreTrack(tracks, null, 7200L))
    }

    @Test fun nothingKnownNothingShown() {
        assertNull(pickNow("files", null, null, null, null))
    }

    @Test fun whatMediaIsOnWhenItPlays() {
        val own = now("files")
        assertEquals(own, pickNow("files", own, null, null, now("app")))
        val bt = now("bt")
        assertEquals(bt, pickNow("bt", now("files", playing = false), null, bt, null))
        val fm = now("fm")
        assertEquals(fm, pickNow("radio", null, fm, null, null))
    }

    @Test fun yandexMusicOnTheStripAndThePlayerCard() {
        val ya = now("yandex")
        assertEquals(ya, pickNow("yandex", ya, null, null, null))
        val paused = now("yandex", playing = false)
        assertEquals(paused, pickNow("yandex", paused, null, null, null))
        assertEquals("Yandex playing shows with Media set elsewhere", ya, pickNow("files", ya, null, now("bt", playing = false), null))
        assertNull("a file source is not taken for Yandex", pickNow("yandex", now("files", playing = false), null, null, null))
        // one state for the strip and the «Плеер» card, and the same buttons: Yandex is the own player's (LocalMusic) there
        val root = File("src/main/java").takeIf { it.isDirectory } ?: File("app/src/main/java")
        val mini = File(root, "com/o2z/subidash/light/ui/MiniPlayer.kt").readText()
        assertTrue(mini.contains("st.zaycev -> \"zaycev\""))
        assertTrue(mini.contains("val shared by lazy { MiniPlayerState() }"))
        val card = File(root, "com/o2z/subidash/light/ui/HomeWidgets.kt").readText()
        assertTrue(card.contains("MiniPlayerState.shared") && card.contains("miniStep(") && card.contains("miniPress("))
        assertTrue(card.contains("n.source == \"yandex\"") && card.contains("n.source == \"zaycev\""))
    }

    @Test fun zaycevMusicOnTheStripAndThePlayerCard() {
        val zy = now("zaycev")
        assertEquals(zy, pickNow("zaycev", zy, null, null, null))
        val paused = now("zaycev", playing = false)
        assertEquals(paused, pickNow("zaycev", paused, null, null, null))
        assertNull("files aren't Zaycev", pickNow("zaycev", now("files", playing = false), null, null, null))
    }

    @Test fun internetRadioOnTheStripAndThePlayerCard() {
        val internet = now("internet")
        assertEquals(internet, pickNow("internet", internet, null, null, null))
        val paused = now("internet", playing = false)
        assertEquals(paused, pickNow("internet", paused, null, null, null))
        assertNull("files aren't Internet Radio", pickNow("internet", now("files", playing = false), null, null, null))
        val root = File("src/main/java").takeIf { it.isDirectory } ?: File("app/src/main/java")
        val mini = File(root, "com/o2z/subidash/light/ui/MiniPlayer.kt").readText()
        assertTrue(mini.contains("st.internetRadio -> \"internet\""))
        val card = File(root, "com/o2z/subidash/light/ui/HomeWidgets.kt").readText()
        assertTrue(card.contains("n.source == \"internet\""))
    }

    @Test fun whatReallyPlaysBeatsAPausedChoice() {
        val app = now("app")
        assertEquals(app, pickNow("files", now("files", playing = false), null, null, app))
        val own = now("files")
        assertEquals("a file goes on with Media set elsewhere", own, pickNow("bt", own, null, now("bt", playing = false), null))
    }

    @Test fun pausedOnlyFromTheChosenSource() {
        val paused = now("files", playing = false)
        assertEquals(paused, pickNow("files", paused, null, null, null))
        assertNull("a paused player of another source isn't the driver's", pickNow("radio", null, null, now("bt", playing = false), null))
    }


    // ---- when it shows

    @Test fun neverPlayedStaysHidden() {
        val h = MiniHold()
        assertNull("a queue restored at the start, paused", h.feed(now("files", playing = false), 0L))
        assertNull(h.feed(null, 5_000L))
    }

    @Test fun playingShowsAtOnce() {
        assertEquals("Песня", MiniHold().feed(now("files"), 0L)?.title)
    }

    @Test fun pausedStaysForAWhileThenGoes() {
        val h = MiniHold()
        h.feed(now("files"), 0L)
        val paused = now("files", playing = false)
        assertNotNull(h.feed(paused, 60_000L))
        assertNotNull(h.feed(paused, MiniHold.RECENT_MS))
        assertNull(h.feed(paused, MiniHold.RECENT_MS + 1))
    }

    @Test fun aGapBetweenTracksKeepsTheStripAndItsHeight() {
        val h = MiniHold()
        h.feed(now("files", "Первая"), 0L)
        val gap = h.feed(null, 2_000L)
        assertEquals("the last track stays on the strip", "Первая", gap?.title)
        assertFalse("but it is said not to play", gap!!.playing)
        assertNotNull(h.feed(now("files", "", playing = true).copy(title = ""), 3_000L))
        assertEquals("Вторая", h.feed(now("files", "Вторая"), 4_000L)?.title)
    }

    @Test fun aSourceGoneForGoodHidesTheStripAfterTheGap() {
        val h = MiniHold()
        h.feed(now("app"), 0L)
        assertNotNull(h.feed(null, MiniHold.GAP_MS))
        assertNull(h.feed(null, MiniHold.GAP_MS + 1))
        assertNull("and nothing comes back by itself", h.feed(null, MiniHold.GAP_MS + 2))
    }

    @Test fun aNewPlayStartsAgainAfterHiding() {
        val h = MiniHold()
        h.feed(now("files"), 0L)
        assertNull(h.feed(null, MiniHold.GAP_MS + 1))
        assertNotNull(h.feed(now("bt"), MiniHold.GAP_MS + 2))
    }

    // ---- where it goes

    @Test fun placement() {
        assertEquals("the default for those who don't touch it", MiniSlot.BOTTOM, miniSlot("bottom", onMedia = false, editingFree = false, shown = true))
        assertEquals(MiniSlot.TOP, miniSlot("top", onMedia = false, editingFree = false, shown = true))
        assertEquals(MiniSlot.NONE, miniSlot("off", onMedia = false, editingFree = false, shown = true))
        assertEquals("Media is the player itself", MiniSlot.NONE, miniSlot("bottom", onMedia = true, editingFree = false, shown = true))
        assertEquals("nothing known", MiniSlot.NONE, miniSlot("top", onMedia = false, editingFree = false, shown = false))
        assertEquals("the free grid keeps its scale under the edit bar", MiniSlot.NONE, miniSlot("bottom", onMedia = false, editingFree = true, shown = true))
        assertEquals("the «Плеер» card on the screen is the player", MiniSlot.NONE, miniSlot("top", onMedia = false, editingFree = false, shown = true, playerCard = true))
    }

    @Test fun playerCardOnTheShownBoard() {
        for (b in listOf(HomeLayout.board, DriveBoard, MyBoard)) {
            assertFalse("factory layouts have the card off: ${b.key}", playerCardOn(b, ""))
            val on = b.parse("").map { if (it.id == "player") it.copy(on = true) else it }
            assertTrue(b.key, playerCardOn(b, b.format(on)))
            assertTrue("the free layout too: ${b.key}", playerCardOn(b, b.format(on, free = true)))
            // switched off again in the editor: the strip comes back
            assertFalse(b.key, playerCardOn(b, b.format(on.map { if (it.id == "player") it.copy(on = false) else it })))
        }
        // the decision is taken where the strip is placed, for the screen shown, from the boards' own flows
        val main = File(File("src/main/java").takeIf { it.isDirectory } ?: File("app/src/main/java"), "com/o2z/subidash/light/MainActivity.kt").readText()
        assertTrue(main.contains("playerCardOnScreen(") && main.contains("playerCard = "))
    }

    // ---- by source

    private val ui = File("src/main/java/com/o2z/subidash/light/ui")

    @Test fun noMarqueeAndNoSecondControlPath() {
        val src = File(ui, "MiniPlayer.kt").readText()
        assertFalse(src.contains("basicMarquee"))
        assertFalse("through the app's own route, no media keys of its own", src.contains("KEYCODE_MEDIA"))
        for (route in listOf("LocalMusic.next", "LocalMusic.prev", "LocalMusic.toggle", ".bt.send(", ".bt.press(", "tunerPreset(", "appControl(")) {
            assertTrue(route, src.contains(route))
        }
        assertTrue("the player uses the same one", File(ui, "MediaRadio.kt").readText().contains("tunerPreset("))
        assertTrue(File(ui, "MediaScreen.kt").readText().contains("appControl("))
    }

    @Test fun theStripIsSeparateFromWhatLaysItOut() {
        val app = File("src/main/java/com/o2z/subidash/light/MainActivity.kt").readText()
        // a reading of the track in App would recompose everything on a track change
        assertFalse(app.contains("mini.shown"))
        assertFalse(app.contains("mini.position"))
    }
}

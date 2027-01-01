package com.o2z.subidash.light.service

import android.app.Application
import android.content.Intent
import android.content.ServiceConnection
import com.o2z.subidash.light.service.yandex.YaMusic
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaLifecycleTest {
    @Test fun releaseCancelsPendingPlaybackButAllowsAnotherSession() {
        val parent = LocalMusic.playbackScope.coroutineContext.job
        val oldYa = YaMusic.ui.value
        val oldZy = Zaycev.ui.value
        val oldState = LocalMusic.state.value
        try {
            repeat(2) {
                val pending = Job(parent)
                assertTrue(pending.isActive)
                YaMusic.ui.value = YaMusic.Ui(loading = true)
                Zaycev.ui.value = Zaycev.Ui(loading = true)
                LocalMusic.state.value = LocalMusic.State(playing = true)
                LocalMusic.release()
                assertTrue(pending.isCancelled)
                assertTrue(parent.isActive)
                assertFalse(YaMusic.ui.value.loading)
                assertFalse(Zaycev.ui.value.loading)
                assertFalse(LocalMusic.state.value.playing)
                assertNull(LocalMusic.playerOrNull())
                assertNull(LocalMusic.appContext)
            }
        } finally {
            YaMusic.ui.value = oldYa
            Zaycev.ui.value = oldZy
            LocalMusic.state.value = oldState
        }
    }

    @Test fun exitReleasesAnUnownedPlayerButDefersToARunningService() {
        val app = object : Application() {
            var running = true
            override fun stopService(name: Intent) = running
        }
        val pending = Job(LocalMusic.playbackScope.coroutineContext.job)
        val old = LocalMusic.state.value
        try {
            LocalMusic.state.value = LocalMusic.State(title = "paused")
            LocalMusic.stopForExit(app)
            assertTrue(pending.isActive)
            assertEquals("paused", LocalMusic.state.value.title)
            app.running = false
            LocalMusic.stopForExit(app)
            assertTrue(pending.isCancelled)
            assertEquals(LocalMusic.State(), LocalMusic.state.value)
        } finally {
            pending.cancel()
            LocalMusic.state.value = old
        }
    }

    @Test fun repeatedStartsShareOneFytBindingAndFailedBindingsAreReleased() {
        val app = object : Application() {
            var attempts = 0
            var releases = 0
            var connection: ServiceConnection? = null

            override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean {
                attempts++
                connection = conn
                return attempts > 1
            }

            override fun unbindService(conn: ServiceConnection) {
                assertSame(connection, conn)
                releases++
                connection = null
            }
        }
        val saved = Fyt::class.java.getDeclaredField("app").apply { isAccessible = true }
        val previous = saved.get(Fyt)
        try {
            Fyt.bind(app)
            assertEquals(1, app.releases)
            Fyt.bind(app)
            Fyt.bind(app)
            assertEquals(2, app.attempts)
            app.connection!!.onNullBinding(null)
            assertEquals(2, app.releases)
            Fyt.bind(app)
            assertEquals(3, app.attempts)
        } finally {
            app.connection?.onNullBinding(null)
            saved.set(Fyt, previous)
        }
    }
}

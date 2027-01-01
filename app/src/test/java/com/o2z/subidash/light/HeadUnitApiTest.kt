package com.o2z.subidash.light

import com.o2z.subidash.light.service.audio.TopwayChannels
import com.o2z.subidash.light.service.audio.microntekUnmuteCode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.lang.reflect.InvocationTargetException

/** Synthetic firmware contracts. No Android services, native libraries or real Binder transactions. */
class HeadUnitApiTest {
    interface Bt { fun musicUnmute() }
    interface OtherBt { fun musicUnmute(channel: Int) }

    object OlderStub { const val TRANSACTION_musicUnmute = 39 }
    object NewerStub {
        const val TRANSACTION_musicUnmute = 40
        const val TRANSACTION_musicMute = 39
    }
    object AmbiguousStub {
        const val TRANSACTION_musicUnmute = 39
        const val TRANSACTION_musicMute = 39
    }
    object InvalidStub {
        const val TRANSACTION_musicUnmute = 39
        const val TRANSACTION_musicMute = "unreadable"
    }

    private fun firmware(stub: Class<*>, api: Class<*> = Bt::class.java) = object : ClassLoader() {
        override fun loadClass(name: String): Class<*> = when (name) {
            "android.microntek.mtcser.BTServiceInf" -> api
            "android.microntek.mtcser.BTServiceInf\$Stub" -> stub
            else -> throw ClassNotFoundException(name)
        }
    }

    @Test fun microntekReadsTheNumberForThisFirmware() {
        assertEquals(39, microntekUnmuteCode(firmware(OlderStub::class.java)))
        assertEquals(40, microntekUnmuteCode(firmware(NewerStub::class.java)))
        assertNull(microntekUnmuteCode(firmware(AmbiguousStub::class.java)))
    }

    @Test fun microntekCannotSelectACommandWithAnIncompatibleContract() {
        assertThrows(NoSuchMethodException::class.java) {
            microntekUnmuteCode(firmware(NewerStub::class.java, OtherBt::class.java))
        }
        // An unreadable mute code is different from a firmware without a mute command.
        assertThrows(IllegalArgumentException::class.java) { microntekUnmuteCode(firmware(InvalidStub::class.java)) }
    }

    class Radio(val mode: Int) {
        var received: ShortArray? = null
        var answer: Any = 0
        var closed = 0
        fun open(channels: ShortArray): Any {
            received = channels
            if (answer is Throwable) throw answer as Throwable
            return answer
        }
        fun close() { closed++ }
    }

    class MissingClose(mode: Int) {
        init { error("should not create radio in mode $mode") }
        fun open(channels: ShortArray) = channels.size
    }

    @Test fun topwayProbeReleasesExactlyTheChannelsUsedForPlayback() {
        val probe = TopwayChannels(Radio::class.java)
        val radio = probe.util as Radio
        assertEquals(0, probe.probe())
        assertEquals(1, radio.mode)
        assertArrayEquals(shortArrayOf(265, 513, 769, 1025, 1026, 1028, 1029, 1030), radio.received)
        assertEquals(1, radio.closed)

        val playback = TopwayChannels(Radio::class.java)
        val playing = playback.util as Radio
        assertEquals(0, playback.open())
        assertArrayEquals(radio.received, playing.received)
        assertEquals(0, playing.closed)
        playback.close()
        assertEquals(1, playing.closed)
    }

    @Test fun topwayBusyRadioStaysUntouched() {
        val channels = TopwayChannels(Radio::class.java)
        val radio = channels.util as Radio
        radio.answer = -1
        assertEquals(-1, channels.probe())
        assertEquals(0, radio.closed)
    }

    @Test fun topwayChecksCloseBeforeCreatingTheVendorObject() {
        assertThrows(NoSuchMethodException::class.java) { TopwayChannels(MissingClose::class.java) }
    }

    @Test fun topwayReleasesChannelsAfterAnExceptionOrMalformedReply() {
        val channels = TopwayChannels(Radio::class.java)
        val radio = channels.util as Radio
        radio.answer = IllegalStateException()
        assertThrows(InvocationTargetException::class.java) { channels.probe() }
        assertEquals(1, radio.closed)
        radio.answer = "0"
        assertThrows(ClassCastException::class.java) { channels.open() }
        assertEquals(2, radio.closed)
    }
}

package com.o2z.subidash.light.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InternetRadioUrlTest {
    @Test fun acceptsOnlyHttpAndHttpsUrlsWithAHostAndWithoutUserInfo() {
        assertTrue(InternetRadio.isPlayableStreamUrl("http://radio.example:8000/live"))
        assertTrue(InternetRadio.isPlayableStreamUrl("https://radio.example/live"))
        assertFalse(InternetRadio.isPlayableStreamUrl("httpx://radio.example/live"))
        assertFalse(InternetRadio.isPlayableStreamUrl("file:///sdcard/music.mp3"))
        assertFalse(InternetRadio.isPlayableStreamUrl("https:///missing-host"))
        assertFalse(InternetRadio.isPlayableStreamUrl("http://user:pass@radio.example/live"))
    }
}

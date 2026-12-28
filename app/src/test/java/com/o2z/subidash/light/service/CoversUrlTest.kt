package com.o2z.subidash.light.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoversUrlTest {
    @Test fun artworkAcceptsPublicHttpsOnly() {
        assertTrue(Covers.isSafeHttpsUrl("https://is1-ssl.mzstatic.com/image.jpg"))
        assertTrue(Covers.isSafeHttpsUrl("https://e-cdns-images.dzcdn.net/images/cover/example/1000x1000-000000-80-0-0.jpg"))
        assertFalse(Covers.isSafeHttpsUrl("http://images.example/cover.jpg"))
        assertFalse(Covers.isSafeHttpsUrl("https://user:pass@images.example/cover.jpg"))
        assertFalse(Covers.isSafeHttpsUrl("https://images.example:8443/cover.jpg"))
        assertFalse(Covers.isSafeHttpsUrl("https://127.0.0.1/cover.jpg"))
        assertFalse(Covers.isSafeHttpsUrl("https://localhost/cover.jpg"))
        assertFalse(Covers.isSafeHttpsUrl("file:///sdcard/cover.jpg"))
    }
}

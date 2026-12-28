package com.o2z.subidash.light.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsStartGateTest {
    @Test fun permissionIsRequiredOnEveryAndroidVersion() {
        assertFalse(GpsStartGate.allowsStart(false, false, true))
        assertFalse(GpsStartGate.allowsStart(false, true, true))
    }

    @Test fun olderAndroidDoesNotRequireLocationForegroundPromotion() {
        assertTrue(GpsStartGate.allowsStart(true, false, true))
        assertTrue(GpsStartGate.allowsStart(true, false, false))
    }

    @Test fun modernAndroidRequiresSuccessfulLocationForegroundPromotion() {
        assertTrue(GpsStartGate.allowsStart(true, true, true))
        assertFalse(GpsStartGate.allowsStart(true, true, false))
    }
}

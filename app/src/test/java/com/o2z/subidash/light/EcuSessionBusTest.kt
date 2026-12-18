package com.o2z.subidash.light

import com.o2z.subidash.light.service.sessionBuses
import org.junit.Assert.assertEquals
import org.junit.Test

class EcuSessionBusTest {
    @Test fun openPortCanUsePassiveKlineWhenAnotherTesterOwnsTheLine() {
        assertEquals(listOf(true, false), sessionBuses(klineOnly = false, bus = "auto", lineShared = true))
    }

    @Test fun elmAutoSkipsActiveKlineWhenAnotherTesterOwnsTheLine() {
        assertEquals(listOf(false), sessionBuses(klineOnly = false, bus = "auto", lineShared = true, klineListenOnlySupported = false))
    }

    @Test fun elmExplicitKlineRefusesUnsafeSharedLine() {
        assertEquals(emptyList<Boolean>(), sessionBuses(klineOnly = false, bus = "kline", lineShared = true, klineListenOnlySupported = false))
    }

    @Test fun elmKlineRemainsAvailableWhenTheLineIsNotShared() {
        assertEquals(listOf(true), sessionBuses(klineOnly = false, bus = "kline", lineShared = false, klineListenOnlySupported = false))
    }

    @Test fun kklRemainsKlineOnlyAndExplicitCanStaysCanOnly() {
        assertEquals(listOf(true), sessionBuses(klineOnly = true, bus = "auto", lineShared = true))
        assertEquals(listOf(false), sessionBuses(klineOnly = false, bus = "can", lineShared = true, klineListenOnlySupported = false))
    }
}

package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.retiredTransportFallbackIndex
import com.o2z.subidash.light.ssm.retiredTransportRecoveryIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RetiredTransportRecoveryTest {
    @Test fun automaticCanRetirementFallsBackToTheConfiguredKlineBus() {
        assertEquals(0, retiredTransportFallbackIndex(listOf(true, false), transportIsKline = false))
    }

    @Test fun explicitCanRetirementRequestsPhysicalAdapterReopen() {
        assertNull(retiredTransportFallbackIndex(listOf(false), transportIsKline = false))
    }

    @Test fun klineRetirementReopensTheSameConfiguredBus() {
        assertNull(retiredTransportFallbackIndex(listOf(true, false), transportIsKline = true))
        assertEquals(0, retiredTransportRecoveryIndex(listOf(true, false), transportIsKline = true, currentBusIndex = 0))
    }

    @Test fun retiredKlineCannotReopenAnInvalidOrNonKlineIndex() {
        assertNull(retiredTransportRecoveryIndex(listOf(false, true), transportIsKline = true, currentBusIndex = 0))
        assertNull(retiredTransportRecoveryIndex(listOf(true), transportIsKline = true, currentBusIndex = 2))
    }

    @Test fun retiredCanStillUsesConfiguredKlineFallback() {
        assertEquals(1, retiredTransportRecoveryIndex(listOf(false, true), transportIsKline = false, currentBusIndex = 0))
    }
}

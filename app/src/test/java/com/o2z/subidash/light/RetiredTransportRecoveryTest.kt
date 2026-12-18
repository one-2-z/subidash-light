package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.retiredTransportFallbackIndex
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

    @Test fun klineRetirementDoesNotSelectTheSameBusAgain() {
        assertNull(retiredTransportFallbackIndex(listOf(true, false), transportIsKline = true))
    }
}

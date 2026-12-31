package com.o2z.subidash.light

import com.o2z.subidash.light.data.IamScale
import com.o2z.subidash.light.service.*
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.EngineInfo
import org.junit.Assert.*
import org.junit.Test

class IdleAndAfrTest {
    @Test fun comparisonExcludesSelfFutureAndMissingSensors() {
        val history = listOf(650f, 700f, 720f, 740f, 1100f, 1200f, 1250f).mapIndexed { i, rpm ->
            IdleSample(i.toLong(), mapOf("rpm" to rpm, "maf" to Float.NaN))
        }
        assertNull(IdleRef.personal(history, "rpm", 4))
        assertNull(IdleRef.personal(history, "maf", 7))
        assertEquals(IdleRef.Band(700f, 740f), IdleRef.personal(history, "rpm", 5))
        assertNull(IdleRef.custom("3", "2"))
        assertNull(IdleRef.custom("1", "Infinity"))
        assertEquals(IdleRef.Band(-1.5f, 2f), IdleRef.custom("−1,5", "2"))
        val e = EngineInfo("EJ20", true, "EJ205", "ROM", "sample")
        assertNotEquals(RulesHost.idleKey(e, ""), RulesHost.idleKey(e.copy(turbo = false), ""))
        assertNotEquals(RulesHost.idleKey(e, ""), RulesHost.idleKey(e.copy(romId = "other"), ""))
        assertEquals(IdleRef.Verdict.HIGH, IdleRef.judge(IdleRef.forEngine(e)!!, history.last().values).first().verdict)
    }

    @Test fun scaleFormatsWithoutChangingGuardValue() {
        val g = GuardState(iam = 0.6875f)
        val previous = IamScale.sixteen
        try {
            IamScale.sixteen = true
            assertEquals("11.00", IamScale.text(g.iam!!).replace(',', '.'))
            assertEquals("IAM 0–16", IamScale.label)
            IamScale.sixteen = false
            assertEquals("0.69", IamScale.text(g.iam!!).replace(',', '.'))
            assertEquals(0.6875f, g.iam!!, 0f)
        } finally { IamScale.sixteen = previous }
    }

    @Test fun warmupNeedsColdPlateauAndEndsAtResponseOrLoad() {
        val m = AfrMonitor()
        val cold = EcuSnapshot(lambda = 1.5f, coolantC = 15, rpm = 1250, speedKmh = 0, throttlePct = 5f,
            injPwMs = 3.5f, mapKpa = 40f, atmKpa = 98f)
        assertEquals(AfrReading.NORMAL, m.read(cold, 1000, false))
        assertEquals(AfrReading.WARMING, m.read(cold, 2600, false))
        assertEquals(AfrReading.NORMAL, m.read(cold.copy(mapKpa = 155f), 2800, false))
        m.read(cold.copy(lambda = 0.95f), 3200, false)
        m.read(cold, 3500, false)
        assertEquals(AfrReading.NORMAL, m.read(cold, 5300, false))
        assertEquals(AfrReading.NO_SENSOR, m.read(cold.copy(lambda = 1f), 5600, true))
        assertEquals(AfrReading.NORMAL, m.read(cold.copy(lambda = 1f, alternateAfr = true), 5900, true))
    }

    @Test fun leanOnOverrunNeedsZeroInjectionForCut() {
        val m = AfrMonitor()
        val overrun = EcuSnapshot(lambda = 1.6f, rpm = 2700, speedKmh = 70, throttlePct = 0f)
        assertEquals(AfrReading.NORMAL, m.read(overrun, 1000, false))
        assertEquals(AfrReading.FUEL_CUT, m.read(overrun.copy(injPwMs = 0f), 1200, false))
        assertEquals(AfrReading.NORMAL, m.read(overrun.copy(injPwMs = 0f, boostKpa = 60f), 1500, false))
    }
}

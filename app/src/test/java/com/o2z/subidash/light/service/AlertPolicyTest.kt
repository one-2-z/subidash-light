package com.o2z.subidash.light.service

import com.o2z.subidash.light.service.Alerts.Level
import org.junit.Assert.*
import org.junit.Test

class AlertPolicyTest {
    private fun policy(vararg off: String, beep: Boolean = true, demo: Boolean = false) =
        AlertPolicy(off.toSet(), beep, demo)

    @Test fun idsAreIndependentOfTheMessageAndNewRulesHaveAFallback() {
        assertEquals(AlertGroup.ENGINE, AlertGroup.of("oilPress"))
        assertEquals(AlertGroup.KNOCK, AlertGroup.of("flkcStep"))
        assertEquals(AlertGroup.TRANSMISSION, AlertGroup.of("lockSlip"))
        assertEquals(AlertGroup.POWER, AlertGroup.of("altLow"))
        assertEquals(AlertGroup.OTHER, AlertGroup.of("newRule"))
        assertEquals(AlertDelivery(true, true), policy().delivery("newRule", Level.WARN, null, true, true))
    }

    @Test fun disablingOneChannelDoesNotDisableTheOtherOrOtherGroups() {
        val p = policy(AlertGroup.TRANSMISSION.bannerKey, AlertGroup.KNOCK.soundKey)
        assertEquals(AlertDelivery(false, true), p.delivery("atfHot", Level.WARN, null, true, true))
        assertEquals(AlertDelivery(true, false), p.delivery("fbkc", Level.WARN, null, true, true))
        assertEquals(AlertDelivery(true, true), p.delivery("hot", Level.WARN, null, true, true))
        assertEquals(AlertDelivery(false, false), p.delivery("turboOk", Level.INFO, null, false, true))
        assertEquals(AlertDelivery(true, false), p.delivery("altHigh", Level.WARN, null, true, false))
    }

    @Test fun silentModesAlsoCoverCriticalAndDirectKnockBeeps() {
        for (p in listOf(policy(beep = false), policy(demo = true), policy(AlertGroup.KNOCK.soundKey))) {
            assertFalse(p.soundAllowed(AlertGroup.KNOCK))
            assertEquals(AlertDelivery(true, false), p.delivery("iam", Level.DANGER, null, true, true))
        }
    }

    @Test fun hiddenWarningRemainsInHistoryAndDangerBreaksThroughCooldown() {
        val p = policy(AlertGroup.ENGINE.bannerKey, AlertGroup.ENGINE.soundKey)
        val cooldown = AlertCooldown()
        fun raise(level: Level, now: Long): Alerts.Alert {
            assertTrue(cooldown.accept("oilPress", level, now, 60000))
            val (banner, sound) = p.delivery("oilPress", level, null, true, true)
            return Alerts.Alert("oilPress", "sample", level, now, AlertSnapshot(banner, sound, emptyMap(), true))
        }
        val warning = raise(Level.WARN, 100)
        val danger = raise(Level.DANGER, 101)
        val saved = AlertHistory.decode(AlertHistory.encode(listOf(danger, warning)))
        assertEquals(listOf(true, false), saved.map { it.snapshot!!.banner })
        assertTrue(saved.none { it.snapshot!!.sound })
        assertFalse(policy().delivery("update", Level.INFO, Level.DANGER, true, false).banner)
        assertFalse(policy().delivery("hot", Level.WARN, Level.DANGER, true, true).banner)
        assertTrue(policy().delivery("hot", Level.DANGER, Level.DANGER, true, true).banner)
    }

    @Test fun delayedDismissalOfAnOlderBannerCannotClearADanger() {
        val old = Alerts.Alert("hot", "sample", Level.WARN, 100)
        val danger = old.copy(level = Level.DANGER, timeMs = 101)
        val previous = Alerts.current.value
        try {
            Alerts.current.value = danger
            Alerts.dismiss(old)
            assertEquals(danger, Alerts.current.value)
            Alerts.dismiss(danger)
            assertNull(Alerts.current.value)
        } finally {
            Alerts.current.value = previous
        }
    }
}

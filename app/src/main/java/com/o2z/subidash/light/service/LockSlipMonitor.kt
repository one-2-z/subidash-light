package com.o2z.subidash.light.service

import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.LockState
import com.o2z.subidash.light.ssm.TcuSnapshot

/** One episode for the two existing 4EAT heuristics. No inference from an unpaired engine/TCU read. */
internal class LockSlipMonitor {
    private var last: Long? = null
    private var gear: Int? = null
    private var excessSince: Long? = null
    private var strongSince: Long? = null
    private var reported: Alerts.Level? = null

    private fun clear() {
        excessSince = null
        strongSince = null
        reported = null
    }

    fun reset() {
        last = null
        gear = null
        clear()
    }

    /** Returns a replacement for this TCU history point only if sustained slip was confirmed. */
    fun observe(x: RuleInput, steady: Boolean, warn: (Alerts.Level, Int, Float) -> Unit): TcuSnapshot? {
        val e = x.e
        val speed = e.speedKmh
        val live = e.sampleElapsedMs > 0
        val now = if (live) e.sampleElapsedMs else x.now
        val ages = e.ages
        if (!steady || speed == null || speed <= 0 || (e.rpm ?: 0) <= 800 ||
            maxOf(e.throttlePct ?: 0f, e.pedalPct ?: 0f) >= 90f ||
            e.ageMs(EcuParams.SPEED, EcuParams.THROTTLE, EcuParams.PEDAL) > EcuSnapshot.HOT_AGE_MS ||
            (ages != null && (!ages.sampled(EcuParams.RPM_H, EcuParams.RPM_L) ||
                ages.trackedAge(EcuParams.RPM_H) != 0 || ages.trackedAge(EcuParams.RPM_L) != 0))) {
            clear()
            return null
        }
        // Fast Poll can leave a 3+ s gap. The 5 s bound is between distinct observations,
        // never a licence to evaluate a held value older than 2.5 s.
        val t = x.t ?: return null
        val at = if (live) t.sampleElapsedMs else t.timeMs
        if (at <= 0 || now - at !in 0L..2500L) return null
        val previous = last
        if (previous != null && at <= previous) return null
        val rpm = if (live) {
            if (t.converterAtMs != at) {
                // A provisional reading can still be refined. A lost pair breaks the window.
                if (t.converterRpm == null || now - at > 2000L) clear()
                return null
            }
            t.converterRpm
        } else e.rpm.takeIf { t.timeMs == e.timeMs && t.sampleElapsedMs == 0L } // synchronous demo
        if ((previous != null && at - previous > 5000L) || t.gear != gear) clear()
        last = at
        gear = t.gear
        val turbine = t.turbineRpm
        if (!LockState.fullyCommanded(t.lockUpPct) || t.gear !in 3..4 ||
            t.range in listOf("P/N", "R", "1", "2") || t.atfC !in 50..149 ||
            turbine == null || turbine <= 0 || rpm == null || rpm <= 800) {
            clear()
            return null
        }
        val diff = rpm - turbine
        val slip = diff * 100f / rpm
        val strong = rpm > 1200 && slip > 10f
        val excess = diff > 40 + speed / 2
        if (!strong && !excess) {
            clear()
            return null
        }
        strongSince = if (strong) strongSince ?: at else null
        excessSince = if (excess) excessSince ?: at else null
        val level = when {
            LockState.of(t.lockUpPct, slip, at - (strongSince ?: at)) == LockState.SLIPPING -> Alerts.Level.DANGER
            at - (excessSince ?: at) >= 10_000L -> Alerts.Level.WARN
            else -> return null
        }
        val prior = reported
        if (prior == null || level > prior) {
            reported = level
            warn(level, diff, slip)
        }
        return t.copy(lock = LockState.SLIPPING, converterRpm = rpm, slipPct = slip)
    }
}

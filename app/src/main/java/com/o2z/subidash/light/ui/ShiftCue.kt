package com.o2z.subidash.light.ui

import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot

/** The oldest byte of the RPM reading can expire before the rest of the live sample. */
internal data class ShiftCue(val progress: Float, val expiresAt: Long) {
    val flash get() = progress >= 1f

    companion object {
        fun from(sample: EcuSnapshot, threshold: Int, now: Long): ShiftCue? {
            val rpm = sample.rpm ?: return null
            if (threshold <= 0 || rpm * 10L <= threshold * 7L) return null
            val age = sample.ages?.let {
                val high = it.trackedAge(EcuParams.RPM_H)?.takeIf { ms -> ms >= 0 } ?: return null
                val low = it.trackedAge(EcuParams.RPM_L)?.takeIf { ms -> ms >= 0 } ?: return null
                maxOf(high, low)
            } ?: 0
            val at = sample.sampleElapsedMs - age
            if (sample.sampleElapsedMs > now || at <= 0 || now - at > EcuSnapshot.HOT_AGE_MS) return null
            val fill = ((rpm * 10L - threshold * 7L) / (3f * threshold)).coerceIn(0f, 1f)
            return ShiftCue(fill, at + EcuSnapshot.HOT_AGE_MS + 1L)
        }
    }
}

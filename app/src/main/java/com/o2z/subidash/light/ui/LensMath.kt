package com.o2z.subidash.light.ui

import com.o2z.subidash.light.service.Gears
import kotlin.math.round

/** Number helpers shared by the dials (the rest of the old «Линза» arithmetic went with that gauge). */
object LensMath {
    /** A scale's end, written as the numbers of the round dials. */
    fun endLabel(x: Float, step: Float, labelDiv: Float): String =
        if (step / labelDiv < 1f) "%.1f".format(x / labelDiv) else round(x / labelDiv).toInt().toString()

    /**
     * The gear for the badge, null when it isn't known. From the gearbox unit when it answers, else from revs per km/h;
     * the tables behind that are Subaru gearboxes, so on another make only ratios learned on the car itself count.
     * No «N»: a standing car in gear would read as neutral.
     */
    fun gear(tcuGear: Int?, rpm: Int?, kmh: Int?, automatic: Boolean, learned: List<Float>, otherMake: Boolean): String? {
        tcuGear?.takeIf { it > 0 }?.let { return it.toString() }
        if (rpm == null || kmh == null) return null
        return Gears.estimate(rpm, kmh, automatic, learned, table = !otherMake)?.toString()
    }
}

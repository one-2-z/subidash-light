package com.o2z.subidash.light.rom

import kotlin.math.abs

/** One event, with all optional readings from its own deepest point. */
data class RomPull(
    val time: Long, val rpm: Double?, val load: Double?, val degrees: Double?,
    val boostKpa: Double? = null, val afr: Double? = null, val source: String? = null,
    val romId: String? = null, val imageHash: String? = null, val definitionHash: String? = null,
    val bump: Boolean = false,
)

data class RomBinding(val romId: String, val imageHash: String, val definitionHash: String)
data class PullCell(val count: Int, val deepest: RomPull)
data class PullLayer(
    val cells: Map<Int, PullCell>, val mapped: Int, val outside: Int, val incomplete: Int, val incompatible: Int,
    val manual: Boolean,
) {
    val excluded get() = outside + incomplete + incompatible
}

/** Light adaptation of CarPulse beta53 RomKnock. Outliers never inflate the edge cells. */
class RomKnock private constructor(
    private val x: DoubleArray, private val y: DoubleArray, private val rpmAcross: Boolean,
) {
    companion object {
        fun from(page: RomSheet): RomKnock? {
            if (!page.hasSurface) return null
            val horizontal = page.fields.getValue(RomPart.X)
            val vertical = page.fields.getValue(RomPart.Y)
            return axes(horizontal.values ?: return null, horizontal.units, vertical.values ?: return null, vertical.units)
                ?.takeIf { it.x.size == page.view.info.cols && it.y.size == page.view.info.rows }
        }

        internal fun axes(x: DoubleArray, xUnit: String, y: DoubleArray, yUnit: String): RomKnock? {
            fun direction(a: DoubleArray): Boolean {
                if (a.size < 2 || a.any { !it.isFinite() }) return false
                return (1..a.lastIndex).all { a[it] > a[it - 1] } || (1..a.lastIndex).all { a[it] < a[it - 1] }
            }
            fun unit(s: String) = when (s.lowercase().replace(" ", "")) {
                "rpm", "об/мин", "1/min" -> "rpm"
                "g/rev", "g/revolution", "г/об" -> "load"
                else -> null
            }
            val a = unit(xUnit) ?: return null
            val b = unit(yUnit) ?: return null
            if (a == b || !direction(x) || !direction(y)) return null
            return RomKnock(x.copyOf(), y.copyOf(), a == "rpm")
        }
    }

    // Search in display order. Equidistant points go to the first displayed index, as in beta53.
    private fun nearest(axis: DoubleArray, value: Double): Int {
        if (value < minOf(axis.first(), axis.last()) || value > maxOf(axis.first(), axis.last())) return -1
        var low = 0
        var high = axis.lastIndex
        val ascending = axis.first() < axis.last()
        while (high - low > 1) {
            val mid = (low + high) / 2
            if ((value > axis[mid]) == ascending) low = mid else high = mid
        }
        return if (abs(value - axis[low]) <= abs(value - axis[high])) low else high
    }

    fun map(binding: RomBinding, events: List<RomPull>, manual: Boolean): PullLayer {
        val cells = mutableMapOf<Int, PullCell>()
        var mapped = 0
        var outside = 0
        var incomplete = 0
        var incompatible = 0
        for (e in events) {
            // Never mix untagged historical rows and positively identified events.
            if (manual != (e.imageHash == null) ||
                e.romId != null && e.romId != binding.romId ||
                e.imageHash != null && !e.imageHash.equals(binding.imageHash, true) ||
                e.definitionHash != null && !e.definitionHash.equals(binding.definitionHash, true)) {
                incompatible++
                continue
            }
            val rpm = e.rpm
            val load = e.load
            val degrees = e.degrees
            if (e.bump || e.time <= 0 || rpm == null || !rpm.isFinite() || rpm <= 0 ||
                load == null || !load.isFinite() || load < 0 || degrees == null || !degrees.isFinite() || degrees >= 0) {
                incomplete++
                continue
            }
            val col = nearest(x, if (rpmAcross) rpm else load)
            val row = nearest(y, if (rpmAcross) load else rpm)
            if (col < 0 || row < 0) {
                outside++
                continue
            }
            val index = row * x.size + col
            val old = cells[index]
            val deepest = if (old == null || degrees < old.deepest.degrees!!) e else old.deepest
            cells[index] = PullCell((old?.count ?: 0) + 1, deepest)
            mapped++
        }
        return PullLayer(cells, mapped, outside, incomplete, incompatible, manual)
    }
}

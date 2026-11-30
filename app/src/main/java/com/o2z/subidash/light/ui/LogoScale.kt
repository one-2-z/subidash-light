package com.o2z.subidash.light.ui

import kotlin.math.max
import kotlin.math.min

/**
 * One large picture to a target size: halving first, as one bilinear step of 5-7 times loses most of the pixels and leaves
 * mush, then the last step. Returns the sizes to go through, the last being the target.
 */
object LogoScale {
    fun steps(srcW: Int, srcH: Int, targetW: Int, targetH: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var w = srcW
        var h = srcH
        while (w / 2 >= targetW && h / 2 >= targetH) { w /= 2; h /= 2; out += w to h }
        if (w != targetW || h != targetH) out += targetW to targetH
        return out
    }

    /**
     * A light unsharp mask on the finished small picture: the fine lines of a badge lose their edge in any downscale. ARGB
     * pixels; alpha stays, a pixel next to a transparent one isn't pushed, so no halo at the logo's outline.
     */
    fun sharpen(px: IntArray, w: Int, h: Int, amount: Float = 0.6f): IntArray {
        val out = px.copyOf()
        fun ch(p: Int, s: Int) = (p ushr s) and 0xFF
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val p = px[i]
            val around = intArrayOf(px[i - 1], px[i + 1], px[i - w], px[i + w])
            if (around.any { (it ushr 24) != (p ushr 24) } || (p ushr 24) == 0) continue
            var v = p and 0xFF000000.toInt()
            for (s in intArrayOf(16, 8, 0)) {
                val mean = around.sumOf { ch(it, s) } / 4f
                val c = ch(p, s) + (ch(p, s) - mean) * amount
                v = v or (c.toInt().coerceIn(0, 255) shl s)
            }
            out[i] = v
        }
        return out
    }

    /** The size a picture fits a box at without changing its shape; never larger than the picture. */
    fun fit(srcW: Int, srcH: Int, boxW: Int, boxH: Int): Pair<Int, Int> {
        val k = min(1f, min(boxW.toFloat() / srcW, boxH.toFloat() / srcH))
        return max(1, Math.round(srcW * k)) to max(1, Math.round(srcH * k))
    }
}

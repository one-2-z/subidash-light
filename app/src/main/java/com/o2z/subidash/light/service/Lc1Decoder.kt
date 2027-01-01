package com.o2z.subidash.light.service

/** ISP2, a single terminated LC-1 on Serial OUT. No LM-1, daisy chains or analog scaling. */
internal class Lc1Decoder {
    enum class Status { WAITING, NORMAL, OXYGEN, CALIBRATING, CALIBRATION_NEEDED, WARMING, ERROR, INVALID }

    data class Reading(
        val status: Status,
        val lambda: Float? = null,
        val afr: Float? = null,
        val error: Int? = null,
    )

    private val packet = IntArray(6)
    private var size = 0
    private var lastByte: Long? = null
    private var lastFrame: Long? = null
    private var previousScale: Int? = null
    private var reading = Reading(Status.WAITING)

    /** Empty reads advance the timeout too. A truncated packet cannot span a long pause. */
    fun read(bytes: ByteArray, count: Int, now: Long): Reading {
        if (lastFrame?.let { now - it !in 0L..300L } == true) {
            invalidate(Status.WAITING)
            lastFrame = null
        }
        if (size != 0 && lastByte?.let { now - it !in 0L..100L } == true) invalidate(Status.INVALID)
        if (count > 0) lastByte = now
        for (i in 0 until count) {
            val b = bytes[i].toInt() and 255
            val valid = when (size) {
                0 -> b == 0xB2
                1 -> b == 0x82
                2 -> (b and 0xE2) == 0x42
                4 -> b < 0x40
                else -> b < 0x80
            }
            if (!valid) {
                invalidate(Status.INVALID)
                if (b != 0xB2) continue
            }
            // Status arrives before the second word, which may be in a later USB read.
            if (size == 2 && (b and 0x1C) != 0) {
                reading = Reading(Status.WAITING)
                previousScale = null
            }
            packet[size++] = b
            if (size == packet.size) {
                size = 0
                lastFrame = now
                decode()
            }
        }
        return reading
    }

    private fun invalidate(status: Status, error: Int? = null) {
        size = 0
        previousScale = null
        reading = Reading(status, error = error)
    }

    private fun decode() {
        val function = (packet[2] shr 2) and 7
        val raw = (packet[4] shl 7) or packet[5]
        when (function) {
            0 -> {
                val scale = ((packet[2] and 1) shl 7) or packet[3]
                // Only publish after two contiguous measuring packets with the same fuel setting.
                if (scale !in 50..255 || raw > 1023) return invalidate(Status.INVALID)
                val lambda = (raw + 500) / 1000f
                reading = if (previousScale == scale) Reading(Status.NORMAL, lambda, lambda * scale / 10f)
                    else Reading(Status.WAITING)
                previousScale = scale
            }
            1 -> invalidate(Status.OXYGEN)
            2, 5 -> invalidate(Status.CALIBRATING)
            3 -> invalidate(Status.CALIBRATION_NEEDED)
            4 -> invalidate(Status.WARMING)
            6 -> invalidate(Status.ERROR, raw)
            else -> invalidate(Status.INVALID)
        }
    }
}

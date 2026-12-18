package com.o2z.subidash.light.ssm

/** Classification of an ISO-TP diagnostic negative response (7F, original SID, NRC). */
internal object SsmCanResponse {
    sealed interface Negative {
        data class Pending(val requestSid: Int) : Negative
        data class Refused(val requestSid: Int, val code: Int) : Negative
        data class Malformed(val reason: String) : Negative
    }

    /** A null result means that [data] is not a negative response; callers still validate its positive payload. */
    fun classify(data: ByteArray, expectedSid: Int? = null): Negative? {
        if (data.isEmpty() || data[0] != 0x7F.toByte()) return null
        if (data.size < 3) return Negative.Malformed("negative response shorter than 3 bytes")

        val sid = data[1].toInt() and 0xFF
        if (expectedSid != null && sid != expectedSid) {
            return Negative.Malformed("negative response SID %02X does not match request %02X".format(sid, expectedSid))
        }

        val nrc = data[2].toInt() and 0xFF
        return if (nrc == RESPONSE_PENDING) Negative.Pending(sid) else Negative.Refused(sid, nrc)
    }

    /**
     * Waits for the final response after one or more NRC 0x78 frames. The caller owns the
     * transport-specific frame boundary and must honor [deadlineNanos]; every receive uses the
     * same absolute deadline so repeated pending responses cannot reset the response window.
     */
    fun awaitFinal(
        expectedSid: Int,
        deadlineNanos: Long,
        receive: (deadlineNanos: Long) -> ByteArray?,
        nowNanos: () -> Long = System::nanoTime,
        onNegative: (Negative) -> Unit = {},
    ): ByteArray? {
        // Subtraction is intentional: System.nanoTime() has an arbitrary origin and may be negative.
        while (deadlineNanos - nowNanos() > 0) {
            val response = receive(deadlineNanos) ?: return null
            if (deadlineNanos - nowNanos() <= 0) return null
            when (val negative = classify(response, expectedSid)) {
                is Negative.Pending -> onNegative(negative)
                is Negative.Refused, is Negative.Malformed -> {
                    onNegative(negative)
                    return null
                }
                null -> return response
            }
        }
        return null
    }

    const val RESPONSE_PENDING = 0x78
}

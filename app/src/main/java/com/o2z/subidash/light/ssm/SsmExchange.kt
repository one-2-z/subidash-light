package com.o2z.subidash.light.ssm

import java.io.IOException

/** The outcome of one transport exchange, before a higher-level read combines chunks. */
sealed interface SsmExchangeResult {
    data class Reply(val bytes: ByteArray) : SsmExchangeResult

    /** A request was not answered; each reason states whether retry/splitting is safe. */
    data class NoResponse(val reason: NoResponseReason) : SsmExchangeResult

    data class AdapterRefused(val code: Int?, val detail: String, val busInitAfterAtbi: Boolean = false) : SsmExchangeResult
    data class Malformed(val detail: String) : SsmExchangeResult
    data class EcuRefused(
        val sid: Int,
        val nrc: Int,
        /** Original complete payload, retained for legacy K-line callers. */
        val rawResponse: ByteArray = byteArrayOf(0x7F, sid.toByte(), nrc.toByte()),
    ) : SsmExchangeResult
    data class EcuPending(
        val sid: Int,
        val rawResponse: ByteArray = byteArrayOf(0x7F, sid.toByte(), SsmCanResponse.RESPONSE_PENDING.toByte()),
    ) : SsmExchangeResult
    data class TransportFailure(val error: IOException) : SsmExchangeResult

    enum class NoResponseReason {
        /** A request was sent, but no complete ECU response arrived before its deadline. */
        TIMEOUT,
        /** No request was sent because another tester owns the K-line. */
        PASSIVE,
        /** The active K-line stream could not be stopped safely. */
        STREAM_BUSY,
        /** J2534 did not acknowledge the initial CAN transmit frame. */
        ADAPTER_NO_ACK,
        /** The ELM returned an explicit no-data response or only non-frame chatter. */
        ECU_SILENT,
        /** NRC 0x78 was received, but no final ECU response arrived before the pending deadline. */
        PENDING_TIMEOUT,
        /** Compatibility result for legacy transports/fakes that only expose nullable bytes. */
        UNKNOWN,
    }
}

/** Classifies a complete SSM/OBD response payload, after its transport framing has been removed. */
internal fun classifySsmResponse(request: ByteArray, response: ByteArray): SsmExchangeResult {
    if (request.isEmpty()) return SsmExchangeResult.Malformed("empty request payload")
    if (response.isEmpty()) return SsmExchangeResult.Malformed("empty response payload")
    if (response[0] != 0x7F.toByte()) return SsmExchangeResult.Reply(response)
    if (response.size < 3) return SsmExchangeResult.Malformed("negative response shorter than 3 bytes")

    val sid = response[1].toInt() and 0xFF
    val requestedSid = request[0].toInt() and 0xFF
    if (sid != requestedSid) {
        return SsmExchangeResult.Malformed(
            "negative response SID %02X does not match request %02X".format(sid, requestedSid),
        )
    }
    val nrc = response[2].toInt() and 0xFF
    return if (nrc == SsmCanResponse.RESPONSE_PENDING) {
        SsmExchangeResult.EcuPending(sid, response)
    } else {
        SsmExchangeResult.EcuRefused(sid, nrc, response)
    }
}

/** Retry/split decisions are deliberately narrow: only known silence/timeouts or opted-in legacy nulls qualify. */
internal fun SsmExchangeResult.allowsReadRetry(): Boolean = when (this) {
    is SsmExchangeResult.NoResponse -> reason == SsmExchangeResult.NoResponseReason.TIMEOUT ||
        reason == SsmExchangeResult.NoResponseReason.ECU_SILENT ||
        reason == SsmExchangeResult.NoResponseReason.UNKNOWN
    else -> false
}

/**
 * [allowsReadRetry], and on the K-line a frame that came back whole but corrupt (its checksum off): the unit has
 * answered, the line garbled it, and a read is harmless to ask once more. It is no evidence of a request-size
 * limit, so it does not start the step-down of [SsmClient.read].
 */
internal fun SsmExchangeResult.allowsReadRepeat(kline: Boolean): Boolean =
    allowsReadRetry() || (kline && this is SsmExchangeResult.Malformed)

/** Compatibility projection for the existing nullable SsmClient APIs; I/O failures remain exceptions. */
internal fun SsmExchangeResult.bytesOrThrow(includeNegativeResponse: Boolean = false): ByteArray? = when (this) {
    is SsmExchangeResult.Reply -> bytes
    is SsmExchangeResult.EcuRefused -> rawResponse.takeIf { includeNegativeResponse }
    is SsmExchangeResult.EcuPending -> rawResponse.takeIf { includeNegativeResponse }
    is SsmExchangeResult.TransportFailure -> throw error
    else -> null
}

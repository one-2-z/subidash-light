package com.o2z.subidash.light.ssm

/** Result of one J2534 CAN frame transmit; NO_ACK is distinct from USB/adapter I/O failure. */
internal enum class IsoTpTransmitResult { SENT, NO_ACK, TIMEOUT }

/**
 * Classic-CAN ISO-TP channel with injected frame I/O and timing. Keeping the state machine
 * independent of OpenPort lets JVM tests exercise malformed frames and timing without USB.
 */
internal class IsoTpChannel(
    private val transmit: (id: Int, data: ByteArray, deadlineNanos: Long) -> IsoTpTransmitResult,
    private val receive: (id: Int, deadlineNanos: Long) -> ByteArray?,
    private val nowNanos: () -> Long = System::nanoTime,
    private val sleepMicros: (Long) -> Unit = ::isoTpSleepMicros,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val maxWaitFrames: Int = MAX_FC_WAIT_FRAMES,
) {
    fun exchange(
        txId: Int,
        rxId: Int,
        body: ByteArray,
        onNegative: (SsmCanResponse.Negative) -> Unit = {},
        onIncomplete: () -> Unit = {},
    ): ByteArray? = exchangeDetailed(txId, rxId, body, onNegative, onIncomplete).bytesOrThrow()

    fun exchangeDetailed(
        txId: Int,
        rxId: Int,
        body: ByteArray,
        onNegative: (SsmCanResponse.Negative) -> Unit = {},
        onIncomplete: () -> Unit = {},
    ): SsmExchangeResult {
        if (body.isEmpty() || body.size > MAX_MESSAGE_SIZE) return SsmExchangeResult.Malformed("ISO-TP payload length outside 1..$MAX_MESSAGE_SIZE")
        val deadline = nowNanos() + timeoutMs * NANOS_PER_MILLI
        var requestStarted = false
        var responseStarted = false
        var incompleteReported = false
        var exchangeFailure: SsmExchangeResult? = null
        fun reportIncomplete() {
            if (requestStarted && !incompleteReported) {
                incompleteReported = true
                onIncomplete()
            }
        }
        try {
            if (!sendMessage(txId, rxId, body, deadline, { requestStarted = true }) { exchangeFailure = it }) {
                reportIncomplete()
                return exchangeFailure ?: SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT)
            }
            var pendingSeen = false
            var terminalResult: SsmExchangeResult? = null
            val response = SsmCanResponse.awaitFinal(
                expectedSid = body[0].toInt() and 0xFF,
                deadlineNanos = deadline,
                receive = { until ->
                    receiveMessage(txId, rxId, until, { responseStarted = true }) { exchangeFailure = it }
                },
                nowNanos = nowNanos,
                onNegative = { negative ->
                    responseStarted = true
                    when (negative) {
                        is SsmCanResponse.Negative.Pending -> pendingSeen = true
                        is SsmCanResponse.Negative.Refused -> terminalResult = SsmExchangeResult.EcuRefused(negative.requestSid, negative.code)
                        is SsmCanResponse.Negative.Malformed -> terminalResult = SsmExchangeResult.Malformed(negative.reason)
                    }
                    onNegative(negative)
                },
            )
            if (response != null) return classifySsmResponse(body, response)
            val failure = terminalResult ?: if (pendingSeen) {
                SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.PENDING_TIMEOUT)
            } else {
                exchangeFailure ?: SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT)
            }
            // A request the ECU never answered at all is ordinary silence: a healthy CAN car drops a block read now
            // and then and answers the next request at once. Only a response that began and did not finish can still
            // have frames on their way, and leaves this stream's boundary uncertain.
            if (failure !is SsmExchangeResult.EcuRefused && responseStarted) reportIncomplete()
            return failure
        } catch (e: Exception) {
            // Adapter/receive exceptions after an accepted request are incomplete transactions too.
            // Preserve cancellation and I/O failures, but prevent this physical CAN stream being reused.
            reportIncomplete()
            if (e is java.io.IOException) return SsmExchangeResult.TransportFailure(e)
            throw e
        }
    }

    private fun sendMessage(
        txId: Int,
        rxId: Int,
        body: ByteArray,
        deadline: Long,
        onRequestStarted: () -> Unit,
        onFailure: (SsmExchangeResult) -> Unit,
    ): Boolean {
        if (body.size <= MAX_SINGLE_FRAME_DATA) {
            when (transmit(txId, byteArrayOf(body.size.toByte()) + body, deadline)) {
                IsoTpTransmitResult.SENT -> { onRequestStarted(); return true }
                IsoTpTransmitResult.NO_ACK -> onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.ADAPTER_NO_ACK))
                IsoTpTransmitResult.TIMEOUT -> onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT))
            }
            return false
        }

        // The 12-bit First Frame length cannot represent larger messages.
        val first = byteArrayOf(
            (0x10 or (body.size shr 8)).toByte(), body.size.toByte(),
        ) + body.copyOfRange(0, FIRST_FRAME_DATA)
        when (transmit(txId, first, deadline)) {
            IsoTpTransmitResult.SENT -> onRequestStarted()
            IsoTpTransmitResult.NO_ACK -> {
                onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.ADAPTER_NO_ACK))
                return false
            }
            IsoTpTransmitResult.TIMEOUT -> {
                onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT))
                return false
            }
        }

        var position = FIRST_FRAME_DATA
        var sequence = 1
        var lastConsecutiveSentNanos: Long? = null
        while (position < body.size) {
            val flow = awaitFlowControl(rxId, deadline, onFailure) ?: return false
            var sentInBlock = 0
            while (position < body.size && (flow.blockSize == 0 || sentInBlock < flow.blockSize)) {
                val beforeFrame = nowNanos()
                if (deadline - beforeFrame <= 0) return false
                val lastSent = lastConsecutiveSentNanos
                if (lastSent != null && flow.stMinMicros > 0) {
                    // Apply the current FC's STmin against the previous CF, even across a new CTS.
                    val requiredNanos = flow.stMinMicros * 1000L
                    val elapsedNanos = (beforeFrame - lastSent).coerceAtLeast(0L)
                    val remainingDelayNanos = requiredNanos - elapsedNanos
                    if (remainingDelayNanos > 0) {
                        val delayMicros = (remainingDelayNanos + 999L) / 1000L
                        if (deadline - beforeFrame <= delayMicros * 1000L) return false
                        sleepMicros(delayMicros)
                        if (deadline - nowNanos() <= 0) return false
                    }
                }
                val end = minOf(position + CONSECUTIVE_FRAME_DATA, body.size)
                val frame = byteArrayOf((0x20 or sequence).toByte()) + body.copyOfRange(position, end)
                when (transmit(txId, frame, deadline)) {
                    IsoTpTransmitResult.SENT -> Unit
                    IsoTpTransmitResult.NO_ACK -> {
                        onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.ADAPTER_NO_ACK))
                        return false
                    }
                    IsoTpTransmitResult.TIMEOUT -> {
                        onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT))
                        return false
                    }
                }
                position = end
                sequence = (sequence + 1) and 0x0F
                sentInBlock++
                lastConsecutiveSentNanos = nowNanos()
            }
        }
        if (deadline - nowNanos() > 0) return true
        onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT))
        return false
    }

    private data class FlowControl(val blockSize: Int, val stMinMicros: Long)

    private fun awaitFlowControl(rxId: Int, deadline: Long, onFailure: (SsmExchangeResult) -> Unit): FlowControl? {
        var waits = 0
        while (deadline - nowNanos() > 0) {
            val frame = receive(rxId, deadline) ?: run {
                onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT))
                return null
            }
            if (deadline - nowNanos() <= 0) {
                onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT))
                return null
            }
            // FC requires PCI + block size + STmin. Never index a truncated frame.
            if (frame.size !in 3..8 || (frame[0].toInt() and 0xF0) != 0x30) {
                onFailure(SsmExchangeResult.Malformed("invalid ISO-TP flow-control frame"))
                return null
            }
            when (frame[0].toInt() and 0x0F) {
                FC_CTS -> {
                    val stMin = decodeStMin(frame[2].toInt() and 0xFF) ?: run {
                        onFailure(SsmExchangeResult.Malformed("reserved ISO-TP STmin value"))
                        return null
                    }
                    return FlowControl(frame[1].toInt() and 0xFF, stMin)
                }
                FC_WAIT -> if (++waits > maxWaitFrames) {
                    onFailure(SsmExchangeResult.Malformed("ISO-TP flow-control WAIT limit exceeded"))
                    return null
                }
                FC_OVERFLOW -> {
                    onFailure(SsmExchangeResult.Malformed("ECU rejected ISO-TP reception with FC overflow"))
                    return null
                }
                else -> {
                    onFailure(SsmExchangeResult.Malformed("unknown ISO-TP flow-control status"))
                    return null
                }
            }
        }
        onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT))
        return null
    }

    private fun receiveMessage(
        txId: Int,
        rxId: Int,
        deadline: Long,
        onFrame: () -> Unit,
        onFailure: (SsmExchangeResult) -> Unit,
    ): ByteArray? {
        val first = receive(rxId, deadline) ?: run {
            onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT))
            return null
        }
        onFrame()
        if (first.isEmpty()) {
            onFailure(SsmExchangeResult.Malformed("empty ISO-TP response frame"))
            return null
        }
        if (deadline - nowNanos() <= 0) {
            onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT))
            return null
        }
        when (first[0].toInt() and 0xF0) {
            PCI_SINGLE -> {
                val size = first[0].toInt() and 0x0F
                if (first.size > 8 || size !in 1..MAX_SINGLE_FRAME_DATA || size > first.size - 1) {
                    onFailure(SsmExchangeResult.Malformed("invalid ISO-TP single-frame length"))
                    return null
                }
                return first.copyOfRange(1, 1 + size)
            }
            PCI_FIRST -> {
                if (first.size < 2) {
                    onFailure(SsmExchangeResult.Malformed("truncated ISO-TP first frame"))
                    return null
                }
                val size = ((first[0].toInt() and 0x0F) shl 8) or (first[1].toInt() and 0xFF)
                // Zero denotes the unsupported extended-length form; FF is only for >7 bytes.
                if (size !in 8..MAX_MESSAGE_SIZE || first.size !in (2 + FIRST_FRAME_DATA)..8) {
                    onFailure(SsmExchangeResult.Malformed("invalid ISO-TP first-frame length"))
                    return null
                }

                val out = java.io.ByteArrayOutputStream(size)
                out.write(first, 2, FIRST_FRAME_DATA)
                when (transmit(txId, byteArrayOf(0x30, 0, 0), deadline)) {
                    IsoTpTransmitResult.SENT -> Unit
                    IsoTpTransmitResult.NO_ACK -> {
                        onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.ADAPTER_NO_ACK))
                        return null
                    }
                    IsoTpTransmitResult.TIMEOUT -> {
                        onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT))
                        return null
                    }
                }

                var expectedSequence = 1
                while (out.size() < size) {
                    val frame = receive(rxId, deadline) ?: run {
                        onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT))
                        return null
                    }
                    if (deadline - nowNanos() <= 0) {
                        onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT))
                        return null
                    }
                    if (frame.size !in 2..8 || (frame[0].toInt() and 0xF0) != PCI_CONSECUTIVE) {
                        onFailure(SsmExchangeResult.Malformed("invalid ISO-TP consecutive frame"))
                        return null
                    }
                    val sequence = frame[0].toInt() and 0x0F
                    if (sequence != expectedSequence) {
                        onFailure(SsmExchangeResult.Malformed("unexpected ISO-TP sequence $sequence, expected $expectedSequence"))
                        return null
                    }
                    expectedSequence = (expectedSequence + 1) and 0x0F
                    val remaining = size - out.size()
                    val available = frame.size - 1
                    // Every non-final CF must carry all seven bytes; only the final CF may be short.
                    if (remaining > CONSECUTIVE_FRAME_DATA && available != CONSECUTIVE_FRAME_DATA) {
                        onFailure(SsmExchangeResult.Malformed("short non-final ISO-TP consecutive frame"))
                        return null
                    }
                    if (available < minOf(remaining, CONSECUTIVE_FRAME_DATA)) {
                        onFailure(SsmExchangeResult.Malformed("truncated ISO-TP consecutive frame"))
                        return null
                    }
                    val count = minOf(available, remaining)
                    if (count <= 0) {
                        onFailure(SsmExchangeResult.Malformed("empty ISO-TP consecutive frame"))
                        return null
                    }
                    out.write(frame, 1, count)
                }
                if (deadline - nowNanos() <= 0) {
                    onFailure(SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.TIMEOUT))
                    return null
                }
                return out.toByteArray().copyOf(size)
            }
            else -> {
                onFailure(SsmExchangeResult.Malformed("unknown ISO-TP PCI type"))
                return null
            }
        }
    }

    private fun decodeStMin(value: Int): Long? = when (value) {
        in 0x00..0x7F -> value * 1000L // 0–127 ms, expressed in microseconds
        in 0xF1..0xF9 -> (value - 0xF0) * 100L // 100–900 μs
        else -> null // 0x80..0xF0 and 0xFA..0xFF are reserved
    }

    companion object {
        /** SubiDash's bounded end-to-end CAN transaction budget; not a protocol-mandated ISO-TP constant. */
        const val DEFAULT_TIMEOUT_MS = 1500L
        /** Local WFTmax policy: stop after three FC.Wait frames per flow-control negotiation. */
        const val MAX_FC_WAIT_FRAMES = 3
        const val MAX_MESSAGE_SIZE = 0xFFF
        const val MAX_SINGLE_FRAME_DATA = 7
        const val FIRST_FRAME_DATA = 6
        const val CONSECUTIVE_FRAME_DATA = 7

        private const val FC_CTS = 0
        private const val FC_WAIT = 1
        private const val FC_OVERFLOW = 2
        private const val PCI_SINGLE = 0x00
        private const val PCI_FIRST = 0x10
        private const val PCI_CONSECUTIVE = 0x20
        private const val NANOS_PER_MILLI = 1_000_000L
    }
}

private fun isoTpSleepMicros(micros: Long) {
    try {
        Thread.sleep(micros / 1000L, ((micros % 1000L) * 1000L).toInt())
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw java.util.concurrent.CancellationException("ISO-TP pacing interrupted").also { it.initCause(e) }
    }
}

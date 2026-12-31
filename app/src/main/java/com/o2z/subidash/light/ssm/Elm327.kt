package com.o2z.subidash.light.ssm

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * ELM327-compatible OBD adapter (Bluetooth "OBD2" dongles and their clones) on any byte stream:
 * "AT…" commands and hex requests end with CR, every answer ends with the '>' prompt.
 *
 * Limits that shape the SSM transports below: the ELM sends at most one CAN frame / 7 data bytes per
 * request, so a read carries one address at a time.
 */
class Elm327(private val input: InputStream, private val output: OutputStream, private val link: Closeable) {
    var version = ""
        private set

    fun open() {
        // wake it up and let the answer to the empty line (a prompt, "?" or a repeat) arrive, however slow the link
        output.write("\r".toByteArray()); output.flush()
        val deadline = System.currentTimeMillis() + 1500
        while (System.currentTimeMillis() < deadline) {
            if (input.available() > 0) { if (input.read() == '>'.code) break } else Thread.sleep(10)
        }
        Thread.sleep(50)
        drain()
        version = cmd("ATZ", 4000).lines().lastOrNull { it.contains("ELM", true) || it.contains("STN", true) }?.trim() ?: "?"
        Thread.sleep(100) // some clones print a second banner after the reset
        drain()
        cmd("ATE0"); cmd("ATL0"); cmd("ATS0")
        cmd("ATAT1") // adaptive timing
        cmd("ATST FF") // wait up to ~1 s for an answer
    }

    /** Sends one line and returns everything up to the prompt, without the prompt. */
    @Synchronized
    fun cmd(line: String, timeoutMs: Long = 2500): String {
        drain() // a late or unasked-for answer must not be taken for this one's
        SsmTrace.log(">> $line")
        output.write((line + "\r").toByteArray(Charsets.US_ASCII))
        output.flush()
        val sb = StringBuilder()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (input.available() > 0) {
                val c = input.read()
                if (c < 0) throw IOException("ELM327: связь потеряна")
                if (c == '>'.code) {
                    val r = sb.toString().replace("\u0000", "").trim()
                    SsmTrace.log("<< ${r.replace('\r', '|')}")
                    return r
                }
                sb.append(c.toChar())
            } else {
                try {
                    Thread.sleep(4)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw java.util.concurrent.CancellationException("ELM pending wait interrupted").also { it.initCause(e) }
                }
            }
        }
        SsmTrace.log("<< timeout: ${sb.toString().trim().replace('\r', '|')}")
        throw ElmTimeout("ELM327: нет ответа на «$line»", partial = sb.toString().replace("\u0000", ""))
    }

    /**
     * Reads a later adapter output block without sending another command. Used only after NRC
     * 0x78: resending the ECU request would start a second diagnostic operation. The ELM prompt
     * terminates each output block; empty prompts are ignored while the absolute wait remains.
     */
    @Synchronized
    fun awaitUnsolicited(deadlineNanos: Long): String? {
        val sb = StringBuilder()
        while (deadlineNanos - System.nanoTime() > 0) {
            if (input.available() > 0) {
                val c = input.read()
                if (c < 0) throw IOException("ELM327: связь потеряна")
                if (c == '>'.code) {
                    val response = sb.toString().replace("\u0000", "").trim()
                    sb.setLength(0)
                    if (response.isNotEmpty()) {
                        SsmTrace.log("<< unsolicited ${response.replace('\r', '|')}")
                        return response
                    }
                } else {
                    sb.append(c.toChar())
                }
            } else {
                try {
                    Thread.sleep(4)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw java.util.concurrent.CancellationException("ELM pending wait interrupted").also { it.initCause(e) }
                }
            }
        }
        if (sb.isNotEmpty()) SsmTrace.log("<< unsolicited timeout: ${sb.toString().trim().replace('\r', '|')}")
        // Do not let bytes already queued after the bounded wait leak into the next AT command.
        drain()
        return null
    }

    private fun drain() {
        var stale = 0
        while (input.available() > 0) { input.read(); stale++ }
        if (stale > 0) SsmTrace.log("(dropped $stale stale bytes)")
    }

    fun close() {
        runCatching { link.close() }
    }

    companion object {
        private val errors = listOf("NO DATA", "ERROR", "?", "STOPPED", "UNABLE", "BUS BUSY", "FB ERROR", "DATA ERROR", "BUFFER FULL")

        fun isError(r: String) = r.isEmpty() || errors.any { r.contains(it, true) }

        fun hex(b: ByteArray) = b.joinToString("") { "%02X".format(it.toInt() and 0xFF) }

        /** Hex text to bytes; anything that is not hex (an "OK", a message) gives an empty array. */
        fun bytes(h: String): ByteArray {
            val s = h.filter { it.isLetterOrDigit() }
            if (s.any { it !in "0123456789ABCDEFabcdef" }) return ByteArray(0)
            return ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }
    }
}

/** No answer within the time: the adapter or the car is slow or silent, the link itself may still be up. */
class ElmTimeout(message: String, val reason: Reason = Reason.PROMPT, internal val partial: String = "") : IOException(message) {
    enum class Reason { PROMPT, PENDING, INCOMPLETE, BUS_INIT_AFTER_ATBI }
}

/** SSM over CAN through an ELM327: 500 kbit/s 11-bit (ATSP6), ECU 7E0/7E8, TCU 7E1/7E9. */
class ElmCanTransport @JvmOverloads constructor(
    private val elm: Elm327,
    private val pendingResponseTimeoutMs: Long = PENDING_RESPONSE_TIMEOUT_MS,
    private val commandTimeoutMs: Long = 3000L,
) : SsmTransport {
    override val name = "ELM327, CAN"
    override val isCan = true
    override val maxReadAddrs = 1 // A8 00 + one 3-byte address fills the single frame
    @Volatile override var lastNrc: Int? = null
        private set
    private var lastAdapterRefusal: String? = null
    private var lastMalformed: String? = null
    private var lastNoResponseReason: SsmExchangeResult.NoResponseReason? = null
    private var dest = -1
    /**
     * A read of one address gets one frame back, and the ELM327 (v1.3 on) takes a digit after the bytes for how many
     * answers to wait for: it gives the answer as soon as that one has come instead of waiting out its timeout for
     * more. With one request per address that wait was in every one of them (VWBNW9VF: 95 ms each, 2.8 s a round).
     * Null until tried, false for good once the adapter refuses it («?»).
     */
    private var countTaken: Boolean? = null
    /** A timed-out NRC 0x78 leaves the ELM stream boundary uncertain; this transport must not be reused. */
    @Volatile private var transportRetired = false
    override val retired: Boolean get() = transportRetired

    fun open() {
        elm.cmd("ATSP6"); elm.cmd("ATCAF1"); elm.cmd("ATH0")
    }

    @Synchronized
    override fun exchangeDetailed(dest: Int, body: ByteArray): SsmExchangeResult {
        if (transportRetired) return SsmExchangeResult.TransportFailure(ElmTimeout("ELM CAN response boundary is uncertain; reconnect required", ElmTimeout.Reason.INCOMPLETE))
        return try {
            val response = exchangeRaw(dest, body)
            val nrc = lastNrc
            val adapterRefusal = lastAdapterRefusal
            val malformed = lastMalformed
            when {
                nrc != null -> SsmExchangeResult.EcuRefused(body.firstOrNull()?.toInt()?.and(0xFF) ?: -1, nrc)
                adapterRefusal != null -> SsmExchangeResult.AdapterRefused(null, adapterRefusal)
                malformed != null -> SsmExchangeResult.Malformed(malformed)
                response != null -> classifySsmResponse(body, response)
                else -> SsmExchangeResult.NoResponse(lastNoResponseReason ?: SsmExchangeResult.NoResponseReason.UNKNOWN)
            }
        } catch (e: ElmTimeout) {
            // No prompt means the adapter command boundary is unknown, even if the ECU request may not have started.
            transportRetired = true
            SsmExchangeResult.TransportFailure(e)
        } catch (e: IOException) {
            transportRetired = true
            SsmExchangeResult.TransportFailure(e)
        } catch (e: java.util.concurrent.CancellationException) {
            transportRetired = true
            throw e
        }
    }

    @Synchronized
    override fun exchange(dest: Int, body: ByteArray): ByteArray? = exchangeDetailed(dest, body).bytesOrThrow()

    private fun exchangeRaw(dest: Int, body: ByteArray): ByteArray? {
        if (transportRetired) throw ElmTimeout("ELM CAN: предыдущий обмен оставил неизвестную границу ответа; требуется переподключение", ElmTimeout.Reason.INCOMPLETE)
        lastNrc = null
        lastAdapterRefusal = null
        lastMalformed = null
        lastNoResponseReason = null
        if (body.size > 7) {
            lastMalformed = "ELM CAN request exceeds the 7-byte single-frame payload"
            return null
        }
        if (dest != this.dest) {
            val tx = if (dest == SsmClient.TCU) "7E1" else "7E0"
            val rx = if (dest == SsmClient.TCU) "7E9" else "7E8"
            elm.cmd("ATSH$tx", commandTimeoutMs); elm.cmd("ATCRA$rx", commandTimeoutMs)
            this.dest = dest
        }
        val one = oneFrame(body) && countTaken != false
        val plain = { elm.cmd(Elm327.hex(body), commandTimeoutMs) }
        var r = try {
            elm.cmd(Elm327.hex(body) + if (one) " 1" else "", commandTimeoutMs)
        } catch (e: ElmTimeout) {
            // The first probe only (countTaken is still null): a clone that hangs on the count digit is asked once more
            // without it, as it always was. One address, a read, harmless to repeat; any other missing prompt means the
            // adapter's command boundary is unknown, and [exchangeDetailed] retires the transport for it.
            if (one && countTaken == null) "" else throw e
        }
        if (one && countTaken == null) {
            when {
                // No prompt at all, a refusal, or no answer only with the digit: once without it. An answer then puts it
                // down to the digit (a clone that hangs on it, or takes it but gives up too soon); none either and the
                // ECU is just silent, the digit tried again later
                r.trim() == "?" || Elm327.isError(r) -> {
                    val refused = r.trim() == "?"
                    r = plain()
                    if (refused || !Elm327.isError(r)) {
                        countTaken = false
                        SsmTrace.log("ELM: no answer count after the request, waiting out its timeout")
                    }
                }
                else -> {
                    countTaken = true
                    SsmTrace.log("ELM: answer count taken, no wait after each answer")
                }
            }
        }
        if (Elm327.isError(r)) {
            val error = r.trim()
            if (error.equals("NO DATA", true) || error.isEmpty()) {
                lastNoResponseReason = SsmExchangeResult.NoResponseReason.ECU_SILENT
            } else {
                lastAdapterRefusal = error
            }
            return null
        }
        val responses = parseAll(r)
        val response = responses.firstOrNull() ?: run {
            val meaningful = r.split('\r', '\n').map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("SEARCHING", true) }
            if (meaningful.isEmpty()) lastNoResponseReason = SsmExchangeResult.NoResponseReason.ECU_SILENT
            else lastMalformed = "ELM CAN output contained no complete response frame"
            return null
        }
        when (val negative = SsmCanResponse.classify(response, body.firstOrNull()?.toInt()?.and(0xFF))) {
            is SsmCanResponse.Negative.Pending -> {
                SsmTrace.log("ELM CAN: ECU response pending (NRC 78); waiting for a later adapter output without resending")
                val deadline = System.nanoTime() + pendingResponseTimeoutMs * 1_000_000L
                val queued = ArrayDeque(responses.drop(1))
                var terminalRefusal = false
                var malformedFollowUp = false
                val final = SsmCanResponse.awaitFinal(
                    expectedSid = negative.requestSid,
                    deadlineNanos = deadline,
                    receive = { until ->
                        while (queued.isEmpty()) {
                            if (until - System.nanoTime() <= 0) break
                            val block = elm.awaitUnsolicited(until) ?: break
                            // SEARCHING/NO DATA/adapter chatter is not the final ECU response.
                            // Keep waiting within the same deadline rather than treating noise as silence.
                            queued.addAll(parseAll(block))
                        }
                        queued.removeFirstOrNull()
                    },
                    nowNanos = System::nanoTime,
                    onNegative = { next ->
                        when (next) {
                            is SsmCanResponse.Negative.Pending -> SsmTrace.log("ELM CAN: response still pending (NRC 78)")
                            is SsmCanResponse.Negative.Refused -> {
                                terminalRefusal = true
                                lastNrc = next.code
                                SsmTrace.log("ELM CAN: ECU refused SID %02X (NRC %02X)".format(next.requestSid, next.code))
                            }
                            is SsmCanResponse.Negative.Malformed -> {
                                malformedFollowUp = true
                                SsmTrace.log("ELM CAN: malformed pending follow-up: ${next.reason}")
                            }
                        }
                    },
                )
                if (final != null || terminalRefusal) return final
                // The ELM prompt is an AT-command boundary, not a guarantee that the ECU
                // cannot send a late frame. Retire this transport so no later command can
                // accidentally consume that frame as its own response; the owner reconnects.
                val reason = if (malformedFollowUp) "malformed pending follow-up" else "no final response before pending deadline"
                SsmTrace.log("ELM CAN: $reason; transport retired to prevent stale-frame crossover")
                if (malformedFollowUp) throw ElmTimeout(reason, ElmTimeout.Reason.INCOMPLETE)
                throw ElmTimeout("ELM CAN: ЭБУ не завершил ответ за ${pendingResponseTimeoutMs} мс; требуется переподключение", ElmTimeout.Reason.PENDING)
            }
            is SsmCanResponse.Negative.Refused -> {
                lastNrc = negative.code
                SsmTrace.log("ELM CAN: ECU refused SID %02X (NRC %02X)".format(negative.requestSid, negative.code))
                return null
            }
            is SsmCanResponse.Negative.Malformed -> {
                SsmTrace.log("ELM CAN: malformed negative response: ${negative.reason}")
                lastMalformed = negative.reason
                return null
            }
            null -> return response
        }
    }

    /** A8 00 and one address: E8 and one byte come back, a single frame. */
    private fun oneFrame(body: ByteArray) = body.size == 5 && body[0] == 0xA8.toByte() && body[1] == 0x00.toByte()

    /** Single frame: one hex line. Multi-frame (ATCAF1): a length line, then "0:…", "1:…" lines. */
    private fun parse(r: String): ByteArray? {
        val lines = r.split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("SEARCHING", true) }
        if (lines.isEmpty()) return null
        if (lines.any { it.length > 2 && it[1] == ':' }) {
            val len = lines.first().takeIf { !it.contains(':') }?.toIntOrNull(16) ?: return null
            val data = lines.filter { it.contains(':') }.joinToString("") { it.substringAfter(':') }
            return Elm327.bytes(data).takeIf { it.size >= len }?.copyOf(len)
        }
        return Elm327.bytes(lines.first()).takeIf { it.isNotEmpty() }
    }

    /** Multiple single-frame responses may share one ELM prompt; indexed lines are one ISO-TP message. */
    private fun parseAll(r: String): List<ByteArray> {
        val lines = r.split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("SEARCHING", true) }
        if (lines.any { it.length > 2 && it[1] == ':' }) return listOfNotNull(parse(r))
        return lines.mapNotNull { line -> Elm327.bytes(line).takeIf { it.isNotEmpty() } }
    }

    override fun close() {}

    companion object {
        /** Bounded P2* response window after the ECU has explicitly returned NRC 0x78. */
        const val PENDING_RESPONSE_TIMEOUT_MS = 5000L
    }
}

/**
 * SSM2 on the K-line through an ELM327 (experimental): ISO 9141 at 4800 baud without the slow init
 * (ATIB48 + ATBI, genuine ELM v1.4+; many clones ignore them). The ELM adds the header 80 <dest> F0 and a
 * sum checksum, which is exactly SSM's.
 */
class ElmKLineTransport @JvmOverloads constructor(private val elm: Elm327, private val commandTimeoutMs: Long = 3000L) : SsmTransport {
    override val name = "ELM327, K-Line"
    override val isCan = false
    override val maxReadAddrs = 1 // length byte + A8 00 + one address = 6 of the 7 bytes
    private var dest = -1

    private var checkBypass = false
    private val busInit = Regex("""\bBUS[ \t]+INIT\b""", RegexOption.IGNORE_CASE)

    fun open() {
        elm.cmd("ATSP3"); elm.cmd("ATIB48"); elm.cmd("ATH1")
        // A prompt-level refusal is optional; a missing prompt is not. Let ElmTimeout abort setup.
        elm.cmd("ATBI")
        checkBypass = true
    }

    @Volatile private var transportRetired = false
    override val retired: Boolean get() = transportRetired

    private data class ParsedFrames(val payloads: List<ByteArray>, val malformed: String? = null)

    @Synchronized
    override fun exchange(dest: Int, body: ByteArray): ByteArray? = exchangeDetailed(dest, body).bytesOrThrow(includeNegativeResponse = true)

    @Synchronized
    override fun exchangeDetailed(dest: Int, body: ByteArray): SsmExchangeResult {
        if (transportRetired) return SsmExchangeResult.TransportFailure(ElmTimeout("ELM K-line response boundary is uncertain; reconnect required", ElmTimeout.Reason.INCOMPLETE))
        if (body.isEmpty() || body.size > 6) return SsmExchangeResult.Malformed("ELM K-line request must contain 1..6 payload bytes")
        return try {
            if (dest != this.dest) {
                elm.cmd("ATSH80%02XF0".format(dest), commandTimeoutMs)
                this.dest = dest
            }
            // Only the first SSM command after ATBI is a probe. ATSH and pending follow-ups are not.
            val probe = checkBypass
            checkBypass = false
            val output = try {
                elm.cmd(Elm327.hex(byteArrayOf(body.size.toByte()) + body), commandTimeoutMs)
            } catch (e: ElmTimeout) {
                if (!probe || !busInit.containsMatchIn(e.partial)) throw e
                throw ElmTimeout("ELM K-line: BUS INIT after ATBI", ElmTimeout.Reason.BUS_INIT_AFTER_ATBI).also { it.initCause(e) }
            }
            if (probe && busInit.containsMatchIn(output)) {
                return SsmExchangeResult.AdapterRefused(null, output, busInitAfterAtbi = true)
            }
            if (Elm327.isError(output)) {
                val error = output.trim()
                return if (error.equals("NO DATA", true) || error.isEmpty()) {
                    SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.ECU_SILENT)
                } else {
                    SsmExchangeResult.AdapterRefused(null, error)
                }
            }

            val parsed = parseFrames(output, dest)
            parsed.malformed?.let { return SsmExchangeResult.Malformed(it) }
            val queued = ArrayDeque(parsed.payloads)
            if (queued.isEmpty()) {
                val chatter = output.split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() }
                return if (chatter.isEmpty() || chatter.all { it.startsWith("SEARCHING", true) }) {
                    SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.ECU_SILENT)
                } else {
                    SsmExchangeResult.Malformed("ELM K-line output contained no complete response frame")
                }
            }

            var pendingDeadline: Long? = null
            while (true) {
                if (queued.isEmpty()) {
                    val deadline = pendingDeadline ?: return SsmExchangeResult.NoResponse(SsmExchangeResult.NoResponseReason.ECU_SILENT)
                    val block = elm.awaitUnsolicited(deadline)
                    if (block == null) {
                        throw ElmTimeout("ELM K-line: ECU did not complete NRC 0x78 within ${PENDING_RESPONSE_TIMEOUT_MS} ms", ElmTimeout.Reason.PENDING)
                    }
                    if (Elm327.isError(block)) {
                        if (block.trim().equals("NO DATA", true)) continue
                        throw ElmTimeout("ELM K-line: adapter error during pending response: ${block.trim()}", ElmTimeout.Reason.INCOMPLETE)
                    }
                    val followUp = parseFrames(block, dest)
                    if (followUp.malformed == null && followUp.payloads.isEmpty()) {
                        val chatter = block.split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() }
                        if (chatter.isEmpty() || chatter.all { it.startsWith("SEARCHING", true) }) continue
                    }
                    if (followUp.malformed != null || followUp.payloads.isEmpty()) {
                        val detail = followUp.malformed ?: "pending follow-up contained no complete frame"
                        throw ElmTimeout("ELM K-line: malformed pending follow-up: $detail", ElmTimeout.Reason.INCOMPLETE)
                    }
                    queued.addAll(followUp.payloads)
                }
                when (val result = classifySsmResponse(body, queued.removeFirst())) {
                    is SsmExchangeResult.EcuPending -> {
                        if (pendingDeadline == null) pendingDeadline = System.nanoTime() + PENDING_RESPONSE_TIMEOUT_MS * 1_000_000L
                        SsmTrace.log("ELM K-line: ECU response pending (NRC 78), waiting without resending")
                    }
                    else -> return result
                }
            }
            @Suppress("UNREACHABLE_CODE")
            SsmExchangeResult.Malformed("unreachable ELM K-line pending loop exit")
        } catch (e: ElmTimeout) {
            transportRetired = true
            SsmExchangeResult.TransportFailure(e)
        } catch (e: IOException) {
            transportRetired = true
            SsmExchangeResult.TransportFailure(e)
        } catch (e: java.util.concurrent.CancellationException) {
            transportRetired = true
            throw e
        }
    }

    private fun parseFrames(output: String, dest: Int): ParsedFrames {
        val all = Elm327.bytes(output.replace("\r", "").replace("\n", ""))
        val payloads = ArrayList<ByteArray>()
        var found = false
        var index = 0
        while (index <= all.size - 4) {
            if (all[index] == 0x80.toByte() && all[index + 1] == 0xF0.toByte() && all[index + 2] == dest.toByte()) {
                found = true
                val length = all[index + 3].toInt() and 0xFF
                val total = 4 + length + 1
                if (all.size - index < total) return ParsedFrames(payloads, "truncated ELM K-line response frame")
                val frame = all.copyOfRange(index, index + total)
                if (KLineTransport.checksum(frame, total - 1) != frame[total - 1]) {
                    return ParsedFrames(payloads, "ELM K-line response checksum mismatch")
                }
                payloads += frame.copyOfRange(4, 4 + length)
                index += total
            } else index++
        }
        return if (!found && all.isNotEmpty()) ParsedFrames(emptyList(), "ELM K-line output did not contain the expected response header")
        else ParsedFrames(payloads)
    }

    override fun close() {}

    companion object {
        const val PENDING_RESPONSE_TIMEOUT_MS = 5000L
    }
}

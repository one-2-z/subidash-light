package com.o2z.subidash.light.ssm

import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.util.SerialInputOutputManager
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Tactrix OpenPort 2.0 and its Chinese clones (USB 0403:CC4B/CC4C/CC4D, CDC-ACM).
 *
 * The adapter speaks a line-oriented ASCII protocol: "ato…" opens a channel, "att…" transmits,
 * "atf…" installs a receive filter, every command ends with a sequence number that the reply
 * ("aro <seq>" / "are <err> <seq>") echoes back. Received bus frames arrive in the same stream as
 * binary records: 'a' 'r' <protocol digit> <len> <RxStatus> <timestamp:4> <data…> on CAN, without the timestamp
 * on the K-line.
 * Wire format from the reverse-engineered vendor DLL, see github.com/roffe/libj2534_openport2.
 */
class OpenPort2(private val port: UsbSerialPort) {
    internal val usbDevice get() = port.driver.device
    private var io: SerialInputOutputManager? = null
    private val parseLock = Any()
    private var buf = ByteArray(8192)
    private var len = 0
    private val replies = LinkedBlockingQueue<String>()
    private var seq = 0
    /** K-line record headers written to the log so far this session (their layout is learned from users' logs). */
    private var rawLogged = 0
    @Volatile var ioError: Exception? = null
        private set
    /** Poison CAN receive for this physical adapter instance after an incomplete ISO-TP exchange. */
    @Volatile private var canReceiveRetired = false

    internal fun retireCanReceiveStream() {
        canReceiveRetired = true
    }

    internal val isCanReceiveRetired: Boolean get() = canReceiveRetired

    internal fun requireCanReceiveStream() {
        if (canReceiveRetired) throw IOException("OpenPort CAN: канал приёма выведен из эксплуатации после незавершённого обмена; переподключите USB-адаптер")
    }

    /** Bus frame callback: J2534 protocol id (3 = ISO9141, 5 = CAN), RxStatus, data. */
    @Volatile var onFrame: ((Int, Int, ByteArray) -> Unit)? = null

    var firmware = ""
        private set

    fun open() {
        runCatching { port.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE) }
        runCatching { port.dtr = true }
        runCatching { port.rts = true }
        // Blocking reads with a timeout, not the async ones (readTimeout 0): the adapter ends a reply of
        // exactly 64 bytes with a zero-length packet, and on an empty async read the library sends a
        // USB GET_STATUS that some head units fail ("USB get_status request failed").
        io = SerialInputOutputManager(port, object : SerialInputOutputManager.Listener {
            override fun onNewData(data: ByteArray) = feed(data)
            override fun onRunError(e: Exception) {
                ioError = e
            }
        }).also { it.readTimeout = 200; it.start() }
        // Drop a half-typed command from a previous session, then make sure it is an OpenPort.
        port.write("\r\n".toByteArray(), 500)
        Thread.sleep(80)
        replies.clear()
        firmware = command("ati").substringAfter(':', "").trim()
        command("ata") // close channels left open by another program
        // the battery on OBD pin 16 as the adapter sees it: without it the K-line and CAN stay dead (no echo either)
        val pin16 = try {
            command("atr 16").trim().split(' ').getOrNull(2)?.toIntOrNull()
        } catch (cancelled: java.util.concurrent.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        pin16?.let { mv ->
            vbatt = mv
            SsmTrace.log("OpenPort: OBD pin 16 at %.1f V".format(mv / 1000f))
        }
    }

    /** Millivolts on OBD pin 16 read at [open], or -1. */
    var vbatt = -1
        private set

    /** Sample pin 16 again before a flash operation. The value from open() may be minutes old. */
    internal fun volts(): Double? = try {
        command("atr 16").trim().split(' ').getOrNull(2)?.toIntOrNull()
            ?.takeIf { it in 1000..40000 }?.let { it / 1000.0 }
    } catch (_: IOException) {
        null
    }

    fun close() {
        runCatching { command("ata", timeoutMs = 600) }
        runCatching { io?.stop() }
        runCatching { port.close() }
    }

    /** Sends "<cmd> <seq>\r\n" (+ raw payload) and returns the matching reply line; throws on "are". */
    @Synchronized
    fun command(cmd: String, payload: ByteArray? = null, timeoutMs: Long = 1500, logged: Boolean = true): String {
        ioError?.let { throw IOException(it) }
        seq = if (seq >= 0xFFFF) 1 else seq + 1
        val my = seq
        val line = "$cmd $my\r\n".toByteArray()
        val out = if (payload == null) line else line + payload
        if (logged) SsmTrace.log(">> $cmd $my" + (payload?.let { " + " + it.toHex(" ") } ?: ""))
        port.write(out, 1000)
        val deadline = System.currentTimeMillis() + timeoutMs
        try {
            while (true) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) throw OpenPortTimeout("OpenPort: нет ответа на «$cmd»")
                val r = replies.poll(left, TimeUnit.MILLISECONDS) ?: continue
                if (logged) SsmTrace.log("<< $r")
                if (r.startsWith("ari")) {
                    if (cmd == "ati") return r else continue
                }
                val parts = r.substring(3).trim().split(' ').filter { it.isNotEmpty() }
                if (parts.lastOrNull()?.toIntOrNull() != my) continue // stale reply of an earlier command
                if (r[2] == 'e') throw OpenPortError(parts.firstOrNull()?.toIntOrNull() ?: -1, cmd)
                return r
            }
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw java.util.concurrent.CancellationException("OpenPort command interrupted").also { it.initCause(interrupted) }
        }
    }

    /** A CAN frame transmit whose USB write and adapter reply share one monotonic deadline. */
    @Synchronized
    internal fun commandUntil(cmd: String, payload: ByteArray? = null, deadlineNanos: Long): String {
        requireCanReceiveStream()
        ioError?.let { throw IOException(it) }
        seq = if (seq >= 0xFFFF) 1 else seq + 1
        val my = seq
        val out = ("$cmd $my\r\n".toByteArray() + (payload ?: ByteArray(0)))
        SsmTrace.log(">> $cmd $my" + (payload?.let { " + " + it.toHex(" ") } ?: ""))

        val beforeWrite = deadlineNanos - System.nanoTime()
        if (beforeWrite <= 0) throw IOException("OpenPort: истёк срок передачи «$cmd»")
        val writeTimeoutMs = ((beforeWrite + 999_999L) / 1_000_000L).coerceIn(1L, 1000L).toInt()
        try {
            port.write(out, writeTimeoutMs)
        } catch (e: Exception) {
            canReceiveRetired = true // a failed write may have transmitted only part of the CAN command
            throw e
        }

        try {
            while (true) {
                val left = deadlineNanos - System.nanoTime()
                if (left <= 0) {
                    canReceiveRetired = true
                    throw OpenPortTimeout("OpenPort: нет ответа на «$cmd» до deadline")
                }
                val r = replies.poll(left, TimeUnit.NANOSECONDS) ?: continue
                if (deadlineNanos - System.nanoTime() <= 0) {
                    canReceiveRetired = true
                    throw OpenPortTimeout("OpenPort: ответ адаптера на «$cmd» пришёл после таймаута; состояние передачи неизвестно")
                }
                SsmTrace.log("<< $r")
                if (r.startsWith("ari")) {
                    if (cmd == "ati") return r else continue
                }
                val parts = r.substring(3).trim().split(' ').filter { it.isNotEmpty() }
                if (parts.lastOrNull()?.toIntOrNull() != my) continue
                if (r[2] == 'e') {
                    val code = parts.firstOrNull()?.toIntOrNull() ?: -1
                    if (code != ERR_TIMEOUT) canReceiveRetired = true
                    throw OpenPortError(code, cmd)
                }
                return r
            }
        } catch (e: InterruptedException) {
            // The USB write has completed; without its ACK we cannot know whether the CAN request reached the bus.
            canReceiveRetired = true
            Thread.currentThread().interrupt()
            throw java.util.concurrent.CancellationException("OpenPort transmit acknowledgement interrupted").also { it.initCause(e) }
        }
    }

    // ---- stream parser (runs on the USB reader thread) ----

    internal fun feed(data: ByteArray) {
        synchronized(parseLock) {
            if (len + data.size > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, len + data.size))
            data.copyInto(buf, len)
            len += data.size
            parse()
        }
    }

    private fun parse() {
        var pos = 0
        while (true) {
            var i = pos
            while (i + 1 < len && !(buf[i] == 'a'.code.toByte() && buf[i + 1] == 'r'.code.toByte())) i++
            if (i + 1 >= len) { pos = if (len > 0 && buf[len - 1] == 'a'.code.toByte()) len - 1 else len; break }
            if (i + 2 >= len) { pos = i; break }
            val c = buf[i + 2].toInt().toChar()
            if (c in '1'..'6') {
                if (i + 3 >= len) { pos = i; break }
                val n = buf[i + 3].toInt() and 0xFF
                if (i + 4 + n > len) { pos = i; break }
                if (n >= 1) {
                    val status = buf[i + 4].toInt() and 0xFF
                    // K-line records carry no timestamp: <RxStatus> <data…> (firmware 1.17, a GD's ROM ID came back
                    // without the first 4 bytes of every record when they were taken for one). A start/end
                    // indication with a timestamp alone (n = 5) carries no data.
                    val kline = c - '0' == ISO9141
                    if (kline && rawLogged < 12) { rawLogged++; SsmTrace.log("op2 rx record proto 3 status %02X len %d".format(status, n)) }
                    val payload = when {
                        kline && n == 5 && status and 0xC0 != 0 -> null
                        kline -> buf.copyOfRange(i + 5, i + 4 + n)
                        n >= 5 -> buf.copyOfRange(i + 9, i + 4 + n)
                        else -> null
                    }
                    if (payload != null) runCatching { onFrame?.invoke(c - '0', status, payload) }
                }
                pos = i + 4 + n
            } else {
                var nl = i + 2
                while (nl < len && buf[nl] != '\n'.code.toByte()) nl++
                if (nl >= len) { pos = i; break }
                replies.offer(String(buf, i, nl - i, Charsets.US_ASCII).trimEnd('\r'))
                pos = nl + 1
            }
        }
        if (pos > 0) {
            buf.copyInto(buf, 0, pos, len)
            len -= pos
        }
    }

    companion object {
        const val VID = 0x0403
        val PIDS = intArrayOf(0xCC4B, 0xCC4C, 0xCC4D)
        const val ISO9141 = 3
        const val CAN = 5
        /** J2534 ERR_TIMEOUT: on a CAN transmit, nobody on the bus acknowledged the frame. */
        const val ERR_TIMEOUT = 9

        fun matches(vid: Int, pid: Int) = vid == VID && pid in PIDS
    }
}

internal class OpenPortTimeout(message: String) : IOException(message)

/** An "are <code>" reply: the adapter refused [cmd] with a J2534 error code. */
class OpenPortError(val code: Int, cmd: String) : IOException("OpenPort: ошибка $code на «$cmd»")

/** SSM over the OpenPort's K-line (ISO9141 channel at 4800 baud), set up like RomRaider does. */
class Op2KLineTransport(private val op2: OpenPort2) : KLineTransport() {
    internal val usbDevice get() = op2.usbDevice
    internal val adapterFirmware get() = op2.firmware
    override val name = "OpenPort 2.0, K-Line"

    fun open() {
        op2.onFrame = { proto, _, data -> if (proto == OpenPort2.ISO9141 && data.isNotEmpty()) onBytes(data) }
        op2.command("ato${OpenPort2.ISO9141} 512 4800 0") // 0x200 = ISO9141_NO_CHECKSUM, we add the SSM checksum
        // P1_MAX, P3_MIN, P4_MIN, LOOPBACK, PARITY (none), DATA_BITS (8)
        listOf(7 to 1, 10 to 1, 12 to 0, 3 to 1, 22 to 0, 32 to 0).forEach { (p, v) ->
            runCatching { op2.command("ats${OpenPort2.ISO9141} $p $v") }
        }
        op2.command("atf${OpenPort2.ISO9141} 1 1 1", byteArrayOf(0, 0)) // pass everything
    }

    override fun writeRaw(packet: ByteArray) {
        op2.command("att${OpenPort2.ISO9141} ${packet.size} 0 1000000", packet, 2500)
    }

    override fun close() {
        op2.onFrame = null
        runCatching { op2.command("atc${OpenPort2.ISO9141}") }
    }
}

/**
 * SSM over CAN (Forester SH and later): 500 kbit/s, ECU 7E0/7E8, TCU 7E1/7E9, the SSM command
 * goes in ISO 15765 (ISO-TP) frames without the K-line header and checksum. The adapter's raw CAN
 * channel is used and ISO-TP is done here, so no flow-control filter setup is needed.
 */
class Op2CanTransport(private val op2: OpenPort2) : SsmTransport {
    internal val usbDevice get() = op2.usbDevice
    internal val adapterFirmware get() = op2.firmware
    override val name = "OpenPort 2.0, CAN"
    override val isCan = true
    @Volatile override var lastNrc: Int? = null
        private set
    override val retired: Boolean get() = op2.isCanReceiveRetired
    private val rx = LinkedBlockingQueue<ByteArray>()
    private val isoTp = IsoTpChannel(
        transmit = { id, data, deadline -> sendFrame(id, data, deadline) },
        receive = { id, deadline -> nextFrame(id, deadline) },
    )

    /** [listen]: everything on the bus comes in, the broadcast frames go to [CanBroadcast]. */
    fun open(listen: Boolean = false) {
        op2.requireCanReceiveStream()
        op2.onFrame = { proto, _, data ->
            if (proto == OpenPort2.CAN && data.size in 5..12) {
                val id = ((data[0].toInt() and 0xFF) shl 24) or ((data[1].toInt() and 0xFF) shl 16) or
                    ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
                if (id in 0x7E0..0x7EF || id in extraRx) rx.offer(data) else if (listen) CanBroadcast.feed(id, data.copyOfRange(4, data.size))
            }
        }
        op2.command("ato${OpenPort2.CAN} 0 500000 0")
        if (listen) {
            // mask 0: every frame on the bus
            op2.command("atf${OpenPort2.CAN} 1 4 4", byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0))
        } else {
            // mask 0x7F0 / pattern 0x7E0: only the diagnostic answers 7E0…7EF
            op2.command("atf${OpenPort2.CAN} 1 4 4", byteArrayOf(0, 0, 0x07, 0xF0.toByte(), 0, 0, 0x07, 0xE0.toByte()))
        }
    }

    /** Answer ids beyond 7E0…7EF asked for by [exchangeId], each with a receive filter of its own. */
    private val extraRx = java.util.concurrent.CopyOnWriteArraySet<Int>()

    @Synchronized
    override fun exchange(dest: Int, body: ByteArray): ByteArray? = exchangeDetailed(dest, body).bytesOrThrow()

    @Synchronized
    override fun exchangeDetailed(dest: Int, body: ByteArray): SsmExchangeResult {
        val txId = if (dest == SsmClient.TCU) 0x7E1 else 0x7E0
        return exchangeIdDetailed(txId, txId + 8, body)
    }

    /** [body] to any unit on 11-bit CAN ([txId], answering from [rxId]): the manufacturer PIDs of OBDb. */
    @Synchronized
    fun exchangeId(txId: Int, rxId: Int, body: ByteArray): ByteArray? = exchangeIdDetailed(txId, rxId, body).bytesOrThrow()

    @Synchronized
    fun exchangeIdDetailed(txId: Int, rxId: Int, body: ByteArray): SsmExchangeResult {
        try {
        op2.requireCanReceiveStream()
        lastNrc = null
        if (rxId !in 0x7E0..0x7EF && rxId !in extraRx) {
            try {
                op2.command("atf${OpenPort2.CAN} 1 4 4", byteArrayOf(0, 0, 0x07, 0xFF.toByte(), 0, 0, (rxId shr 8).toByte(), rxId.toByte()))
            } catch (e: OpenPortError) {
                SsmTrace.log("CAN filter %03X: $e".format(rxId))
                return SsmExchangeResult.AdapterRefused(e.code, "OpenPort refused CAN filter")
            }
            extraRx += rxId
        }
        rx.clear()
        return isoTp.exchangeDetailed(
            txId = txId,
            rxId = rxId,
            body = body,
            onNegative = { negative ->
                when (negative) {
                    is SsmCanResponse.Negative.Pending -> SsmTrace.log("CAN: ECU response pending (NRC 78), waiting within transaction deadline")
                    is SsmCanResponse.Negative.Refused -> {
                        lastNrc = negative.code
                        SsmTrace.log("CAN: ECU refused SID %02X (NRC %02X)".format(negative.requestSid, negative.code))
                    }
                    is SsmCanResponse.Negative.Malformed -> SsmTrace.log("CAN: malformed negative response: ${negative.reason}")
                }
            },
            onIncomplete = {
                op2.retireCanReceiveStream()
                SsmTrace.log("CAN: incomplete ISO-TP transaction; retiring receive stream to prevent late-frame crossover")
            },
        ).also { if (it is SsmExchangeResult.NoResponse) SsmTrace.log("CAN: ${it.reason} before final response") }
        } catch (e: IOException) {
            SsmTrace.log("CAN transport failure: $e")
            return SsmExchangeResult.TransportFailure(e)
        }
    }

    /**
     * NO_ACK when the frame went unacknowledged: no CAN on this OBD socket (K-line cars such as the
     * GD/SG), the same as an ECU that stays silent, so "Авто" goes on with the K-line and OBD-II.
     */
    private fun sendFrame(id: Int, data: ByteArray, deadlineNanos: Long): IsoTpTransmitResult {
        if (deadlineNanos - System.nanoTime() <= 0) return IsoTpTransmitResult.TIMEOUT
        val f = ByteArray(12)
        f[2] = (id shr 8).toByte(); f[3] = id.toByte()
        data.copyInto(f, 4, 0, minOf(8, data.size))
        SsmTrace.log("CAN TX %03X".format(id), f.copyOfRange(4, 12))
        try {
            op2.commandUntil("att${OpenPort2.CAN} 12 0 100000", f, deadlineNanos)
        } catch (e: OpenPortError) {
            if (e.code != OpenPort2.ERR_TIMEOUT) throw e
            SsmTrace.log("CAN: кадр никто не подтвердил, на разъёме нет CAN")
            return IsoTpTransmitResult.NO_ACK
        }
        // A successful, sequence-matched adapter reply means the frame may have reached the bus.
        // Let IsoTpChannel mark the transaction incomplete if the deadline elapsed meanwhile.
        return IsoTpTransmitResult.SENT
    }

    private fun nextFrame(id: Int, deadlineNanos: Long): ByteArray? {
        while (true) {
            val left = deadlineNanos - System.nanoTime()
            if (left <= 0) return null
            val f = rx.poll(left, TimeUnit.NANOSECONDS) ?: return null
            val fid = ((f[0].toInt() and 0xFF) shl 24) or ((f[1].toInt() and 0xFF) shl 16) or
                ((f[2].toInt() and 0xFF) shl 8) or (f[3].toInt() and 0xFF)
            if (fid != id) continue
            val d = f.copyOfRange(4, f.size)
            SsmTrace.log("CAN RX %03X".format(id), d)
            return d
        }
    }

    override fun close() {
        op2.onFrame = null
        runCatching { op2.command("atc${OpenPort2.CAN}") }
    }
}

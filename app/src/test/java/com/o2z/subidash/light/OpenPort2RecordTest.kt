package com.o2z.subidash.light

import com.hoho.android.usbserial.driver.UsbSerialPort
import com.o2z.subidash.light.ssm.KLineTransport
import com.o2z.subidash.light.ssm.Op2KLineTransport
import com.o2z.subidash.light.ssm.OpenPort2
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.SsmExchangeResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class OpenPort2RecordTest {
    /** The parser never touches the port; a proxy that refuses everything is enough. */
    private val port = java.lang.reflect.Proxy.newProxyInstance(
        UsbSerialPort::class.java.classLoader, arrayOf(UsbSerialPort::class.java),
    ) { _, _, _ -> throw UnsupportedOperationException() } as UsbSerialPort

    private fun record(proto: Int, body: ByteArray) = byteArrayOf('a'.code.toByte(), 'r'.code.toByte(), ('0' + proto).code.toByte(), body.size.toByte()) + body

    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test fun aKLineTransmitIsAnsweredWhileItsEchoIsParsedByTheReaderThread() {
        // The adapter answers a transmit with our own echo records first and its «aro» only after them, and all of it
        // is parsed by the USB reader thread. With the inbox lock held across the write the reader could not get
        // through: every request of an OpenPort 2.0 on the K-line timed out after 2.5 s and retired the transport.
        val read = byteArrayOf(0xA8.toByte(), 0x00, 0x00, 0x00, 0x08)
        val request = KLineTransport.packet(SsmClient.ECU, read)
        val answer = byteArrayOf(0x80.toByte(), 0xF0.toByte(), SsmClient.ECU.toByte(), 2, 0xE8.toByte(), 0x5A, 0)
        answer[answer.lastIndex] = KLineTransport.checksum(answer, answer.lastIndex)
        lateinit var op2: OpenPort2
        val port = java.lang.reflect.Proxy.newProxyInstance(
            UsbSerialPort::class.java.classLoader, arrayOf(UsbSerialPort::class.java),
        ) { _, method, args ->
            if (method.name != "write") throw UnsupportedOperationException(method.name)
            val cmd = String(args!![0] as ByteArray, Charsets.US_ASCII).substringBefore("\r\n")
            Thread {
                if (cmd.startsWith("att3")) op2.feed(record(3, bytes(0x20) + request) + record(3, bytes(0x00) + answer))
                op2.feed("aro ${cmd.substringAfterLast(' ')}\r\n".toByteArray(Charsets.US_ASCII))
            }.start()
            null
        } as UsbSerialPort
        op2 = OpenPort2(port)
        val transport = Op2KLineTransport(op2)
        transport.open()
        val result = transport.exchangeDetailed(SsmClient.ECU, read)
        assertTrue(result is SsmExchangeResult.Reply)
        assertArrayEquals(answer.copyOfRange(4, 6), (result as SsmExchangeResult.Reply).bytes)
    }

    @Test fun kLineRecordsHaveNoTimestamp() {
        val op2 = OpenPort2(port)
        val got = mutableListOf<Pair<Int, ByteArray>>()
        op2.onFrame = { proto, _, data -> got += proto to data }
        val echo = bytes(0x80, 0x10, 0xF0, 0x01, 0xBF, 0x40)
        val head = bytes(0x80, 0xF0, 0x10, 0x69, 0xFF, 0xA2, 0x10, 0x11)
        // the echo, a start indication with its timestamp only, the answer's start split over two USB reads
        val stream = record(3, bytes(0x20) + echo) + record(3, bytes(0x80, 1, 2, 3, 4)) + record(3, bytes(0x00) + head)
        op2.feed(stream.copyOfRange(0, 20))
        op2.feed(stream.copyOfRange(20, stream.size))
        assertEquals(2, got.size)
        assertArrayEquals(echo, got[0].second)
        assertArrayEquals(head, got[1].second)
    }

    @Test fun canRecordsKeepTheTimestamp() {
        val op2 = OpenPort2(port)
        var data: ByteArray? = null
        op2.onFrame = { _, _, d -> data = d }
        val frame = bytes(0, 0, 0x07, 0xE8, 0x03, 0x41, 0x0C, 0x1A)
        op2.feed(record(5, bytes(0x00, 9, 9, 9, 9) + frame))
        assertArrayEquals(frame, data)
    }

    @Test fun commandUntilRejectsAnAdapterAckThatArrivesAfterItsDeadline() {
        lateinit var op2: OpenPort2
        var writeTimeoutMs = 0
        val slowPort = java.lang.reflect.Proxy.newProxyInstance(
            UsbSerialPort::class.java.classLoader, arrayOf(UsbSerialPort::class.java),
        ) { _, method, args ->
            if (method.name != "write") throw UnsupportedOperationException(method.name)
            writeTimeoutMs = args!![1] as Int
            Thread.sleep(130L) // deliberately emulate a USB driver returning after its requested timeout
            op2.feed("aro 1\r\n".toByteArray(Charsets.US_ASCII))
            null
        } as UsbSerialPort
        op2 = OpenPort2(slowPort)

        val deadline = System.nanoTime() + 100_000_000L
        val error = runCatching {
            op2.commandUntil("att5 12 0 100000", ByteArray(12), deadline)
        }.exceptionOrNull()

        assertTrue(error is IOException)
        assertTrue(op2.isCanReceiveRetired)
        assertTrue("write timeout was not bounded by remaining deadline: $writeTimeoutMs ms", writeTimeoutMs in 1..100)
    }

    @Test fun commandUntilBoundsAdapterAckWaitByTheSameMonotonicDeadline() {
        val silentPort = java.lang.reflect.Proxy.newProxyInstance(
            UsbSerialPort::class.java.classLoader, arrayOf(UsbSerialPort::class.java),
        ) { _, method, _ ->
            if (method.name == "write") null else throw UnsupportedOperationException(method.name)
        } as UsbSerialPort
        val op2 = OpenPort2(silentPort)
        val started = System.nanoTime()
        val deadline = started + 20_000_000L

        val error = runCatching {
            op2.commandUntil("att5 12 0 100000", ByteArray(12), deadline)
        }.exceptionOrNull()
        val elapsedMs = (System.nanoTime() - started) / 1_000_000L

        assertTrue(error is IOException)
        assertTrue("ACK wait exceeded the transaction deadline: $elapsedMs ms", elapsedMs < 500L)
        assertTrue(op2.isCanReceiveRetired)
    }
}

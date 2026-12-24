package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.Elm327
import com.o2z.subidash.light.ssm.ElmCanTransport
import com.o2z.subidash.light.ssm.SsmClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream

/** Replays a real adapter transcript through the production ELM327 and SSM CAN parsers. */
class ElmCapturedTranscriptTest {
    private class CapturedAdapter(private val replies: Map<String, String>) {
        val commands = ArrayList<String>()
        private val incoming = ArrayDeque<Int>()
        private val currentCommand = StringBuilder()

        val input = object : InputStream() {
            override fun read(): Int = incoming.removeFirstOrNull() ?: -1
            override fun available(): Int = incoming.size
        }

        val output = object : OutputStream() {
            override fun write(value: Int) {
                if (value == '\r'.code) {
                    val command = currentCommand.toString()
                    currentCommand.setLength(0)
                    commands += command
                    if (command.isEmpty()) return
                    val response = replies[command] ?: "?"
                    (response.replace('|', '\r') + "\r>").forEach { incoming.addLast(it.code) }
                } else {
                    currentCommand.append(value.toChar())
                }
            }
        }

        val elm = Elm327(input, output, Closeable { })
    }

    private fun capture(): Map<String, String> = javaClass.getResourceAsStream(
        "/elm/52421A4007-can-2026-12-05.tsv",
    )!!.bufferedReader().useLines { lines ->
        lines.filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { line ->
                val split = line.split('\t', limit = 2)
                require(split.size == 2) { "Bad captured ELM row: $line" }
                split[0] to split[1]
            }
    }

    @Test fun capturedAaAndFirstA8SnapshotReplayThroughProductionTransport() {
        val adapter = CapturedAdapter(capture())
        val transport = ElmCanTransport(adapter.elm)
        adapter.elm.open()
        assertEquals("ELM327 v1.5", adapter.elm.version)
        transport.open()

        val ecu = SsmClient(transport)
        val identity = ecu.init()!!
        assertEquals("A21002", identity.ssmId)
        assertEquals("52421A4007", identity.romId)
        assertArrayEquals(
            byteArrayOf(0xF3.toByte(), 0xFA.toByte(), 0xC9.toByte(), 0x8C.toByte(), 0x02, 0x06, 0x02),
            identity.capabilities.copyOfRange(0, 7),
        )

        val addresses = intArrayOf(
            0x08, 0x0E, 0x0F, 0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x1C,
            0x20, 0x22, 0x23, 0x24, 0x09, 0x0A, 0x46, 0x30, 0x29, 0x0D,
            0x3C, 0x3A, 0xFA, 0x10D, 0xDA, 0xDB, 0xDC, 0x61,
        )
        val expected = byteArrayOf(
            0x5E, 0x0E, 0x5B, 0x00, 0x93.toByte(), 0x24, 0x01, 0x70, 0x0C, 0xB3.toByte(),
            0x0C, 0xFF.toByte(), 0x66, 0x37, 0x94.toByte(), 0x7C, 0x80.toByte(), 0xFF.toByte(),
            0x00, 0x1E, 0xFF.toByte(), 0x00, 0x70, 0x05, 0xFF.toByte(), 0x20, 0x04, 0x00,
        )
        assertArrayEquals(expected, ecu.read(addresses)!!)

        assertTrue(adapter.commands.contains("AA"))
        assertEquals(addresses.size, adapter.commands.count { it.startsWith("A8") })
    }
}

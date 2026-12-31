package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.Elm327
import com.o2z.subidash.light.ssm.ElmCanTransport
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.RomRaider
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.TcuParams
import com.o2z.subidash.light.ssm.UnifiedTelemetryCatalog
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Replays a real adapter transcript through the production ELM327 and SSM CAN parsers. */
class ElmCapturedTranscriptTest {
    private fun hexBytes(value: String) = value.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()

    private fun replayInit(aaResponse: String? = null): com.o2z.subidash.light.ssm.EcuInit {
        val replies = capture().toMutableMap()
        if (aaResponse != null) replies["AA"] = aaResponse
        val adapter = CapturedAdapter(replies)
        val elm = Elm327(adapter.input, adapter.output, Closeable { })
        elm.open()
        val transport = ElmCanTransport(elm)
        transport.open()
        return SsmClient(transport).init()!!
    }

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

    private fun capturedAa(resource: String): String = javaClass.getResourceAsStream(resource)!!
        .bufferedReader().useLines { lines -> lines.first { it.isNotBlank() && !it.startsWith("#") }.substringAfter('\t') }

    /** The existing FreeSSM-derived base poll filter must agree with RomRaider's per-parameter init capability bits. */
    private fun assertBaseCapabilityParity(init: com.o2z.subidash.light.ssm.EcuInit, base: List<com.o2z.subidash.light.ssm.RrParam>) {
        val core = EcuParams.supported(init).toSet()
        val rr = base.filter { p ->
            p.kind == com.o2z.subidash.light.ssm.RrParam.Kind.STD && p.target in setOf(1, 3) &&
                p.addr in EcuParams.pollAddresses && (p.capByte < 0 || init.supports(p.capByte, p.capBit))
        }.flatMap { it.addresses.toList() }.filter { it in EcuParams.pollAddresses }.toSet()
        assertEquals("EcuParams capability map must match RomRaider capByte/capBit for ROM ${init.romId}", rr, core)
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
            hexBytes("""
                F3 FA C9 8C 02 06 02 A8 00 00 00 66 CE D4 FD B8
                00 00 6F 20 00 00 00 00 00 DC 00 00 5D 1F 30 80
                F0 24 1F 02 43 FB 00 F5 C9 84 00 00 00 01 E1 F1
                80 00 81 00 00 00 00 00 00 00 00 00 00 00 00 00
                00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
                00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
            """),
            identity.capabilities,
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

    @Test fun capturedEcuInitProducesStableBundledRomRaiderAvailabilityAndCatalogOrder() {
        val init = replayInit()
        assertEquals("A21002", init.ssmId)
        assertEquals("52421A4007", init.romId)
        assertEquals(96, init.capabilities.size)

        val base = RomRaider.parseBase(File("src/main/assets/romraider_ssm.json").readText())
        assertBaseCapabilityParity(init, base.first)
        val definitions = RomRaider.availableBaseFrom(
            init = init,
            tcu = false,
            profile = "stock",
            definitions = base.first,
            byRom = base.second,
            baseRoms = base.second.keys,
        )
        val catalog = UnifiedTelemetryCatalog.fromResolvedRomRaider(
            ecuRomId = init.romId,
            ecuSsmId = init.ssmId,
            ecuDefinitions = definitions,
        )
        val selectedIds = definitions.map { it.id }.toSet()
        val legacy = RomRaider.watchSelection(definitions, selectedIds)
        val migrated = catalog.ecu.watchSelection(selectedIds)
        val orderedRows = definitions.joinToString("\n") {
            listOf(it.id, it.kind.name, it.target, it.addr, it.len, it.bit, it.deps.joinToString(",")).joinToString("|")
        }
        val orderedAddresses = legacy.second.joinToString(",")
        val rowHash = MessageDigest.getInstance("SHA-256").digest(orderedRows.toByteArray()).joinToString("") { "%02X".format(it) }
        val addressHash = MessageDigest.getInstance("SHA-256").digest(orderedAddresses.toByteArray()).joinToString("") { "%02X".format(it) }

        assertEquals(97, definitions.size)
        assertEquals("C0A19F079FA0401103F4EAEB276C01F2100C64A60AF606DCD87C9C113CE842CC", rowHash)
        assertEquals(63, legacy.second.size)
        assertEquals("13332AE247917416D935B63F411F70FA15489C6E20C5469112E765A27F75AB22", addressHash)
        assertEquals(definitions.map { it.id }, catalog.ecu.entries.map { it.id })
        assertEquals(legacy.first.map { it.id }, migrated.first.map { it.id })
        assertArrayEquals(legacy.second, migrated.second)
    }

    @Test fun legacy6202154007Reads4eatOnTheSeparateCanEndpoint() {
        val replies = capture().toMutableMap()
        val engine = capturedAa("/elm/6202154007-aa-2026-12-21.tsv")
        replies["AA"] = engine
        val adapter = CapturedAdapter(replies)
        adapter.elm.open()
        val client = SsmClient(ElmCanTransport(adapter.elm).apply { open() })
        assertEquals("6202154007", client.init()!!.romId)

        // Only the engine Init is captured. The separate TCU and all of its readings are simulated.
        replies += mapOf(
            "ATSH7E1" to "OK", "ATCRA7E9" to "OK",
            "AA" to ("EAB000011122334455" + "00".repeat(8) + "2902"),
            "A80000004A 1" to "E802", "A80000004C 1" to "E8A0", "A80000004F 1" to "E83C",
            "A800000056 1" to "E882", "A80000006B 1" to "E804",
        )
        val tcu = client.init(SsmClient.TCU)!!
        val addresses = TcuParams.supported(tcu)
        val raw = client.read(addresses, SsmClient.TCU)!!
        val sample = TcuParams.decode(addresses, raw, 1000L, tcu, elapsedNow = 1000L)
        assertEquals(3, sample.gear)
        assertEquals(80f, sample.lockUpPct)
        assertEquals(1920, sample.turbineRpm)
        assertEquals(80, sample.atfC)
        replies["AA"] = engine
        assertEquals("6202154007", client.init()!!.romId)
        assertEquals(
            listOf("ATSH7E0", "ATCRA7E8", "ATSH7E1", "ATCRA7E9", "ATSH7E0", "ATCRA7E8"),
            adapter.commands.filter { it.startsWith("ATSH") || it.startsWith("ATCRA") },
        )
    }

    @Test fun captured6202154007EcuInitProducesStableBundledAvailabilityAndCatalogOrder() {
        val init = replayInit(capturedAa("/elm/6202154007-aa-2026-12-21.tsv"))
        assertEquals("A21002", init.ssmId)
        assertEquals("6202154007", init.romId)
        assertArrayEquals(
            hexBytes("""
                F3 FA C9 8C 02 06 02 A8 00 00 00 66 CE 54 FD B8
                00 00 6F 20 00 00 00 00 00 DC 00 00 5D 1F B0 80
                F0 24 1F 02 40 7B 00 F5 C1 8C 00 00 00 01 E3 F1
                80 00 81 00 00 00 00 00 00 00 00 00 00 00 00 00
                00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
                00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00
            """),
            init.capabilities,
        )

        val base = RomRaider.parseBase(File("src/main/assets/romraider_ssm.json").readText())
        assertBaseCapabilityParity(init, base.first)
        val definitions = RomRaider.availableBaseFrom(
            init = init,
            tcu = false,
            profile = "stock",
            definitions = base.first,
            byRom = base.second,
            baseRoms = base.second.keys,
        )
        val catalog = UnifiedTelemetryCatalog.fromResolvedRomRaider(
            ecuRomId = init.romId,
            ecuSsmId = init.ssmId,
            ecuDefinitions = definitions,
        )
        val selectedIds = definitions.map { it.id }.toSet()
        val legacy = RomRaider.watchSelection(definitions, selectedIds)
        val migrated = catalog.ecu.watchSelection(selectedIds)
        val orderedRows = definitions.joinToString("\n") {
            listOf(it.id, it.kind.name, it.target, it.addr, it.len, it.bit, it.deps.joinToString(",")).joinToString("|")
        }
        val orderedAddresses = legacy.second.joinToString(",")
        val rowHash = MessageDigest.getInstance("SHA-256").digest(orderedRows.toByteArray()).joinToString("") { "%02X".format(it) }
        val addressHash = MessageDigest.getInstance("SHA-256").digest(orderedAddresses.toByteArray()).joinToString("") { "%02X".format(it) }

        assertEquals(139, definitions.size)
        assertEquals("C80939C1F391696340004685E7B885D5F103CD7D41FCFBCC9028CEC7A53A9EE7", rowHash)
        assertEquals(191, legacy.second.size)
        assertEquals("C310CB83B0A07B225FF28EBF44B16B47D43BF6211AF8489E7EE7DAF9D59B43BF", addressHash)
        assertEquals(definitions.map { it.id }, catalog.ecu.entries.map { it.id })
        assertEquals(legacy.first.map { it.id }, migrated.first.map { it.id })
        assertArrayEquals(legacy.second, migrated.second)
    }
}

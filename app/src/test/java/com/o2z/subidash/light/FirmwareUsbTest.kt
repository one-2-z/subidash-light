package com.o2z.subidash.light

import com.hoho.android.usbserial.driver.UsbSerialPort
import com.o2z.subidash.light.ecuflash.DiagnosticBus
import com.o2z.subidash.light.ecuflash.DiagnosticCable
import com.o2z.subidash.light.ecuflash.DensoModel
import com.o2z.subidash.light.flash.*
import com.o2z.subidash.light.rom.EngineMatch
import com.o2z.subidash.light.rom.RomLibrary
import com.o2z.subidash.light.service.EcuLink
import com.o2z.subidash.light.ssm.*
import kg.forester.sg.ecuflash.EcuRefused
import kg.forester.sg.ecuflash.FlashRules
import kg.forester.sg.ecuflash.FlashStep
import kg.forester.sg.ecuflash.FlashStopped
import kg.forester.sg.ecuflash.FlashTrouble
import kg.forester.sg.ecuflash.TrialWrote
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.lang.reflect.Proxy

class FirmwareUsbTest {
    @get:Rule val temp = TemporaryFolder()
    private val expected = EcuInit("010203", "A101B202C3", byteArrayOf())

    @Test fun programmingErrorsHideUntrustedDeviceAndExceptionText() {
        val raw = "java.io.IOException: device details"
        val fallback = "ЭБУ не завершил операцию."
        assertEquals(fallback, programmingFailureText(IllegalStateException(raw)))
        assertEquals(fallback, programmingFailureText(FlashTrouble(raw)))
        assertEquals(fallback, programmingFailureText(FlashTrouble("USB-адаптер занят.\n$raw")))
        assertEquals("В ЭБУ запущена другая программа.",
            programmingFailureText(FlashTrouble("в блоке отвечает другая программа: $raw")))
        assertEquals("блок отказал (запрос номера блока, код 22)",
            programmingFailureText(EcuRefused(FlashStep.IDENTIFY, 0x22, raw)))
    }

    @Test fun programmingErrorsPreserveDriverPromptsAndDistinguishCancellation() {
        val prompts = listOf(
            "USB-адаптер занят.",
            requireNotNull(FlashRules.now(820, null, null, false)),
            requireNotNull(FlashRules.power(11.5, null, false)),
            requireNotNull(FlashRules.power(null, 15, false)),
        )
        for (prompt in prompts) assertEquals(prompt, programmingFailureText(FlashTrouble(prompt)))
        assertEquals("Сеанс остановлен до записи. Для повтора начните заново.", programmingFailureText(FlashStopped()))
        assertEquals("пробная запись изменила память блока, а не должна была: настоящую не начинаю",
            programmingFailureText(TrialWrote()))
    }

    /** Run the real SSM decoder and service FIFO against a fake wire. No Android USB calls. */
    private class Wire(override val isCan: Boolean) : SsmTransport {
        override val name = "OpenPort 2.0, CAN" // even a matching label is not adapter evidence
        override var passive = false
        override var retired = false
        var calls = 0
        var closed = false
        var afterRequest: () -> Unit = {}
        var answer: ByteArray? = byteArrayOf((if (isCan) 0xea else 0xff).toByte(), 1, 2, 3,
            0xa1.toByte(), 1, 0xb2.toByte(), 2, 0xc3.toByte())
        override fun exchange(dest: Int, body: ByteArray): ByteArray? {
            assertEquals(SsmClient.ECU, dest)
            assertArrayEquals(byteArrayOf((if (isCan) 0xaa else 0xbf).toByte()), body)
            calls++
            afterRequest()
            return answer
        }
        override fun close() { closed = true }
    }

    private suspend fun session(wire: Wire, block: suspend (SsmClient) -> Unit) {
        val client = SsmClient(wire)
        val previous = EcuLink.mutex.withLock { EcuLink.client.also { EcuLink.client = client } }
        try {
            block(client)
        } finally {
            EcuLink.mutex.withLock {
                EcuLink.retireQueuedClearRequest(client)
                EcuLink.client = previous
            }
        }
        assertFalse(wire.closed)
    }

    private suspend fun refused(problem: UsbProblem, block: suspend () -> Unit) {
        try {
            block()
            fail("expected $problem")
        } catch (e: UsbIdentificationFailure) {
            assertEquals(problem, e.problem)
        }
    }

    @Test fun cableTypeUsesTheActualTransportAndNeverTheDisplayedLabel() {
        val port = Proxy.newProxyInstance(UsbSerialPort::class.java.classLoader, arrayOf(UsbSerialPort::class.java)) {
            _, _, _ -> error("Must not touch the port")
        } as UsbSerialPort
        assertEquals(DiagnosticCable.KKL, diagnosticCable(KklTransport(port)))
        assertEquals(DiagnosticCable.OPENPORT_13, diagnosticCable(KklTransport(port, true)))
        val op2 = OpenPort2(port)
        assertEquals(DiagnosticCable.OPENPORT_20, diagnosticCable(Op2KLineTransport(op2)))
        assertEquals(DiagnosticCable.OPENPORT_20, diagnosticCable(Op2CanTransport(op2)))
        assertNull(diagnosticCable(Wire(true)))
    }

    @Test fun onlyEngineIdentificationUsesTheExistingClientAndDiagnosticLane() = runBlocking<Unit> {
        for (can in listOf(false, true)) for (cable in DiagnosticCable.entries) {
            val wire = Wire(can)
            session(wire) { client ->
                var pauses = 0
                client.onDiagnosticStart = { pauses++ }
                if (can && cable != DiagnosticCable.OPENPORT_20) {
                    refused(UsbProblem.UNSUPPORTED) { readEngineIdentity(client, expected, cable) { true } }
                    assertEquals(0, wire.calls)
                    assertEquals(0, pauses)
                } else {
                    val identity = readEngineIdentity(client, expected, cable) { true }
                    assertEquals(expected.romId, identity.ecuId)
                    assertEquals(expected.ssmId, identity.ssmId)
                    assertEquals(if (can) DiagnosticBus.CAN else DiagnosticBus.K_LINE, identity.bus)
                    assertEquals(cable, identity.cable)
                    assertEquals(1, wire.calls)
                    assertEquals(1, pauses)
                }
                assertSame(client, EcuLink.client)
            }
        }
    }

    @Test fun allSevenRoutesConnectTheSsmDecoderToXmlAndLibraryWithoutReadingEcuMemory() = runBlocking<Unit> {
        var matched = 0
        for (model in DensoModel.entries) {
            val library = RomLibrary(temp.newFolder())
            val xml = """
                <rom><romid>
                  <xmlid>TEST</xmlid><ecuid>A101B202C3</ecuid>
                  <internalidstring>TEST0001</internalidstring><internalidaddress>20</internalidaddress>
                  <flashmethod>${model.method}</flashmethod><memmodel>${model.chip}</memmodel>
                </romid></rom>
            """.trimIndent()
            library.importDefinitions("test.xml", "test-source", xml.byteInputStream())
            val bytes = ByteArray(model.size)
            "TEST0001".toByteArray().copyInto(bytes, 0x20)
            val file = library.importBin("test.bin", "test-file", bytes.inputStream())
            bytes[0x20] = 0
            library.importBin("other.bin", "other-file", bytes.inputStream())
            for (cable in DiagnosticCable.entries) {
                if (model.bus == DiagnosticBus.CAN && cable != DiagnosticCable.OPENPORT_20) continue
                val wire = Wire(model.bus == DiagnosticBus.CAN)
                session(wire) { client ->
                    val reply = readEngineIdentity(client, expected, cable) { true }
                    val result = library.engineFiles(reply)
                    assertEquals(EngineMatch.SAME_METADATA, result.match)
                    assertEquals(model, result.model)
                    assertEquals(listOf(file), result.images)
                    assertEquals(1, wire.calls)
                    matched++
                }
            }
        }
        assertEquals(7, matched)
    }

    @Test fun disconnectedPassiveRetiredAndReplacedSessionsNeverTransmit() = runBlocking<Unit> {
        val wire = Wire(false)
        session(wire) { client ->
            refused(UsbProblem.CHANGED) { readEngineIdentity(client, expected, DiagnosticCable.KKL) { false } }
            wire.passive = true
            refused(UsbProblem.SHARED) { readEngineIdentity(client, expected, DiagnosticCable.KKL) { true } }
            wire.passive = false
            wire.retired = true
            refused(UsbProblem.CHANGED) { readEngineIdentity(client, expected, DiagnosticCable.KKL) { true } }
            wire.retired = false
            refused(UsbProblem.CHANGED) {
                readEngineIdentity(SsmClient(wire), expected, DiagnosticCable.KKL) { true }
            }
            var observations = 0
            refused(UsbProblem.CHANGED) {
                readEngineIdentity(client, expected, DiagnosticCable.KKL) { ++observations == 1 }
            }
            assertEquals(0, wire.calls)
        }
    }

    @Test fun noResultAfterRevocationOrDifferentEngineResponse() = runBlocking<Unit> {
        val wire = Wire(false)
        session(wire) { client ->
            var valid = true
            wire.afterRequest = { valid = false }
            refused(UsbProblem.CHANGED) { readEngineIdentity(client, expected, DiagnosticCable.KKL) { valid } }
            refused(UsbProblem.DIFFERENT_ID) {
                readEngineIdentity(client, expected.copy(romId = "A101B202C4"), DiagnosticCable.KKL) { true }
            }
            refused(UsbProblem.DIFFERENT_ID) {
                readEngineIdentity(client, expected.copy(ssmId = "010204"), DiagnosticCable.KKL) { true }
            }
            wire.answer!!.fill(0, 4)
            refused(UsbProblem.BAD_ID) {
                readEngineIdentity(client, expected.copy(romId = "0000000000"), DiagnosticCable.KKL) { true }
            }
        }
    }

    @Test fun shortRefusedSilentAndFailedCanAreNeverSuccessful() = runBlocking<Unit> {
        val wire = Wire(true)
        session(wire) { client ->
            for (bytes in listOf(byteArrayOf(0xea.toByte()), byteArrayOf(0x7f, 0xaa.toByte(), 0x11), null)) {
                wire.answer = bytes
                refused(UsbProblem.NO_REPLY) { readEngineIdentity(client, expected, DiagnosticCable.OPENPORT_20) { true } }
            }
            wire.afterRequest = { throw IOException() }
            refused(UsbProblem.NO_REPLY) { readEngineIdentity(client, expected, DiagnosticCable.OPENPORT_20) { true } }
            assertEquals(4, wire.calls)
        }
    }

    @Test fun explicitKLineConfirmationNeverRepeatsAnUnansweredRequest() = runBlocking<Unit> {
        val wire = Wire(false)
        wire.answer = null
        session(wire) { client ->
            refused(UsbProblem.NO_REPLY) { readEngineIdentity(client, expected, DiagnosticCable.KKL) { true } }
            assertEquals(1, wire.calls)
            // Normal service discovery must keep its wake-up retry.
            assertNull(client.init())
            assertEquals(3, wire.calls)
        }
    }
}

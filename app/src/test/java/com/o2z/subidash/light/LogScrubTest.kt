package com.o2z.subidash.light

import com.o2z.subidash.light.service.LogScrub
import com.o2z.subidash.light.ssm.SsmTrace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.GZIPInputStream

class LogScrubTest {
    private val vin = "JF1SG5LS59H012345"
    private val vinHex = vin.map { "%02X".format(it.code) }.joinToString(" ")

    private val raw = listOf(
        "12:00:00.001 VIN: $vin",
        "12:00:00.002 VIN (OBD 09 02): $vin",
        "12:00:00.003 << 014|0: 49 02 01 00 00 00 00|1: 00 00 00 00 00 00 00",
        "12:00:00.004 K RX 87 F1 11 49 02 01 00 00 00 00 00 00 00 3B",
        "12:00:00.005 RX 80 F0 10 E8 A0 00 5C",
        "12:00:00.006 === Bluetooth OBDII 02:00:00:00:00:01, шина K",
        "12:00:00.007 TPMS unknown BR-TPMS 38:89:00:00:A1:B2: 0100:80AA",
        "12:00:00.008 === Wi-Fi 192.168.0.10:35000, шина K",
        "12:00:00.009 gps fix 42.874612, 74.569803 age 40 ms",
        "12:00:00.010 voice heard: включи музыку и поехали домой",
        "12:00:00.011 player: ERROR_CODE_IO_FILE_NOT_FOUND /storage/emulated/0/Music/Artist - Song.mp3",
        "12:00:00.012 2GIS manoeuvre icon «turn_left»: Поверните налево на улицу Ленина",
        "12:00:00.013 bt: broadcast com.android.music.metachanged track=Last Christmas,artist=Wham,id=77",
        "12:00:00.014 music index: java.io.IOException: /sdcard/Music/Секрет.mp3",
        "12:00:00.015 ECU init: SSM 0A1B2C ROM 7A4C700A caps 5D 3F 00 12",
        "12:00:00.016 TX 80 10 F0 05 A8 00 00 00 08 00 5D",
        "12:00:00.018 screen: esp32s3 480x480 fw 12 id 3C8A1F5B9D20",
        "12:00:00.019 USB adapter 1A86:7523/serial-ABC123",
        "12:00:00.020 endpoints [fe80::a1b2:3c4d%wlan0]:35000 and 2001:db8:0:1:2:3:4:5",
        "12:00:00.017 Multitronics: Mult-II, «1.2», build 83",
    ).joinToString("\n")

    private val header = "Машина: «Мой Форестер Вася», коробка AT; адаптер op2, шина K; найден: —; связь: ok; ROM 7A4C700A"

    @Test fun scrubRemovesPrivate() {
        val out = LogScrub.scrub("$header\n\n$raw", setOf("Мой Форестер Вася", vinHex))
        for (secret in listOf(
            "192.168.0.10", vin, "02:00:00:00:00:01", "38:89:00:00:A1:B2", "serial-ABC123",
            "fe80::a1b2:3c4d", "2001:db8:0:1:2:3:4:5",
            "42.874612", "74.569803", "включи музыку", "Вася", "Last Christmas", "Wham", "Артист", "Artist - Song", "Секрет",
            "Ленина", "3C8A1F5B9D20",
        )) assertFalse("left in: $secret\n$out", out.contains(secret))
        // diagnostic context stays; the USB VID:PID remains while its serial and private addresses are hidden
        for (kept in listOf(
            "49 02 01", "1A86:7523/[USB_SERIAL]", "[MAC]",
            "IPV6",
            "ROM 7A4C700A", "caps 5D 3F 00 12", "SSM 0A1B2C", "TX 80 10 F0 05 A8 00 00 00 08 00 5D", "build 83",
            "ERROR_CODE_IO_FILE_NOT_FOUND", "turn_left", "com.android.music.metachanged", "track=", "VIN", "адаптер op2",
        )) assertTrue("lost: $kept\n$out", out.contains(kept))
        assertEquals(out, LogScrub.scrub(out, setOf("Мой Форестер Вася", vinHex)))
    }

    @Test fun explicitIdentifierOptInKeepsVinAndMacButNeverIpOrUsbSerial() {
        val raw = "VIN $vin, BT 02:00:00:00:00:01, sensor 38:89:00:00:A1:B2, IP 192.168.0.10:35000, USB 1A86:7523/serial-ABC123"
        val out = LogScrub.scrub(raw, allowedMacs = setOf("02:00:00:00:00:01"), redactVin = false)
        assertTrue(out.contains(vin))
        assertTrue(out.contains("02:00:00:00:00:01"))
        assertFalse(out.contains("38:89:00:00:A1:B2"))
        assertFalse(out.contains("192.168.0.10"))
        assertFalse(out.contains("serial-ABC123"))
    }

    @Test fun defaultReportKnowsTheVinHexBytesToo() {
        val known = com.o2z.subidash.light.service.LogReport.knownFrom("", "", "", "", vin = vin, includeIdentifiers = false)
        val out = LogScrub.scrub("RX $vinHex", known)
        assertFalse(out.contains(vinHex))
    }

    @Test fun scrubKnownValuesAnywhere() {
        val out = LogScrub.scrub("link to 99:88:77:66:55:44 ok, vin ${vin.lowercase()} car Sam", setOf(vin, "Sam", "99:88:77:66:55:44"))
        assertFalse(out.contains("99:88"))
        assertFalse(out.lowercase().contains(vin.lowercase()))
        assertFalse(out.contains("Sam"))
    }

    // ---- the real path: what is previewed is what is sent, scrubbed





    // ---- when it may go


}

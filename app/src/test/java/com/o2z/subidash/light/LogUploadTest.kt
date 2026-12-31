package com.o2z.subidash.light

import com.o2z.subidash.light.data.KnockStats
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.service.FaultWatch
import com.o2z.subidash.light.service.LogReport
import com.o2z.subidash.light.service.ManualReport
import com.o2z.subidash.light.service.LogScrub
import com.o2z.subidash.light.service.LogUpload
import com.o2z.subidash.light.ssm.SsmTrace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket

class LogUploadTest {
    private val src = File("src/main/java/com/o2z/subidash/light")
    private fun text(path: String) = File(src, path).readText()
    private val url = "https://example.invalid/x"

    private class Fake(val results: List<LogUpload.Result>) : LogUpload.Sender {
        var calls = 0
        override fun post(url: String, id: String, key: String, payload: String): LogUpload.Result {
            val r = results.getOrElse(calls) { results.last() }; calls++; return r
        }
    }
    private class Boom : LogUpload.Sender {
        override fun post(url: String, id: String, key: String, payload: String): LogUpload.Result = throw OutOfMemoryError("test")
    }

    private fun tmp() = File(System.getProperty("java.io.tmpdir"), "subidash-light-up-" + System.nanoTime()).apply { mkdirs() }
    private val on = LogUpload.State(enabled = true, endpoint = url)
    private val prep = { LogUpload.prepare("s", "h", "12:00:00.000 x", emptySet()) }

    // ---- C2: the reply is read, and only "ok" counts

    /** A request as the little server sees it. */
    private class Req(val method: String, val path: String, val body: String)

    /** Answers: (code, headers, body). One connection a request, on 127.0.0.1 only. */
    private class Ans(val code: Int, val body: String = "", val location: String? = null)

    private fun withServer(post: (Req) -> Ans, get: (Req) -> Ans, run: (String) -> Unit) {
        val ss = ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        val t = Thread {
            while (!ss.isClosed) {
                val c = runCatching { ss.accept() }.getOrNull() ?: break
                runCatching {
                    val inp = c.getInputStream().buffered()
                    fun line(): String { val sb = StringBuilder(); while (true) { val ch = inp.read(); if (ch < 0 || ch == '\n'.code) break; if (ch != '\r'.code) sb.append(ch.toChar()) }; return sb.toString() }
                    val first = line().split(" ")
                    var len = 0
                    while (true) { val h = line(); if (h.isEmpty()) break; if (h.lowercase().startsWith("content-length:")) len = h.substringAfter(":").trim().toInt() }
                    val body = String(inp.readNBytes(len), Charsets.US_ASCII)
                    val req = Req(first[0], first[1].substringBefore('?'), body)
                    val a = if (req.method == "POST") post(req) else get(req)
                    val b = a.body.toByteArray()
                    val head = "HTTP/1.1 ${a.code} X\r\n" + (a.location?.let { "Location: $it\r\n" } ?: "") + "Content-Length: ${b.size}\r\nConnection: close\r\n\r\n"
                    c.getOutputStream().apply { write(head.toByteArray()); write(b); flush() }
                }
                runCatching { c.close() }
            }
        }
        t.isDaemon = true; t.start()
        try { run("http://127.0.0.1:${ss.localPort}/exec") } finally { ss.close() }
    }

    private fun answerOf(replyBody: String, code: Int = 200): LogUpload.Result {
        var posted: String? = null; var posts = 0
        var out: LogUpload.Result? = null
        withServer(
            { e -> posts++; posted = e.body; Ans(302, location = "/result") },
            { _ -> Ans(code, replyBody) },
        ) { base -> out = LogUpload.Http.post(base, "ABCD2345", "00112233445566778899aabbccddeeff", "QUJD") }
        assertEquals(1, posts)
        assertEquals("QUJD", posted)
        return out!!
    }

    @Test fun httpOkOnlyOnExactlyOk() {
        assertTrue(answerOf("ok").ok)
        assertTrue(answerOf("ok\n").ok)
        assertFalse(answerOf("too many").ok)
        assertTrue(answerOf("too many").reason.contains("too many"))
        assertFalse(answerOf("bad id").ok)
        assertFalse(answerOf("error").ok)
        assertFalse(answerOf("<html><title>Sign in - Google Accounts</title>").ok)
        assertFalse(answerOf("ok", code = 500).ok)
    }

    @Test fun httpFailures() {
        // the receiver itself fails
        var r: LogUpload.Result? = null
        withServer({ _ -> Ans(500, "x") }, { _ -> Ans(200, "ok") }) { base -> r = LogUpload.Http.post(base, "ABCD2345", "00112233445566778899aabbccddeeff", "QUJD") }
        assertFalse(r!!.ok); assertTrue(r!!.reason.contains("500"))
        // a 302 straight to a login page of another kind of address: not followed to plain http from https is checked by protocol
        withServer({ _ -> Ans(302, location = "https://127.0.0.1:1/login") }, { _ -> Ans(200, "ok") }) { base ->
            r = LogUpload.Http.post(base, "ABCD2345", "00112233445566778899aabbccddeeff", "QUJD")
        }
        assertFalse(r!!.ok)
        // nobody there
        val failed = runCatching { LogUpload.Http.post("http://127.0.0.1:1/exec", "ABCD2345", "00112233445566778899aabbccddeeff", "QUJD") }
        assertTrue(failed.isFailure)
        // and through send() that becomes a reason, not a crash
        val s = object : LogUpload.Sender { override fun post(url: String, id: String, key: String, payload: String) = LogUpload.Http.post("http://127.0.0.1:1/exec", id, key, payload) }
        val res = LogUpload.send(s, url, "ABCD2345", "00112233445566778899aabbccddeeff", prep())
        assertFalse(res.ok); assertTrue(res.reason.isNotEmpty())
    }

    @Test fun refusedIsKeptNotDeleted() {
        val dir = tmp()
        val refuse = Fake(listOf(LogUpload.Result(false, "приём ответил «too many»")))
        assertFalse(LogUpload.sendOrKeep(refuse, url, "ABCD2345", "00112233445566778899aabbccddeeff", prep(), dir, keep = true).ok)
        assertTrue(LogUpload.hasPending(dir))
        assertFalse(LogUpload.retryPending(refuse, url, "ABCD2345", "00112233445566778899aabbccddeeff", dir).ok)
        assertTrue("the kept file is not deleted by a refusal", LogUpload.hasPending(dir))
        assertTrue(LogUpload.retryPending(Fake(listOf(LogUpload.Result(true))), url, "ABCD2345", "00112233445566778899aabbccddeeff", dir).ok)
        assertFalse(LogUpload.hasPending(dir))
        dir.deleteRecursively()
    }

    @Test fun manualIdentifierReportFailureIsNeverQueuedForAutomaticRetry() {
        val dir = tmp()
        val deviceKey = "00112233445566778899aabbccddeeff"
        val refuse = Fake(listOf(LogUpload.Result(false, "offline")))
        val manual = LogUpload.prepare(
            "sys", "VIN JF1SG5LS59H012345", "BT 02:00:00:00:00:01", emptySet(),
            allowedMacs = setOf("02:00:00:00:00:01"), redactVin = false,
        )
        assertTrue(manual.text.contains("JF1SG5LS59H012345") && manual.text.contains("02:00:00:00:00:01"))
        val result = LogUpload.sendManual(refuse, url, "ABCD2345", deviceKey, manual, dir)
        assertFalse(result.ok)
        assertFalse(LogUpload.hasPending(dir))
        dir.deleteRecursively()
    }

    @Test fun sendOrKeepCannotQueueAPreparedPayloadMarkedWithIdentifiers() {
        val dir = tmp()
        val deviceKey = "00112233445566778899aabbccddeeff"
        val refuse = Fake(listOf(LogUpload.Result(false, "offline")))
        val manual = LogUpload.prepare(
            "sys", "VIN JF1SG5LS59H012345", "BT 02:00:00:00:00:01", emptySet(),
            allowedMacs = setOf("02:00:00:00:00:01"), redactVin = false,
        )
        assertTrue(manual.identifiersIncluded)
        assertFalse(LogUpload.sendOrKeep(refuse, url, "ABCD2345", deviceKey, manual, dir, keep = true).ok)
        assertFalse(LogUpload.hasPending(dir))
        dir.deleteRecursively()
    }

    @Test fun automaticPathRefusesAnIdentifiedPreparedPayloadBeforeNetworkSend() {
        val dir = tmp()
        val deviceKey = "00112233445566778899aabbccddeeff"
        var calls = 0
        val sender = object : LogUpload.Sender {
            override fun post(url: String, id: String, key: String, payload: String): LogUpload.Result {
                calls++
                return LogUpload.Result(true)
            }
        }
        val identified = LogUpload.prepare(
            "sys", "VIN JF1SG5LS59H012345", "BT 02:00:00:00:00:01", emptySet(),
            allowedMacs = setOf("02:00:00:00:00:01"), redactVin = false,
        )
        val result = LogUpload.runAuto(sender, on, 1_000L, "ABCD2345", deviceKey, dir, false, {}, { identified })
        assertEquals(LogUpload.Auto.FAILED, result)
        assertEquals(0, calls)
        assertFalse(LogUpload.hasPending(dir))
        dir.deleteRecursively()
    }

    @Test fun legacyPendingWithoutPrivacyMarkerIsDiscardedWithoutSending() {
        val dir = tmp()
        val deviceKey = "00112233445566778899aabbccddeeff"
        dir.mkdirs()
        File(dir, "pending.b64").writeText("possibly-identified-legacy-payload")
        var calls = 0
        val sender = object : LogUpload.Sender {
            override fun post(url: String, id: String, key: String, payload: String): LogUpload.Result {
                calls++
                return LogUpload.Result(true)
            }
        }
        val result = LogUpload.retryPending(sender, url, "ABCD2345", deviceKey, dir)
        assertFalse(result.ok)
        assertEquals(0, calls)
        assertFalse(LogUpload.hasPending(dir))
        assertFalse(File(dir, "pending.kind").exists())
        dir.deleteRecursively()
    }

    // ---- I7 / T1: the automatic send as the app runs it

    @Test fun autoNeverPostsTwiceInOneAttempt() {
        val dir = tmp()
        val bad = Fake(listOf(LogUpload.Result(false, "x")))
        var hist = emptyList<Long>()
        // nothing kept: one POST, kept on failure
        assertEquals(LogUpload.Auto.FAILED, LogUpload.runAuto(bad, on, 1_000L, "ABCD2345", "00112233445566778899aabbccddeeff", dir, false, { hist = it }, prep))
        assertEquals(1, bad.calls); assertEquals(listOf(1_000L), hist)
        // something kept: that one is the only POST, even when it fails
        val bad2 = Fake(listOf(LogUpload.Result(false, "x")))
        assertEquals(LogUpload.Auto.FAILED, LogUpload.runAuto(bad2, on, 10_000_000L, "ABCD2345", "00112233445566778899aabbccddeeff", dir, false, { hist = it }, prep))
        assertEquals(1, bad2.calls)
        val good = Fake(listOf(LogUpload.Result(true)))
        assertEquals(LogUpload.Auto.RETRIED, LogUpload.runAuto(good, on, 20_000_000L, "ABCD2345", "00112233445566778899aabbccddeeff", dir, false, { hist = it }, prep))
        assertEquals(1, good.calls)
        assertFalse(LogUpload.hasPending(dir))
        // at the start with nothing kept: nothing to do
        val none = Fake(listOf(LogUpload.Result(true)))
        assertEquals(LogUpload.Auto.NOTHING, LogUpload.runAuto(none, on, 30_000_000L, "ABCD2345", "00112233445566778899aabbccddeeff", dir, true, { hist = it }, prep))
        assertEquals(0, none.calls)
        dir.deleteRecursively()
    }

    @Test fun autoOffAndLimitsMeanNoPost() {
        val dir = tmp()
        val f = Fake(listOf(LogUpload.Result(true)))
        assertEquals(LogUpload.Auto.OFF, LogUpload.runAuto(f, LogUpload.State(), 0L, "ABCD2345", "00112233445566778899aabbccddeeff", dir, false, {}, prep))
        assertEquals(LogUpload.Auto.OFF, LogUpload.runAuto(f, on.copy(endpoint = ""), 0L, "ABCD2345", "00112233445566778899aabbccddeeff", dir, false, {}, prep))
        assertEquals(0, f.calls)
        // the limits as they are since 0.58 (3 an hour, 15 a day): under them a send still goes
        assertEquals(LogUpload.Auto.SENT, LogUpload.runAuto(f, on.copy(history = listOf(10_000_000L - 600_000L, 10_000_000L - 1_200_000L)), 10_000_000L, "ABCD2345", "00112233445566778899aabbccddeeff", dir, false, {}, prep))
        assertEquals(1, f.calls)
        // the third within the hour is the limit
        assertEquals(LogUpload.Auto.OFF, LogUpload.runAuto(f, on.copy(history = List(3) { 10_000_000L - (it + 1) * 600_000L }), 10_000_000L, "ABCD2345", "00112233445566778899aabbccddeeff", dir, false, {}, prep))
        // and so is the 15th of the day, an hour old or more
        assertEquals(LogUpload.Auto.OFF, LogUpload.runAuto(f, on.copy(history = List(15) { 10_000_000L - 2 * 3_600_000L - it * 600_000L }), 10_000_000L, "ABCD2345", "00112233445566778899aabbccddeeff", dir, false, {}, prep))
        assertEquals(1, f.calls)
        dir.deleteRecursively()
    }

    @Test fun autoSurvivesAnything() {
        var dir = tmp()
        assertEquals(LogUpload.Auto.FAILED, LogUpload.runAuto(Boom(), on, 1L, "ABCD2345", "00112233445566778899aabbccddeeff", dir, false, {}, prep))
        dir = tmp()
        assertEquals(LogUpload.Auto.FAILED, LogUpload.runAuto(Fake(listOf(LogUpload.Result(true))), on, 1L, "ABCD2345", "00112233445566778899aabbccddeeff", dir, false, {}) { throw OutOfMemoryError() })
        dir = tmp()
        assertEquals(LogUpload.Auto.FAILED, LogUpload.runAuto(Fake(listOf(LogUpload.Result(true))), on, 1L, "ABCD2345", "00112233445566778899aabbccddeeff", dir, false, { throw IllegalStateException() }, prep))
        dir.deleteRecursively()
        // the thread of the real one catches Throwable too
        assertTrue(text("service/LogUpload.kt").contains("catch (t: Throwable)"))
    }

    @Test fun autoPreparationFailureDoesNotPersistRawThrowableMessage() {
        val dir = tmp()
        val secret = "DEVICE_KEY_SHOULD_NOT_APPEAR"
        SsmTrace.clear()
        try {
            val result = LogUpload.runAuto(
                Fake(listOf(LogUpload.Result(true))), on, 1_000L, "ABCD2345", secret, dir,
                false, {}, { throw java.io.IOException("https://example.invalid/upload?key=$secret") },
            )
            assertEquals(LogUpload.Auto.FAILED, result)
            assertFalse(SsmTrace.lines().contains(secret))
        } finally {
            SsmTrace.clear()
            dir.deleteRecursively()
        }
    }

    // ---- I4: a fault, not a key-off

    private fun FaultWatch.run(vararg s: Triple<Int, Int?, Float?>) {
        newConnection()
        s.forEachIndexed { i, (rpm, kmh, v) -> sample(rpm, kmh, v, i * 250L) }
    }

    @Test fun faultWatchTellsKeyOffFromHang() {
        val w = FaultWatch()
        // key off standing at idle: the ECU goes dark at 750 rpm, nothing else moved
        w.run(*Array(12) { Triple(750, 0, 14.2f) })
        assertFalse("idle, standing", w.looksLikeFault())
        // the rpm coming down when it stopped, standing
        w.run(Triple(1500, 0, 14.2f), Triple(1450, 0, 14.2f), Triple(1300, 0, 14.1f), Triple(1200, 0, 14.0f))
        assertFalse("rpm falling", w.looksLikeFault())
        // the voltage dropping as the key goes, even above idle
        w.run(Triple(1600, 0, 14.3f), Triple(1600, 0, 14.2f), Triple(1600, 0, 13.1f))
        assertFalse("battery dropping", w.looksLikeFault())
        // driving: the ECU stops answering at 60 km/h, the rpm falling on a lift too
        w.run(Triple(2600, 60, 14.1f), Triple(2400, 60, 14.1f), Triple(2100, 59, 14.1f))
        assertTrue("moving", w.looksLikeFault())
        // standing, steady and well above idle (revved, warming up): a hang
        w.run(*Array(12) { Triple(1800, 0, 14.0f) })
        assertTrue("steady above idle", w.looksLikeFault())
        // creeping at walking pace at idle: not clearly running
        w.run(Triple(800, 4, 14.0f), Triple(800, 4, 14.0f))
        assertFalse(w.looksLikeFault())
        // unknown speed and voltage (an ECU without them): the rpm alone decides
        w.run(Triple(2400, null, null), Triple(2400, null, null))
        assertTrue(w.looksLikeFault())
        w.run(Triple(780, null, null), Triple(780, null, null))
        assertFalse(w.looksLikeFault())
        // the old samples go out of the window: a rev long before the idle doesn't count as falling
        w.newConnection()
        w.sample(3000, 50, 14f, 0)
        for (t in 1..20) w.sample(1800, 0, 14f, t * 500L)
        assertTrue(w.looksLikeFault())
    }

    @Test fun faultWatchTakesSpeedOfTheSameSample() {
        val w = FaultWatch()
        w.newConnection()
        // moving at idle rpm: the sample's own speed makes it a fault
        w.sample(820, 70, 14f, 0L); w.sample(820, 70, 14f, 500L)
        assertTrue("moving at idle rpm", w.looksLikeFault())
        // standing at the same rpm: the sample's own speed decides, and it is not moving
        w.newConnection()
        w.sample(820, 0, 14f, 0L); w.sample(820, 0, 14f, 500L)
        assertFalse("the sample's own speed decides", w.looksLikeFault())
    }

    @Test fun faultWatch() {
        val w = FaultWatch()
        w.newConnection()
        // key off: rpm falls to 0 and the data goes on for a while, then stops
        for (t in 0..10) w.sample(if (t < 2) 800 else 0, null, null, t * 500L)
        assertFalse(w.looksLikeFault())
        // the engine dies at once: above 500 up to the last sample
        w.newConnection()
        for (t in 0..10) w.sample(2400, null, null, t * 500L)
        assertTrue(w.looksLikeFault())
        // 30 s later still down on a running unit: once
        assertFalse(w.confirm(linkUp = true, waitedMs = 30_000))
        assertFalse(w.confirm(linkUp = false, waitedMs = 5_000))
        assertFalse("slept through", w.confirm(linkUp = false, waitedMs = 20 * 60_000))
        assertTrue(w.confirm(linkUp = false, waitedMs = 30_100))
        assertFalse(w.confirm(linkUp = false, waitedMs = 30_100))
        assertFalse(w.looksLikeFault())
        w.newConnection()
        w.sample(3000, null, null, 1L)
        assertTrue(w.looksLikeFault())
        val svc = text("service/EcuService.kt")
        assertFalse("developer uploads are disabled", svc.contains("LogUpload.auto("))
    }

    // ---- C1: the VIN read does not reach the log

    @Test fun mutedReadLeavesNothing() {
        SsmTrace.clear()
        SsmTrace.polling = true
        SsmTrace.log("before")
        val r = SsmTrace.muted {
            SsmTrace.log("CAN RX 7E8", byteArrayOf(0x10, 0x12, 0xE8.toByte(), 0x4A, 0x46))
            SsmTrace.log("<< E84A"); SsmTrace.log("RX 80 F0 4A 46 31", keep = true)
            7
        }
        assertEquals(7, r)
        runCatching { SsmTrace.muted { error("read failed") } }
        SsmTrace.log("VIN read ok, 17 bytes")
        SsmTrace.polling = false
        val all = SsmTrace.lines()
        assertTrue(all.contains("before")); assertTrue(all.contains("VIN read ok, 17 bytes"))
        assertFalse(all.contains("7E8")); assertFalse(all.contains("E84A")); assertFalse(all.contains("4A 46"))
        SsmTrace.clear()
    }

    @Test fun everyVinReadIsUnderTheMute() {
        val svc = text("service/SsmConnectionChecks.kt").lines()
        val reads = svc.withIndex().filter { (_, line) ->
            line.contains("IntArray(17)") || line.contains("byteArrayOf(0x09, 0x02)")
        }
        assertEquals(2, reads.size)
        reads.forEach { (index, line) ->
            val enclosingLines = svc.subList((index - 4).coerceAtLeast(0), index + 1)
            assertTrue(line, enclosingLines.any { it.contains("SsmTrace.muted") })
        }
        val obd = text("ssm/Obd2.kt").lines()
        val info02 = obd.filter { it.contains("info(0x02)") }
        assertEquals(1, info02.size); assertTrue(info02[0].contains("SsmTrace.muted"))
        // the OBD VIN is only ever asked through that one
        assertEquals(0, obd.count { it.contains("0x09, 0x02") })
        // and the lines that say what happened carry no VIN
        assertFalse(text("service/EcuService.kt").contains("VIN: \${"))
        assertFalse(text("service/EcuService.kt").contains("VIN (OBD 09 02): \${"))
    }

    // ---- I1, I2: the real formats

    @Test fun knownValuesIncludeTheBluetoothName() {
        val k = com.o2z.subidash.light.service.LogReport.knownFrom(
            "Мой Форестер", "", "OBDII-Vasya", "192.168.0.10:35000",
            btAddress = "02:00:00:00:00:01", vin = "JF1SG5LS59H012345", includeIdentifiers = false,
        )
        assertTrue("OBDII-Vasya" in k && "192.168.0.10" in k && "Мой Форестер" in k)
        assertTrue("JF1SG5LS59H012345" in k && "02:00:00:00:00:01" in k)
        val out = LogScrub.scrub("12:00:00.001 === Bluetooth OBDII-Vasya 02:00:00:00:00:01, шина K\nсвязь: Подключение к OBDII-Vasya…", k)
        assertFalse(out.contains("02:00:00:00:00:01"))
        assertFalse(out.contains("Vasya"))
        val optedIn = com.o2z.subidash.light.service.LogReport.knownFrom(
            "Мой Форестер", "", "OBDII-Vasya", "192.168.0.10:35000",
            btAddress = "02:00:00:00:00:01", vin = "JF1SG5LS59H012345", includeIdentifiers = true,
        )
        val manual = LogScrub.scrub(
            "VIN JF1SG5LS59H012345 BT 02:00:00:00:00:01 IP 192.168.0.10:35000",
            optedIn, allowedMacs = setOf("02:00:00:00:00:01"), redactVin = false,
        )
        assertTrue(manual.contains("JF1SG5LS59H012345") && manual.contains("02:00:00:00:00:01"))
        assertFalse(manual.contains("192.168.0.10"))
        val addressAsName = com.o2z.subidash.light.service.LogReport.knownFrom(
            "", "", "02:00:00:00:00:01", "", btAddress = "02:00:00:00:00:01", includeIdentifiers = true,
        )
        assertTrue(LogScrub.scrub("BT 02:00:00:00:00:01", addressAsName, allowedMacs = setOf("02:00:00:00:00:01")).contains("02:00:00:00:00:01"))
        assertTrue(text("service/LogReport.kt").contains("btName = s.btName"))
    }

    @Test fun reportCanHideIdentifiersWithoutRevealingNetworkIpOrUsbSerial() {
        val vin = "JF1SG5LS59H012345"
        val mac = "02:00:00:00:00:01"
        val header = "VIN $vin BT $mac IP 192.168.0.10:35000 USB 1A86:7523/serial-ABC123"
        val privateKnown = com.o2z.subidash.light.service.LogReport.knownFrom("", "", "", "", btAddress = mac, vin = vin, includeIdentifiers = false)
        val redacted = LogUpload.prepare("sys", header, "trace $vin $mac", privateKnown)
        assertFalse(redacted.text.contains(vin) || redacted.text.contains(mac))
        assertFalse(redacted.text.contains("192.168.0.10") || redacted.text.contains("serial-ABC123"))

        val optedIn = com.o2z.subidash.light.service.LogReport.knownFrom("", "", "", "", btAddress = mac, vin = vin, includeIdentifiers = true)
        val manual = LogUpload.prepare("sys", header, "trace $vin $mac", optedIn, allowedMacs = setOf(mac), redactVin = false)
        assertTrue(manual.text.contains(vin) && manual.text.contains(mac))
        assertFalse(manual.text.contains("192.168.0.10") || manual.text.contains("serial-ABC123"))

        val defaults = com.o2z.subidash.light.service.LogReport.knownFrom("", "", "", "", btAddress = mac, vin = vin)
        val defaultManual = LogUpload.prepare("sys", header, "trace $vin $mac", defaults,
            allowedMacs = setOf(mac), redactVin = false)
        assertTrue("VIN and adapter MAC are included by default", defaultManual.text.contains(vin) && defaultManual.text.contains(mac))
    }

    @Test fun generalReportUsesOnlyTheSelectedTripSnapshot() {
        val trip = Repo.knock.value
        val session = Repo.rrSession.value
        val polling = SsmTrace.polling
        val vin = "JF1SG5LS59H012345"
        val mac = "02:00:00:00:00:01"
        val id = "ABCD2345"
        val known = LogReport.knownFrom("", "", "", "", btAddress = mac, vin = vin, includeIdentifiers = false) + id
        fun preview(report: ManualReport) = LogUpload.prepare(
            "sys", "ID устройства: $id", known = known, manual = report,
        )
        try {
            SsmTrace.clear()
            SsmTrace.polling = true
            Repo.knock.value = KnockStats(1000)
            SsmTrace.log("old-trip", keep = true)
            SsmTrace.log("old-poll")
            SsmTrace.gap("old-gap")
            Repo.knock.value = KnockStats(2000)
            SsmTrace.log("old-connection", keep = true)
            Repo.rrSession.value++
            SsmTrace.keepPollTail(5)
            SsmTrace.log("current-link $vin", keep = true)
            SsmTrace.gap("current-gap")
            SsmTrace.log("current-poll $mac")
            val trace = SsmTrace.tripSnapshot(2000, Repo.rrSession.value)
            SsmTrace.log("after-open", keep = true)
            val report = ManualReport(emptyList(), "Проверка\n$id $vin $mac", trace = trace)
            val prepared = preview(report)
            val text = prepared.text
            assertEquals(3, trace.size)
            assertTrue(text.contains("Comment: Проверка"))
            for (line in listOf("current-link", "current-gap", "current-poll")) assertTrue(text.contains(line))
            for (hidden in listOf("old-", "after-open", id, vin, mac)) assertFalse(text.contains(hidden))
            assertEquals(text, java.util.zip.GZIPInputStream(prepared.gz.inputStream()).bufferedReader().use { it.readText() })
            assertTrue(SsmTrace.lines().contains("old-trip"))
            val unchecked = preview(report.copy(trace = null)).text
            assertEquals("sys\nID устройства: [скрыто]\nComment: Проверка [скрыто] [скрыто] [скрыто]\n\n\n", unchecked)
        } finally {
            Repo.knock.value = trip
            Repo.rrSession.value = session
            SsmTrace.polling = polling
            SsmTrace.clear()
        }
    }

    @Test fun realFormatsThroughThePollRing() {
        SsmTrace.clear()
        SsmTrace.polling = true
        // the format strings of LocalMusic.kt:274, DgisDashboard.kt:203-204, and a path with spaces
        SsmTrace.log("player: ERROR_CODE_DECODING_FAILED /storage/emulated/0/Music/Artist - Song.mp3")
        SsmTrace.log("2GIS manoeuvre icon «turn_left»: Поверните на улицу Ленина")
        SsmTrace.log("2GIS barrier «camera»: Камера на улице Советская")
        SsmTrace.log("stream: java.io.FileNotFoundException: /storage/emulated/0/Music/Artist - Song.mp3 (No such file)")
        SsmTrace.keepPollTail(12)
        SsmTrace.polling = false
        val out = LogScrub.scrub(SsmTrace.lines())
        for (secret in listOf("Ленина", "Советская", "Song", "Artist", "storage")) assertFalse("left: $secret\n$out", out.contains(secret))
        for (kept in listOf("ERROR_CODE_DECODING_FAILED", "turn_left", "camera")) assertTrue("lost: $kept\n$out", out.contains(kept))
        SsmTrace.clear()
    }

    @Test fun coordinatesInEveryShape() {
        for (line in listOf(
            "fix lat 42.874612 lon 74.569803", "{\"lat\":42.874612,\"lon\":74.569803}", "pos 42.874612 74.569803 age 3",
            "pos 42,874612; 74,569803", "latitude=42.874612, longitude=74.569803", "pos 42.874612,74.569803",
        )) {
            val out = LogScrub.scrub("12:00:00.001 $line")
            assertFalse(line + " -> " + out, Regex("\\d{2}[.,]\\d{4}").containsMatchIn(out))
        }
    }

    @Test fun reportsCarTheIdAndKeepWhatTheOwnerNeeds() {
        val h = LogUpload.header("ABCD2345", "Мой", "AT", "op2", "K", "—", "ok", "7A4C700A")
        assertTrue(h.startsWith("ID устройства: ABCD2345"))
        val out = LogScrub.scrub("$h\n12:00:00.001 ECU init: SSM 0A1B2C ROM 7A4C700A caps 5D 3F 00 12\n12:00:00.002 RX 80 F0 10 E8 A0 00 5D", setOf("Мой"))
        assertTrue(out.contains("ABCD2345")); assertTrue(out.contains("ROM 7A4C700A")); assertTrue(out.contains("caps 5D 3F 00 12")); assertTrue(out.contains("RX 80 F0 10 E8 A0 00 5D"))
    }

    // ---- T1: wiring

    @Test fun manualShareAndSaveGoThroughTheScrub() {
        val ui = text("ui/CarSetup.kt")
        // the save button writes the scrubbed report of LogReport (the share intent is gone: the report became a file)
        assertTrue(ui.contains("SsmTrace.saveToDownloads(ctx, com.o2z.subidash.light.service.LogReport.text(ctx))"))
        assertFalse(ui.contains("header()"))
        assertFalse(ui.contains("shareIntent"))
        val tr = text("ssm/SsmTrace.kt")
        assertFalse("no unscrubbed report builder left", tr.contains("private fun report("))
        val lr = text("service/LogReport.kt")
        // the saved report includes VIN and configured adapter MAC by default
        assertTrue(lr.contains("fun text(ctx: Context, includeIdentifiers: Boolean = true)"))
        assertTrue(lr.contains("known(includeIdentifiers) + DeviceId.key(ctx)"))
        assertTrue(lr.contains("allowedMacs = macAllowlist, redactVin = redactIdentifiers"))
        assertTrue(lr.contains("if (includeIdentifiers) vinPart()"))
        val lu = text("service/LogUpload.kt")
        // the upload goes through the same scrub, with the key never in the text
        assertTrue(lu.contains("fun prepareNow(ctx: Context, includeIdentifiers: Boolean = true): Prepared"))
        assertTrue(lu.contains("known(includeIdentifiers) + DeviceId.key(ctx)"))
        assertTrue(lu.contains("DeviceId.get(ctx)"))
        assertTrue(lu.contains("if (includeIdentifiers) LogReport.vinPart()"))
        val uiUpload = text("ui/LogUploadUi.kt")
        assertTrue(uiUpload.contains("LogUpload.prepareNow(ctx, includeIdentifiers, manual)"))
        assertTrue(uiUpload.contains("LogUpload.sendNow(ctx, prepared)"))
        assertTrue(uiUpload.contains("I18n.raw(lines[index])"))
        assertTrue(uiUpload.contains("SsmTrace.saveToDownloads(ctx, text,"))
        assertTrue("manual upload is wired into exchange-log settings", text("ui/CarSetup.kt").contains("LogUploadBlock()"))
        assertFalse("automatic upload is not silently enabled", uiUpload.contains("LogUpload.auto("))
    }

    @Test fun updaterReadsTheGithubReleases() {
        // 0.65: the Updater moved off latest.json to the GitHub releases API; this wiring check was rewritten to match
        // (the old one counted URL(latestJsonUrl()) call sites and checked endpointOf wiring that is gone)
        val up = text("data/Updater.kt")
        // the releases are asked at the API of the app's own repo
        assertTrue(up.contains("URL(\"https://api.github.com/repos/\$REPO/releases"))
        // the hardcoded latest.json URL must not come back
        assertFalse(up.contains("URL(\"https://raw.githubusercontent.com/\$REPO/main/latest.json\")"))
        val setup = text("ui/CarSetup.kt")
        assertTrue(setup.contains("LogUploadBlock()"))
        assertTrue(setup.contains("Сохранить в Загрузки"))
    }

    @Test fun backupLeavesTheIdOut() {
        val m = File("src/main/AndroidManifest.xml").readText()
        assertTrue(m.contains("android:fullBackupContent=\"@xml/backup_rules\""))
        assertTrue(m.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
        val a = File("src/main/res/xml/backup_rules.xml").readText()
        val b = File("src/main/res/xml/data_extraction_rules.xml").readText()
        assertTrue(a.contains("<exclude domain=\"sharedpref\" path=\"device_id.xml\""))
        assertEquals(2, Regex("<exclude domain=\"sharedpref\" path=\"device_id.xml\"").findAll(b).count())
        // the id lives in exactly that file
        assertTrue(text("data/DeviceId.kt").contains("getSharedPreferences(\"device_id\""))
        assertTrue(File("src/main/java/com/o2z/subidash/light/ui/LogUploadUi.kt").exists())
    }

    @Test fun scriptMatchesTheClient() {
        val gs = File("../tools/log-upload/Code.gs").readText()
        // the Base64 check comes before the decoder, and the decoder is the Apps Script one
        assertTrue(gs.contains("Utilities.base64Decode"))
        assertFalse(gs.contains("getBytes()"))
        assertTrue(gs.contains("bad base64"))
        // the receiver's answers the app relies on
        for (answer in listOf("ok", "bad id", "bad size", "not gzip")) assertTrue("answer $answer", gs.contains("'$answer'"))
        // the ID alphabet is the app's (no 0, O, 1, I)
        assertTrue(gs.contains("[2-9A-HJ-NP-Z]{8}"))
        assertEquals(32, com.o2z.subidash.light.data.DeviceId.ALPHABET.length)
        // limits
        assertTrue(gs.contains("MAX_VERIFIED_PER_DAY = 200"))
        assertTrue(gs.contains("MAX_OTHER_PER_DAY = 100"))
        assertTrue(gs.contains("MAX_PER_ID_PER_6H = 30"))
        assertTrue(gs.contains("MAX_FILES_PER_BUCKET = 20"))
        // trust on first use: the first valid key claims the id, the rest goes to unverified
        assertTrue(gs.contains("deviceFolder.setDescription(keyHash)"))
        assertTrue(gs.contains("UNVERIFIED_FOLDER"))
        // clean-up is not called from the POST
        val post = gs.substring(gs.indexOf("function doPost"), gs.indexOf("function output_"))
        assertFalse(post.contains("dailyCleanup"))
        assertFalse(post.contains("getFolders()"))
        assertTrue(gs.contains("keepNewest_"))
    }

    // ---- round 2: nothing above API 25 on the send path, and the manual send off the UI thread

    @Test fun noNewApiOnTheSendPath() {
        for (f in listOf("service/LogUpload.kt", "service/LogScrub.kt", "data/DeviceId.kt")) {
            val t = text(f)
            assertFalse("$f: java.util.Base64 is API 26", t.contains("java.util.Base64"))
            assertFalse("$f: readNBytes is API 33", t.contains("readNBytes"))
        }
        // the own encoder agrees with the standard one
        for (n in 0..40) {
            val b = ByteArray(n) { (it * 37 + n).toByte() }
            assertEquals(java.util.Base64.getEncoder().encodeToString(b), LogUpload.base64(b))
        }
        // and lint fails the build on a new one
        val g = File("build.gradle.kts").readText()
        assertTrue(g.contains("NewApi"))
        assertTrue(g.contains("lint {"))
    }

    @Test fun manualShareAndSaveRunOffTheMainThread() {
        val ui = text("ui/CarSetup.kt")
        val a = ui.indexOf("fun saveReport")
        val b = ui.indexOf("ActionButton(\"Сохранить в Загрузки\"")
        val block = ui.substring(a, b)
        assertTrue(block.contains("Dispatchers.IO"))
        assertTrue(block.contains("catch (t: Throwable)"))
        assertEquals(1, Regex("LogReport\\.text\\(ctx\\)").findAll(block).count())
        // no second run while one is going; the report is made and the file written inside the IO block
        assertTrue(block.contains("if (busy) return"))
        val io = block.substring(block.indexOf("withContext(kotlinx.coroutines.Dispatchers.IO)"))
        assertTrue(io.contains("LogReport.text(ctx)"))
        assertTrue(io.contains("SsmTrace.saveToDownloads"))
        // the share intent is gone: nothing is started from this file or the trace
        assertFalse(ui.contains("startActivity"))
        assertFalse(text("ssm/SsmTrace.kt").contains("startActivity"))
    }
}

/** The key: only in the first request, never in the text. */
class LogUploadKeyTest {
    private val key = "00112233445566778899aabbccddeeff"

    @Test fun theKeyGoesInThePostAddressAndNotInTheRedirect() {
        val ss = ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        val seen = ArrayList<String>()
        val t = Thread {
            while (!ss.isClosed) {
                val c = runCatching { ss.accept() }.getOrNull() ?: break
                runCatching {
                    val inp = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    val first = inp.readLine()
                    seen += first
                    var len = 0
                    while (true) { val h = inp.readLine() ?: break; if (h.isEmpty()) break; if (h.lowercase().startsWith("content-length:")) len = h.substringAfter(":").trim().toInt() }
                    repeat(len) { inp.read() }
                    val head = if (first.startsWith("POST")) "HTTP/1.1 302 X\r\nLocation: /result\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    else "HTTP/1.1 200 X\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok"
                    c.getOutputStream().apply { write(head.toByteArray()); flush() }
                }
                runCatching { c.close() }
            }
        }
        t.isDaemon = true; t.start()
        try {
            assertTrue(LogUpload.Http.post("http://127.0.0.1:${ss.localPort}/exec", "ABCD2345", key, "QUJD").ok)
        } finally { ss.close() }
        assertEquals(2, seen.size)
        assertTrue(seen[0], seen[0].contains("id=ABCD2345&key=$key"))
        assertFalse(seen[1], seen[1].contains(key))
    }

    @Test fun theKeyInALogLineIsCutOut() {
        val p = LogUpload.prepare("sys $key", "head", "12:00:00.000 key=$key\n", setOf(key))
        assertFalse(p.text.contains(key))
    }

    @Test fun theKeyIsNotInAFailureReason() {
        SsmTrace.clear()
        try {
            val s = object : LogUpload.Sender {
                override fun post(url: String, id: String, key: String, payload: String): LogUpload.Result = throw java.io.IOException("$url?key=$key")
            }
            val r = LogUpload.send(s, "https://example.invalid/x", "ABCD2345", key, LogUpload.prepare("s", "h", "", emptySet()))
            assertFalse(r.reason.contains(key))
            assertFalse(SsmTrace.lines().contains(key))
        } finally {
            SsmTrace.clear()
        }
    }

    @Test fun theSourceHasNoLogOfTheKey() {
        val src = File("src/main/java/com/o2z/subidash/light/service/LogUpload.kt").readLines()
        assertTrue(src.none { it.contains("SsmTrace.log") && it.contains("key", ignoreCase = true) })
        assertTrue(src.none { it.contains("SsmTrace.log") && (it.contains("\$t") || it.contains("t.message")) })
        val sendNow = src.dropWhile { !it.contains("fun sendNow(ctx: Context") }.takeWhile { !it.contains("private val busy") }.joinToString("\n")
        assertTrue(sendNow.contains("sendManual("))
        assertFalse(sendNow.contains("sendOrKeep("))
        val ui = File("src/main/java/com/o2z/subidash/light/ui/LogUploadUi.kt").readText()
        assertTrue(ui.contains("LogUpload.sendNow(ctx, prepared)"))
        assertTrue(ui.contains("Ручной отчёт не поставлен в очередь") || ui.contains("не поставлен в очередь"))
    }
}

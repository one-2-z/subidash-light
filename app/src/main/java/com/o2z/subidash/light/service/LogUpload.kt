package com.o2z.subidash.light.service

import android.content.Context
import com.o2z.subidash.light.data.DeviceId
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.ssm.SsmTrace
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPOutputStream

/**
 * Sending the exchange log to the owner, signed with the device id (see DeviceId). Off until the person turns it on, and
 * there is no address in the app: it comes in latest.json (field "logUrl") once the owner has put a receiver up
 * (tools/log-upload/Code.gs). Every send carries this install's own key (DeviceId.key, https only): it proves nothing about
 * who a unit is, only that it is the same install as the first upload to that id. Never logged, never in the text.
 *
 * What is previewed is what is sent: [prepare] makes the one text (scrubbed by [LogScrub], gzipped) that both use.
 */
object LogUpload {
    /** The receiver of the log (tools/log-upload/Code.gs, a Google Apps Script web app). Constant: it is in the APK. */
    const val LOG_ENDPOINT = "https://script.google.com/macros/s/AKfycbz-2fh5hL6fi6g8OJknPb1UDK3c9ohT3KUtW6-yY4JnMlcpUPa7hpFAOOeeEnLUcEg1/exec"
    /** Off until the person turns it on. */
    const val DEFAULT_ENABLED = false
    /** The receiver refuses a body above this (tools/log-upload/Code.gs: MAX_BASE64_CHARS, 5 MB since 0.52). */
    const val MAX_BODY = 5 * 1024 * 1024
    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR
    // EXPERIMENTAL (0.58): raised from 1 an hour and 5 a day
    private const val PER_DAY = 15
    private const val PER_HOUR = 3

    data class State(val enabled: Boolean = DEFAULT_ENABLED, val endpoint: String = "", val history: List<Long> = emptyList())

    /** [text] is what the person sees and what is sent; [payload] is its body: the base64 of its gzip, as text. */
    class Prepared(val text: String, val gz: ByteArray, val identifiersIncluded: Boolean = false) {
        val payload: String = base64(gz)
    }

    private const val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    /** Standard base64 without line breaks; by hand, since the JDK Base64 class is API 26 and the units start at 25. */
    fun base64(b: ByteArray): String {
        val o = StringBuilder((b.size + 2) / 3 * 4)
        var i = 0
        while (i < b.size) {
            val n = minOf(3, b.size - i)
            val v = ((b[i].toInt() and 0xFF) shl 16) or ((if (n > 1) b[i + 1].toInt() and 0xFF else 0) shl 8) or (if (n > 2) b[i + 2].toInt() and 0xFF else 0)
            o.append(B64[(v shr 18) and 63]).append(B64[(v shr 12) and 63])
            o.append(if (n > 1) B64[(v shr 6) and 63] else '=').append(if (n > 2) B64[v and 63] else '=')
            i += 3
        }
        return o.toString()
    }

    /** What the receiver said: [ok] only when it answered exactly "ok"; else [reason] for the person. */
    data class Result(val ok: Boolean, val reason: String = "")

    interface Sender {
        fun post(url: String, id: String, key: String, payload: String): Result
    }

    /** Only https, and only what latest.json gave. */
    fun endpointOf(raw: String?): String? = raw?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) && it.length > 12 }

    /** Not more than [PER_HOUR] per hour or [PER_DAY] per day, and only when it is on and the address is known. */
    fun canAuto(s: State, now: Long): Boolean {
        if (!s.enabled || endpointOf(s.endpoint) == null) return false
        val day = s.history.filter { now - it < DAY }
        if (day.size >= PER_DAY) return false
        return day.count { now - it < HOUR } < PER_HOUR
    }

    /** The button works whenever an address is known, switch or not, and no limit applies. */
    fun canManual(endpoint: String): Boolean = endpointOf(endpoint) != null

    fun parseHistory(s: String): List<Long> = s.split(',').mapNotNull { it.trim().toLongOrNull() }

    /** The sends of the last day, and this one. */
    fun record(history: List<Long>, now: Long): List<Long> = history.filter { now - it < DAY } + now

    private fun gz(t: String) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(t.toByteArray(Charsets.UTF_8)) } }.toByteArray()

    internal fun prepare(
        sys: String,
        header: String,
        lines: String? = null,
        known: Set<String>,
        allowedMacs: Set<String> = emptySet(),
        redactVin: Boolean = true,
        manual: ManualReport? = null,
    ): Prepared {
        fun scrub(text: String) = LogScrub.scrub(text, known, allowedMacs, redactVin)
        val extra = manual?.section(::scrub).orEmpty()
        val head = scrub("$sys\n$header") + (if (extra.isEmpty()) "" else "\n$extra") + "\n\n"
        // An unchecked attachment means no log. Never fall back to the global rings for a manual report.
        val exchange = if (manual == null) lines ?: SsmTrace.lines() else manual.trace?.lines().orEmpty()
        var body = scrub(exchange)
        val identifiersIncluded = !redactVin || allowedMacs.isNotEmpty()
        var p = Prepared(head + body, gz(head + body), identifiersIncluded)
        // too long (as the text the receiver gets, base64): the oldest lines go, the end of the log shows the failure
        while (p.payload.length > MAX_BODY && body.isNotEmpty()) {
            val cut = body.indexOf('\n', body.length / 4).let { if (it < 0) body.length else it + 1 }
            body = body.substring(cut)
            val text = head + "(начало журнала обрезано)\n" + body
            p = Prepared(text, gz(text), identifiersIncluded)
        }
        return p
    }

    fun send(sender: Sender, url: String, id: String, key: String, p: Prepared): Result =
        runCatching { sender.post(url, id, key, p.payload) }.getOrElse { Result(false, reason(it)) }

    private fun reason(t: Throwable): String {
        // Throwable messages may contain the authenticated URL (including the device key); never persist them.
        val causes = generateSequence(t) { it.cause }.take(8).toList()
        SsmTrace.log("log upload failed: ${t.javaClass.simpleName}")
        return when {
            causes.any { it is java.net.SocketTimeoutException } -> "сервер не ответил вовремя"
            causes.any { it is java.net.UnknownHostException } -> "не удалось найти адрес сервера"
            causes.any { it is IOException } -> "не удалось связаться с сервером"
            else -> "не удалось отправить журнал"
        }
    }

    private const val PENDING = "pending.b64"
    private const val PENDING_KIND = "pending.kind"
    private const val PENDING_AUTO_REDACTED = "auto-redacted-v1"

    /**
     * One POST. [keep] is only for a fully redacted automatic report; manual sends must use [sendManual]. The marker
     * lets newer builds discard legacy pending payloads whose privacy class cannot be established.
     */
    fun sendOrKeep(sender: Sender, url: String, id: String, key: String, p: Prepared, dir: File, keep: Boolean): Result {
        val r = send(sender, url, id, key, p)
        if (!r.ok && keep && !p.identifiersIncluded) runCatching {
            dir.mkdirs()
            File(dir, PENDING).writeText(p.payload)
            File(dir, PENDING_KIND).writeText(PENDING_AUTO_REDACTED)
        }
        return r
    }

    /** Manual sends are never queued for a later automatic retry; that queue is reserved for redacted auto reports. */
    fun sendManual(sender: Sender, url: String, id: String, key: String, p: Prepared, dir: File): Result =
        sendOrKeep(sender, url, id, key, p, dir, keep = false)

    fun hasPending(dir: File) = File(dir, PENDING).isFile

    fun clearPending(dir: File) { File(dir, PENDING).delete(); File(dir, PENDING_KIND).delete() }

    fun retryPending(sender: Sender, url: String, id: String, key: String, dir: File): Result {
        val f = File(dir, PENDING)
        val kind = File(dir, PENDING_KIND)
        if (f.isFile && runCatching { kind.readText().trim() }.getOrNull() != PENDING_AUTO_REDACTED) {
            // Older versions also queued manual, possibly identified reports. Never retry an unclassified payload.
            clearPending(dir)
            return Result(false, "старый отчёт удалён без автоматической отправки")
        }
        val body = runCatching { f.takeIf { it.isFile }?.readText() }.getOrNull() ?: return Result(false, "нет файла")
        val r = runCatching { sender.post(url, id, key, body) }.getOrElse { Result(false, reason(it)) }
        if (r.ok) clearPending(dir)
        return r
    }

    /** What [auto] did, for the tests and the log. */
    enum class Auto { OFF, NOTHING, RETRIED, SENT, FAILED }

    /**
     * The whole of an automatic send, away from Android: the kept file if there is one (that is the one POST of this
     * attempt, never a second), else the log made by [make]. Every failure, a thrown one too, is caught here: a crash of
     * this thread must not take the ECU service down. [onTry] stores the history before the POST.
     */
    fun runAuto(sender: Sender, st: State, now: Long, id: String, key: String, dir: File, onlyPending: Boolean,
                onTry: (List<Long>) -> Unit, make: () -> Prepared): Auto = try {
        val url = endpointOf(st.endpoint)
        if (!canAuto(st, now) || url == null) { SsmTrace.log("log upload: skipped (${if (url == null) "no address" else "limit or off"})"); Auto.OFF }
        else if (hasPending(dir)) {
            onTry(record(st.history, now))
            val r = retryPending(sender, url, id, key, dir)
            SsmTrace.log("log upload: retry of the kept file ${if (r.ok) "sent" else "failed: ${r.reason.ifEmpty { "no reason given" }}"}")
            if (r.ok) Auto.RETRIED else Auto.FAILED
        } else if (onlyPending) Auto.NOTHING
        else {
            onTry(record(st.history, now))
            val p = make()
            if (p.identifiersIncluded) {
                // Even a future caller mistake must not turn a manual opt-in report into an automatic send/retry.
                SsmTrace.log("log upload: automatic send refused an identified payload")
                Auto.FAILED
            } else {
                val r = sendOrKeep(sender, url, id, key, p, dir, keep = true)
                SsmTrace.log("log upload: ${if (r.ok) "sent" else "failed: ${r.reason.ifEmpty { "no reason given" }}, kept for the next try"}")
                if (r.ok) Auto.SENT else Auto.FAILED
            }
        }
    } catch (t: Throwable) {
        // A preparation exception can contain the authenticated URL; persist only its type.
        SsmTrace.log("log upload: stopped by ${t.javaClass.simpleName}")
        Auto.FAILED
    }

    /**
     * The real sender. The text goes in a POST (Apps Script runs it and answers 302 to the page with the result, whatever
     * the result was), so the redirect is not followed by the POST: its Location is read with a GET, and only the reply
     * "ok" counts. Anything else is a reason, and the log was not taken.
     */
    object Http : Sender {
        override fun post(url: String, id: String, key: String, payload: String): Result {
            val sep = if ('?' in url) '&' else '?'
            // the key is only in this request: the redirect's GET goes to the address the receiver gave
            val first = URL("$url${sep}id=$id&key=$key")
            val c = first.openConnection() as HttpURLConnection
            val code: Int
            val location: String?
            val direct: String
            try {
                c.requestMethod = "POST"
                c.doOutput = true
                c.instanceFollowRedirects = false
                c.connectTimeout = 10_000; c.readTimeout = 20_000
                c.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                val bytes = payload.toByteArray(Charsets.US_ASCII)
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
                code = c.responseCode
                location = c.getHeaderField("Location")
                direct = if (code in 200..299) readShort(c) else ""
            } finally {
                c.disconnect()
            }
            if (code in 200..299) return answer(direct)
            if (code in 301..303 || code == 307 || code == 308) {
                val to = location ?: return Result(false, "переадресация без адреса")
                val next = runCatching { URL(first, to) }.getOrNull() ?: return Result(false, "плохой адрес ответа")
                // never down to plain http, and not to somewhere else with a login page
                if (next.protocol != first.protocol) return Result(false, "ответ по другому протоколу")
                val g = next.openConnection() as HttpURLConnection
                try {
                    g.instanceFollowRedirects = false
                    g.connectTimeout = 10_000; g.readTimeout = 20_000
                    if (g.responseCode !in 200..299) return Result(false, "ответ ${g.responseCode}")
                    return answer(readShort(g))
                } finally {
                    g.disconnect()
                }
            }
            return Result(false, "ответ $code")
        }

        private fun readShort(c: HttpURLConnection): String =
            c.inputStream.use { ins ->
                // by hand: the stream helper for this is API 33
                val buf = ByteArray(300)
                var n = 0
                while (n < buf.size) { val r = ins.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                String(buf, 0, n, Charsets.UTF_8)
            }

        private fun answer(text: String): Result {
            val t = text.trim()
            return if (t == "ok") Result(true) else Result(false, "приём ответил «${t.take(40).replace(Regex("\\s+"), " ")}»")
        }
    }

    // ---- the app side

    fun state(): State {
        val s = Repo.settings
        return State(s.logUploadEnabled, LOG_ENDPOINT, parseHistory(s.logUploadHistory))
    }

    fun known(includeIdentifiers: Boolean = true): Set<String> = LogReport.known(includeIdentifiers)

    /** The header of every report, the manual one too: the device id first, so that the owner finds the unit. */
    fun header(id: String, carTitle: String, gearbox: String, adapter: String, bus: String, found: String, msg: String, rom: String?) =
        "ID устройства: $id. Машина: «$carTitle», коробка $gearbox; адаптер $adapter, шина $bus; найден: ${found.ifEmpty { "—" }}; связь: $msg; ROM ${rom ?: "—"}"

    fun headerNow(ctx: Context, includeIdentifiers: Boolean = true): String {
        val s = Repo.settings
        return header(DeviceId.get(ctx), s.carTitle, s.gearbox, s.adapter, s.bus, Repo.adapterFound.value, Repo.linkMessage.value, Repo.ecuInit.value?.romId) +
            "\n" + LogReport.pollPart() + if (includeIdentifiers) LogReport.vinPart() else ""
    }

    /** The same text is previewed and sent. VIN and configured adapter MACs are included by default. */
    fun prepareNow(ctx: Context, includeIdentifiers: Boolean = true): Prepared =
        prepareNow(ctx, includeIdentifiers, null)

    internal fun prepareNow(ctx: Context, includeIdentifiers: Boolean, manual: ManualReport?): Prepared {
        val redactIdentifiers = !includeIdentifiers
        val macAllowlist = LogReport.allowedMacs(includeIdentifiers)
        val privateValues = known(includeIdentifiers) + DeviceId.key(ctx)
        return prepare(
            SsmTrace.sysLine(ctx), headerNow(ctx, includeIdentifiers),
            known = if (manual != null && redactIdentifiers) privateValues + DeviceId.get(ctx) else privateValues,
            allowedMacs = macAllowlist,
            redactVin = redactIdentifiers,
            manual = manual,
        )
    }

    private fun dir(ctx: Context) = File(ctx.cacheDir, "log-upload")

    /** The switch turned off: nothing is kept for later. */
    fun forget(ctx: Context) = clearPending(dir(ctx))

    /**
     * A log file of the «Логи» tab, sent as it is written: no cut, no scrub (the header with the address and the VIN is what
     * the diagnosis needs). A file over the receiver's limit is refused here with its size, not cut at the start.
     */
    fun prepareFile(file: java.io.File): Prepared {
        val text = file.readText(Charsets.UTF_8)
        val p = Prepared(text, gz(text), identifiersIncluded = true)
        if (p.payload.length > MAX_BODY) error("файл ${p.payload.length / (1024 * 1024)} МБ в base64, больше лимита ${MAX_BODY / (1024 * 1024)} МБ")
        return p
    }

    /** The «Логи» button: the file goes to the same receiver, with the same key, as the exchange log does. */
    fun sendFile(ctx: Context, file: java.io.File): Result {
        val url = endpointOf(LOG_ENDPOINT) ?: return Result(false, "адрес приёма не задан")
        val p = try {
            prepareFile(file)
        } catch (e: Exception) {
            // over the limit: said with its size; whatever else is the matter with the file is not shown
            val said = com.o2z.subidash.light.data.Failure.kind(e) == com.o2z.subidash.light.data.Failure.Kind.OWN
            return Result(false, if (said) com.o2z.subidash.light.data.Failure.text(e) else "не удалось прочитать файл журнала")
        }
        return send(Http, url, DeviceId.get(ctx), DeviceId.key(ctx), p)
    }

    /** Manual button: at once, whatever the limits say. Failed manual payloads are not queued for automatic retry. */
    fun sendNow(ctx: Context, p: Prepared): Result {
        val url = endpointOf(LOG_ENDPOINT) ?: return Result(false, "адрес приёма не известен")
        return sendManual(Http, url, DeviceId.get(ctx), DeviceId.key(ctx), p, dir(ctx))
    }

    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * By itself, off the caller's thread: see [runAuto]. At the start only the kept file goes (the log of a new process is
     * empty). Nothing happens unless it is on, the address is known and the hour and day limits allow it.
     */
    fun auto(ctx: Context, why: String, onlyPending: Boolean = false) {
        if (!busy.compareAndSet(false, true)) return
        runCatching {
            Thread({
                try {
                    val now = System.currentTimeMillis()
                    val st = state()
                    if (canAuto(st, now)) {
                        if (!onlyPending) SsmTrace.log("log upload: $why", keep = true)
                        runAuto(Http, st, now, DeviceId.get(ctx), DeviceId.key(ctx), dir(ctx), onlyPending,
                            { Repo.settings.logUploadHistory = it.joinToString(",") }) { prepareNow(ctx, includeIdentifiers = false) }
                    }
                } catch (t: Throwable) {
                } finally {
                    busy.set(false)
                }
            }, "log-upload").apply { isDaemon = true; start() }
        }.onFailure { busy.set(false) }
    }
}

/**
 * Tells a fault from a key-off: the log goes by itself only if the engine clearly ran up to the last sample, and the link
 * is still down 30 s later on a unit that has been running all that time. Once per connection.
 *
 * On a key-off the ECU goes dark while the engine still idles, so the last samples are what tells them apart: standing
 * at idle, the rpm falling or the voltage dropping is a shutdown; moving (above 5 km/h) or well above idle with a steady
 * rpm is a running engine whose ECU stopped answering.
 */
class FaultWatch(
) {
    data class Sample(val t: Long, val rpm: Int, val speedKmh: Int?, val volts: Float?)

    private val recent = ArrayDeque<Sample>()
    private var fired = false

    fun sample(rpm: Int?, speedKmh: Int?, volts: Float?, now: Long) {
        recent.addLast(Sample(now, rpm ?: 0, speedKmh, volts))
        while (recent.size > 2 && now - recent.first().t > WINDOW_MS) recent.removeFirst()
    }

    fun newConnection() { recent.clear(); fired = false }

    /** The data stopped: does it look like a fault (and not like the key turned off)? */
    fun looksLikeFault(): Boolean = !fired && judge(recent.toList())

    /** 30 s on: still down on a running unit (not slept through: at most a minute and a half passed)? Fires once. */
    fun confirm(linkUp: Boolean, waitedMs: Long): Boolean {
        if (fired || linkUp || waitedMs < 10_000 || waitedMs > 90_000) return false
        fired = true
        return true
    }

    companion object {
        /** How far back the last samples are looked at. */
        const val WINDOW_MS = 3000L
        /** A warm Subaru idles at 650 to 850 rpm; a cold one higher, hence the margin. */
        const val IDLE_RPM = 850
        const val RUNNING_RPM = IDLE_RPM + 300

        /**
         * The last samples of a connection (oldest first): true when the engine clearly ran when they stopped. Too old
         * a last sample (over 2 s before the end of the window) or an rpm at 500 or below: the engine was not running.
         */
        fun judge(samples: List<Sample>): Boolean {
            val last = samples.lastOrNull() ?: return false
            val high = samples.lastOrNull { it.rpm > 500 } ?: return false
            if (last.t - high.t > 2000 || last.rpm <= 500) return false
            val window = samples.filter { last.t - it.t <= WINDOW_MS }
            // the battery: the alternator stops or the ECU's supply sags as the key goes
            val volts = window.mapNotNull { it.volts }
            if (volts.size >= 2 && volts.max() - volts.last() >= 0.7f) return false
            val moving = (last.speedKmh ?: 0) > 5
            val maxRpm = window.maxOf { it.rpm }
            val falling = maxRpm - last.rpm >= 250
            if (moving) return true
            // standing: rpm coming down is the engine stopping, and at idle a key-off looks the same as a hang
            return !falling && last.rpm > RUNNING_RPM
        }
    }
}

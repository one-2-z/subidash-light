package com.o2z.subidash.light.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.provider.Settings
import androidx.core.content.FileProvider
import com.o2z.subidash.light.ssm.SsmTrace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Updates from the GitHub releases of SubiDash Light (github.com/one-2-z/subidash-light): finds the newest release,
 * downloads its APK (subidash-light-<version>.apk) and hands it to the system installer. The release must carry the APK's
 * SHA-256: GitHub's own digest of the asset, or a line «sha256: <64 hex>» in the release notes; without one nothing is
 * installed. Releases are signed with the same key, so the update keeps the data.
 */
object Updater {
    private const val REPO = "one-2-z/subidash-light"

    /** [size] and [sha256] (hex) of the APK as the release states them: 0 and "" when it doesn't say. */
    data class Release(val tag: String, val name: String, val notes: String, val apkUrl: String, val size: Long, val sha256: String = "")

    fun current(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"

    /**
     * The newest published release that has an APK, or null (no network). Blocking. The GitHub API allows 60 requests an
     * hour per address, so the check is made by hand and once a day at most when it runs by itself.
     */
    fun latest(): Release? = fromApi()

    /** Looks once a day when «Проверять обновления» is on (from the service) and puts a notice up when a newer release is out. */
    fun checkDaily(ctx: Context) {
        val s = Repo.settings
        if (!s.updateAuto || System.currentTimeMillis() - s.lastUpdateCheckMs < 24 * 3600_000L) return
        val r = latest() ?: return
        s.lastUpdateCheckMs = System.currentTimeMillis()
        if (!isNewer(r.tag, current(ctx))) return
        com.o2z.subidash.light.service.Alerts.raise("update", "Вышла версия ${r.tag.removePrefix("v")}: Настройки → Система → «Обновление приложения»",
            com.o2z.subidash.light.service.Alerts.Level.INFO, 24 * 3600_000L, speak = false)
    }

    private fun fromApi(): Release? = try {
        val c = URL("https://api.github.com/repos/$REPO/releases?per_page=15").openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "SubiDashLight")
        c.connectTimeout = 8000; c.readTimeout = 10_000
        val arr = JSONArray(c.inputStream.bufferedReader().use { it.readText() })
        val all = (0 until arr.length()).map { arr.getJSONObject(it) }.filter { !it.optBoolean("draft") }
        val withApk = all.mapNotNull { r ->
            val files = r.getJSONArray("assets")
            val assets = (0 until files.length()).map { files.getJSONObject(it) }
            val name = pickApk(assets.map { it.getString("name") }, r.getString("tag_name"), Build.SUPPORTED_ABIS.toList()) ?: return@mapNotNull null
            val apk = assets.first { it.getString("name") == name }
            val notes = r.optString("body")
            // GitHub's own digest of the asset first, else the line of the release notes
            Release(r.getString("tag_name"), r.optString("name"), notes,
                apk.getString("browser_download_url"), apk.optLong("size"), shaOf(apk.optString("digest")).ifEmpty { shaFromNotes(notes) })
        }
        withApk.maxWithOrNull { a, b -> compare(a.tag, b.tag) }
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    /** «sha256: <64 hex>» in the release notes (the owner puts it there): lower hex, or "". */
    fun shaFromNotes(notes: String?): String =
        Regex("""(?i)sha-?256\s*[:=]?\s*([0-9a-f]{64})""").find(notes.orEmpty())?.groupValues?.get(1)?.lowercase().orEmpty()

    /**
     * Which APK of a release to download: the first supported ABI in Android's preference order, then the universal APK.
     * A release without either compatible asset is skipped.
     */
    fun pickApk(names: List<String>, tag: String, supportedAbis: List<String> = Build.SUPPORTED_ABIS.toList()): String? {
        val ver = tag.trim().removePrefix("v")
        val apks = names.filter { it.endsWith(".apk", ignoreCase = true) }
        return supportedAbis.firstNotNullOfOrNull { abi ->
            apks.firstOrNull { it.equals("subidash-light-$ver-$abi.apk", ignoreCase = true) }
        } ?: apks.firstOrNull { it.equals("subidash-light-$ver.apk", ignoreCase = true) }
    }

    /** True when [tag] (e.g. "v0.9-beta7") is newer than [installed] (e.g. "0.9-beta6"). */
    fun isNewer(tag: String, installed: String) = compare(tag, installed) > 0

    /** Versions like 0.8, 0.9-beta3, 1.0: numbers first, a beta is older than the same number without it. */
    private fun compare(a: String, b: String): Int {
        fun parse(s: String): Pair<List<Int>, Int> {
            val t = s.trim().removePrefix("v").lowercase()
            val nums = t.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val beta = Regex("beta(\\d+)").find(t)?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE
            return nums to beta
        }
        val (na, ba) = parse(a)
        val (nb, bb) = parse(b)
        for (i in 0 until maxOf(na.size, nb.size)) {
            val d = na.getOrElse(i) { 0 } - nb.getOrElse(i) { 0 }
            if (d != 0) return d
        }
        return ba.compareTo(bb)
    }

    // ---- checks that need no Android (UpdaterTest)

    /** The finished file of a release, and the one it is written to until it is whole: never the same name. */
    fun apkName(tag: String) = "subidash-light-" + tag.trim().replace(Regex("[^A-Za-z0-9._-]"), "_") + ".apk"

    fun partName(tag: String) = apkName(tag) + ".part"

    /** A SHA-256 as a release gives it ("sha256:ab12…" from GitHub, plain hex from latest.json): lower hex, or "". */
    fun shaOf(raw: String?): String {
        val h = raw.orEmpty().trim().lowercase().removePrefix("sha256:")
        return if (h.length == 64 && h.all { it in '0'..'9' || it in 'a'..'f' }) h else ""
    }

    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    /**
     * Is a downloaded file the release's whole APK? Null when it is, else why not, for the person. [contentLength] is what
     * the server said for this download, [assetSize] and [wantSha] what the release says; 0, -1 and "" are unknown.
     */
    fun checkApk(length: Long, contentLength: Long, assetSize: Long, sha: String, wantSha: String): String? = when {
        length <= 0 -> "Файл не скачался, попробуйте ещё раз"
        contentLength > 0 && length != contentLength -> "Скачалось не полностью (${mb(length)} из ${mb(contentLength)} МБ), попробуйте ещё раз"
        assetSize > 0 && length != assetSize -> "Размер файла не совпал с релизом (${mb(length)} вместо ${mb(assetSize)} МБ), попробуйте ещё раз"
        wantSha.isNotEmpty() && !sha.equals(wantSha, ignoreCase = true) -> "Файл повреждён при скачивании (не совпала контрольная сумма), попробуйте ещё раз"
        else -> null
    }

    /** What an unknown size is taken for: the universal APK is about 125 MB. */
    private const val GUESS_SIZE = 130L * 1024 * 1024

    /** The download, the installer's own copy and its unpacking: about two and a half sizes free. */
    fun spaceNeeded(size: Long): Long = (if (size > 0) size else GUESS_SIZE) * 5 / 2

    /** Null when [free] is enough for an APK of [size], else what to tell the person. */
    fun spaceProblem(free: Long, size: Long): String? {
        val need = spaceNeeded(size)
        return if (free >= need) null
        else "Мало места: для обновления нужно около ${mb(need)} МБ свободной памяти, сейчас ${mb(free)} МБ. Освободите место и попробуйте снова"
    }

    private fun mb(b: Long) = (b + 512 * 1024) / (1024 * 1024)

    enum class Verdict { OK, UNREADABLE, OTHER_APP, NOT_NEWER, OTHER_SIGNATURE }

    /**
     * May the downloaded APK go over the installed app? [apkCerts] and [ownCerts] are SHA-256 of the signing
     * certificates, null when Android didn't give them (old units read no signatures from a file): then the installer
     * decides. A key rotation keeps the old certificate in the history, so one shared is enough.
     */
    fun verdict(apkPackage: String?, apkCode: Long, apkCerts: Set<String>?, ownPackage: String, ownCode: Long, ownCerts: Set<String>?): Verdict = when {
        apkPackage == null -> Verdict.UNREADABLE
        apkPackage != ownPackage -> Verdict.OTHER_APP
        apkCode <= ownCode -> Verdict.NOT_NEWER
        !apkCerts.isNullOrEmpty() && !ownCerts.isNullOrEmpty() && apkCerts.intersect(ownCerts).isEmpty() -> Verdict.OTHER_SIGNATURE
        else -> Verdict.OK
    }

    /** For the person: null when the install may go on. */
    fun verdictText(v: Verdict): String? = when (v) {
        Verdict.OK -> null
        Verdict.UNREADABLE -> "Скачанный файл не читается как приложение, скачайте ещё раз"
        Verdict.OTHER_APP -> "Скачан файл другого приложения, обновление отменено"
        Verdict.NOT_NEWER -> "Скачанная версия не новее установленной, обновлять нечего"
        Verdict.OTHER_SIGNATURE -> "У установленной версии другая подпись (0.8 или собранная самостоятельно): поверх неё обновление не встанет. " +
            "Сохраните резервную копию, удалите приложение и поставьте новую версию заново"
    }

    /** The installer's answer (PackageInstaller.STATUS_*, as numbers: they are fixed) in the person's words. */
    fun installText(status: Int, message: String?): String = when (status) {
        0 -> "Обновление установлено"
        2 -> "Не установилось: установку запретила система или другое приложение"
        3 -> "Установка отменена"
        4 -> "Не установилось: файл повреждён или не подходит, нажмите «Скачать и установить» ещё раз"
        5 -> "Не установилось: конфликт с установленной версией (другая подпись). Сохраните резервную копию, удалите приложение и поставьте заново"
        6 -> "Не установилось: мало места в памяти устройства"
        7 -> "Не установилось: эта версия не подходит для устройства"
        8 -> "Не установилось: установщик не дождался ответа, попробуйте ещё раз"
        else -> "Не установилось: ошибка установщика" + (message?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
    }

    // ---- one download and one install per process: the screen only shows this

    /** What the update section shows; it outlives the screen, so coming back to it shows the same download. */
    data class UiState(
        val status: String = "",
        val failed: Boolean = false,
        val checking: Boolean = false,
        val release: Release? = null,
        /** Not null while the file is being downloaded or handed to the installer. */
        val progress: Float? = null,
        /** Cancel is available only while downloading, never after the installer handoff. */
        val cancelable: Boolean = false,
        /** Identifies the current operation so a late completion cannot clear a newer download's UI. */
        val operationId: Long? = null,
        val apk: File? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val runGate = UpdateRunGate()
    @Volatile private var conn: HttpURLConnection? = null
    /** The installer's confirmation of the session waiting for the person, and that session: shown again, not a new one. */
    @Volatile private var confirm: Pair<Int, Intent>? = null

    val busy: Boolean get() = runGate.busy

    @Synchronized
    fun check(ctx: Context) {
        if (busy || _state.value.checking) return
        val app = ctx.applicationContext
        val current = current(app)
        _state.update { it.copy(status = "Проверяю…", failed = false, checking = true) }
        scope.launch {
            val r = latest()
            val newer = r?.takeIf { isNewer(it.tag, current) }
            val status = when {
                r == null -> "Не удалось проверить: нет интернета или GitHub недоступен"
                // the installed one, not the release found: a build newer than the last release says so
                newer == null && isNewer(current, r.tag) -> "У вас $current, новее опубликованной (${r.tag.removePrefix("v")})"
                newer == null -> "У вас последняя версия ($current)"
                else -> "Доступна версия ${r.tag.removePrefix("v")}"
            }
            _state.update { s ->
                // a download started meanwhile keeps its release
                if (s.progress != null) s.copy(checking = false)
                else s.copy(status = status, failed = r == null, checking = false, release = newer,
                    apk = s.apk?.takeIf { newer != null && it.name == apkName(newer.tag) && it.isFile })
            }
        }
    }

    /** The button: a second press while it runs changes nothing, the progress is already on the screen. */
    @Synchronized
    fun downloadAndInstall(ctx: Context) {
        val r = _state.value.release ?: return
        val operationId = runGate.start() ?: return
        val app = ctx.applicationContext
        _state.update { it.copy(progress = 0f, cancelable = true, operationId = operationId, failed = false, status = "Скачиваю…") }
        val operation = scope.launch {
            try {
                val f = runCatching {
                    download(app, r, { !isActive }) { done, total ->
                        val p = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
                        _state.update { s ->
                            if (s.operationId == operationId && s.progress != null && (p - s.progress >= 0.005f || s.status.startsWith("Связь"))) s.copy(progress = p, status = downloadingText(done, total)) else s
                        }
                    }
                }
                f.onFailure { t ->
                    if (t is kotlinx.coroutines.CancellationException) {
                        _state.update { s -> if (s.operationId == operationId) s.copy(progress = null, cancelable = false, failed = false, status = "Скачивание отменено") else s }
                        throw t
                    }
                    val cancelled = !isActive
                    val dir = File(app.cacheDir, "update")
                    val kept = File(dir, partName(r.tag)).length()
                    SsmTrace.log("update: download ${if (cancelled) "cancelled" else "failed"} at $kept bytes: $t", keep = true)
                    _state.update { s -> if (s.operationId != operationId) s else s.copy(progress = null, cancelable = false, failed = !cancelled,
                        status = when {
                            cancelled -> "Скачивание отменено"
                            // the app's own reason (size, space, checksum) says it all
                            Failure.kind(t) == Failure.Kind.OWN -> Failure.text(t)
                            // a cut connection: the part is kept, the next press goes on from it
                            kept > 0 && resumable(t) -> stoppedText(kept, if (r.size > 0) r.size else kept)
                            else -> "Не скачалось: ${Failure.text(t)}"
                        }) }
                }
                val file = f.getOrNull() ?: return@launch
                if (!runGate.beginInstall(operationId) { isActive }) {
                    // Cancelled on the way here: the cancel has won the gate, the coroutine may not have noticed yet
                    _state.update { s ->
                        if (s.operationId == operationId) s.copy(apk = file, progress = null, cancelable = false,
                            failed = false, status = "Скачивание завершено, установка отменена; файл сохранён") else s
                    }
                    return@launch
                }
                _state.update { s -> if (s.operationId != operationId) s else s.copy(apk = file, progress = 1f, cancelable = false, status = "Готовлю установку…") }
                val (ok, text) = runCatching { install(app, file) }.getOrElse { t ->
                    if (t is kotlinx.coroutines.CancellationException) throw t
                    SsmTrace.log("update: install failed: $t", keep = true)
                    false to "Не установилось: ${Failure.text(t)}"
                }
                _state.update { s -> if (s.operationId != operationId) s else s.copy(progress = null, cancelable = false, failed = !ok, status = text) }
            } finally {
                if (runGate.finish(operationId)) {
                    _state.update { s -> if (s.operationId == operationId) s.copy(progress = null, cancelable = false, operationId = null) else s }
                }
            }
        }
        job = operation
        // Also release the gate if a future change makes the coroutine complete before its body starts.
        operation.invokeOnCompletion {
            if (runGate.finish(operationId)) {
                _state.update { s -> if (s.operationId == operationId) s.copy(progress = null, cancelable = false, operationId = null) else s }
            }
        }
    }

    @Synchronized
    fun cancel() {
        val operationId = _state.value.operationId ?: return
        runGate.cancel(operationId) {
            _state.update { s -> if (s.operationId == operationId) s.copy(cancelable = false, status = "Отменяю скачивание…") else s }
            job?.cancel()
            runCatching { conn?.disconnect() }
        }
    }

    /** "Скачиваю… 57 из 141 МБ": on a slow mobile link the bar alone hardly moves. */
    fun downloadingText(done: Long, total: Long): String =
        if (total > 0) "Скачиваю… ${mb(done)} из ${mb(total)} МБ" else "Скачиваю… ${mb(done)} МБ"

    /**
     * The release's APK in cache/update, whole: written to a .part file and renamed only once its size (and SHA-256 when
     * the release gives one) is right, so an installer that has the file open never sees it half written. A finished
     * file of the same tag is used again; files of other tags go. Blocking; [cancelled] is asked between blocks.
     *
     * A dropped connection is no new start: Михаил Урунчиков (TG #901, 2026-11-21) saw the 141 MB file stop at about 40 %
     * every time, and over a mobile network it never came whole (Enderold: «через gsm тоже не качается, только вифи»).
     * The .part stays, the download goes on from where it stopped with a Range request ([fetchResumable]), by itself a few
     * times and then at the next press of the button, also after the app was closed or crashed meanwhile.
     */
    fun download(ctx: Context, r: Release, cancelled: () -> Boolean = { false }, progress: (Long, Long) -> Unit): File {
        // an APK that can't be checked is not downloaded: the checksum is what tells it from a swapped file
        if (r.sha256.isEmpty()) error("У релиза нет контрольной суммы SHA-256 (строка «sha256: …» в описании): обновление отменено")
        val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
        val f = File(dir, apkName(r.tag))
        val part = File(dir, partName(r.tag))
        // the part of this same release stays: it is where a broken download goes on from
        dir.listFiles()?.forEach { if (it.name != f.name && it.name != part.name) it.deleteRecursively() }
        if (f.isFile) {
            val bad = checkApk(f.length(), -1, r.size, if (r.sha256.isEmpty()) "" else hex(sha256(f)), r.sha256)
            if (bad == null) { SsmTrace.log("update: ${f.name} already downloaded", keep = true); progress(f.length(), f.length()); return f }
            SsmTrace.log("update: old ${f.name} dropped: $bad", keep = true)
            f.delete()
        }
        // a part longer than the release is no part of it
        if (r.size > 0 && part.length() > r.size) part.delete()
        fun free() = runCatching { StatFs(dir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
        spaceProblem(free() + part.length(), r.size)?.let { SsmTrace.log("update: ${free()} bytes free", keep = true); error(it) }
        if (part.length() > 0) SsmTrace.log("update: ${part.name} has ${part.length()} bytes from before, going on from there", keep = true)
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        // a phone that turns its screen off must not sleep through the download (the unit's screen is on anyway)
        val wake = runCatching { pm?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "sg:update")?.apply { acquire(30 * 60_000L) } }.getOrNull()
        try {
            val got = fetchResumable(r.apkUrl, part, r.size, cancelled, progress, onRetry = { n, done, t ->
                SsmTrace.log("update: connection lost at $done bytes ($t), try ${n + 1} of $MAX_TRIES", keep = true)
                _state.update { s -> if (s.progress == null) s else s.copy(status = retryText(n, done, if (r.size > 0) r.size else part.length())) }
            }, open = { u -> (u.openConnection() as HttpURLConnection).also { conn = it } })
            checkApk(part.length(), got.total, r.size, got.sha, r.sha256)?.let { bad ->
                SsmTrace.log("update: ${part.name} ${part.length()} bytes, total ${got.total}, release ${r.size}, sha ${got.sha} / ${r.sha256.ifEmpty { "-" }}", keep = true)
                // broken bytes are not gone on from: the next press starts anew
                part.delete()
                error(bad)
            }
            if (!part.renameTo(f)) { part.delete(); error("Не удалось сохранить файл обновления") }
            confirm = null
            SsmTrace.log("update: ${f.name} downloaded, ${f.length()} bytes, sha256 ${got.sha}", keep = true)
            return f
        } catch (t: Throwable) {
            // a cut connection keeps what came; anything else (the person cancelled, no space, a bad file) does not
            if (cancelled() || !resumable(t)) part.delete()
            throw t
        } finally {
            conn = null
            runCatching { wake?.release() }
        }
    }

    /** How many times one press tries before it gives up and leaves the rest for the next press. */
    const val MAX_TRIES = 8

    /** The pause before try [n] (1-based retries): 2, 4, 8, 15, 30 s and then 30 s. */
    fun retryDelayMs(n: Int): Long = when (n) { 1 -> 2000L; 2 -> 4000L; 3 -> 8000L; 4 -> 15_000L; else -> 30_000L }

    /** A failure the next try can get past: the network's (a cut, a timeout, no route), not the app's own nor the server's "no". */
    fun resumable(t: Throwable): Boolean {
        if (Failure.kind(t) == Failure.Kind.OWN || Failure.kind(t) == Failure.Kind.NO_SPACE) return false
        if (Failure.passes(t)) return true
        // "unexpected end of stream", an SSL read cut by a lost mobile link: plain I/O errors of the connection
        return generateSequence(t) { it.cause }.take(8).any { it is java.io.IOException && it !is java.io.FileNotFoundException } &&
            Failure.kind(t) != Failure.Kind.REFUSED
    }

    fun retryText(n: Int, done: Long, total: Long): String =
        "Связь прервалась на ${mb(done)} из ${mb(total)} МБ, продолжаю (попытка ${n + 1} из $MAX_TRIES)…"

    /** The status line after a press that ended on the network: what came is kept. */
    fun stoppedText(done: Long, total: Long): String =
        "Связь прервалась на ${mb(done)} из ${mb(total)} МБ. Скачанное сохранено: нажмите «Скачать и установить», и скачивание продолжится с этого места"

    /** "bytes 100-199/1000" → (100, 1000); the total is -1 when it is "*". Null when it isn't that. */
    fun contentRange(h: String?): Pair<Long, Long>? {
        val m = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""").find(h ?: return null) ?: return null
        return m.groupValues[1].toLong() to (m.groupValues[3].toLongOrNull() ?: -1L)
    }

    /** What [fetchResumable] got: the whole length as the server put it (-1 unknown) and the SHA-256 of the file. */
    data class Fetched(val total: Long, val sha: String)

    /**
     * [url] into [part], going on from its length: Range requests after a cut, up to [MAX_TRIES] tries with pauses. The
     * SHA-256 covers the whole file, the bytes from before too. [open] makes a connection (a test gives its own server).
     * A server that answers a Range with the whole file (200) is read from the start again.
     */
    fun fetchResumable(
        url: String, part: File, size: Long, cancelled: () -> Boolean, progress: (Long, Long) -> Unit,
        onRetry: (Int, Long, Throwable) -> Unit = { _, _, _ -> },
        pause: (Long) -> Unit = { Thread.sleep(it) },
        open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    ): Fetched {
        val md = MessageDigest.getInstance("SHA-256")
        // the bytes already there count in the checksum
        if (part.length() > 0) part.inputStream().use { i ->
            val b = ByteArray(64 * 1024)
            while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) }
        }
        var total = size.takeIf { it > 0 } ?: -1L
        var tries = 0
        while (true) {
            if (cancelled()) error("cancelled")
            try {
                total = fetchOnce(url, part, md, total, cancelled, progress, open)
                return Fetched(total, hex(md.digest()))
            } catch (t: Throwable) {
                if (cancelled() || !resumable(t)) throw t
                tries++
                if (tries >= MAX_TRIES) throw t
                onRetry(tries, part.length(), t)
                // the pause in small steps: a cancel goes through at once
                var left = retryDelayMs(tries)
                while (left > 0 && !cancelled()) { pause(minOf(left, 500L)); left -= 500L }
            }
        }
    }

    /** One connection: the redirects, then the body from [part]'s length on. Returns the whole length known. */
    private fun fetchOnce(
        url0: String, part: File, md: MessageDigest, total0: Long, cancelled: () -> Boolean, progress: (Long, Long) -> Unit,
        open: (URL) -> HttpURLConnection, restartAllowed: Boolean = true,
    ): Long {
        var from = part.length()
        var total = total0
        if (total > 0 && from >= total) return total
        var url = URL(url0)
        require(allowedUpdateTransport(url)) { "Update URL must use HTTPS" }
        var c: HttpURLConnection
        var hops = 0
        // GitHub answers with a redirect to its file storage
        while (true) {
            if (cancelled()) error("cancelled")
            c = open(url)
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000; c.readTimeout = 30_000
            // the bytes as they are: a gzip of an APK only gets in the way of counting them
            c.setRequestProperty("Accept-Encoding", "identity")
            if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
            val code = c.responseCode
            if (code in 300..399 && hops++ < 8) {
                val next = URL(url, c.getHeaderField("Location"))
                c.disconnect()
                require(allowedUpdateTransport(next)) { "Update redirect must use HTTPS" }
                url = next
                continue
            }
            if (code == 416 && from > 0) {
                // nothing after what is there: whole, if the size agrees; else the part is wrong, from the start
                c.disconnect()
                if (total > 0 && from == total) return total
                part.delete(); md.reset(); from = 0
                continue
            }
            if (code != 200 && code != 206) { c.disconnect(); error("HTTP $code") }
            break
        }
        try {
            if (c.responseCode == 206) {
                val range = contentRange(c.getHeaderField("Content-Range"))
                if (range == null || range.first != from) {
                    // not the bytes asked for: start again, whole
                    c.disconnect()
                    if (!restartAllowed || from == 0L) error("HTTP 206 invalid Content-Range")
                    part.delete(); md.reset()
                    return fetchOnce(url0, part, md, total, cancelled, progress, open, restartAllowed = false)
                }
                if (range.second > 0) total = range.second
            } else {
                // a 200 is the whole file whatever was asked
                if (from > 0) { part.delete(); md.reset(); from = 0 }
                c.contentLength.toLong().takeIf { it > 0 }?.let { total = it }
            }
            var done = from
            c.inputStream.use { input ->
                java.io.FileOutputStream(part, true).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelled()) error("cancelled")
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        md.update(buf, 0, n)
                        done += n
                        progress(done, total)
                    }
                    out.flush()
                    runCatching { out.fd.sync() }
                }
            }
            // the stream ended early without an error: a cut all the same
            if (total > 0 && done < total) throw java.io.EOFException("the stream ended at $done of $total bytes")
            return total
        } finally {
            c.disconnect()
        }
    }

    /** HTTP is permitted only for loopback test servers; release metadata/assets must use HTTPS. */
    internal fun allowedUpdateTransport(url: URL): Boolean = url.protocol == "https" ||
        (url.protocol == "http" && url.host in setOf("127.0.0.1", "localhost", "::1"))

    private fun sha256(f: File): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = i.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest()
    }

    @Suppress("DEPRECATION")
    private fun certsOf(p: PackageInfo?): Set<String>? {
        if (p == null) return null
        val sigs = if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        else p.signatures
        return sigs?.filterNotNull()?.map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }?.toSet()?.takeIf { it.isNotEmpty() }
    }

    @Suppress("DEPRECATION")
    private fun codeOf(p: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()

    @Suppress("DEPRECATION")
    private val SIG_FLAGS get() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    /** What [verdict] says of [apk] against this install. */
    fun verdictOf(ctx: Context, apk: File): Verdict {
        val pm = ctx.packageManager
        val a = runCatching { pm.getPackageArchiveInfo(apk.path, SIG_FLAGS) }.getOrNull()
        val own = pm.getPackageInfo(ctx.packageName, SIG_FLAGS)
        val v = verdict(a?.packageName, a?.let { codeOf(it) } ?: 0, certsOf(a), ctx.packageName, codeOf(own), certsOf(own))
        SsmTrace.log("update: ${apk.name}: ${a?.packageName} code ${a?.let { codeOf(it) }} over ${codeOf(own)}, " +
            "signed ${if (certsOf(a) == null) "unknown" else if (v == Verdict.OTHER_SIGNATURE) "by another key" else "alike"}: $v", keep = true)
        return v
    }

    /**
     * Hands the APK to the installer; blocking (the session copies the file). (started, text for the person). Not started
     * when Android first wants "install unknown apps" allowed for this app (its settings page is opened) or the file is
     * not an update of this install. The result of the session comes to [InstallReceiver].
     */
    fun install(ctx: Context, apk: File): Pair<Boolean, String> {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            runCatching {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return false to "Разрешите установку из этого приложения и нажмите «Скачать и установить» ещё раз"
        }
        // before Android 8 one switch for every app: «Неизвестные источники» in the security settings (hvte62's
        // Android 6 unit, beta11: «не хочет обновляться»)
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < 26 && runCatching {
                Settings.Secure.getInt(ctx.contentResolver, Settings.Secure.INSTALL_NON_MARKET_APPS) == 0 }.getOrDefault(false)) {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            SsmTrace.log("update: unknown sources off (SDK ${Build.VERSION.SDK_INT}), security settings opened", keep = true)
            return false to "Включите «Неизвестные источники» в настройках безопасности и нажмите «Скачать и установить» ещё раз"
        }
        val v = verdictOf(ctx, apk)
        verdictText(v)?.let { text ->
            if (v == Verdict.UNREADABLE) apk.delete()
            return false to text
        }
        // a session already waiting for the person: its confirmation again, not a second copy
        confirm?.let { (id, i) ->
            val alive = runCatching { ctx.packageManager.packageInstaller.getSessionInfo(id) != null }.getOrDefault(false)
            if (alive) { showConfirm(ctx, i); return true to WAITING }
            confirm = null
        }
        return try {
            session(ctx, apk)
            true to WAITING
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (t: Exception) {
            // the units whose installer service doesn't take sessions still open an APK file
            SsmTrace.log("update: session failed, the file goes to the installer: $t", keep = true)
            // The installer receives the APK through FileProvider with a temporary read grant.
            openFile(ctx, apk)
            true to "Установщик открыт: подтвердите обновление. Если он пишет «конфликт пакетов» — у вас версия с другой " +
                "подписью (0.8 или собранная самостоятельно): сохраните резервную копию (слева), удалите приложение и поставьте заново"
        }
    }

    /** The APK file straight to the system installer (no session). */
    private fun openFile(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", apk)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** The confirmation came while the app was off the screen: shown when it comes back (see [onAppResumed]). */
    @Volatile private var confirmDue = false

    /**
     * Shows the installer's confirmation. Android 10+ silently drops an activity started from the background (no
     * exception: the screen said «Установщик открыт» and nothing opened, Максим, beta13), so off the screen it waits for
     * the app to come back; on the screen, when the app is still not covered a moment later, the APK goes to the
     * installer as a file instead.
     */
    private fun showConfirm(ctx: Context, i: Intent) {
        if (!com.o2z.subidash.light.service.WakeWatch.appOnScreen) {
            confirmDue = true
            SsmTrace.log("update: confirmation waits for the app to be on screen", keep = true)
            _state.update { s -> s.copy(failed = false, status = "Обновление готово: откройте приложение, чтобы подтвердить установку") }
            return
        }
        confirmDue = false
        runCatching { ctx.startActivity(i) }.onFailure {
            SsmTrace.log("update: confirmation not shown: $it", keep = true)
            _state.update { s -> s.copy(failed = true, status = "Откройте приложение и нажмите «Скачать и установить» ещё раз") }
            return
        }
        scope.launch {
            delay(3000)
            if (!com.o2z.subidash.light.service.WakeWatch.appOnScreen || confirm == null) return@launch // the dialog covers the app, or it is done
            val apk = _state.value.apk?.takeIf { it.isFile } ?: return@launch
            SsmTrace.log("update: confirmation did not appear in 3 s, the file goes to the installer", keep = true)
            runCatching { openFile(ctx, apk) }.onFailure { SsmTrace.log("update: installer by file failed: $it", keep = true) }
        }
    }

    /** MainActivity.onResume: a confirmation that came while the app was in the background is shown now. */
    fun onAppResumed(ctx: Context) {
        if (!confirmDue) return
        val (id, i) = confirm ?: run { confirmDue = false; return }
        val alive = runCatching { ctx.packageManager.packageInstaller.getSessionInfo(id) != null }.getOrDefault(false)
        if (!alive) { confirmDue = false; confirm = null; return }
        showConfirm(ctx.applicationContext, i)
    }

    private const val WAITING = "Установщик открыт: подтвердите обновление"
    const val ACTION_INSTALLED = "com.o2z.subidash.light.UPDATE_INSTALLED"

    private fun session(ctx: Context, apk: File) {
        val pi = ctx.packageManager.packageInstaller
        // what a press before left behind (the person closed its dialog or the app was killed)
        pi.mySessions.forEach { runCatching { pi.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName)
        params.setSize(apk.length())
        val id = pi.createSession(params)
        try {
            pi.openSession(id).use { s ->
                s.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out, 256 * 1024) }
                    s.fsync(out)
                }
                val i = Intent(ctx, InstallReceiver::class.java).setAction(ACTION_INSTALLED)
                // the installer puts its status into the intent: mutable, and explicit to a receiver nobody else can reach
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                s.commit(PendingIntent.getBroadcast(ctx, id, i, flags).intentSender)
            }
            SsmTrace.log("update: session $id committed, ${apk.length()} bytes", keep = true)
        } catch (t: Throwable) {
            runCatching { pi.abandonSession(id) }
            throw t
        }
    }

    /** From [InstallReceiver]: the confirmation is shown, any other status goes to the log and the screen. */
    fun onInstallStatus(ctx: Context, session: Int, status: Int, message: String?, confirmIntent: Intent?) {
        SsmTrace.log("update: session $session, installer status $status ${message.orEmpty()}", keep = true)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val i = confirmIntent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
            confirm = session to i
            showConfirm(ctx, i)
            return
        }
        confirm = null
        confirmDue = false
        // a broken file is not offered again
        if (status == PackageInstaller.STATUS_FAILURE_INVALID) _state.value.apk?.delete()
        _state.update { s -> s.copy(failed = status != PackageInstaller.STATUS_SUCCESS, status = installText(status, message),
            apk = if (status == PackageInstaller.STATUS_FAILURE_INVALID) null else s.apk) }
    }
}

/** Where the installer session tells how it ended (registered in the manifest, not exported). */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.action != Updater.ACTION_INSTALLED) return
        @Suppress("DEPRECATION")
        val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        Updater.onInstallStatus(ctx.applicationContext, i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1),
            i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
            i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), confirm)
    }
}

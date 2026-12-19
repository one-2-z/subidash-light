package com.o2z.subidash.light.ssm

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Raw exchange log for testers (Настройки → «Журнал обмена»): every frame to and from the adapter.
 * The last few thousand lines are always kept in memory, so a tester can send them with one button
 * without turning anything on first; with the switch on they also go to logs/ssm_trace.txt.
 */
object SsmTrace {
    @Volatile var enabled = false
    private var file: File? = null
    private var w: FileWriter? = null
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private const val MAX_LINE_CHARS = 2048
    private const val KEEP = 3000
    private const val KEEP_POLL = 400
    private const val KEEP_GAPS = 300
    private const val KEEP_LAST = 12
    /** Connecting, errors, everything but the steady polling: what shows why a car does not connect. */
    private val ring = ArrayDeque<String>(KEEP)
    /** The steady polling once connected: many lines a second, so only the latest are kept, apart. */
    private val pollRing = ArrayDeque<String>(KEEP_POLL)
    /** How evenly fixes, samples and frames come. */
    private val gapRing = ArrayDeque<String>(KEEP_GAPS)
    /** The latest lines whatever ring they went to: what the adapter said just before a read gave up (see [tail]). */
    private val last = ArrayDeque<String>(KEEP_LAST)
    /** Set by the service while it polls a connected ECU. */
    @Volatile var polling = false

    private val muteDepth = java.util.concurrent.atomic.AtomicInteger(0)

    private fun boundedLine(message: String): String =
        if (message.length <= MAX_LINE_CHARS) message else message.take(MAX_LINE_CHARS) + "… [line truncated]"

    /**
     * Nothing is logged while [block] runs (the normal log, the polling ring and the file alike): the frames of a read of
     * the VIN carry the VIN in pieces that no pattern can put together again. The caller logs one line of its own
     * ("VIN read ok, 17 bytes"). Every VIN read has to sit in one of these (LogMuteTest checks the sources).
     */
    inline fun <T> muted(block: () -> T): T {
        muteEnter()
        try { return block() } finally { muteExit() }
    }

    @PublishedApi internal fun muteEnter() { muteDepth.incrementAndGet() }
    @PublishedApi internal fun muteExit() { muteDepth.decrementAndGet() }

    fun init(ctx: Context) {
        if (file != null) return
        val dir = File(ctx.getExternalFilesDir(null), "logs").apply { mkdirs() }
        file = File(dir, "ssm_trace.txt")
    }

    val path: String? get() = file?.absolutePath

    /** [keep]: a rare line from elsewhere (the radio's commands) that must not drown in the polling. */
    @Synchronized
    fun log(msg: String, keep: Boolean = false) {
        if (muteDepth.get() > 0) return
        add("${fmt.format(Date())} ${boundedLine(msg)}", keep)
    }

    private fun add(line: String, keep: Boolean) {
        val poll = polling && !keep
        val r = if (poll) pollRing else ring
        if (r.size >= (if (poll) KEEP_POLL else KEEP)) r.removeFirst()
        r.addLast(line)
        if (last.size >= KEEP_LAST) last.removeFirst()
        last.addLast(line)
        write(line)
    }

    private fun write(line: String) {
        if (!enabled) return
        val f = file ?: return
        runCatching {
            if (w == null || f.length() > 4_000_000) {
                w?.close()
                w = FileWriter(f, f.length() <= 4_000_000)
            }
            w!!.write(line + "\n")
            w!!.flush()
        }
    }

    /** A line on how evenly things come (see GapLog): many a minute, so apart, and no connection line is pushed out. */
    @Synchronized
    fun gap(msg: String) {
        val line = "${fmt.format(Date())} ${boundedLine(msg)}"
        if (gapRing.size >= KEEP_GAPS) gapRing.removeFirst()
        gapRing.addLast(line)
        write(line)
    }

    fun log(dir: String, b: ByteArray, len: Int = b.size) = log("$dir ${hexHead(b.copyOf(len), LINE_BYTES)}")

    /**
     * At most [max] bytes as hex, then how many more. A head unit's own USB chip taken for the cable gave about a megabyte
     * of zeros per request, and each «timeout, got N bytes» line held all of it: 12 MB of log and an OutOfMemoryError
     * building one line.
     */
    fun hexHead(b: ByteArray, max: Int = LINE_BYTES): String =
        if (b.size <= max) b.toHex(" ") else b.copyOf(max).toHex(" ") + " … (+${b.size - max} bytes)"

    /** The longest frame (A8 with 64 addresses and its echo) is under 500 bytes. */
    const val LINE_BYTES = 512

    /** The last [n] polling lines copied into the main log: what the ECU was asked just before it fell silent. */
    @Synchronized
    fun keepPollTail(n: Int) {
        if (pollRing.isEmpty()) return
        val tail = pollRing.takeLast(n)
        log("--- the last ${tail.size} polling lines ---", keep = true)
        // the lines carry their own stamp already: not stamped a second time
        tail.forEach { add("  $it", keep = true) }
    }

    /** The latest [n] lines as they came, the oldest first, without their time stamps. */
    @Synchronized
    fun tail(n: Int = KEEP_LAST): List<String> = last.takeLast(n).map { it.substringAfter(' ') }

    @Synchronized
    fun clear() {
        runCatching { w?.close() }
        w = null
        file?.delete()
        ring.clear()
        pollRing.clear()
        gapRing.clear()
        last.clear()
    }

    /** What the tester sends: the phone and settings first, then the recent exchange. */
    /** The first line of a report: the build and the unit. */
    fun sysLine(ctx: Context): String {
        val ver = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()
        return "SubiDash Light $ver, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}"
    }

    /** The recent exchange as it goes into the report. */
    @Synchronized
    fun lines(): String = buildString {
        ring.forEach { append(it).append('\n') }
        if (gapRing.isNotEmpty()) {
            append("\n--- интервалы GPS, опроса и кадров карты ---\n")
            gapRing.forEach { append(it).append('\n') }
        }
        if (pollRing.isNotEmpty()) {
            append("\n--- последние запросы опроса ---\n")
            pollRing.forEach { append(it).append('\n') }
        }
    }

    /** Copy into Download/Subidash; returns where, or null. */
    @Suppress("DEPRECATION")
    fun saveToDownloads(ctx: Context, report: String, prefix: String = "log"): String? = runCatching {
        val safePrefix = prefix.filter { it.isLetterOrDigit() || it == '-' }.ifBlank { "report" }
        val name = safePrefix + "-" + SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date()) + ".txt"
        val text = report.toByteArray()
        if (Build.VERSION.SDK_INT >= 29) {
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Subidash")
            }) ?: return null
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(text) } ?: return null
            return "Download/Subidash/$name"
        }
        // Before Android 10 the public folder takes a storage permission that is asked for nowhere: then the app's own
        // external one (Android/data/<pkg>/files/Download), which needs none
        val public = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Subidash")
        val dir = if (public.mkdirs() || public.isDirectory) public else ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
        File(dir, name).writeBytes(text)
        dir.path + "/" + name
    }.getOrNull()
}

fun ByteArray.toHex(sep: String): String = joinToString(sep) { "%02X".format(it.toInt() and 0xFF) }

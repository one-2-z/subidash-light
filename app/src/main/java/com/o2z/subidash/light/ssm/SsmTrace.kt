package com.o2z.subidash.light.ssm

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.o2z.subidash.light.data.Repo
import java.io.File
import java.io.BufferedWriter
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Raw exchange log for testers (Настройки → «Журнал обмена»): every frame to and from the adapter.
 * The last few thousand lines are always kept in memory, so a tester can send them with one button
 * without turning anything on first; with the switch on they also go to logs/ssm_trace.txt.
 */
object SsmTrace {
    @Volatile var enabled = false
    private var file: File? = null
    @Volatile private var writer: BoundedTraceWriter? = null
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private const val MAX_LINE_CHARS = 2048
    private const val KEEP = 3000
    private const val KEEP_POLL = 400
    private const val KEEP_GAPS = 300
    private const val KEEP_LAST = 12
    // A timestamp printed in the log has no date and the wall clock can move backwards.
    // Keep the trip and connection of the original line, including copies made by keepPollTail.
    private data class Entry(
        val text: String,
        val sinceMs: Long = Repo.knock.value.sinceMs,
        val session: Long = Repo.rrSession.value,
    ) {
        fun belongsTo(start: Long, connection: Long) = sinceMs == start && session == connection
    }

    /** Connecting, errors, everything but the steady polling: what shows why a car does not connect. */
    private val ring = ArrayDeque<Entry>(KEEP)
    /** The steady polling once connected: many lines a second, so only the latest are kept, apart. */
    private val pollRing = ArrayDeque<Entry>(KEEP_POLL)
    /** How evenly fixes, samples and frames come. */
    private val gapRing = ArrayDeque<Entry>(KEEP_GAPS)
    /** The latest lines whatever ring they went to: what the adapter said just before a read gave up (see [tail]). */
    private val last = ArrayDeque<Entry>(KEEP_LAST)
    /** Set by the service while it polls a connected ECU. */
    @Volatile var polling = false
    /** A clear is serialized without holding the trace monitor while the disk writer drains. */
    private var clearing = false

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

    @Synchronized
    fun init(ctx: Context) {
        if (file != null) return
        val dir = File(ctx.getExternalFilesDir(null), "logs").apply { mkdirs() }
        val traceFile = File(dir, "ssm_trace.txt")
        file = traceFile
        writer = BoundedTraceWriter(traceFile)
    }

    val path: String? get() = file?.absolutePath

    /** [keep]: a rare line from elsewhere (the radio's commands) that must not drown in the polling. */
    fun log(msg: String, keep: Boolean = false) {
        if (muteDepth.get() > 0) return
        val line = synchronized(this) {
            "${fmt.format(Date())} ${boundedLine(msg)}".also { addToMemory(Entry(it), keep) }
        }
        write(line, flush = keep)
    }

    private fun addToMemory(line: Entry, keep: Boolean) {
        val poll = polling && !keep
        val r = if (poll) pollRing else ring
        if (r.size >= (if (poll) KEEP_POLL else KEEP)) r.removeFirst()
        r.addLast(line)
        if (last.size >= KEEP_LAST) last.removeFirst()
        last.addLast(line)
    }

    private fun write(line: String, flush: Boolean = false) {
        if (!enabled) return
        writer?.offer(line, flush)
    }

    /** Best-effort durability barrier used by the uncaught-exception handler before Android's handler runs. */
    fun flushAndWait(timeoutMs: Long = 1_500L): Boolean = writer?.flushAndWait(timeoutMs) ?: true

    /** A line on how evenly things come (see GapLog): many a minute, so apart, and no connection line is pushed out. */
    fun gap(msg: String) {
        val line = synchronized(this) {
            "${fmt.format(Date())} ${boundedLine(msg)}".also {
                if (gapRing.size >= KEEP_GAPS) gapRing.removeFirst()
                gapRing.addLast(Entry(it))
            }
        }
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
    fun keepPollTail(n: Int) {
        val tail = synchronized(this) { currentTail(pollRing, n) }
        if (tail.isEmpty()) return
        log("--- the last ${tail.size} polling lines ---", keep = true)
        // the lines carry their own stamp already: not stamped a second time
        tail.forEach { original ->
            val copy = original.copy(text = "  ${original.text}")
            synchronized(this) { addToMemory(copy, keep = true) }
            write(copy.text, flush = true)
        }
    }

    private fun currentTail(entries: ArrayDeque<Entry>, n: Int): List<Entry> {
        val start = Repo.knock.value.sinceMs
        val session = Repo.rrSession.value
        return entries.takeLast(n).filter { it.belongsTo(start, session) }
    }

    /** The latest [n] lines as they came, the oldest first, without their time stamps. */
    @Synchronized
    fun tail(n: Int = KEEP_LAST): List<String> = currentTail(last, n).map { it.text.substringAfter(' ') }

    fun clear(timeoutMs: Long = 5_000L): Boolean {
        require(timeoutMs > 0L)
        val oldWriter: BoundedTraceWriter?
        val target: File?
        synchronized(this) {
            if (clearing) return false
            clearing = true
            oldWriter = writer
            writer = null
            target = file
            ring.clear()
            pollRing.clear()
            gapRing.clear()
            last.clear()
        }

        // Do not hold SsmTrace's monitor while waiting for fsync/close: live ECU logging must remain non-blocking.
        val stopped = oldWriter?.closeWithin(timeoutMs) ?: true
        if (!stopped) {
            synchronized(this) {
                // Keep the closing writer so a later clear can finish its shutdown; never start a second writer
                // against the same file while the previous one is still alive.
                if (writer == null) writer = oldWriter
                clearing = false
            }
            return false
        }

        target?.let { f ->
            f.delete()
            File(f.parentFile, "${f.name}.1").delete()
        }
        synchronized(this) {
            if (target != null && file === target && writer == null) writer = BoundedTraceWriter(target)
            clearing = false
        }
        return true
    }

    /** What the tester sends: the phone and settings first, then the recent exchange. */
    /** The first line of a report: the build and the unit. */
    fun sysLine(ctx: Context): String {
        val ver = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()
        return "SubiDash Light $ver, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}"
    }

    /** Copy only references under the lock. Format and scrub the chosen attachment off the UI thread. */
    internal class Snapshot(
        private val main: List<String>,
        private val gaps: List<String>,
        private val polls: List<String>,
    ) {
        val size = main.size + gaps.size + polls.size

        fun lines(): String = buildString {
            main.forEach { appendLine(it) }
            if (gaps.isNotEmpty()) {
                appendLine("\n--- интервалы GPS, опроса и кадров карты ---")
                gaps.forEach { appendLine(it) }
            }
            if (polls.isNotEmpty()) {
                appendLine("\n--- последние запросы опроса ---")
                polls.forEach { appendLine(it) }
            }
        }
    }

    @Synchronized
    private fun snapshot(include: (Entry) -> Boolean): Snapshot {
        fun copy(entries: ArrayDeque<Entry>) = entries.mapNotNull { if (include(it)) it.text else null }
        return Snapshot(copy(ring), copy(gapRing), copy(pollRing))
    }

    internal fun tripSnapshot(sinceMs: Long, session: Long) = snapshot { it.belongsTo(sinceMs, session) }

    /** Standalone log export and automatic reports keep the full bounded history. */
    fun lines(): String = snapshot { true }.lines()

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

/** A bounded, single-owner disk writer. The active file and one rotated file are each capped at 2 MB. */
internal class BoundedTraceWriter(
    private val file: File,
    private val queueCapacity: Int = 512,
    private val maxFileBytes: Long = 2_000_000L,
    private val beforeBatch: () -> Unit = {},
    private val flushIntervalMs: Long = 1_000L,
    private val nanoTime: () -> Long = System::nanoTime,
    private val onFlush: () -> Unit = {},
    private val outputStreamFactory: (File, Boolean) -> java.io.OutputStream = { target, append -> FileOutputStream(target, append) },
) : AutoCloseable {
    private class Completion {
        val latch = CountDownLatch(1)
        @Volatile var flushed = false
    }
    private data class Entry(val line: String?, val flush: Boolean, val completed: Completion? = null)

    init {
        require(queueCapacity > 0)
        require(maxFileBytes in 16L..Int.MAX_VALUE.toLong())
        require(flushIntervalMs > 0L)
    }

    private val queue = ArrayBlockingQueue<Entry>(queueCapacity)
    private val dropped = AtomicLong()
    @Volatile private var closing = false
    @Volatile private var failed: Throwable? = null
    private val thread = Thread(::runWriter, "ssm-trace-writer").apply { isDaemon = true; start() }

    fun offer(line: String, flush: Boolean = false) {
        enqueue(Entry(fitLine(line), flush))
    }

    /** A queue barrier: acknowledges only after preceding entries are flushed and the file descriptor is synced. */
    fun flushAndWait(timeoutMs: Long = 1_500L): Boolean {
        val completed = Completion()
        if (enqueue(Entry(null, flush = true, completed = completed)) == null) return false
        return await(completed, timeoutMs) && failed == null
    }

    private fun enqueue(entry: Entry): Completion? {
        synchronized(this) {
            if (closing || failed != null) return null
            if (!queue.offer(entry)) {
                // Preserve error/keep entries when ordinary polling floods the bounded queue.
                val ordinary = queue.firstOrNull { !it.flush }
                val removed = when {
                    ordinary != null && queue.remove(ordinary) -> ordinary
                    entry.flush -> queue.poll()
                    else -> null
                }
                if (removed != null) {
                    dropped.incrementAndGet()
                    removed.completed?.latch?.countDown()
                }
                if (!queue.offer(entry)) {
                    dropped.incrementAndGet()
                    entry.completed?.latch?.countDown()
                    return null
                }
            }
        }
        return entry.completed
    }

    private fun await(completed: Completion, timeoutMs: Long): Boolean = try {
        completed.latch.await(timeoutMs, TimeUnit.MILLISECONDS) && completed.flushed
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }

    private fun fitLine(line: String): String {
        val bytes = line.toByteArray(StandardCharsets.UTF_8)
        val budget = maxFileBytes - System.lineSeparator().toByteArray(StandardCharsets.UTF_8).size.toLong()
        if (bytes.size.toLong() <= budget) return line
        var end = budget.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        while (end > 0) {
            val candidate = String(bytes, 0, end, StandardCharsets.UTF_8)
            if (candidate.toByteArray(StandardCharsets.UTF_8).size.toLong() <= budget) return candidate
            end--
        }
        return ""
    }

    private fun runWriter() {
        var out: BufferedWriter? = null
        var fileOutput: java.io.OutputStream? = null
        var currentBytes = 0L
        var inFlight: List<Entry> = emptyList()
        var lastFlushNanos = nanoTime()
        try {
            while (!closing || queue.isNotEmpty()) {
                val first = try { queue.poll(250, TimeUnit.MILLISECONDS) }
                catch (_: InterruptedException) { null }
                if (first == null && queue.isEmpty()) {
                    val now = nanoTime()
                    if (out != null && now - lastFlushNanos >= TimeUnit.MILLISECONDS.toNanos(flushIntervalMs)) {
                        flushOutput(out, fileOutput)
                        onFlush()
                        lastFlushNanos = now
                    }
                    continue
                }
                val batch = ArrayList<Entry>(64)
                if (first != null) batch += first
                if (first != null && batch.size < 64) {
                    val next = try { queue.poll(20, TimeUnit.MILLISECONDS) }
                    catch (_: InterruptedException) { null }
                    if (next != null) batch += next
                }
                queue.drainTo(batch, 64 - batch.size)
                val lost = dropped.getAndSet(0)
                if (lost > 0) batch.add(0, Entry("[trace writer dropped $lost queued lines]", true))
                if (batch.isEmpty()) continue
                inFlight = batch
                try {
                    beforeBatch()
                } catch (_: InterruptedException) {
                    // Closing interrupts the worker to wake queue.poll; an in-flight batch still must be written.
                }
                var flush = closing
                batch.forEach { entry ->
                    flush = flush || entry.flush
                    val line = entry.line ?: return@forEach
                    val bytes = line.toByteArray(StandardCharsets.UTF_8).size.toLong() +
                        System.lineSeparator().toByteArray(StandardCharsets.UTF_8).size.toLong()
                    if (out == null) {
                        currentBytes = file.length()
                        if (currentBytes + bytes > maxFileBytes) {
                            rotate()
                            currentBytes = file.length()
                        }
                        fileOutput = outputStreamFactory(file, true)
                        out = BufferedWriter(OutputStreamWriter(fileOutput, StandardCharsets.UTF_8))
                    } else if (currentBytes + bytes > maxFileBytes) {
                        flushOutput(out, fileOutput)
                        out.close()
                        out = null
                        fileOutput = null
                        rotate()
                        currentBytes = file.length()
                        fileOutput = outputStreamFactory(file, true)
                        out = BufferedWriter(OutputStreamWriter(fileOutput, StandardCharsets.UTF_8))
                    }
                    out.write(line)
                    out.newLine()
                    currentBytes += bytes
                }
                val now = nanoTime()
                if (flush || now - lastFlushNanos >= TimeUnit.MILLISECONDS.toNanos(flushIntervalMs)) {
                    flushOutput(out, fileOutput)
                    onFlush()
                    lastFlushNanos = now
                }
                inFlight.forEach { entry -> entry.completed?.let { it.flushed = true; it.latch.countDown() } }
                inFlight = emptyList()
            }
        } catch (failure: Exception) {
            // Logging must never take down the caller or the process, but a dead writer must stop accepting work.
            this.failed = failure
            closing = true
        } finally {
            inFlight.forEach { it.completed?.latch?.countDown() }
            val abandoned = ArrayList<Entry>()
            queue.drainTo(abandoned)
            abandoned.forEach { it.completed?.latch?.countDown() }
            runCatching { flushOutput(out, fileOutput) }
            runCatching { out?.close() }
        }
    }

    private fun flushOutput(out: BufferedWriter?, output: java.io.OutputStream?) {
        out?.flush()
        (output as? FileOutputStream)?.fd?.sync()
    }

    private fun rotate() {
        val previous = File(file.parentFile, "${file.name}.1")
        runCatching { previous.delete() }
        if (file.exists() && !file.renameTo(previous)) {
            // A failed rename must still keep the active file bounded.
            runCatching { file.writeBytes(byteArrayOf()) }
        } else if (previous.length() > maxFileBytes) {
            // Older app versions used a larger cap; keep only the newest bounded tail after the first rotation.
            runCatching {
                val size = previous.length()
                val tail = ByteArray(maxFileBytes.toInt())
                java.io.RandomAccessFile(previous, "r").use { input ->
                    input.seek(size - tail.size)
                    input.readFully(tail)
                }
                val firstLineEnd = tail.indexOf('\n'.code.toByte())
                val start = if (firstLineEnd >= 0) firstLineEnd + 1 else 0
                FileOutputStream(previous, false).use { it.write(tail, start, tail.size - start) }
            }
        }
    }

    private fun beginClose() {
        synchronized(this) {
            if (!closing) {
                closing = true
                thread.interrupt()
            }
        }
    }

    /** Requests shutdown and waits at most [timeoutMs]; false means the writer may still own the file. */
    fun closeWithin(timeoutMs: Long): Boolean {
        require(timeoutMs > 0L)
        beginClose()
        if (Thread.currentThread() === thread) return false
        return try {
            thread.join(timeoutMs)
            !thread.isAlive
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    override fun close() {
        beginClose()
        if (Thread.currentThread() === thread) return
        try { thread.join() } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
    }

    internal fun failure(): Throwable? = failed
}

fun ByteArray.toHex(sep: String): String = joinToString(sep) { "%02X".format(it.toInt() and 0xFF) }

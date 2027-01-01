package com.o2z.subidash.light.ui

import androidx.compose.runtime.mutableStateMapOf
import com.o2z.subidash.light.service.CsvLogger
import com.o2z.subidash.light.service.EventJournal
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Shared by the viewer and the scrolling list. All access is on the UI dispatcher. */
internal object LogExports {
    private val active = mutableStateMapOf<File, Unit>()

    fun busy(file: File) = file in active

    suspend fun run(file: File, action: suspend () -> Unit) {
        if (busy(file)) return
        active[file] = Unit
        try {
            action()
        } finally {
            active.remove(file)
        }
    }
}

/** Copy the exact byte range flushed at the start, even if recording continues. */
internal suspend fun copyLog(file: File, out: OutputStream) {
    val context = currentCoroutineContext()
    context.ensureActive()
    fun copy(input: java.io.InputStream, size: Long) {
        val buffer = ByteArray(64 * 1024)
        var remaining = size
        while (remaining > 0) {
            context.ensureActive()
            val n = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
            if (n < 0) throw IOException(CSV_CHANGED)
            out.write(buffer, 0, n)
            remaining -= n
        }
    }
    val journal = EventJournal.forFile(file)
    if (journal != null) journal.read(file) { input, size, _ -> copy(input, size) }
    else {
        val size = CsvLogger.exportSize(file)
        file.inputStream().use { copy(it, size) }
    }
    context.ensureActive()
}

/** The destination is private until close succeeds. Even a failed open needs a rollback. */
internal suspend fun writePendingLog(
    open: () -> OutputStream?, publish: () -> Unit, discard: () -> Unit,
    write: suspend (OutputStream) -> Unit,
) {
    try {
        currentCoroutineContext().ensureActive()
        (open() ?: throw IOException(CSV_CREATE_ERROR)).use { write(it) }
        currentCoroutineContext().ensureActive()
        publish()
    } catch (failure: Throwable) {
        runCatching { discard() }.exceptionOrNull()?.let { failure.addSuppressed(it) }
        throw failure
    }
}

internal const val CSV_CREATE_ERROR = "Не удалось создать файл CSV"

/** Android 9: keep an existing download intact until its replacement is complete. */
internal suspend fun writeLegacyLog(target: File, write: suspend (OutputStream) -> Unit) {
    val dir = requireNotNull(target.parentFile)
    dir.mkdirs()
    val temp = File.createTempFile(".log-", ".tmp", dir)
    writePendingLog(
        open = { temp.outputStream() },
        publish = {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        },
        discard = { temp.delete() },
        write = write,
    )
}

/** A second share must not replace a file another app is still reading. */
internal suspend fun <T> shareLogCopy(
    file: File, cacheDir: () -> File, prepare: (File) -> T, share: (T) -> Unit,
) {
    var copy: File? = null
    try {
        val prepared = withContext(Dispatchers.IO) {
            val dir = File(cacheDir(), "share/logs")
            dir.mkdirs()
            // Only our own cache entries, never other kinds of shared files.
            val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            dir.listFiles()?.forEach { if (it.isFile && it.lastModified() < cutoff) it.delete() }
            val temp = File.createTempFile("log-", ".csv", dir)
            copy = temp
            temp.outputStream().use { copyLog(file, it) }
            prepare(temp)
        }
        share(prepared)
    } catch (failure: Throwable) {
        // Also covers cancellation on the way back to the screen and a missing share activity.
        withContext(NonCancellable + Dispatchers.IO) { runCatching { copy?.delete() } }
        throw failure
    }
}

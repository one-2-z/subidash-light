package com.o2z.subidash.light.service

import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** One lock per journal. A trim holds it for at most one input block or the final rename. */
internal enum class EventJournal(val filename: String, val keep: Int) {
    BATTERY("battery.csv", 5000),
    KNOCK("knock.csv", 2000);

    private var revision = 0L
    // Appends invalidate a trim, but only a replacement invalidates existing byte offsets.
    private var generation = 0L
    private var readers = 0

    /** Pin one file and its complete prefix for the whole read, without locking out appends. */
    fun <T> read(file: File, action: (FileInputStream, Long, Long) -> T): T {
        val (version, size, input) = synchronized(this) {
            val snapshot = Triple(generation, Files.size(file.toPath()), file.inputStream())
            readers++
            snapshot
        }
        try {
            return input.use { action(it, size, version) }
        } finally {
            synchronized(this) { readers-- }
        }
    }

    fun delete(file: File) = change {
        file.delete().also { if (it) generation++ }
    }

    @Synchronized
    fun <T> change(action: () -> T): T {
        revision++
        return action()
    }

    /** A racing event wins. Retry once, then leave the full journal for the next hourly pass. */
    fun trim(file: File, open: (File) -> OutputStream = { it.outputStream() }): Boolean {
        val buffer = ByteArray(64 * 1024)
        repeat(2) {
            val (version, size) = synchronized(this) {
                val size = file.length()
                if (readers != 0 || !file.isFile || size <= 2L * keep) return false
                revision to size
            }
            // A writer may need to change the legacy header. Do not pin the old file between
            // blocks: some file systems forbid atomic replacement even with shared reads.
            fun read(offset: Long, n: Int): Boolean = synchronized(this) {
                if (revision != version) return@synchronized false
                RandomAccessFile(file, "r").use { input ->
                    input.seek(offset)
                    input.readFully(buffer, 0, n)
                }
                true
            }
            val n = minOf(size, buffer.size.toLong()).toInt()
            if (!read(0, n)) return@repeat
            var head = 0
            while (head < n && !newline(buffer[head])) head++
            if (head == 0 || head >= n) return false
            head++
            if (head < n && buffer[head - 1] == 13.toByte() && buffer[head] == 10.toByte()) head++
            val header = buffer.copyOf(head)
            val start = tailStart(head, size, buffer) { pos, count ->
                if (!read(pos, count)) return@repeat
            } ?: return false
            val temp = temporary(file)
            try {
                open(temp).use { out ->
                    out.write(header)
                    var pos = start
                    while (pos < size) {
                        val count = minOf(buffer.size.toLong(), size - pos).toInt()
                        if (!read(pos, count)) return@repeat
                        out.write(buffer, 0, count)
                        pos += count
                    }
                }
                synchronized(this) {
                    if (readers == 0 && revision == version && file.length() == size) {
                        replace(temp, file)
                        revision++
                        return true
                    }
                }
            } finally {
                temp.delete()
            }
        }
        return false
    }

    /** Records contain no embedded newlines. Only scan far enough to find one excess record. */
    private inline fun tailStart(
        head: Int, size: Long, buffer: ByteArray, read: (Long, Int) -> Unit,
    ): Long? {
        var end = size
        var inRow = false
        var count = 0
        var start = -1L
        while (end > head) {
            val offset = maxOf(head.toLong(), end - buffer.size)
            val n = (end - offset).toInt()
            read(offset, n)
            for (i in n - 1 downTo 0) {
                val b = buffer[i]
                if (newline(b)) {
                    if (inRow && ++count == keep) start = offset + i + 1
                    inRow = false
                } else if (b != 32.toByte() && b != 9.toByte()) {
                    if (start >= 0) return start
                    inRow = true
                }
            }
            end = offset
        }
        return null
    }

    companion object {
        fun forFile(file: File) = entries.firstOrNull { it.filename == file.name }

        private fun newline(b: Byte) = b == 10.toByte() || b == 13.toByte()
        private fun temporary(file: File) = File.createTempFile(".journal-", ".tmp", file.parentFile)

        private fun replace(temp: File, file: File) {
            Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            forFile(file)?.let { it.generation++ }
        }

        /** Called under change, including when upgrading legacy headers. */
        fun rewrite(file: File, write: (File) -> Unit) {
            val temp = temporary(file)
            try {
                write(temp)
                replace(temp, file)
            } finally {
                temp.delete()
            }
        }

        /** Separate an unterminated old row and roll back a short write when possible. */
        fun appendRow(file: File, header: String, row: String) {
            RandomAccessFile(file, "rw").use { out ->
                val size = out.length()
                val prefix = if (size == 0L) "$header\n" else {
                    out.seek(size - 1)
                    if (newline(out.readByte())) "" else "\n"
                }
                try {
                    out.write("$prefix$row\n".toByteArray())
                } catch (failure: Exception) {
                    runCatching { out.setLength(size) }
                    throw failure
                }
            }
        }
    }
}

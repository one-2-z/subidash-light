package com.o2z.subidash.light

import com.o2z.subidash.light.data.Failure
import com.o2z.subidash.light.ui.LogExports
import com.o2z.subidash.light.ui.copyLog
import com.o2z.subidash.light.ui.readImportedCsv
import com.o2z.subidash.light.ui.shareLogCopy
import com.o2z.subidash.light.ui.writeLegacyLog
import com.o2z.subidash.light.ui.writePendingLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

class LogExportTest {
    @get:Rule val folder = TemporaryFolder()
    private fun source() = folder.newFile("trip.csv").apply {
        writeText("\uFEFF# тест\r\nTime,rpm\r\n" + "1000,3000\r\n".repeat(20000))
    }

    @Test fun largeDownloadMatchesEveryByteAndPreservesSource() = runBlocking {
        val file = folder.newFile("large.csv")
        val header = ("Time," + (1..50).joinToString(",") { "channel$it" } + "\r\n").toByteArray()
        val row = ("100000" + ",12345".repeat(50) + "\r\n").toByteArray()
        val block = ByteArray(row.size * 1000) { row[it % row.size] }
        file.outputStream().buffered().use { out ->
            out.write(header)
            repeat(200) { out.write(block) }
        }
        val target = File(folder.newFolder(), file.name)
        writeLegacyLog(target) { copyLog(file, it) }
        for (csv in listOf(file, target)) {
            csv.inputStream().buffered().use { input ->
                assertArrayEquals(header, input.readNBytes(header.size))
                repeat(200) { assertArrayEquals(block, input.readNBytes(block.size)) }
                assertEquals(-1, input.read())
            }
        }
    }

    @Test fun appendDuringCopyDoesNotChangeTheSnapshot() = runBlocking {
        val file = source()
        val before = file.readBytes()
        val out = object : ByteArrayOutputStream() {
            override fun write(b: ByteArray, off: Int, len: Int) {
                if (size() == 0) file.appendText("2000,4000\n")
                super.write(b, off, len)
            }
        }
        copyLog(file, out)
        assertArrayEquals(before, out.toByteArray())
        assertArrayEquals(before + "2000,4000\n".toByteArray(), file.readBytes())
    }

    @Test fun truncationCannotPublishAPartialDownload() = runBlocking {
        val file = source()
        var discarded = false
        val out = object : ByteArrayOutputStream() {
            override fun write(b: ByteArray, off: Int, len: Int) {
                super.write(b, off, len)
                RandomAccessFile(file, "rw").use { it.setLength(0) }
            }
        }
        val error = runCatching {
            writePendingLog({ out }, { fail("published") }, { discarded = true }) { copyLog(file, it) }
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(discarded)
    }

    @Test fun downloadIsPublishedOnlyAfterClose() = runBlocking {
        val events = mutableListOf<String>()
        val out = object : ByteArrayOutputStream() {
            override fun close() { events += "close" }
        }
        writePendingLog({ out }, { events += "publish" }, { events += "discard" }) {
            it.write(1)
            events += "write"
        }
        assertEquals(listOf("write", "close", "publish"), events)
        assertEquals(1, out.size())
    }

    @Test fun failuresAtEachStageDiscardExactlyOnce() = runBlocking {
        for (stage in listOf("denied", "null", "write", "close", "publish")) {
            var discards = 0
            var publishAttempts = 0
            val error = runCatching {
                writePendingLog(
                    open = {
                        when (stage) {
                            "denied" -> throw SecurityException()
                            "null" -> null
                            else -> object : ByteArrayOutputStream() {
                                override fun close() { if (stage == "close") throw IOException("close") }
                            }
                        }
                    },
                    publish = { publishAttempts++; throw IOException("publish") },
                    discard = { discards++ },
                ) {
                    it.write(5)
                    if (stage == "write") throw IOException("ENOSPC")
                }
            }.exceptionOrNull()
            assertNotNull(stage, error)
            assertEquals(stage, 1, discards)
            assertEquals(stage, if (stage == "publish") 1 else 0, publishAttempts)
            if (stage == "write") assertEquals(Failure.Kind.NO_SPACE, Failure.kind(error!!))
            if (stage == "denied") assertEquals(Failure.Kind.NO_PERMISSION, Failure.kind(error!!))
        }
    }

    @Test fun cancellationDuringCopyStopsAfterOneBlockAndRollsBack() = runBlocking {
        val file = source()
        val before = file.readBytes()
        var discarded = false
        var written = 0
        val task = launch {
            val owner = currentCoroutineContext().job
            val stream = object : ByteArrayOutputStream() {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    written += len
                    owner.cancel()
                }
            }
            writePendingLog({ stream }, { fail("published") }, { discarded = true }) { copyLog(file, it) }
        }
        task.join()
        assertTrue(task.isCancelled)
        assertTrue(written in 1 until before.size)
        assertTrue(discarded)
        assertArrayEquals(before, file.readBytes())
    }

    @Test fun importCancellationClosesProviderAndDeletesUnfinishedFileAfterOneBlock() = runBlocking {
        val bytes = ByteArray(4 * 1024 * 1024)
        var consumed = 0
        var closed = false
        val task = launch {
            val job = currentCoroutineContext().job
            val provider = object : ByteArrayInputStream(bytes) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val n = super.read(b, off, len)
                    if (n > 0) consumed += n
                    job.cancel()
                    return n
                }
                override fun close() { closed = true }
            }
            readImportedCsv(folder.root, { provider }) { fail("indexed a cancelled import") }
        }
        task.join()
        assertTrue(task.isCancelled)
        assertTrue(closed)
        assertEquals(64 * 1024, consumed)
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test fun successfulImportKeepsTheUnterminatedLastRowOnlyUntilReadCompletes() = runBlocking {
        val data = "Time,rpm,epoch_ms\n0,800,1700000000000\n100,3456,1700000000100"
        val loaded = readImportedCsv(folder.root, { data.byteInputStream() }) { com.o2z.subidash.light.ui.readLog(it) }
        assertArrayEquals(floatArrayOf(800f, 3456f), loaded.engineRpm, 0f)
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test fun closingViewerRemovesOnlyItsOwnCopyOfSameNamedImports() = runBlocking {
        val ready = CompletableDeferred<File>()
        val viewer = launch {
            readImportedCsv<Unit>(folder.root, { "first".byteInputStream() }, "trip.csv") {
                ready.complete(it)
                awaitCancellation()
            }
        }
        val first = ready.await()
        assertEquals("trip.csv", first.name)
        readImportedCsv(folder.root, { "second".byteInputStream() }, "trip.csv") { second ->
            assertEquals("first", first.readText())
            viewer.cancelAndJoin()
            assertFalse(first.exists())
            assertEquals("second", second.readText())
        }
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test fun android9FailureOrCancellationKeepsOldCopyAndRemovesTemporaryFile() = runBlocking {
        val dir = folder.newFolder()
        val target = File(dir, "trip.csv").apply { writeText("original") }
        for (failure in listOf(IOException("ENOSPC"), CancellationException())) {
            val error = runCatching {
                writeLegacyLog(target) {
                    it.write(7)
                    throw failure
                }
            }.exceptionOrNull()
            assertSame(failure, error)
            assertEquals("original", target.readText())
            assertEquals(listOf(target), dir.listFiles()!!.toList())
        }
        val file = source()
        writeLegacyLog(target) { copyLog(file, it) }
        assertArrayEquals(file.readBytes(), target.readBytes())
        assertEquals(listOf(target), dir.listFiles()!!.toList())
    }

    @Test fun overlappingActionsForOneFileAreIgnoredAndCancellationReleasesIt() = runBlocking {
        val file = source()
        val entered = CompletableDeferred<Unit>()
        val first = launch {
            LogExports.run(file) {
                entered.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            }
        }
        entered.await()
        assertTrue(LogExports.busy(file))
        LogExports.run(File(file.path)) { fail("duplicate") }
        var actions = 0
        LogExports.run(folder.newFile()) { actions++ }
        first.cancelAndJoin()
        assertFalse(LogExports.busy(file))
        LogExports.run(file) { actions++ }
        assertEquals(2, actions)
    }

    @Test fun sharePreparesInBackgroundAndKeepsEarlierCopyReadable() = runBlocking {
        val file = source()
        val before = file.readBytes()
        val caller = Thread.currentThread()
        val shared = mutableListOf<File>()
        repeat(2) {
            shareLogCopy(file, { folder.root }, { copy ->
                assertNotSame(caller, Thread.currentThread())
                copy
            }) { prepared ->
                assertSame(caller, Thread.currentThread())
                shared += prepared
            }
            if (it == 0) file.appendText("2000,4000\n")
        }
        assertNotEquals(shared[0], shared[1])
        assertArrayEquals(before, shared[0].readBytes())
        assertArrayEquals(file.readBytes(), shared[1].readBytes())
    }

    @Test fun nextShareExpiresOnlyOldLogCopies() = runBlocking {
        val file = source()
        val dir = folder.newFolder("share", "logs")
        val stale = File(dir, "log-123.csv").apply { writeText("old") }
        val other = File(dir.parentFile, "other.csv").apply { writeText("other") }
        val previous = File(dir, "log-456.csv").apply { writeText("recent") }
        val past = System.currentTimeMillis() - 2 * 86400000L
        assertTrue(stale.setLastModified(past))
        assertTrue(other.setLastModified(past))
        shareLogCopy(file, { folder.root }, { it }) { assertTrue(it.isFile) }
        assertFalse(stale.exists())
        assertEquals("other", other.readText())
        assertEquals("recent", previous.readText())
    }

    @Test fun failedOrCancelledShareLeavesNoNewCopy() = runBlocking {
        val file = source()
        val dir = File(folder.root, "share/logs")
        for (failure in listOf(IOException("prepare"), SecurityException(), CancellationException())) {
            val error = runCatching {
                shareLogCopy(file, { folder.root }, {
                    if (failure is IOException) throw failure
                    it
                }) { throw failure }
            }.exceptionOrNull()
            assertTrue(error?.javaClass == failure.javaClass)
            assertTrue(dir.listFiles()!!.isEmpty())
            assertTrue(file.isFile)
        }
    }
}

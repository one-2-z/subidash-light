package com.o2z.subidash.light

import com.o2z.subidash.light.ssm.BoundedTraceWriter
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SsmTraceWriterTest {
    private fun tempDir(prefix: String): File = Files.createTempDirectory(prefix).toFile()

    @Test fun closeDrainsQueuedLinesAndRotatesWithinTheDiskBudget() {
        val dir = tempDir("ssm-trace-")
        val file = File(dir, "trace.txt")
        try {
            val writer = BoundedTraceWriter(file, queueCapacity = 512, maxFileBytes = 10_000)
            repeat(240) { writer.offer("line-$it " + "x".repeat(90)) }
            writer.close()

            val rotated = File(dir, "trace.txt.1")
            assertTrue("close lost the last queued line", listOf(file, rotated).any { it.readText().contains("line-239 ") })
            assertTrue("active file exceeded its limit", file.length() <= 10_000)
            assertTrue("rotated file exceeded its limit", rotated.length() <= 10_000)
            assertTrue("rotation did not retain the previous file", rotated.isFile)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun boundedQueueKeepsTheNewestLineWhenProducersOutrunTheWriter() {
        val dir = tempDir("ssm-trace-overflow-")
        val file = File(dir, "trace.txt")
        try {
            val writing = CountDownLatch(1)
            val release = CountDownLatch(1)
            val writer = BoundedTraceWriter(file, queueCapacity = 1, beforeBatch = {
                writing.countDown()
                release.await()
            })
            writer.offer("in-flight")
            assertTrue("writer did not start", writing.await(5, TimeUnit.SECONDS))
            repeat(20_000) { writer.offer("queued-$it") }
            writer.offer("final-line", flush = true)
            release.countDown()
            writer.close()

            val text = file.readText()
            assertTrue("the final line was lost during close", text.contains("final-line"))
            assertTrue("queue overflow was not reported", text.contains("dropped"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun waitingForKeepFlushDoesNotHoldTheProducerMonitor() {
        val dir = tempDir("ssm-trace-contention-")
        val file = File(dir, "trace.txt")
        val writing = CountDownLatch(1)
        val release = CountDownLatch(1)
        val keepDone = CountDownLatch(1)
        val secondDone = CountDownLatch(1)
        val writer = BoundedTraceWriter(file, beforeBatch = {
            writing.countDown()
            release.await()
        })
        try {
            val keepThread = Thread {
                writer.offer("keep-line", flush = true)
                keepDone.countDown()
            }
            keepThread.start()
            assertTrue("keep flush did not reach the writer", writing.await(5, TimeUnit.SECONDS))

            val producerThread = Thread {
                writer.offer("next-line")
                secondDone.countDown()
            }
            producerThread.start()
            assertTrue("a second producer was blocked by the keep flush", secondDone.await(500, TimeUnit.MILLISECONDS))

            release.countDown()
            assertTrue("keep flush did not complete", keepDone.await(5, TimeUnit.SECONDS))
            writer.close()
            val text = file.readText()
            assertTrue(text.contains("keep-line"))
            assertTrue(text.contains("next-line"))
        } finally {
            release.countDown()
            writer.close()
            dir.deleteRecursively()
        }
    }

    @Test fun keepEntriesEvictOrdinaryPollingBeforeTheyAreDropped() {
        val dir = tempDir("ssm-trace-priority-")
        val file = File(dir, "trace.txt")
        val writing = CountDownLatch(1)
        val release = CountDownLatch(1)
        val writer = BoundedTraceWriter(file, queueCapacity = 1, beforeBatch = {
            writing.countDown()
            release.await()
        })
        try {
            val firstKeep = Thread { writer.offer("keep-in-flight", flush = true) }
            firstKeep.start()
            assertTrue("first keep line did not reach the writer", writing.await(5, TimeUnit.SECONDS))
            writer.offer("ordinary-waiting")
            // The writer is held inside beforeBatch, so this keep entry must evict the ordinary queued line.
            writer.offer("keep-next", flush = true)
            release.countDown()
            firstKeep.join(5_000)
            writer.close()

            val text = file.readText()
            assertTrue(text.contains("keep-in-flight"))
            assertTrue(text.contains("keep-next"))
            assertTrue(text.contains("dropped"))
            assertTrue(!text.contains("ordinary-waiting"))
        } finally {
            release.countDown()
            writer.close()
            dir.deleteRecursively()
        }
    }

    @Test fun flushRunsOnADeadlineEvenWhenTheQueueNeverGoesIdle() {
        val dir = tempDir("ssm-trace-cadence-")
        val file = File(dir, "trace.txt")
        val clock = AtomicLong(0L)
        val flushed = CountDownLatch(1)
        val writer = BoundedTraceWriter(
            file,
            queueCapacity = 512,
            flushIntervalMs = 1_000L,
            nanoTime = { clock.get() },
            beforeBatch = { clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(400)) },
            onFlush = { flushed.countDown() },
        )
        try {
            repeat(220) { writer.offer("continuous-$it") }
            assertTrue("writer did not flush under sustained queued traffic", flushed.await(5, TimeUnit.SECONDS))
        } finally {
            writer.close()
            dir.deleteRecursively()
        }
    }

    @Test fun idleWriterFlushesBufferedDataAfterTheDeadline() {
        val dir = tempDir("ssm-trace-idle-flush-")
        val file = File(dir, "trace.txt")
        val clock = AtomicLong(0L)
        val batchWritten = CountDownLatch(1)
        val flushed = CountDownLatch(1)
        val writer = BoundedTraceWriter(
            file,
            flushIntervalMs = 1_000L,
            nanoTime = { clock.get() },
            beforeBatch = { batchWritten.countDown() },
            onFlush = { flushed.countDown() },
        )
        try {
            writer.offer("idle-buffered-line")
            assertTrue(batchWritten.await(5, TimeUnit.SECONDS))
            clock.set(TimeUnit.MILLISECONDS.toNanos(1_100))
            assertTrue("idle writer did not flush at the deadline", flushed.await(5, TimeUnit.SECONDS))
            assertTrue(file.readText().contains("idle-buffered-line"))
        } finally {
            writer.close()
            dir.deleteRecursively()
        }
    }

    @Test fun flushBarrierAcknowledgesOnlyAfterTheWriterFlushes() {
        val dir = tempDir("ssm-trace-barrier-")
        val file = File(dir, "trace.txt")
        val writing = CountDownLatch(1)
        val release = CountDownLatch(1)
        val writer = BoundedTraceWriter(file, beforeBatch = {
            writing.countDown()
            release.await()
        })
        var result = false
        val barrier = Thread { result = writer.flushAndWait(5_000) }
        try {
            writer.offer("crash-line")
            barrier.start()
            assertTrue(writing.await(5, TimeUnit.SECONDS))
            assertFalse("barrier returned before the writer was released", result)
            release.countDown()
            barrier.join(5_000)
            assertTrue("flush barrier did not acknowledge durable hand-off", result)
            assertTrue(file.readText().contains("crash-line"))
        } finally {
            release.countDown()
            writer.close()
            dir.deleteRecursively()
        }
    }

    @Test fun writerFailureIsReportedAndStopsAcceptingFlushRequests() {
        val dir = tempDir("ssm-trace-failure-")
        val file = File(dir, "trace.txt")
        val writer = BoundedTraceWriter(file, outputStreamFactory = { _, _ -> throw IOException("disk unavailable") })
        try {
            writer.offer("trigger disk write")
            assertFalse("failed writer must not acknowledge a flush", writer.flushAndWait(5_000))
            assertTrue("writer failure was not retained", writer.failure() is IOException)
            assertFalse("dead writer accepted another flush", writer.flushAndWait(50))
        } finally {
            writer.close()
            dir.deleteRecursively()
        }
    }

    @Test fun eachFileStaysWithinTheLimitEvenForAnOversizedInputLine() {
        val dir = tempDir("ssm-trace-hard-cap-")
        val file = File(dir, "trace.txt")
        try {
            val writer = BoundedTraceWriter(file, queueCapacity = 64, maxFileBytes = 128)
            repeat(20) { writer.offer("oversized-$it " + "x".repeat(300)) }
            writer.close()
            val rotated = File(dir, "trace.txt.1")
            assertTrue(file.length() <= 128)
            assertTrue(rotated.length() <= 128)
        } finally {
            dir.deleteRecursively()
        }
    }
}

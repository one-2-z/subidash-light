package com.o2z.subidash.light.service

import android.content.Context
import com.o2z.subidash.light.data.Repo
import java.io.File

/**
 * Keeps storage bounded:
 *  - detailed per-run CSV logs (a folder per car, see [LogDirs]): kept for [Settings.logRetentionHours] (default 24 h), all together capped at 200 MB
 *  - battery.csv: last 5000 lines, knock.csv: last 2000 lines
 *  - 10 s consumption buckets: compacted to 10 min after 2 days, dropped after 35 days
 *  - 1 min voltage history: dropped after 35 days
 * Trips, refills and battery events are tiny and kept forever.
 */
object Housekeeping {
    private const val MAX_LOG_BYTES = 200L * 1024 * 1024
    private const val DAY = 86_400_000L
    /** Long-lived journals, trimmed by lines instead of deleted by age. */
    private val journals = setOf("battery.csv", "knock.csv")

    fun run(ctx: Context, currentLog: String?, episodeLog: String? = null) {
        val now = System.currentTimeMillis()
        runCatching { cleanLogs(ctx, now, setOfNotNull(currentLog, episodeLog)) }
        runCatching { trimCsv(ctx, "battery.csv", 5000) }
        runCatching { trimCsv(ctx, "knock.csv", 2000) }
        runCatching { Repo.db.compact(now - 2 * DAY, now - 35 * DAY) }
        runCatching { com.o2z.subidash.light.data.Backup.autoBackupIfDue(ctx) }
    }

    private fun cleanLogs(ctx: Context, now: Long, openLogs: Set<String>) {
        val dir = LogDirs.root(ctx)
        val keepMs = Repo.settings.logRetentionHours * 3600_000L
        // the files of every car's folder and the old flat ones; a drive's file is named by its start, so the name is unique
        val files = LogDirs.csvFiles(dir).filter { f -> f.name !in journals && f.name !in openLogs }
            .sortedBy { it.lastModified() }
        if (files.isEmpty()) { LogDirs.dropEmptyFolders(dir); return }
        val remaining = files.filter { f ->
            val old = now - f.lastModified() > keepMs
            if (old) f.delete()
            !old
        }.toMutableList()
        var total = remaining.sumOf { it.length() }
        while (total > MAX_LOG_BYTES && remaining.isNotEmpty()) {
            val f = remaining.removeAt(0)
            total -= f.length()
            f.delete()
        }
        LogDirs.dropEmptyFolders(dir)
    }

    private fun trimCsv(ctx: Context, name: String, keep: Int) {
        val f = File(File(ctx.getExternalFilesDir(null), "logs"), name)
        if (!f.exists() || f.length() < keep * 80L) return
        val lines = f.readLines()
        if (lines.size <= keep) return
        f.writeText((listOf(lines.first()) + lines.takeLast(keep)).joinToString("\n") + "\n")
    }
}

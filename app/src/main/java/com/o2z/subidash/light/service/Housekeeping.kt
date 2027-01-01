package com.o2z.subidash.light.service

import android.content.Context
import com.o2z.subidash.light.data.Repo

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

    fun run(ctx: Context, currentLog: String?, episodeLog: String? = null) {
        val now = System.currentTimeMillis()
        runCatching { cleanLogs(ctx, now, setOfNotNull(currentLog, episodeLog)) }
        for (journal in EventJournal.entries) {
            runCatching { journal.trim(LogDirs.root(ctx).resolve(journal.filename)) }
        }
        runCatching { Repo.db.compact(now - 2 * DAY, now - 35 * DAY) }
        runCatching { com.o2z.subidash.light.data.Backup.autoBackupIfDue(ctx) }
    }

    private fun cleanLogs(ctx: Context, now: Long, openLogs: Set<String>) {
        val dir = LogDirs.root(ctx)
        val keepMs = Repo.settings.logRetentionHours * 3600_000L
        // the files of every car's folder and the old flat ones; a drive's file is named by its start, so the name is unique
        val files = LogDirs.csvFiles(dir).filter { f -> EventJournal.forFile(f) == null && f.name !in openLogs }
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
}

package com.o2z.subidash.light.ui

import android.os.SystemClock
import com.o2z.subidash.light.ssm.SsmTrace

/**
 * What the app keeps only to be quicker next time, given back when memory is short or the app leaves the screen. Each of
 * these is read or made again at its next use: the Yandex covers, the logos, the gauge pictures, the engine's frames, the
 * boards' top views, the trouble-code tables. Not here, because the app needs them back at once: the readings' history
 * (Repo.history, Repo.tcuHistory) and the exchange log. The older steps stay where they were (MainActivity.giveMemoryBack:
 * the boards' frames and the launcher's icons).
 */
object CacheCleaner {
    private var lastMs = 0L

    /** Clears them all and writes to the exchange log which and how many bytes; returns the sum. A call right after another does nothing. */
    @Synchronized
    fun clearCaches(reason: String): Long {
        val now = SystemClock.elapsedRealtime()
        if (lastMs != 0L && now - lastMs < 2000) return 0L
        lastMs = now
        val freed = LinkedHashMap<String, Long>()
        fun step(name: String, f: () -> Long) { freed[name] = runCatching(f).getOrDefault(0L) }
        step("covers") { com.o2z.subidash.light.service.yandex.YaLibrary.trimCovers() }
        step("brand logos") { com.o2z.subidash.light.data.BrandLogos.trimCache() }
        step("header logos") { trimLogoBitmaps() }
        step("gauge pictures") { com.o2z.subidash.light.data.GaugeImages.trimCache() }
        step("engine frames") { trimEngineFrames() }
        step("board tops") { BoardTop.trimCache() }
        step("code tables") { DtcRepo.trimCache() }
        val total = freed.values.sum()
        SsmTrace.log("caches cleared ($reason): " + freed.entries.joinToString(", ") { "${it.key} ${kb(it.value)}" } + "; total ${kb(total)}", keep = true)
        return total
    }

    private fun kb(bytes: Long) = if (bytes >= 1024 * 1024) "%.1f MB".format(bytes / 1048576.0) else "%d KB".format(bytes / 1024)
}

package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.KnockCell
import com.o2z.subidash.light.data.KnockMap
import java.io.File
import kotlin.math.abs
import org.json.JSONObject

/** Only replace a whole old cell. The journal can be trimmed, contains filtered pulls too and has no shift flag. */
internal object KnockMigration {
    private data class Pull(val time: Long, val index: Int, val deg: Float)

    /** null leaves preferences alone. The version and both sets of counters are saved together. */
    fun upgrade(raw: String, journal: File): String? {
        if (raw.isBlank()) return null
        val old = runCatching {
            val obj = JSONObject(raw)
            if (obj.optInt("version", 1) >= KnockMap.VERSION) return null
            KnockMap.decode(obj)
        }.getOrNull() ?: return null
        if (old.legacy.isEmpty()) return old.toJson()
        val candidates = runCatching { read(journal, old.sinceMs) }.getOrNull() ?: return old.toJson()
        val cells = old.cells.toMutableMap()
        val legacy = old.legacy.toMutableMap()
        for ((col, original) in old.legacy) {
            val pulls = candidates[col] ?: continue
            if (pulls.size != original.count + original.shift || pulls.distinctBy { it.time }.size != pulls.size) continue
            val groups = pulls.groupBy { it.index }
            if (groups.keys.any { it in cells }) continue
            val peak = pulls.minBy { it.deg }
            // knock.csv rounds to 0.01°. Retain the actual stored minimum, including its extra precision.
            if (original.count > 0 && abs(peak.deg - original.worstDeg) > 0.00501f) continue
            if (groups.size == 1) {
                cells[peak.index] = original
            } else {
                if (original.count > 0 && (original.shift > 0 || pulls.any { it.index != peak.index && it.deg == peak.deg && it.deg != original.worstDeg })) continue
                for ((index, group) in groups) {
                    cells[index] = when {
                        original.count == 0 -> KnockCell(shift = group.size)
                        index == peak.index -> KnockCell(group.size, worstDeg = original.worstDeg)
                        else -> KnockCell(group.size, worstDeg = group.minOf { it.deg })
                    }
                }
            }
            legacy.remove(col)
        }
        return old.copy(cells = cells, legacy = legacy).toJson()
    }

    private fun read(journal: File, sinceMs: Long): Map<Int, List<Pull>> {
        return journal.bufferedReader().use { reader ->
            require(reader.readLine()?.startsWith("time,duration_s,max_pull_deg,rpm,load_g_rev,") == true)
            reader.lineSequence().mapNotNull { line ->
                val fields = line.split(',', limit = 6)
                val rpm = fields.getOrNull(3)?.toIntOrNull() ?: return@mapNotNull null
                val load = fields.getOrNull(4)?.toFloatOrNull() ?: return@mapNotNull null
                if (load < 2.4f) return@mapNotNull null
                val index = KnockMap.indexOf(rpm, load) ?: return@mapNotNull null
                val time = com.o2z.subidash.light.data.CsvRead.dateMs(fields[0]) ?: return@mapNotNull null
                if (time < sinceMs) return@mapNotNull null
                val deg = fields[2].toFloatOrNull()?.takeIf { it.isFinite() && it < 0f } ?: return@mapNotNull null
                Pull(time, index, deg)
            }.groupBy { it.index % KnockMap.COLS }
        }
    }
}

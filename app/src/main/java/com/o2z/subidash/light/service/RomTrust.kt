package com.o2z.subidash.light.service

import com.o2z.subidash.light.data.RrValueAge
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TelemetryProvenance
import com.o2z.subidash.light.ssm.TelemetrySource

/**
 * Checks a small, known set of exact-ROM RomRaider RAM values against the corresponding standard SSM signal.
 * This is deliberately advisory and per-definition: no timeout, sibling fallback, user XML, or one bad byte can
 * condemn a ROM catalogue. A conflict is accepted only after a sustained mismatch and an independently agreeing
 * peer in the same measurement family.
 */
internal class RomTrust {
    private enum class What(val unit: String, val tolerance: Float, val movement: Float) {
        MAP("kpa", 20f, 5f), REL("kpa", 20f, 5f), SEA("kpa", 20f, 5f),
        CORRECTION("%", 15f, 1.5f), LEARNING("%", 15f, 1.5f),
    }

    private data class Candidate(val param: RrParam, val what: What)
    private class Record {
        var run = 0
        var sinceMs = 0L
        var low = Float.MAX_VALUE
        var high = -Float.MAX_VALUE
        var off = 0
        var agreed = 0
        var agreedLow = Float.MAX_VALUE
        var agreedHigh = -Float.MAX_VALUE
        var lastValue = 0f
        var lastStandard = 0f
    }

    private var scope = ""
    private val records = HashMap<String, Record>()
    private var conflicts = emptySet<String>()
    private val told = HashSet<String>()

    val untrustedIds: Set<String> get() = conflicts

    fun clear() {
        reset("")
    }

    /**
     * [provenance] is keyed by "ECU:<id>" and comes from Watch's exact row occurrence. The candidate list must be
     * the currently polled engine-unit list; TCU rows are intentionally outside this check.
     */
    fun observe(
        romId: String,
        params: List<RrParam>,
        provenance: Map<String, TelemetryProvenance>,
        values: Map<String, Double>,
        e: EcuSnapshot,
        nowMs: Long,
        ssmId: String = "",
    ): Set<String> {
        val duplicateIds = params.filter { it.target != 2 }.groupingBy { it.id }.eachCount()
            .filterValues { it > 1 }.keys
        val candidates = params.mapNotNull { p ->
            val what = WHAT_BY_ID[p.id] ?: return@mapNotNull null
            val source = provenance["ECU:${p.id}"]?.source ?: TelemetrySource.UNKNOWN
            if (p.target == 2 || p.kind != RrParam.Kind.EXT || source != TelemetrySource.ROMRAIDER_V370) return@mapNotNull null
            if (!p.units.lowercase().contains(what.unit)) return@mapNotNull null
            Candidate(p, what)
        }
        // An ID shared with the TCU is ambiguous in the legacy rrValues map; never judge or suppress it.
        val tcuIds = params.filter { it.target == 2 }.map { it.id }.toSet()
        val safe = candidates.filter { it.param.id !in tcuIds && it.param.id !in duplicateIds }
        val nextScope = buildString {
            append(romId.uppercase()).append('|').append(ssmId.uppercase()).append('|')
            safe.sortedBy { it.param.id }.forEach { c ->
                val p = c.param
                val source = provenance["ECU:${p.id}"]
                append(p.id).append(':').append(p.addresses.joinToString(",")).append(':')
                    .append(p.units).append(':').append(source?.sourceSha256.orEmpty()).append(';')
            }
        }
        if (nextScope != scope) reset(nextScope)

        val live = (e.rpm ?: 0) >= RUNNING_RPM && e.ageMs(EcuParams.RPM_H, EcuParams.RPM_L) <= STANDARD_AGE_MS
        if (!live) {
            // Do not let an old mismatch streak bridge idle, key-off, or a gap in standard samples.
            records.values.forEach { it.run = 0; it.sinceMs = 0L }
            return conflicts
        }

        val references = safe.mapNotNull { candidate ->
            val id = candidate.param.id
            if (RrValueAge.ageMs(id, nowMs) !in 0L..EXTENDED_AGE_MS) {
                records[id]?.let { it.run = 0; it.sinceMs = 0L }
                return@mapNotNull null
            }
            val actual = values[id]?.toFloat()?.takeIf { !it.isNaN() && !it.isInfinite() } ?: run {
                records[id]?.let { it.run = 0; it.sinceMs = 0L }
                return@mapNotNull null
            }
            val standard = standard(candidate.what, e) ?: run {
                records[id]?.let { it.run = 0; it.sinceMs = 0L }
                return@mapNotNull null
            }
            // The reference must have been read in the same short window as the extended value.
            if (standardAge(candidate.what, e) > STANDARD_AGE_MS) {
                records[id]?.let { it.run = 0; it.sinceMs = 0L }
                return@mapNotNull null
            }
            Triple(candidate, actual, standard)
        }

        for ((candidate, actual, standard) in references) {
            val r = records.getOrPut(candidate.param.id) { Record() }
            r.lastValue = actual
            r.lastStandard = standard
            if (kotlin.math.abs(actual - standard) <= candidate.what.tolerance) {
                r.run = 0
                r.sinceMs = 0L
                r.agreed++
                r.agreedLow = minOf(r.agreedLow, standard)
                r.agreedHigh = maxOf(r.agreedHigh, standard)
            } else {
                if (r.run == 0) {
                    r.sinceMs = nowMs
                    r.low = standard
                    r.high = standard
                }
                r.run++
                r.off++
                r.low = minOf(r.low, standard)
                r.high = maxOf(r.high, standard)
            }
        }

        val confirmed = references.mapNotNull { (candidate, _, _) ->
            val r = records[candidate.param.id] ?: return@mapNotNull null
            candidate.takeIf {
                r.run >= RUN && nowMs - r.sinceMs >= RUN_MS && r.high - r.low >= candidate.what.movement
            }
        }
        for (candidate in confirmed) {
            val id = candidate.param.id
            val corroboratedByPeer = references.any { (peer, _, _) ->
                if (peer.param.id == id || peer.what != candidate.what) return@any false
                val peerRecord = records[peer.param.id] ?: return@any false
                peerRecord.run == 0 && peerRecord.agreed >= RUN &&
                    peerRecord.agreed >= peerRecord.off * AGREEMENT_RATIO &&
                    peerRecord.agreedHigh - peerRecord.agreedLow >= candidate.what.movement
            }
            if (!corroboratedByPeer || id in conflicts) continue
            conflicts = conflicts + id
            if (told.add(id)) {
                val r = records.getValue(id)
                val unit = candidate.param.units
                com.o2z.subidash.light.ssm.SsmTrace.log(
                    "RomTrust: ROM ${romId.uppercase()} $id conflicts with standard ${candidate.what} " +
                        "(${"%.1f".format(java.util.Locale.US, r.lastValue)} $unit vs " +
                        "${"%.1f".format(java.util.Locale.US, r.lastStandard)} ${candidate.what.unit}); " +
                        "${r.run} consecutive paired reads over ${nowMs - r.sinceMs} ms, corroborated by a matching peer; " +
                        "not used for live metrics/guard"
                )
            }
        }
        return conflicts
    }

    private fun reset(nextScope: String) {
        scope = nextScope
        records.clear()
        conflicts = emptySet()
        told.clear()
    }

    private fun standard(what: What, e: EcuSnapshot): Float? {
        val map = e.mapKpa?.takeIf { it in 15f..249f }
        return when (what) {
            What.MAP -> map
            What.REL -> map?.let { m -> e.atmKpa?.takeIf { it in EngineGuard.ATM_OK }?.let { m - it } }
            What.SEA -> map?.minus(101.325f)
            What.CORRECTION -> e.afCorrPct?.takeIf { it in -40f..40f }
            What.LEARNING -> e.afLearnPct?.takeIf { it in -40f..40f }
        }
    }

    private fun standardAge(what: What, e: EcuSnapshot): Int = when (what) {
        What.MAP, What.REL, What.SEA -> maxOf(e.ageMs(EcuParams.MAP), if (what == What.REL) e.ageMs(EcuParams.ATM) else 0)
        What.CORRECTION -> e.ageMs(EcuParams.AF_CORR)
        What.LEARNING -> e.ageMs(EcuParams.AF_LEARN)
    }

    companion object {
        const val RUN = 30
        const val RUN_MS = 15_000L
        const val STANDARD_AGE_MS = 1_500
        const val EXTENDED_AGE_MS = 1_500L
        const val RUNNING_RPM = 400
        const val AGREEMENT_RATIO = 10

        private val WHAT_BY_ID = buildMap {
            listOf("E51", "E129", "E20", "E88", "E98").forEach { put(it, What.MAP) }
            listOf("E113", "E72").forEach { put(it, What.REL) }
            listOf("E21", "E89").forEach { put(it, What.SEA) }
            listOf("E82", "E30", "E81").forEach { put(it, What.CORRECTION) }
            listOf("E83", "E17", "E48").forEach { put(it, What.LEARNING) }
        }
    }
}

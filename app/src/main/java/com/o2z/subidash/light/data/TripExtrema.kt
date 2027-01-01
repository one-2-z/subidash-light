package com.o2z.subidash.light.data

import com.o2z.subidash.light.service.Peaks
import com.o2z.subidash.light.ui.SensorExtrema
import kotlinx.coroutines.flow.MutableStateFlow

internal enum class ExtremaGroup { TABLE, PEAKS, CARDS }

/** One instance per trip. The service and the reset dialog must never overwrite each other's samples. */
internal class TripExtrema(start: Long = System.currentTimeMillis()) {
    val peaks = MutableStateFlow(Peaks(sinceMs = start))
    val ranges = MutableStateFlow<Map<String, Pair<Float, Float>>>(emptyMap())
    val canUndo = MutableStateFlow(false)
    private var beforePeaks: Peaks? = null
    private var beforeRanges: Map<String, Pair<Float, Float>>? = null
    private var tableKey: TableKey? = null
    private var table = SensorExtrema()

    data class TableKey(val session: Long, val vin: String, val definitions: Int, val custom: Int)

    // A different channel definition can change the units even for the same table key.
    @Synchronized fun tableFor(key: TableKey): SensorExtrema {
        if (key != tableKey) {
            table = SensorExtrema()
            tableKey = key
            canUndo.value = beforePeaks != null || beforeRanges != null
        }
        return table
    }

    @Synchronized fun include(sample: Peaks, values: Map<String, Float?>) {
        peaks.value = peaks.value.merge(sample)
        if (values.isEmpty()) return
        // Most frames stay inside the recorded ranges. Copy the snapshot only on a new extreme.
        val current = ranges.value
        var next: HashMap<String, Pair<Float, Float>>? = null
        for ((key, value) in values) {
            if (value == null || !value.isFinite()) continue
            val old = current[key]
            if (old != null && value >= old.first && value <= old.second) continue
            if (next == null) next = HashMap(current)
            next[key] = if (old == null) value to value else minOf(old.first, value) to maxOf(old.second, value)
        }
        if (next != null) ranges.value = next
    }

    @Synchronized fun reset(groups: Set<ExtremaGroup>, current: SensorExtrema, now: Long) {
        if (current !== table || groups.isEmpty()) return
        beforePeaks = peaks.value.takeIf { ExtremaGroup.PEAKS in groups }
        beforeRanges = ranges.value.takeIf { ExtremaGroup.CARDS in groups && it.isNotEmpty() }
        table.forgetUndo()
        if (ExtremaGroup.TABLE in groups) table.reset()
        if (beforePeaks != null) peaks.value = Peaks(sinceMs = now)
        if (beforeRanges != null) ranges.value = emptyMap()
        canUndo.value = table.canUndo || beforePeaks != null || beforeRanges != null
    }

    @Synchronized fun undo(current: SensorExtrema) {
        if (current !== table || !canUndo.value) return
        table.undo()
        beforePeaks?.let { peaks.value = it.merge(peaks.value) }
        beforeRanges?.let { old ->
            val next = HashMap(ranges.value)
            old.forEach { (key, range) -> next.extend(key, range) }
            ranges.value = next
        }
        beforePeaks = null
        beforeRanges = null
        canUndo.value = false
    }

    private fun MutableMap<String, Pair<Float, Float>>.extend(key: String, range: Pair<Float, Float>) {
        val other = this[key]
        this[key] = if (other == null) range else minOf(other.first, range.first) to maxOf(other.second, range.second)
    }
}

private fun <T : Comparable<T>> higher(a: T?, b: T?): T? =
    if (a == null) b else if (b == null) a else maxOf(a, b)

private fun Peaks.merge(other: Peaks) = copy(
    boostBar = higher(boostBar, other.boostBar),
    rpm = higher(rpm, other.rpm),
    mafGs = higher(mafGs, other.mafGs),
    loadGRev = higher(loadGRev, other.loadGRev),
    speedKmh = higher(speedKmh, other.speedKmh),
    intakeC = higher(intakeC, other.intakeC),
    coolantC = higher(coolantC, other.coolantC),
    atfC = higher(atfC, other.atfC),
    knockDeg = other.knockDeg?.let { k -> knockDeg?.let { minOf(it, k) } ?: k } ?: knockDeg,
    leanAfrUnderBoost = higher(leanAfrUnderBoost, other.leanAfrUnderBoost),
)

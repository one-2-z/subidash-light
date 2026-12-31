package com.o2z.subidash.light

import com.o2z.subidash.light.data.TripState
import com.o2z.subidash.light.service.*
import com.o2z.subidash.light.ssm.EcuSnapshot
import com.o2z.subidash.light.ssm.RrParam
import com.o2z.subidash.light.ssm.TcuSnapshot
import com.o2z.subidash.light.ui.*
import org.junit.Assert.*
import org.junit.Test

class PickerGroupsTest {
    private fun ctx(e: EcuSnapshot, rr: Map<String, Double> = emptyMap(), t: TcuSnapshot? = null) =
        MetricCtx(e, t, TripState(instKnown = false), null, GuardState(), rr)

    private val extra = RrParam("test", RrParam.Kind.EXT, 1, "temp", "temp", "", 142, 1, -1, "C",
        "0.0", "", null, emptyList(), emptyMap())

    @Test fun noPollAndEmptyFirstFrameKeepOriginalGroups() {
        val all = listOf("rpm", "maf", "speed").map { Metrics.of(it, emptyList())!! }
        val usual = all.groupBy { it.group }
        assertEquals(usual, indicatorGroups(all, ctx(EcuSnapshot(rpm = 0)), automatic = false))
        assertEquals(usual, indicatorGroups(all, ctx(EcuSnapshot(timeMs = 1)), automatic = false))
    }

    @Test fun openingFreezesOrderIncludingZeroAndReopeningRefreshes() {
        val all = listOf("rpm", "maf", "speed", "atf").map { Metrics.of(it, emptyList())!! } + Metrics.ofParam(extra)
        val values = mutableMapOf(extra.id to 0.0)
        val first = indicatorGroups(all, ctx(EcuSnapshot(timeMs = 1, speedKmh = 0), values), automatic = false)
        values[extra.id] = Double.NaN
        val next = indicatorGroups(all, ctx(EcuSnapshot(timeMs = 2, mafGs = 0f), values), automatic = false)
        assertEquals(listOf("Двигатель", "Датчики", NO_DATA_NOW), first.keys.toList())
        assertEquals(listOf("speed", "rr:test", "rpm", "maf", "atf"), first.values.flatten().map { it.id })
        assertEquals(listOf("Топливо", NO_DATA_NOW), next.keys.toList())
        assertEquals(listOf("rpm", "speed", "atf", "rr:test"), next.getValue(NO_DATA_NOW).map { it.id })
    }

    @Test fun onDemandTransmissionAndUntickedSensorRemainSelectable() {
        val ids = listOf("rpm", "atf", "gear").map { Metrics.of(it, emptyList())!! } + Metrics.ofParam(extra)
        val frame = ctx(EcuSnapshot(timeMs = 1, rpm = 700))
        val sections = indicatorGroups(ids, frame, automatic = true)
        assertEquals(listOf("atf", "gear"), sections.getValue("АКПП").map { it.id })
        assertEquals("rr:test", sections.getValue(NO_DATA_NOW).single().id)
        assertEquals(ids, sections.values.flatten())
    }

    @Test fun emptyFrameAndDisplayedSortNeverAffectChoiceHeaderOrCells() {
        val off = LogColumns.offered().map { it.key }.toSet() - setOf("rpm", "afr", "gear")
        val selected = LogColumns.enabled(off)
        val extras = LogColumns.extras(listOf(extra), emptyMap(), emptySet(), setOf(extra.id), selected.map { it.key }.toSet())
        val keys = selected.map { it.key } + extras.map { it.id }
        val header = LogColumns.header(keys)
        val live = ctx(EcuSnapshot(timeMs = 1, rpm = 0), mapOf(extra.id to 1.5), TcuSnapshot(gear = 2))
        val gap = ctx(EcuSnapshot(timeMs = 2))
        val menu = columnGroups(selected, live, automatic = false)
        assertEquals(listOf("rpm", "gear", "afr"), menu.values.flatten().map { it.key })
        assertEquals(selected.groupBy { it.group }, columnGroups(selected, gap, automatic = false))
        fun cells(c: MetricCtx) = csvCells(LogRow(c.e, null, null, c.t, c.guard), selected, extras, c.rr, emptySet())
        assertEquals(listOf("0", "", "2", "1.5"), cells(live))
        assertEquals(listOf("", "", "", ""), cells(gap))
        assertEquals(listOf("rpm", "afr", "gear", "test"), keys)
        assertEquals(header, LogColumns.header(LogColumns.enabled(off).map { it.key } + extras.map { it.id }))
    }
}

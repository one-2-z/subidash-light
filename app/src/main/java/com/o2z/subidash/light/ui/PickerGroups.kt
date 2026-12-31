package com.o2z.subidash.light.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.o2z.subidash.light.data.Derived
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.lhNow
import com.o2z.subidash.light.service.EngineGuard
import com.o2z.subidash.light.service.LogColumn
import com.o2z.subidash.light.service.LogRow
import com.o2z.subidash.light.service.RulesHost
import com.o2z.subidash.light.ssm.LockState

internal const val NO_DATA_NOW = "Сейчас без данных"

/** Eager partition. Never use the display order to choose channels or build the CSV schema. */
internal fun <T> pickerGroups(
    items: List<T>, group: (T) -> String, frame: MetricCtx?, available: (T, MetricCtx) -> Boolean,
): Map<String, List<T>> {
    if (frame == null || frame.e.timeMs <= 0L) return items.groupBy(group)
    val (live, missing) = items.partition { available(it, frame) }
    if (live.isEmpty() || missing.isEmpty()) return items.groupBy(group)
    return live.groupBy(group) + (NO_DATA_NOW to missing)
}

internal fun pickerFrame(): MetricCtx? {
    if (Repo.link.value != LinkState.CONNECTED) return null
    val ctx = ScreenRenderer.ctxNow()
    return MetricCtx(ctx.e, EngineGuard.freshTcu(ctx.t, System.currentTimeMillis()), ctx.trip,
        ctx.gps, ctx.guard, ctx.rr, ctx.box)
}

internal fun Indicator.availableIn(ctx: MetricCtx, automatic: Boolean): Boolean {
    // The TCU may be asleep until a transmission indicator is put on screen.
    if (automatic && ctx.t == null && (group == "АКПП" || group == "АКПП (датчики)")) return true
    // Opening a picker must not feed the shared VE smoothing filter.
    val value = if (id == "ve") with(ctx.e) {
        Derived.vePct(mafGs, rpm, intakeC, mapKpa, RulesHost.displacementNow())
    } else read(ctx)
    return value?.isFinite() == true
}

internal fun indicatorGroups(all: List<Indicator>, frame: MetricCtx?, automatic: Boolean) =
    pickerGroups(all, Indicator::group, frame) { m, c -> m.availableIn(c, automatic) }

@Composable
internal fun rememberIndicatorGroups() = remember {
    indicatorGroups(ScreenRenderer.catalogue(), pickerFrame(), Repo.settings.gearbox != "mt")
}

internal fun columnGroups(columns: List<LogColumn>, frame: MetricCtx?, automatic: Boolean): Map<String, List<LogColumn>> {
    val row = frame?.let { LogRow(it.e, it.gps, it.trip.lhNow, it.t, it.guard) }
    return pickerGroups(columns, LogColumn::group, frame) { column, ctx ->
        when {
            automatic && ctx.t == null && column.group == "АКПП" -> true
            column.key == "lockup_state" -> ctx.t != null && ctx.t.lock != LockState.UNKNOWN
            else -> column.get(checkNotNull(row)).toDoubleOrNull()?.isFinite() == true
        }
    }
}

package com.o2z.subidash.light.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.o2z.subidash.light.data.ExtremaGroup
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.TripExtrema

@Composable
internal fun rememberTripTable(): SensorExtrema {
    val trip by Repo.extrema.collectAsStateWithLifecycle()
    val session by Repo.rrSession.collectAsStateWithLifecycle()
    val vin by Repo.vin.collectAsStateWithLifecycle()
    val definitions by Repo.defsVersion.collectAsStateWithLifecycle()
    val custom by Repo.customVersion.collectAsStateWithLifecycle()
    return remember(trip, session, vin, definitions, custom) {
        trip.tableFor(TripExtrema.TableKey(session, vin, definitions, custom))
    }
}

@Composable
internal fun ExtremaButton(from: ExtremaGroup) {
    val trip by Repo.extrema.collectAsStateWithLifecycle()
    val table = rememberTripTable()
    val undo by trip.canUndo.collectAsStateWithLifecycle()
    var open by remember(trip, table) { mutableStateOf(false) }
    if (from == ExtremaGroup.PEAKS) {
        T("сброс", LocalCar.current.secondary, C.Sub, maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(C.CardHi)
                .clickable { open = true }.padding(horizontal = 8.dp, vertical = 3.dp))
    } else {
        Chip("Сбросить мин/макс", false, { open = true })
        if (undo) Chip("Отменить сброс", true, { trip.undo(table) })
    }
    if (!open) return
    var selected by remember { mutableStateOf(setOf(from)) }
    fun select(group: ExtremaGroup, on: Boolean) {
        selected = if (on) selected + group else selected - group
    }
    CarSheet({ open = false }, 560.dp, head = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("Сбросить мин/макс", 17.sp, modifier = Modifier.weight(1f))
            Chip("Отмена", false, { open = false })
        }
    }) {
        T("Средние значения, путь, топливо и счётчики A/B сохранятся.", 14.sp, C.Sub)
        Spacer(Modifier.height(8.dp))
        SegSwitch(0, 3, "Таблица датчиков", "Минимумы и максимумы отмеченных параметров",
            ExtremaGroup.TABLE in selected) { select(ExtremaGroup.TABLE, it) }
        SegSwitch(1, 3, "Пики поездки", "Значения на карточке пиков",
            ExtremaGroup.PEAKS in selected) { select(ExtremaGroup.PEAKS, it) }
        SegSwitch(2, 3, "Диапазоны карточек", "Отметки на шкалах и приборах",
            ExtremaGroup.CARDS in selected) { select(ExtremaGroup.CARDS, it) }
        Spacer(Modifier.height(8.dp))
        T("До конца поездки можно отменить последний сброс. Новые замеры сохранятся.", 13.sp, C.Sub)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (undo) Chip("Отменить сброс", false, { trip.undo(table); open = false })
            if (selected.isNotEmpty()) Chip("Сбросить выбранное", true, {
                trip.reset(selected, table, System.currentTimeMillis())
                open = false
            })
        }
    }
}

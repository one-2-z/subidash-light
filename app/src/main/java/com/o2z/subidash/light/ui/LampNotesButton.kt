package com.o2z.subidash.light.ui

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.o2z.subidash.light.data.DtcHistory
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.service.LampNote
import com.o2z.subidash.light.service.LampPoll
import com.o2z.subidash.light.service.LampState
import kotlinx.coroutines.delay
import org.json.JSONArray
import java.text.DateFormat
import java.util.Date

private fun LampState.label() = when (this) {
    LampState.ABS -> "ABS"
    LampState.DCCD -> "DCCD"
    LampState.BOTH -> "ABS + DCCD"
    LampState.OFF -> "Обе погашены"
    LampState.UNKNOWN -> "Не знаю"
}

private fun LampNote.details(): String {
    val mode = when (poll) {
        LampPoll.STREAM -> "Поток Fast Poll"
        LampPoll.PLAIN -> "Обычные запросы"
        LampPoll.ROTATING -> "Опрос по группам"
        LampPoll.GENTLE -> "Щадящий опрос (K-Line)"
    }
    val start = afterStartSec?.let { tr("После пуска %d с").format(it) } ?: tr("Время пуска неизвестно")
    return tr(mode) + " · " + start
}

@Composable
internal fun LampNotesButton() {
    val session by Repo.lampSession.collectAsStateWithLifecycle()
    val vin by Repo.vin.collectAsStateWithLifecycle()
    val key = remember(vin) { DtcHistory.carKey(vin) }
    var open by remember(session, vin) { mutableStateOf(false) }
    Chip("Лампы ABS/DCCD", false, { open = true })
    if (!open) return
    val active = session
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("lamp_notes", Context.MODE_PRIVATE) }
    var history by remember(key, active) {
        mutableStateOf(if (key == null) active?.anonymousNotes.orEmpty() else LampNote.read(prefs.getString(key, null)))
    }
    var picked by remember { mutableStateOf<LampState?>(null) }
    var preview by remember { mutableStateOf<LampNote?>(null) }
    LaunchedEffect(active) {
        if (active != null) while (true) {
            preview = active.note(LampState.UNKNOWN, SystemClock.elapsedRealtime(), System.currentTimeMillis())
            if (preview == null) picked = null
            delay(500)
        }
    }
    CarSheet({ open = false }, 600.dp, head = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("Лампы ABS/DCCD", 18.sp, modifier = Modifier.weight(1f))
            Chip("Готово", true, { open = false })
        }
    }) {
        T("Отметка сохраняет состояние ламп и режим опроса на момент записи. Режим не меняется.", 14.sp, C.Sub)
        if (key == null) T("Без VIN отметки доступны до отключения.", 13.sp, C.Sub)
        val ready = preview
        if (ready == null) {
            T("Для отметки нужны подключение SSM и три секунды на стоянке.", 14.sp, C.Orange)
        } else {
            T(ready.details(), 14.sp, C.Sub, modifier = Modifier.padding(vertical = 8.dp))
            for (row in LampState.entries.chunked(3)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { state -> Chip(state.label(), state == picked, { picked = state }) }
                }
                Spacer(Modifier.height(6.dp))
            }
            val state = picked
            if (state != null && active != null) Chip("Сохранить отметку", true, {
                if (Repo.lampSession.value === active && DtcHistory.carKey(Repo.vin.value) == key) {
                    val note = active.note(state, SystemClock.elapsedRealtime(), System.currentTimeMillis())
                    if (note != null) {
                        history = (listOf(note) + history).take(20)
                        if (key == null) active.anonymousNotes = history
                        else prefs.edit { putString(key, JSONArray(history.map { it.json() }).toString()) }
                        picked = null
                    } else preview = null
                }
            })
        }
        if (history.isEmpty()) T("Нет отметок. Состояние ламп неизвестно.", 14.sp, C.Sub)
        val format = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM) }
        for (note in history) {
            Spacer(Modifier.height(10.dp))
            T(format.format(Date(note.time)) + " · " + tr(note.state.label()), 15.sp)
            T(note.details(), 13.sp, C.Sub)
        }
    }
}

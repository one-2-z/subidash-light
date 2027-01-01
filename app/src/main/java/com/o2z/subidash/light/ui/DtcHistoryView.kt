package com.o2z.subidash.light.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.o2z.subidash.light.data.DtcEvent
import com.o2z.subidash.light.data.DtcHistory
import com.o2z.subidash.light.data.DtcBank
import com.o2z.subidash.light.data.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun DtcHistoryView(vin: String, session: Any?, tcu: Boolean) {
    val ctx = LocalContext.current
    val revision by DtcHistory.revision.collectAsStateWithLifecycle()
    val events by produceState<List<DtcEvent>?>(null, revision, vin, session, tcu) {
        value = withContext(Dispatchers.IO) {
            DtcHistory.read(ctx, vin, session).events
                .filter { it.kind.tcu == tcu }
                .sortedByDescending { it.gone ?: it.last }
        }
    }
    val dates = remember { SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()) }
    val sessionOnly = remember(vin) { DtcHistory.carKey(vin) == null }
    var report by remember { mutableStateOf<List<DtcEvent>?>(null) }
    report?.let { rows ->
        ReportEditor(emptyList(), dtcHistory = rows) { report = null }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            T(if (tcu) "История ошибок АКПП" else "История ошибок двигателя", 16.sp, weight = FontWeight.SemiBold)
            if (!events.isNullOrEmpty()) Chip("Отчёт по ошибкам", false, { report = events.orEmpty() })
            if (sessionOnly) T("Без VIN история доступна только во время подключения.", 13.sp, C.Sub)
            T("Время относится к проверкам. Пропуск чтения не означает, что ошибка исчезла.", 13.sp, C.Sub)
        }
        if (events.isNullOrEmpty()) item {
            T(if (events == null) "Чтение…" else "В истории пока нет кодов.", 14.sp, C.Sub)
        }
        items(events.orEmpty()) { e -> DtcHistoryRow(e, dates) }
    }
}

@Composable
internal fun DtcHistoryRow(e: DtcEvent, dates: SimpleDateFormat, showUnit: Boolean = false) {
    val status = when (e.kind.bank) {
        DtcBank.CURRENT -> tr("Текущая")
        DtcBank.STORED -> tr("В памяти")
        DtcBank.PENDING -> tr("Ожидающая")
    }
    val unit = if (e.kind.tcu) tr("АКПП") else tr("Двигатель")
    val bank = (if (showUnit) "$unit · " else "") + "${e.kind.source} · $status"
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            T(e.code, 16.sp, if (e.gone == null) C.Orange else C.Sub, FontWeight.Bold)
            T(bank, 14.sp)
        }
        fun scan(at: Long, km: Double?) = dates.format(Date(at)) +
            (km?.let { " · " + com.o2z.subidash.light.data.DistanceUnits.distanceText(it, 1) } ?: "")
        e.clean?.let { T(tr("Предыдущая проверка без кода") + " · " + scan(it, e.cleanKm), 13.sp, C.Sub) }
        T(tr("Впервые обнаружен") + " · " + scan(e.first, e.firstKm), 13.sp, C.Sub)
        T(tr("Последнее наблюдение") + " · " + scan(e.last, e.lastKm), 13.sp)
        e.gone?.let { T(tr("Не обнаружен при проверке") + " · " + scan(it, e.goneKm), 13.sp, C.Green) }
    }
}

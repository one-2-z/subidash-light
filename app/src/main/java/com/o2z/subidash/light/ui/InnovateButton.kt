package com.o2z.subidash.light.ui

import android.content.Context
import android.hardware.usb.UsbManager
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.service.InnovateLink
import com.o2z.subidash.light.service.Lc1Decoder.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun InnovateLink.Display.details(): String {
    problem?.let { return tr(it) }
    val sample = reading ?: return tr("Ожидание доступа к USB")
    return when (sample.status) {
        Status.WAITING -> tr("Ожидание данных LC-1")
        Status.NORMAL -> "AFR %.2f   ·   λ %.3f".format(sample.afr, sample.lambda)
        Status.OXYGEN -> tr("Измерение кислорода, AFR недоступен")
        Status.CALIBRATING -> tr("Калибровка LC-1")
        Status.CALIBRATION_NEEDED -> tr("LC-1 требует калибровки")
        Status.WARMING -> tr("Прогрев")
        Status.ERROR -> tr("Ошибка датчика") + " · " + sample.error
        Status.INVALID -> tr("Неверный пакет LC-1")
    }
}

@Composable
internal fun InnovateButton() {
    val state by InnovateLink.display.collectAsStateWithLifecycle()
    val request = state.request
    var open by remember { mutableStateOf(false) }
    val title = state.reading?.afr?.let { "LC-1  %.2f".format(it) } ?: "LC-1 USB"
    Chip(title, request != null, { open = true })
    if (!open) return

    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    var ready by remember { mutableStateOf(false) }
    var choices by remember { mutableStateOf<List<InnovateLink.Adapter>?>(null) }
    var picked by remember(request, refresh) { mutableStateOf<InnovateLink.Adapter?>(null) }
    LaunchedEffect(request, refresh) {
        choices = null
        if (request == null) {
            ready = InnovateLink.ready()
            choices = withContext(Dispatchers.IO) {
                runCatching {
                    val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager
                    InnovateLink.choices(usb)
                }.getOrDefault(emptyList())
            }
        }
    }
    CarSheet({ open = false }, 560.dp, head = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("Innovate LC-1 · USB", 18.sp, modifier = Modifier.weight(1f))
            Chip("Готово", true, { open = false })
        }
    }) {
        if (request != null) {
            T(request.adapter.label, 14.sp, C.Sub)
            T(state.details(), 20.sp, modifier = Modifier.padding(vertical = 12.dp))
            Chip("Отключить LC-1", false, { InnovateLink.stop() })
        } else {
            if (state.problem != null) T(state.details(), 15.sp, C.Orange)
            T("Выберите USB–RS-232 от Serial OUT одного LC-1 с терминатором в Serial IN. Не выбирайте кабель ЭБУ.", 14.sp, C.Sub)
            Spacer(Modifier.height(8.dp))
            val list = choices
            when {
                list == null -> T("…")
                !ready -> T("Для выбора подключите ЭБУ. В деморежиме LC-1 недоступен.", 14.sp, C.Orange)
                list.isEmpty() -> T("Нет свободного адаптера USB–RS-232", 14.sp, C.Orange)
                else -> for (adapter in list) {
                    Chip(adapter.label, picked == adapter, { picked = adapter })
                    Spacer(Modifier.height(6.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("Обновить", false, { refresh++ })
                picked?.let { adapter ->
                    Chip("Читать LC-1", true, { InnovateLink.select(adapter) })
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        T("AFR и λ доступны на панели как отдельные показатели LC-1. После отключения выберите адаптер заново.", 14.sp, C.Sub)
    }
}

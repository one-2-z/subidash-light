package com.o2z.subidash.light.ui

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.o2z.subidash.light.SubiDashApplication
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.flash.EcuProgramming
import com.o2z.subidash.light.flash.ProgrammingState
import com.o2z.subidash.light.rom.FirmwareDocuments
import com.o2z.subidash.light.service.UsbAccess
import com.o2z.subidash.light.service.UsbPermissions
import kg.forester.sg.ecuflash.FlashPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private fun FlashPhase.label() = when (this) {
    FlashPhase.CONNECT -> "Подключение к ЭБУ"
    FlashPhase.LOAD -> "Загрузка программы в ОЗУ ЭБУ"
    FlashPhase.COMPARE -> "Сравнение с ЭБУ"
    FlashPhase.READ -> "Чтение полного ROM"
    FlashPhase.TRY -> "Пробная запись BIN"
    FlashPhase.WRITE -> "Запись в ЭБУ"
    FlashPhase.VERIFY -> "Сверка записанных блоков"
}

/** Lives above navigation so that closing a page cannot lose progress or an interrupted write. */
@Composable
internal fun ProgrammingStatus() {
    val app = LocalContext.current.applicationContext as SubiDashApplication
    val controller = app.programming
    val state by controller.state.collectAsStateWithLifecycle()
    val shown = state
    if (shown == ProgrammingState.Idle) return
    val title = when (shown) {
        is ProgrammingState.Running -> shown.phase.label()
        is ProgrammingState.Confirm -> "Проба завершена"
        is ProgrammingState.Recovery, ProgrammingState.Damaged -> "Незавершённая запись в ЭБУ"
        else -> "Чтение и запись ЭБУ"
    }
    var expanded by remember(shown::class) { mutableStateOf(true) }
    Row(Modifier.fillMaxWidth().background(C.CardHi).windowInsetsPadding(WindowInsets.displayCutout)
        .padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        T(title, 15.sp, C.Orange, FontWeight.Medium, Modifier.weight(1f))
        Chip("Открыть", true, { expanded = true })
    }
    if (!expanded) return
    val working = shown is ProgrammingState.Running || shown is ProgrammingState.Confirm
    CarSheet({ if (!working) expanded = false }, 600.dp, scroll = true, head = {
        T(title, 18.sp, weight = FontWeight.Bold)
    }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (shown) {
                ProgrammingState.Idle -> Unit
                is ProgrammingState.Running -> {
                    ProgressBar(shown.percent / 100f, C.Accent, Modifier.fillMaxWidth())
                    T(I18n.raw("${shown.percent} %"), 17.sp)
                    T("Не отключайте питание и USB.", 16.sp, C.Orange)
                    if (shown.cancellable) Chip("Остановить", false, { controller.cancel(shown) })
                    else T("Операцию нельзя прервать.", 14.sp)
                }
                is ProgrammingState.Confirm -> ProgrammingApproval(controller, shown)
                is ProgrammingState.Finished -> ProgrammingResult(controller, shown)
                is ProgrammingState.Recovery -> ProgrammingRecovery(controller, shown)
                ProgrammingState.Damaged -> T("Журнал записи ЭБУ повреждён. Автоматический опрос приостановлен.", 15.sp, C.Red)
            }
            if (!working) Chip("Свернуть", false, { expanded = false })
        }
    }
}

@Composable
private fun ProgrammingResult(controller: EcuProgramming, result: ProgrammingState.Finished) {
    val paused by controller.paused.collectAsStateWithLifecycle()
    val activity = LocalActivity.current as ComponentActivity
    T(result.text, 16.sp, if (result.error) C.Orange else C.Text)
    result.hash?.let { T(I18n.raw("SHA-256 · $it"), 14.sp, C.Sub) }
    if (paused) T("Сеанс завершён. Перед возобновлением диагностики выключите зажигание на 10 секунд и включите снова.", 15.sp, C.Orange)
    val label = if (paused) "Зажигание переключено. Возобновить диагностику" else "Закрыть"
    Chip(label, true, {
        controller.acknowledge(result)
        if (result.openCopy && result.hash != null) {
            val model = ViewModelProvider(activity)[FirmwareState::class.java]
            if (!model.dirty && !model.busy) model.runAction {
                model.refresh(FirmwareDocuments(activity.applicationContext).library, result.hash)
            }
        }
    })
}

@Composable
private fun ProgrammingApproval(controller: EcuProgramming, shown: ProgrammingState.Confirm) {
    val plan = shown.plan
    var seconds by remember(shown) { mutableIntStateOf(60) }
    var ask by remember(shown) { mutableStateOf(false) }
    LaunchedEffect(shown) {
        do {
            seconds = ((shown.deadline - SystemClock.elapsedRealtime() + 999) / 1000).toInt().coerceIn(0, 60)
            delay(250)
        } while (seconds > 0)
    }
    T(I18n.raw("ECU ${plan.ecu} · ${plan.family.method} · ${plan.family.chip}"), 16.sp, C.Violet)
    T(I18n.raw(plan.name), 16.sp, weight = FontWeight.Bold)
    T(I18n.raw(tr("Резервная копия") + " · SHA-256 " + plan.copySha), 13.sp, C.Sub)
    T(I18n.raw(tr("Новый BIN") + " · SHA-256 " + plan.romSha), 13.sp)
    T(I18n.raw(tr("Области стирания") + " · " + plan.blocks.joinToString()), 14.sp, C.Orange)
    T(I18n.raw(tr("Изменено байт") + " · ${shown.diff.byteCount}"), 14.sp)
    if (shown.diff.tables.isNotEmpty()) T(I18n.raw(shown.diff.tables.joinToString(limit = 12)), 14.sp)
    if (shown.diff.unknownBytes > 0) T(I18n.raw(tr("Байты вне таблиц") + " · ${shown.diff.unknownBytes}"), 15.sp, C.Red)
    T("Запись изменит память реального ЭБУ. Прерывание питания может вывести блок из строя.", 15.sp, C.Orange)
    T(I18n.raw(tr("Время на подтверждение") + " · $seconds " + tr("с")), 14.sp)
    Chip("Отмена", false, { controller.answer(shown, false) })
    Chip("Записать в ЭБУ", true, { ask = true }, enabled = seconds > 0)
    if (ask) ConfirmDialog("Записать в ЭБУ?", I18n.raw("${plan.name}\nECU ${plan.ecu}\nSHA-256 ${plan.romSha}"),
        "Записать в ЭБУ", { controller.answer(shown, true) }, { ask = false })
}

private data class RecoveryCable(val device: UsbDevice, val permitted: Boolean)

@Composable
private fun ProgrammingRecovery(controller: EcuProgramming, shown: ProgrammingState.Recovery) {
    val context = LocalContext.current.applicationContext
    val usb = context.getSystemService(UsbManager::class.java)
    val note = shown.note
    T(I18n.raw("ECU ${note.ecu} · ${note.family.chip} · ${shown.port.cable.label}"), 16.sp, C.Violet)
    T(I18n.raw(note.name + " · SHA-256 " + note.rom), 14.sp)
    T(I18n.raw(tr("Резервная копия") + " · SHA-256 " + note.copy), 14.sp)
    shown.error?.let { T(it, 15.sp, C.Red) }
    T("Оставьте питание включённым. Для восстановления выберите тот же адаптер и ЭБУ. Не запускайте двигатель.", 15.sp, C.Orange)
    if (usb == null) {
        T("USB недоступен.", 14.sp, C.Red)
        return
    }
    val devices by produceState(emptyList<RecoveryCable>(), shown, usb) {
        while (true) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    usb.deviceList.values.filter(shown.port::matches).map { RecoveryCable(it, usb.hasPermission(it)) }
                }.getOrDefault(emptyList())
            }
            delay(800)
        }
    }
    var selected by remember(shown) { mutableStateOf<UsbDevice?>(null) }
    var permission by remember(shown) { mutableStateOf("") }
    if (devices.isEmpty()) T("Подключите исходный USB-адаптер.", 14.sp)
    for ((device, allowed) in devices) {
        val isSelected = allowed && selected?.deviceId == device.deviceId && selected?.deviceName == device.deviceName
        val title = if (allowed) "Выбрать адаптер" else "Разрешить доступ к USB"
        Chip(I18n.raw(tr(title) + " · " + device.deviceName), isSelected, {
            permission = ""
            if (!allowed) {
                selected = null
                val access = UsbPermissions.access(context, usb, device, retryDenied = true)
                if (access != UsbAccess.WAITING) permission = UsbPermissions.message(access, "")
            } else selected = device
        })
    }
    if (permission.isNotEmpty()) T(permission, 14.sp, C.Orange)
    val device = selected ?: return
    if (devices.none { it.permitted && it.device.deviceId == device.deviceId && it.device.deviceName == device.deviceName }) {
        LaunchedEffect(device) { selected = null }
        return
    }
    var choice by remember(shown, device) { mutableStateOf<Boolean?>(null) }
    Chip("Вернуть исходную копию", true, { choice = true })
    Chip("Продолжить запись BIN", false, { choice = false })
    choice?.let { back ->
        val label = if (back) "Вернуть исходную копию" else "Продолжить запись BIN"
        ConfirmDialog(label,
            I18n.raw("ECU ${note.ecu} · ${device.deviceName}\nSHA-256 " + if (back) note.copy else note.rom),
            label, { controller.resume(shown, device, back) }, { choice = null })
    }
}

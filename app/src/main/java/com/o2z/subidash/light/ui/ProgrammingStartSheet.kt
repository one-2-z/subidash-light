package com.o2z.subidash.light.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.flash.FirmwareUsb
import com.o2z.subidash.light.rom.RomLibrary
import kg.forester.sg.ecuflash.FlashShelf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ProgrammingStartSheet(model: FirmwareState, library: RomLibrary, close: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val selected by produceState<FirmwareUsb?>(null, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                while (true) {
                    value = FirmwareUsb.current()
                    delay(500)
                }
            } finally { value = null }
        }
    }
    CarSheet(close, 560.dp, scroll = true, head = {
        T("Чтение и запись ЭБУ", 18.sp, weight = FontWeight.Bold)
    }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T("Экспериментальная функция. Совместимость с вашим ЭБУ не подтверждена.", 14.sp, C.Orange)
            T("Реальный ЭБУ двигателя. Перед началом остановите автомобиль, заглушите двигатель и обеспечьте стабильное питание.", 15.sp, C.Orange)
            T("Диагностика будет приостановлена. Не отключайте питание и USB до завершения операции.", 14.sp, C.Sub)
            when (val port = selected) {
                is FirmwareUsb.Unavailable -> T(port.reason.message(), 15.sp, C.Orange)
                is FirmwareUsb.Active -> key(port, model.document) { ProgrammingActions(model, port, close) }
                null -> T("Проверяю…", 14.sp, C.Sub)
            }
            ProgrammingArchive(model, library, (selected as? FirmwareUsb.Active)?.engineId, close)
            Chip("Закрыть", false, close)
        }
    }
}

@Composable
private fun ProgrammingActions(model: FirmwareState, port: FirmwareUsb.Active, close: () -> Unit) {
    val catalog = model.catalog ?: return
    val doc = model.document
    val hardware = doc?.hardware
    val chip = hardware?.model
    val id = port.engineId
    val canWrite = doc != null && !doc.image.simulated && doc.readOnlyReason == null && doc.checksum == "OK" &&
        doc.version == catalog.version && hardware != null && !hardware.conflicting && chip != null &&
        chip.accepts(port.cable, port.bus) && chip.size == doc.image.size && (id == null || id == hardware.ecuId)
    var ask by remember { mutableStateOf<Boolean?>(null) }
    T(I18n.raw("${port.cable.label} · ${port.bus.label} · USB ${port.usbId}"), 16.sp, C.Violet)
    if (id != null) T(I18n.raw("ECU ID · $id"), 15.sp)
    if (catalog.definitionCount == 0) {
        T("Добавьте XML ECUFlash для своего блока и его базовые определения.", 14.sp, C.Orange)
    } else {
        T("Полный образ будет сохранён в библиотеке BIN. Резервная копия останется в отдельном архиве.", 14.sp)
        Chip("Считать полный ROM", true, { ask = false })
        if (doc == null) {
            T("Для записи откройте BIN в библиотеке. После редактирования сохраните копию и откройте её.", 14.sp, C.Sub)
        } else {
            Panel(Modifier.fillMaxWidth()) {
                T(I18n.raw(doc.image.name), 16.sp, weight = FontWeight.Bold)
                T(I18n.raw("SHA-256 · " + doc.image.hash), 13.sp, C.Sub)
                if (chip != null) T(I18n.raw("${chip.method} · ${chip.chip} · ${doc.image.size / 1024} KiB"), 14.sp)
            }
            if (!canWrite) T("Нужен сохранённый BIN с подходящим XML, шиной, размером и исправной контрольной суммой.", 14.sp, C.Orange)
            else T("Перед записью приложение считает оригинал и выполнит пробу. Стирание потребует отдельного подтверждения.", 14.sp, C.Sub)
            Chip("Пробная запись BIN", false, { ask = true }, enabled = canWrite)
        }
    }
    ask?.let { trial ->
        val label = if (trial) "Пробная запись BIN" else "Считать полный ROM"
        ConfirmDialog(label,
            "Зажигание включено, двигатель остановлен, питание стабильно. Начать сеанс с этим адаптером?",
            label, {
                if (!model.busy && !model.dirty && (!trial || canWrite) && FirmwareUsb.current() == port) {
                    close()
                    model.programming.start(port, catalog.version, if (trial) doc else null)
                }
            }, { ask = null })
    }
}

@Composable
private fun ProgrammingArchive(model: FirmwareState, library: RomLibrary, id: String?, close: () -> Unit) {
    val copies by produceState(emptyList<FlashShelf.Copy>(), id) {
        value = withContext(Dispatchers.IO) { runCatching { model.programming.copies(id) }.getOrDefault(emptyList()) }
    }
    if (copies.isEmpty()) return
    T(if (id == null) "Архив прошивок ЭБУ" else "Архив этого ЭБУ", 16.sp, weight = FontWeight.Bold)
    for (copy in copies) {
        val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(copy.at))
        T(I18n.raw("ECU ${copy.ecu} · $date · SHA-256 ${copy.sha.take(16)}"), 13.sp, C.Sub)
        Chip("Открыть копию в библиотеке", false, {
            close()
            model.runAction {
                val image = withContext(Dispatchers.IO) { model.programming.importCopy(copy) }
                model.refresh(library, image.hash)
            }
        })
    }
}

package com.o2z.subidash.light.ui

import android.hardware.usb.UsbManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.ecuflash.*
import com.o2z.subidash.light.flash.FirmwareUsb
import com.o2z.subidash.light.flash.UsbReport
import com.o2z.subidash.light.flash.CalibrationInfo
import com.o2z.subidash.light.flash.UsbIdentificationFailure
import com.o2z.subidash.light.flash.UsbProblem
import com.o2z.subidash.light.rom.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun UsbProblem.message() = when (this) {
    UsbProblem.DEMO -> "Выключите деморежим для связи с ЭБУ."
    UsbProblem.DISCONNECTED -> "Подключите USB-адаптер и дождитесь ответа двигателя в диагностике."
    UsbProblem.PERMISSION -> "Нет доступа к USB. Проверьте подключение и разрешение в диагностике."
    UsbProblem.UNSUPPORTED -> "Для этой проверки нужен KKL, OpenPort 1.3 или OpenPort 2.0."
    UsbProblem.SHARED -> "Линия занята другим прибором или включён пассивный режим."
    UsbProblem.CHANGED -> "Сеанс изменился. Повторите запрос."
    UsbProblem.BUSY -> "Завершите текущую операцию или восстановление."
    UsbProblem.NO_REPLY -> "Не удалось подтвердить ответ ЭБУ."
    UsbProblem.DIFFERENT_ID -> "ЭБУ ответил другим идентификатором. Переподключите диагностику."
    UsbProblem.BAD_ID -> "ЭБУ вернул неполный или неизвестный идентификатор."
    UsbProblem.CATALOG -> "Не удалось проверить файлы библиотеки."
}

private fun EngineMatch.message() = when (this) {
    EngineMatch.NO_ID -> "Нужно описание XML с точным идентификатором ЭБУ."
    EngineMatch.OTHER_ECU -> "Идентификатор ЭБУ отличается от указанного в XML."
    EngineMatch.AMBIGUOUS -> "Определения противоречат друг другу или отсутствует базовый XML."
    EngineMatch.UNKNOWN -> "Не удалось определить профиль по XML."
    EngineMatch.OTHER_BUS -> "Шина или адаптер не соответствуют описанию."
    EngineMatch.SAME_METADATA -> "Идентификатор, шина и описание профиля совпали."
}

private fun DensoModel.label() = "$method · $chip · ${bus.label} · ${size / 1024} KiB"

@Composable
internal fun FirmwareUsbSheet(model: FirmwareState, library: RomLibrary, programming: () -> Unit, close: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    // Poll only in-process state while the dialog is visible. Device I/O requires an explicit tap.
    val active by produceState<FirmwareUsb?>(null, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                while (true) {
                    value = FirmwareUsb.current()
                    delay(500)
                }
            } finally {
                value = null
            }
        }
    }
    CarSheet(close, 600.dp, scroll = true, head = {
        T("ЭБУ и адаптер", 18.sp, weight = FontWeight.Bold)
    }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            val doc = model.document
            when (val state = active) {
                null -> T("Проверяю…", 14.sp, C.Sub)
                is FirmwareUsb.Unavailable -> T(state.reason.message(), 15.sp, C.Orange)
                is FirmwareUsb.Active -> key(state) {
                    UsbIdentityPanel(state, model, library, close)
                }
            }
            if (doc != null) {
                T(I18n.raw(doc.image.name + " · " + doc.image.hash.take(12)), 15.sp, weight = FontWeight.Medium)
                val spec = doc.hardware
                val family = spec?.model
                if (family == null) T(EngineMatch.UNKNOWN.message(), 14.sp, C.Orange)
                else {
                    T(I18n.raw(family.label()), 14.sp)
                    if (doc.image.size != family.size) T("Размер BIN не совпадает с профилем.", 14.sp, C.Orange)
                }
                if (doc.checksum != "OK") T("Контрольная сумма BIN не подтверждена.", 14.sp, C.Orange)
            }
            T("Профили CarPulse", 16.sp, weight = FontWeight.Bold)
            for (family in DensoModel.entries) {
                Column {
                    T(I18n.raw(family.label()), 14.sp)
                    T(I18n.raw(DiagnosticCable.entries.filter { family.accepts(it, family.bus) }
                        .joinToString(" · ") { it.label }), 13.sp, C.Sub)
                }
            }
            T("Запрос получает только идентификаторы. Для полного BIN откройте «Чтение и запись ЭБУ».", 14.sp, C.Sub)
            Chip("Чтение и запись ЭБУ", true, programming, enabled = !model.busy && !model.dirty)
            Chip("Закрыть", false, close)
        }
    }
}

@Composable
private fun UsbIdentityPanel(
    port: FirmwareUsb.Active, model: FirmwareState, library: RomLibrary, close: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<UsbProblem?>(null) }
    var engine by remember { mutableStateOf<EngineIdentity?>(null) }
    var calibration by remember { mutableStateOf<CalibrationInfo?>(null) }
    var files by remember { mutableStateOf<EngineFiles?>(null) }
    LaunchedEffect(engine, calibration) {
        if (engine == null && calibration == null) return@LaunchedEffect
        delay(30_000)
        engine = null
        calibration = null
        files = null
    }
    val protocol = if (port.isObd) "OBD-II" else "SSM"
    T(I18n.raw("${port.cable.label} · ${port.bus.label} · $protocol · USB ${port.usbId}"), 16.sp, C.Violet)
    if (port.firmware.isNotEmpty()) T(I18n.raw("FW · " + port.firmware), 14.sp, C.Sub)
    val action = if (port.isObd) "Запросить CALID и CVN" else "Запросить ID двигателя"
    Chip(if (pending) "Проверяю…" else action, true, {
        if (pending) return@Chip
        pending = true
        engine = null
        calibration = null
        files = null
        problem = null
        scope.launch {
            try {
                val report = withContext(Dispatchers.IO) {
                    val usb = context.getSystemService(UsbManager::class.java)
                        ?: throw UsbIdentificationFailure(UsbProblem.DISCONNECTED)
                    port.identify(usb, model.recovery)
                }
                if (port != FirmwareUsb.current()) throw UsbIdentificationFailure(UsbProblem.CHANGED)
                val identity = when (report) {
                    is UsbReport.Engine -> report.identity
                    is UsbReport.Calibration -> {
                        calibration = report.info
                        return@launch
                    }
                }
                engine = identity
                val matches = withContext(Dispatchers.IO) { library.engineFiles(identity) }
                if (port != FirmwareUsb.current()) throw UsbIdentificationFailure(UsbProblem.CHANGED)
                if (engine === identity) files = matches
            } catch (e: CancellationException) {
                throw e
            } catch (e: UsbIdentificationFailure) {
                engine = null
                problem = e.problem
            } catch (_: Exception) {
                problem = if (engine == null) UsbProblem.NO_REPLY else UsbProblem.CATALOG
            } finally {
                pending = false
            }
        }
    }, enabled = !pending && !model.busy)
    problem?.let { T(it.message(), 14.sp, C.Orange) }
    calibration?.let { info ->
        T(I18n.raw("CALID · " + info.ids.joinToString().ifBlank { "—" }), 15.sp, weight = FontWeight.Bold)
        T(I18n.raw("CVN · " + info.cvns.joinToString().ifBlank { "—" }), 14.sp)
        val id = model.document?.selected?.internalId
        if (!id.isNullOrBlank() && info.ids.isNotEmpty()) {
            T(if (id in info.ids) "Внутренний ID файла найден среди CALID." else "Внутренний ID файла не найден среди CALID.", 14.sp)
        }
        T("Данные OBD-II не определяют профиль SSM. CVN не заменяет проверку файла.", 14.sp, C.Sub)
    }
    val identity = engine ?: return
    T(I18n.raw("ECU ID · ${identity.ecuId}    SSM · ${identity.ssmId}"), 16.sp, weight = FontWeight.Bold)
    val result = files ?: return
    val selected = model.document
    val match = when {
        selected == null -> result.match
        selected.hardware?.match(identity) == EngineMatch.OTHER_ECU -> EngineMatch.OTHER_ECU
        result.match != EngineMatch.SAME_METADATA -> result.match
        selected.image !in result.images -> EngineMatch.UNKNOWN
        else -> selected.hardware?.match(identity) ?: EngineMatch.UNKNOWN
    }
    T(match.message(), 14.sp, if (match == EngineMatch.SAME_METADATA) C.Text else C.Orange)
    result.model?.let { T(I18n.raw(it.label()), 14.sp, C.Sub) }
    if (result.xmlIds.isNotEmpty()) T(I18n.raw("XML · " + result.xmlIds.joinToString(limit = 6)), 13.sp, C.Sub)
    if (result.match == EngineMatch.SAME_METADATA) {
        T(if (result.images.isEmpty()) "В библиотеке нет BIN с таким описанием." else "Файлы с подходящими метаданными", 15.sp)
        for (image in result.images) {
            Panel(Modifier.fillMaxWidth().clickable(enabled = !model.busy && !model.dirty) {
                if (port == FirmwareUsb.current()) {
                    close()
                    model.runAction { model.refresh(library, image.hash) }
                } else {
                    problem = UsbProblem.CHANGED
                    engine = null
                    files = null
                }
            }) {
                T(I18n.raw(image.name), 15.sp)
                T(I18n.raw("SHA-256 · " + image.hash.take(16)), 13.sp, C.Sub)
            }
        }
    }
}

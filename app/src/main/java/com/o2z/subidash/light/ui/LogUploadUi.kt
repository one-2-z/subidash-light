package com.o2z.subidash.light.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.o2z.subidash.light.data.DeviceId
import com.o2z.subidash.light.data.DtcEvent
import com.o2z.subidash.light.data.DtcHistory
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.service.CsvLogger
import com.o2z.subidash.light.service.CsvSnapshot
import com.o2z.subidash.light.service.DtcSelection
import com.o2z.subidash.light.service.EcuLink
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.KnockEvent
import com.o2z.subidash.light.service.ManualReport
import com.o2z.subidash.light.service.LogScrub
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.service.LogUpload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Device id shown to the owner for finding the received report; tapping copies it. */
@Composable
private fun DeviceIdLine() {
    val ctx = LocalContext.current
    val clipboard = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    var id by remember { mutableStateOf("…") }
    var copied by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        id = withContext(Dispatchers.IO) { DeviceId.get(ctx) }
    }
    androidx.compose.runtime.LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1800)
            copied = false
        }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = LocalMinTap.current).clip(RoundedCornerShape(10.dp))
            .clickable {
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ID устройства", id))
                copied = true
            }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        T("ID устройства", 13.sp, C.Sub, modifier = Modifier.weight(1f), maxLines = 1)
        Spacer(Modifier.width(8.dp))
        T(if (copied) "Скопировано" else id, 15.sp, if (copied) C.Green else C.Text, FontWeight.Medium, maxLines = 1)
    }
}

/** Manual upload only: the exact scrubbed report is previewed and sent only after explicit confirmation. */
@Composable
internal fun LogUploadBlock() {
    var includeIdentifiers by remember { mutableStateOf(true) }
    var editing by remember { mutableStateOf(false) }
    val available = LogUpload.canManual(LogUpload.LOG_ENDPOINT)

    SwitchRow(
        "Включать ID устройства, VIN и MAC адаптера в текст отчёта",
        "При отправке ID устройства передаётся отдельно. MAC BLE-датчиков, IP и USB serial всегда скрыты.",
        includeIdentifiers,
    ) { includeIdentifiers = it; editing = false }
    DeviceIdLine()
    SettingHint("Назовите этот ID разработчику, и он найдёт ваш журнал. Нажмите на него, чтобы скопировать.")
    Spacer(Modifier.height(6.dp))
    ActionButton("Подготовить отчёт", true) { editing = true }
    if (editing) ReportEditor(includeIdentifiers = includeIdentifiers, generalReport = true) { editing = false }
    if (!available) SettingHint("Отправка сейчас недоступна: адрес приёма не настроен.")
}

@Composable
private fun ReportAttachment(
    label: String, detail: String, selected: Boolean, enabled: Boolean, partial: Boolean = false,
    onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = LocalMinTap.current)
        .toggleable(selected, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.Checkbox(selected, null, enabled = enabled)
        T(label, 14.sp)
        Column(Modifier.weight(1f)) {
            T(detail, 13.sp, C.Sub)
            if (partial) T("Неполное чтение", 13.sp, C.Orange)
        }
    }
}

/** Trip and DTC exports are local. Only the support report can be sent after explicit confirmation. */
@Composable
internal fun ReportEditor(
    tripEvents: List<KnockEvent> = emptyList(),
    includeIdentifiers: Boolean = false,
    generalReport: Boolean = false,
    dtcHistory: List<DtcEvent>? = null,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val trip by Repo.knock.collectAsStateWithLifecycle()
    val session by Repo.rrSession.collectAsStateWithLifecycle()
    val owner = com.o2z.subidash.light.data.TripMeters.current.collectAsStateWithLifecycle().pick { it.owner }
    val snapshot = remember { Triple(session, trip.sinceMs, owner) }
    val recording = Repo.recording.collectAsStateWithLifecycle().pick { it.session }
    val csvSource = remember {
        CsvLogger.lastTripCsv?.takeIf { generalReport && it.belongsTo(recording, trip.sinceMs) }
    }
    var pickingCsv by remember { mutableStateOf(false) }
    var csv by remember { mutableStateOf<CsvSnapshot?>(null) }
    var includeCsv by remember { mutableStateOf(false) }
    val vin by Repo.vin.collectAsStateWithLifecycle()
    val obd by Repo.obdMode.collectAsStateWithLifecycle()
    val demo by Repo.demoOn.collectAsStateWithLifecycle()
    val linkDemo by Repo.linkDemo.collectAsStateWithLifecycle()
    val connection: Any? = if (obd) EcuLink.obd else EcuLink.client
    val vehicle = Triple(vin, connection, demo || linkDemo)
    val initialVehicle = remember { vehicle }
    val init by Repo.ecuInit.collectAsStateWithLifecycle()
    val initialRom = remember { init?.romId }
    val changed = snapshot != Triple(session, trip.sinceMs, owner) ||
        ((generalReport || dtcHistory != null) && vehicle != initialVehicle) ||
        (generalReport && init?.romId != initialRom) ||
        (csvSource != null && !csvSource.belongsTo(recording, trip.sinceMs))
    val available = generalReport && LogUpload.canManual(LogUpload.LOG_ENDPOINT)
    val events = remember { if (generalReport) trip.events.toList() else tripEvents }
    val all = remember { events.indices.toSet() }
    val trace = remember { if (generalReport) SsmTrace.tripSnapshot(trip.sinceMs, session) else null }
    var includeTrace by remember { mutableStateOf(false) }
    val time = remember { java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()) }
    var selected by remember { mutableStateOf(if (generalReport) emptySet() else all) }
    val readings = remember { if (generalReport) captureReportReadings() else null }
    var includeReadings by remember { mutableStateOf(false) }
    val learning = remember {
        if (generalReport && !demo && !linkDemo && !obd && connection != null) {
            LearningReport.attachment(Repo.settings.learnedLast, initialRom, LearningReport.owner(vin, connection))
        } else null
    }
    var includeLearning by remember { mutableStateOf(false) }
    var showDtc by remember { mutableStateOf(dtcHistory != null) }
    var history by remember { mutableStateOf(dtcHistory?.let { DtcSelection(it) }) }
    var historyFailed by remember { mutableStateOf(false) }
    val dates = remember { java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss", java.util.Locale.getDefault()) }
    // Load once. Periodic scans can reorder the live history while the user is selecting rows.
    if (generalReport) LaunchedEffect(Unit) {
        try {
            history = if (demo || linkDemo) DtcSelection(emptyList()) else withContext(Dispatchers.IO) {
                DtcSelection(DtcHistory.read(ctx, vin, connection).events.sortedByDescending { it.gone ?: it.last })
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            historyFailed = true
        }
    }
    var comment by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<String?>(null) }
    var upload by remember { mutableStateOf<LogUpload.Prepared?>(null) }
    var result by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }

    fun prepare() {
        if (sending || changed) return
        val manual = ManualReport(
            events.filterIndexed { i, _ -> i in selected }, comment, history?.picked().orEmpty(),
            readings = readings.takeIf { includeReadings },
            learning = learning.takeIf { includeLearning },
            csv = csv.takeIf { includeCsv },
            trace = trace.takeIf { includeTrace },
        )
        sending = true
        result = ""
        scope.launch {
            try {
                val prepared = withContext(Dispatchers.IO) {
                    if (generalReport) {
                        val p = LogUpload.prepareNow(ctx, includeIdentifiers, manual)
                        p.text to p
                    } else {
                        val known = LogUpload.known(false) + DeviceId.key(ctx)
                        LogScrub.scrub("SubiDash Light\n" + manual.section(), known) to null
                    }
                }
                preview = prepared.first
                upload = prepared.second
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                result = "Не удалось подготовить журнал"
            } finally { sending = false }
        }
    }

    if (pickingCsv && csvSource != null && !changed) {
        CarDialog({ pickingCsv = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(C.Bg).padding(12.dp)) {
                LogViewer(csvSource.file, csvSource.firstRow, onPick = {
                    csv = it
                    includeCsv = true
                    pickingCsv = false
                }) { pickingCsv = false }
            }
        }
        return
    }
    CarSheet({ if (!sending) onClose() }, 680.dp) {
        val text = preview
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val title = when {
                text != null -> "Предпросмотр"
                generalReport -> "Подготовить отчёт"
                dtcHistory != null -> "Отчёт по ошибкам"
                else -> "События поездки"
            }
            T(title, 18.sp, weight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            Chip("Закрыть", false, onClose, enabled = !sending)
        }
        if (result.isNotEmpty()) T(result, 13.sp, C.Sub)
        if (changed) {
            T("Поездка изменилась. Откройте отчёт заново.", 14.sp, C.Orange)
            return@CarSheet
        }
        if (text == null) {
            val dtc = history
            val count = dtc?.selected?.size ?: 0
            LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                item {
                    androidx.compose.material3.OutlinedTextField(comment, { comment = it.take(ManualReport.MAX_COMMENT) },
                        Modifier.fillMaxWidth(), label = { T("Комментарий", 14.sp) }, enabled = !sending, maxLines = 3)
                    if (generalReport) {
                        val traceSize = trace?.size ?: 0
                        ReportAttachment(
                            "Журнал обмена",
                            if (traceSize > 0) tr("Текущая поездка и подключение") + " · $traceSize"
                            else "Нет записей за это подключение",
                            includeTrace, traceSize > 0 && !sending,
                        ) { includeTrace = it }
                        if (readings != null) {
                            val hasValues = readings.lines.isNotEmpty()
                            ReportAttachment(
                                "Снимок показаний",
                                if (hasValues) time.format(java.util.Date(readings.capturedAt)) + " · " + readings.lines.size
                                else "Нет показаний",
                                includeReadings, hasValues && !sending,
                            ) { includeReadings = it }
                        }
                        ReportAttachment(
                            "Обучение ЭБУ",
                            learning?.let { dates.format(java.util.Date(it.capturedAt)) } ?: "Нет доступного снимка",
                            includeLearning, learning != null && !sending, partial = learning?.partial == true,
                        ) { includeLearning = it }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val part = csv
                            if (part != null) {
                                Box(Modifier.weight(1f)) {
                                    ReportAttachment("Участок CSV", csvRange(part.start, part.end, part.rows.size),
                                        includeCsv, !sending) { includeCsv = it }
                                }
                                Chip("Изменить", false, { pickingCsv = true }, enabled = !sending)
                            } else if (csvSource != null) {
                                Chip("Выбрать участок CSV", false, { pickingCsv = true }, enabled = !sending)
                                T(csvSource.file.name, 13.sp, C.Sub)
                            } else {
                                ReportAttachment("Участок CSV", "Нет записи этой поездки", false, false) {}
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip(tr("Откаты") + " · ${selected.size}", !showDtc, { showDtc = false }, enabled = !sending)
                            Chip(tr("История DTC") + " · $count", showDtc, { showDtc = true }, enabled = !sending)
                        }
                    }
                    if (showDtc) {
                        when {
                            historyFailed -> T("Не удалось прочитать историю ошибок.", 14.sp, C.Orange)
                            dtc == null -> T("Чтение…", 14.sp, C.Sub)
                            dtc.rows.isEmpty() -> T("В истории пока нет кодов.", 14.sp, C.Sub)
                            else -> {
                                T("Время относится к проверкам. Пропуск чтения не означает, что ошибка исчезла.", 13.sp, C.Sub)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Chip("Снять выбор", false, { history = dtc.copy(selected = emptySet()) }, enabled = !sending && count > 0)
                                    T("$count / ${dtc.rows.size}", 14.sp, C.Sub)
                                }
                            }
                        }
                    } else if (events.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Все", selected == all, { selected = all }, enabled = !sending)
                        Chip("Снять выбор", false, { selected = emptySet() }, enabled = !sending)
                        T("${selected.size} / ${events.size}", 14.sp, C.Sub)
                    }
                }
                if (showDtc) {
                    if (dtc != null) items(dtc.rows.size) { i ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = !sending) {
                            history = dtc.toggle(i)
                        }, verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(i in dtc.selected, null, enabled = !sending)
                            Spacer(Modifier.width(8.dp))
                            DtcHistoryRow(dtc.rows[i], dates, showUnit = true)
                        }
                    }
                } else {
                    items(events.size) { offset ->
                        val i = events.lastIndex - offset
                        val event = events[i]
                        Row(Modifier.fillMaxWidth().clickable(enabled = !sending) {
                            selected = if (i in selected) selected - i else selected + i
                        }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(i in selected, null, enabled = !sending)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                T(time.format(java.util.Date(event.startMs)) + " · " + ManualReport.summary(event), 14.sp)
                                if (event.bump) T("похоже на кочку", 12.sp, C.Sub)
                                if (event.active) T("идёт сейчас", 12.sp, C.Sub)
                            }
                        }
                    }
                }
            }
            ActionButton(if (sending) "Готовлю журнал…" else "Предпросмотр", !sending && (generalReport || selected.isNotEmpty() || count > 0)) { prepare() }
        } else {
            if (generalReport) T(if (includeIdentifiers) "В тексте разрешены ID устройства, VIN и MAC адаптера." else "ID устройства, VIN и MAC адаптера скрыты в тексте.", 13.sp, C.Sub)
            val lines = remember(text) { text.lines() }
            LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().background(C.CardHi).padding(8.dp)) {
                items(lines.size) { index -> T(I18n.raw(lines[index]), 12.sp, C.Text) }
            }
            Spacer(Modifier.height(6.dp))
            val prepared = upload
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Назад", false, { preview = null; upload = null; result = "" }, enabled = !sending)
                Box(Modifier.weight(1.45f)) {
                    ActionButton("Сохранить в Загрузки", !sending) {
                        sending = true
                        scope.launch {
                            try {
                                val file = withContext(Dispatchers.IO) {
                                    val prefix = when {
                                        generalReport -> "log"
                                        dtcHistory != null -> "dtc"
                                        else -> "knock"
                                    }
                                    SsmTrace.saveToDownloads(ctx, text, prefix)
                                }
                                result = file?.let { "Сохранено: $it" } ?: "Не удалось сохранить"
                            } finally { sending = false }
                        }
                    }
                }
                if (available && prepared != null) Box(Modifier.weight(1f)) {
                    ActionButton(if (sending) "Отправляю…" else "Отправить", !sending) {
                        sending = true
                        scope.launch {
                            try {
                                val sent = withContext(Dispatchers.IO) { LogUpload.sendNow(ctx, prepared) }
                                if (sent.ok) upload = null
                                result = if (sent.ok) "Отправлено"
                                else "Не вышло: ${sent.reason}. Ручной отчёт не поставлен в очередь: нажмите «Отправить» ещё раз позже."
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                result = "Не вышло: не удалось отправить журнал. Ручной отчёт не поставлен в очередь: нажмите «Отправить» ещё раз позже."
                            } finally {
                                sending = false
                            }
                        }
                    }
                }
            }
        }
    }
}

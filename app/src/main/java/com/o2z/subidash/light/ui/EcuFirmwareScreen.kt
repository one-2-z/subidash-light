package com.o2z.subidash.light.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.BackHandler
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.FileDown
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Upload
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.ecuflash.Refusal
import com.o2z.subidash.light.flash.FirmwareSimulation
import com.o2z.subidash.light.flash.ProgrammingState
import com.o2z.subidash.light.rom.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun RomIssue.message() = when (this) {
    RomIssue.LIMIT -> "Превышен лимит библиотеки, архива или таблицы"
    RomIssue.BIN -> "Нужен двоичный образ Subaru поддерживаемого размера"
    RomIssue.SIMULATION -> "Копия имитатора. Только просмотр и экспорт."
    RomIssue.XML -> "Нужен корректный XML ECUFlash в UTF-8"
    RomIssue.ZIP -> "Архив повреждён, небезопасен или не содержит XML"
    RomIssue.CONFLICT -> "Конфликт определений. Прежний набор сохранён"
    RomIssue.CORRUPT -> "Нарушена целостность файла или каталога"
    RomIssue.SPACE -> "Недостаточно места в библиотеке"
    RomIssue.SOURCE -> "Выберите новый документ для копии"
    RomIssue.EXPORT -> "SHA-256 копии не совпал с оригиналом"
    RomIssue.NO_DEFS -> "Добавьте определения ECUFlash для просмотра таблиц"
    RomIssue.NO_MATCH -> "Ни одно определение не подходит этому BIN"
    RomIssue.AMBIGUOUS -> "Неоднозначное определение или несколько баз"
    RomIssue.MISSING_BASE -> "Не хватает базового XML из include"
    RomIssue.CYCLE -> "Циклическая ссылка include"
    RomIssue.SCHEMA -> "Неполное или неподдерживаемое описание таблицы"
    RomIssue.RANGE -> "Адрес таблицы или оси вне BIN"
    RomIssue.FORMULA -> "Не удалось вычислить значение или ось"
    RomIssue.STATE -> "Неизвестное состояние переключателя"
    RomIssue.CHECKSUM -> "Не удалось подтвердить контрольную сумму ROM"
    RomIssue.VALUE -> "Число указано неверно или выходит за допустимый диапазон"
    RomIssue.SELECTION -> "Проверьте границы и размер выделения"
    RomIssue.UNITS -> "Единицы измерения не совпадают"
    RomIssue.OVERLAP -> "Данные пересекаются с другой таблицей, осью или служебной областью"
    RomIssue.AXIS -> "Точки оси должны сохранять строгий порядок"
}

@Composable
internal fun EcuFirmwareScreen() {
    val context = LocalContext.current.applicationContext
    val documents = remember(context) { FirmwareDocuments(context) }
    val activity = LocalActivity.current as ComponentActivity
    val state = remember(activity) { ViewModelProvider(activity)[FirmwareState::class.java] }
    state.FirmwareContent(documents)
}

@Composable
private fun FirmwareState.FirmwareContent(documents: FirmwareDocuments) {
    val library = documents.library
    var pendingExport by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCheck by rememberSaveable { mutableStateOf<String?>(null) }
    var checkedCopy by remember { mutableStateOf<Pair<String, CopyCheck>?>(null) }
    var removing by remember { mutableStateOf<RomImage?>(null) }
    var discard by remember { mutableStateOf(false) }
    var comparing by remember { mutableStateOf(false) }
    var showSimulation by rememberSaveable { mutableStateOf(false) }
    var showUsb by remember { mutableStateOf(false) }
    var showProgramming by remember { mutableStateOf(false) }
    val programmingStatus by programming.state.collectAsStateWithLifecycle()
    val available = programmingStatus == ProgrammingState.Idle && !busy && !dirty
    val simulationStatus by simulation.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { restore(library) }

    val bin = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) runAction {
            val image = withContext(Dispatchers.IO) { documents.importBin(uri) }
            val existing = catalog?.images?.any { it.hash == image.hash } == true
            query = ""
            refresh(library, image.hash)
            if (existing) message = "Открыт существующий оригинал"
        }
    }
    val definitions = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) runAction {
            val result = withContext(Dispatchers.IO) { documents.importDefinitions(uri) }
            refresh(library, document?.image?.hash)
            message = "Принято XML ${result.accepted} · повторов ${result.duplicates} · других файлов ${result.ignored}"
        }
    }
    val export = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        val id = pendingExport
        pendingExport = null
        if (uri != null && id != null) runAction {
            message = when (withContext(Dispatchers.IO) { documents.export(id, uri) }) {
                ExportResult.VERIFIED -> "Оригинал экспортирован. SHA-256 совпадает"
                ExportResult.WRITTEN -> "Файл записан. Провайдер не разрешил проверить копию"
            }
        }
    }
    val saveVersion = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        if (uri == null) finishSave(null)
        else finishSave { version -> documents.exportVersion(version, uri) }
    }
    val checkCopy = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        val id = pendingCheck
        pendingCheck = null
        if (uri != null && id != null) runAction {
            val check = withContext(Dispatchers.IO) { documents.verifyCopy(id, uri) }
            checkedCopy = id to check
        }
    }
    LaunchedEffect(saveName) {
        val name = saveName ?: return@LaunchedEffect
        pickerStarted()
        try {
            saveVersion.launch(name)
        } catch (_: Exception) {
            finishSave(null)
            error = true
            message = "Системный выбор документов недоступен"
        }
    }
    fun launchPicker(action: () -> Unit) {
        try {
            action()
        } catch (_: Exception) {
            pendingExport = null
            pendingCheck = null
            error = true
            message = "Системный выбор документов недоступен"
        }
    }

    fun back() {
        if (busy) return
        message = ""
        when {
            sheet != null -> closeTable()
            dirty -> discard = true
            else -> runAction { closeDocument() }
        }
    }
    val doc = document
    val page = sheet
    BackHandler(enabled = doc != null || busy) { back() }
    if (showUsb) FirmwareUsbSheet(this, library, { showUsb = false; showProgramming = true }) { showUsb = false }
    if (showProgramming && available) ProgrammingStartSheet(this, library) { showProgramming = false }
    checkedCopy?.let { (hash, check) ->
        FirmwareCopyResult(hash, check) { checkedCopy = null }
    }
    removing?.let { file ->
        CarSheet({ removing = null }, 500.dp, scroll = true) {
            T("Удалить из библиотеки?", 17.sp, weight = FontWeight.Bold)
            T(I18n.raw(file.name + " · SHA-256 " + file.hash.take(16)), 14.sp)
            T("Будет удалена локальная копия. Если другого экземпляра нет, сначала экспортируйте файл.", 15.sp, C.Orange)
            Chip("Отмена", false, { removing = null })
            Chip("Удалить из библиотеки", false, {
                removing = null
                runAction {
                    if (dirty || document?.image != file) return@runAction
                    withContext(Dispatchers.IO) { library.removeImage(file) }
                    closeDocument()
                    refresh(library, null)
                }
            }, enabled = !busy && !dirty)
        }
    }
    if (showSimulation) FirmwareSimulationSheet(
        this,
        onCopy = { addSimulationCopy(it, library) },
        onClose = { showSimulation = false },
    )
    if (discard) CarSheet({ discard = false }, 480.dp, scroll = true) {
        T("Рабочая копия хранится только в памяти. При закрытии все правки будут потеряны.")
        Chip("Сохранить копию", true, { discard = false; showReview(ReviewMode.PREVIEW, library) })
        Chip("Отбросить", false, { discard = false; runAction { closeDocument(discard = true) } })
        Chip("Назад", false, { discard = false })
    }
    if (doc != null && comparing) FirmwareComparePicker(doc, catalog!!.images, doc.readOnlyReason == null,
        { comparing = false }) { mode, file ->
        comparing = false
        showReview(mode, library, file)
    }
    if (doc != null) review?.let { current ->
        FirmwareReviewSheet(doc, current, { review = null }, { requestSave(current) }, { keepVersion(current, library) }, {
            review = null
            showReview(ReviewMode.PREVIEW, library, repair = true)
        })
    }

    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (doc != null) Chip("Назад", false, { back() }, enabled = !busy)
            if (canUndo) Chip("Отменить правку", false, { undo() }, enabled = !busy)
            if (doc != null && doc.readOnlyReason == null) Chip("Сохранить копию", dirty,
                { showReview(ReviewMode.PREVIEW, library) }, enabled = !busy)
            if (doc != null) Chip("Сравнить", false, { comparing = true }, enabled = !busy)
            if (page == null) {
                if (doc?.image?.simulated != true) {
                    Chip("Чтение и запись ЭБУ", false, { showProgramming = true }, enabled = available)
                    Chip("ЭБУ и адаптер", false, { showUsb = true }, enabled = available)
                }
                Chip("Открыть BIN", false, { launchPicker { bin.launch(arrayOf("*/*")) } },
                    Lucide.FolderOpen, enabled = !busy && !dirty)
                Chip("Добавить XML или ZIP", false, { launchPicker { definitions.launch(arrayOf("*/*")) } },
                    Lucide.Upload, enabled = !busy && !dirty)
                if (doc == null) Chip("Имитатор ЭБУ", simulationStatus is FirmwareSimulation.Running,
                    { showSimulation = true }, enabled = available)
                if (doc != null) Chip("Экспорт оригинала", false, {
                    pendingExport = doc.image.hash
                    launchPicker { export.launch(if (doc.image.simulated) doc.image.name else "original-${doc.image.hash.take(12)}.bin") }
                }, Lucide.FileDown, enabled = !busy)
                if (doc != null) {
                    Chip("Сверить копию", false, {
                        pendingCheck = doc.image.hash
                        launchPicker { checkCopy.launch(arrayOf("*/*")) }
                    }, enabled = !busy && !dirty)
                    Chip("Удалить из библиотеки", false, { removing = doc.image }, enabled = !busy && !dirty)
                }
            }
        }
        if (lost) ConfirmDialog("Рабочая копия утрачена",
            "После перезапуска приложения несохранённые правки недоступны. Оригинал сохранён.",
            "Понятно", { lost = false }, { lost = false }, danger = false)
        if (busy) T("Обработка файлов…", 14.sp, C.Sub)
        if (doc == null && (simulationStatus as? FirmwareSimulation.Failed)?.reason == Refusal.UNFINISHED)
            T("Предыдущая проверка прервалась. Откройте «Имитатор ЭБУ».", 14.sp, C.Orange)
        if (message.isNotEmpty()) T(message, 14.sp, if (error) C.Red else C.Sub)
        if (page != null) {
            key(doc?.image?.hash, page.view.info.name) { FirmwareTable(this@FirmwareContent, page) }
        } else {
            val list = catalog
            val groups = remember(doc, query) {
                doc?.tables.orEmpty().filter { it.name.contains(query, true) || it.category.contains(query, true) }
                    .groupBy { it.category }
            }
            key(doc?.image?.hash, doc?.version, doc?.selected?.hash) {
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (list != null) item {
                        T("Определений XML ${list.definitionCount}", 14.sp, C.Sub)
                    }
                    if (doc == null) {
                        if (list?.images?.isEmpty() == true) item {
                            SettingHint("Откройте BIN и добавьте XML или ZIP в любом порядке. Подключение к ЭБУ не требуется.")
                        }
                        items(list?.images.orEmpty(), key = { it.hash }) { file ->
                            Panel(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                                runAction { refresh(library, file.hash) }
                            }) {
                                T(I18n.raw(file.name), 16.sp, weight = FontWeight.Bold)
                                T(I18n.raw("${file.size} B · SHA-256 ${file.hash.take(16)}"), 13.sp, C.Sub)
                            }
                        }
                    } else {
                        item {
                            Panel(Modifier.fillMaxWidth()) {
                                T(I18n.raw(doc.image.name), 16.sp, weight = FontWeight.Bold)
                                val format = if (doc.image.simulated) "SIM" else "BIN"
                                T(I18n.raw("$format · ${doc.image.size} B · SHA-256 ${doc.image.hash}"), 13.sp, C.Sub)
                                T(I18n.raw("${tr("Контрольная сумма ЭБУ")} · ${doc.checksum}"), 14.sp)
                                doc.selected?.let {
                                    T(I18n.raw("ROM ${it.internalId} · ${it.ecuId} ${it.car} · XML ${it.xmlId} · ${doc.version.take(12)}"), 14.sp)
                                }
                                doc.readOnlyReason?.let { T(it.message(), 14.sp, C.Sub) }
                            }
                        }
                        if (doc.choices.size > 1 && !dirty) {
                            item { T("Выберите подходящее описание ROM", 15.sp) }
                            items(doc.choices) { match ->
                                val label = listOf(match.xmlId, match.ecuId, match.car, "0x" + match.offset.toString(16),
                                    match.hash.take(12)).filter { it.isNotBlank() }.joinToString(" · ")
                                Panel(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                                    query = ""
                                    runAction { refresh(library, doc.image.hash, match.hash) }
                                }) {
                                    T(I18n.raw(label), 14.sp, if (match == doc.selected) C.Violet else C.Text)
                                }
                            }
                        }
                        if (doc.tables.isNotEmpty()) item {
                            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                                label = { T("Поиск") }, colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = C.Text, unfocusedTextColor = C.Text, cursorColor = C.Text))
                            if (groups.isEmpty()) T("Таблицы не найдены", 14.sp, C.Sub)
                        }
                        for ((category, tables) in groups) {
                            item {
                                T(if (category.isBlank()) "Без категории" else I18n.raw(category), 15.sp, C.Violet)
                            }
                            items(tables, key = { it.name }) { table ->
                                val changed = changes?.tables?.contains(table.name) == true
                                val reason by produceState(doc.readOnlyReason, doc, table.name) {
                                    value = tableIssue(doc, table.name)
                                }
                                Panel(Modifier.fillMaxWidth().clickable(enabled = !busy) { openTable(table.name) }) {
                                    T(I18n.raw(table.name), 16.sp, if (changed) C.Violet else C.Text, FontWeight.Bold)
                                    val mark = if (changed) " · " + tr("Изменено") else ""
                                    T(I18n.raw("${table.cols} × ${table.rows} ${table.units}$mark"), 13.sp, C.Sub)
                                    reason?.let { T(I18n.raw(tr("Только просмотр") + " · " + tr(it.message())), 13.sp, C.Orange) }
                                }
                            }
                        }
                        items(doc.excluded.toList()) { (name, issue) ->
                            T(I18n.raw("$name · ${tr(issue.message())}"), 13.sp, C.Sub)
                        }
                    }
                }
            }
        }
    }
}

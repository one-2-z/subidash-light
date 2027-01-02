package com.o2z.subidash.light.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import com.composables.icons.lucide.*
import kotlinx.coroutines.launch
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.Screen
import com.o2z.subidash.light.developerAllowed
import com.o2z.subidash.light.data.EcuCaps
import com.o2z.subidash.light.service.runSuspendCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle

@Composable
private fun ImportedLogViewer(uri: Uri, close: () -> Unit) {
    val ctx = LocalContext.current
    var file by remember(uri) { mutableStateOf<File?>(null) }
    LaunchedEffect(uri) {
        runSuspendCatching<Unit> {
            withContext(Dispatchers.IO) {
                val resolver = ctx.contentResolver
                val name = resolver.csvDisplayName(uri)
                readImportedCsv<Unit>(ctx.cacheDir, {
                    resolver.openInputStream(uri) ?: throw java.io.IOException("Не удалось открыть CSV-файл")
                }, name) { copy ->
                    withContext(Dispatchers.Main.immediate) { file = copy }
                    // Keep the copy available to the viewer until it leaves composition.
                    awaitCancellation()
                }
            }
        }.onFailure {
            ensureActive()
            com.o2z.subidash.light.ssm.SsmTrace.log("csv open: $it")
            android.widget.Toast.makeText(ctx, com.o2z.subidash.light.data.tr("Не удалось открыть файл"), android.widget.Toast.LENGTH_SHORT).show()
            close()
        }
    }
    file?.let { LogViewer(it, onClose = close); return }
    BackHandler(onBack = close)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Chip("Отмена", false, close)
        T("читаю…", 14.sp, C.Sub)
    }
}

@Composable
fun LogScreen() {
    val ctx = LocalContext.current
    // Keep exports alive when a row scrolls offscreen or the viewer opens. Stop the list and live panel.
    val listScope = androidx.compose.runtime.rememberCoroutineScope()
    var viewing by remember { mutableStateOf<File?>(null) }
    var imported by remember { mutableStateOf<Uri?>(null) }
    val openCsv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) imported = uri
    }
    imported?.let { uri -> ImportedLogViewer(uri) { imported = null }; return }
    viewing?.let { f -> LogViewer(f) { viewing = null }; return }
    val live = Repo.live.collectAsStateWithLifecycle()
    val current by Repo.logFile.collectAsStateWithLifecycle()
    val episode by Repo.episodeFile.collectAsStateWithLifecycle()
    val polled by Repo.rrPolled.collectAsStateWithLifecycle()
    val sources by Repo.rrProvenance.collectAsStateWithLifecycle()
    val ecu by Repo.ecuInit.collectAsStateWithLifecycle()
    val conflicts by Repo.rrTrustConflicts.collectAsStateWithLifecycle()
    val defogSupported = "S20" !in conflicts && com.o2z.subidash.light.service.DefogTrigger.supported(
        polled.singleOrNull { it.id == "S20" }, ecu, sources["ECU:S20"]?.source)
    var enabled by remember { mutableStateOf(Repo.settings.logEnabled) }
    var listing by remember { mutableStateOf(LogListing(emptyList(), 0, 0L)) }
    val rows = listing.rows
    var revision by remember { mutableIntStateOf(0) }
    val control by Repo.recording.collectAsStateWithLifecycle()
    val link by Repo.link.collectAsStateWithLifecycle()
    val available = control.session != null && link == com.o2z.subidash.light.data.LinkState.CONNECTED
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(ctx, owner, revision, current, episode) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                listing = withContext(Dispatchers.IO) {
                    readLogListing(com.o2z.subidash.light.service.LogDirs.root(ctx)) { carFolderTitle(ctx, it) }
                }
                delay(5000)
            }
        }
    }

    Row(Modifier.fillMaxSize()) {
        // the current values beside it have the longer lines
        // wider than before: the files' dates were cut on a 7-8" unit (Enderold, 2026-11-17); «Текущие значения» on the
        // right have room to spare
        Panel(Modifier.width(if (LocalCar.current.small) 490.dp else 460.dp).fillMaxHeight()) {
            ListWithHead({
            PanelTitle(Lucide.FileText, "Запись лога")
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                T("Писать лог при работе двигателя", 15.sp, modifier = Modifier.weight(1f))
                Switch(enabled, {
                    enabled = it; Repo.settings.logEnabled = it
                }, colors = SwitchDefaults.colors(checkedTrackColor = C.Purple))
            }
            Spacer(Modifier.height(8.dp))
            T("Текущий файл: ${current ?: "—"}", 13.sp, C.Sub)
            T("Папка: Android/data/com.o2z.subidash.light/files/logs", 13.sp, C.Sub)
            T("в ней папка на каждую машину по ROM ID её блока двигателя", 13.sp, C.Sub)
            val running = live.pick { (it.rpm ?: 0) > 0 }
            val paused = control.mode == com.o2z.subidash.light.data.LogCtl.PAUSED
            val stopped = control.mode == com.o2z.subidash.light.data.LogCtl.STOPPED
            val active = available && control.active(running, enabled) && !stopped
            T(when {
                !available -> "Для ручной записи подключитесь к ЭБУ."
                paused && active -> "Запись на паузе: строки не пишутся, файл остаётся открытым."
                active && control.manual -> "Ручная запись до отключения от ЭБУ."
                active -> "Идёт запись."
                stopped -> "Запись остановлена. Новый файл начнётся по кнопке «Начать запись» или в следующей поездке."
                enabled -> "Двигатель не работает: запись начнётся сама, когда он заведётся."
                else -> "Можно записывать при включённом зажигании."
            }, 13.sp, if (active && !paused) C.Green else C.Sub)
            if (available) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!control.manual) {
                    Chip("Ручная запись", false, { Repo.recording.compareAndSet(control, control.start()) }, Lucide.Play)
                }
                if (active) {
                    Chip(if (paused) "Продолжить" else "Пауза", paused,
                        { Repo.recording.compareAndSet(control, control.pause()) }, if (paused) Lucide.Play else Lucide.Pause)
                    Chip("Стоп", false, { Repo.recording.compareAndSet(control, control.stop()) }, Lucide.Square)
                } else if (enabled && running && stopped) {
                    Chip("Начать запись", false, { Repo.recording.compareAndSet(control, control.copy(mode = com.o2z.subidash.light.data.LogCtl.AUTO)) })
                }
            }
            Spacer(Modifier.height(8.dp))
            if (available) {
                Chip(if (control.episode == null) "Записать эпизод CSV" else "Завершить эпизод",
                    control.episode != null, { Repo.recording.compareAndSet(control, control.toggleEpisode()) },
                    if (control.episode == null) Lucide.Play else Lucide.Square)
                T(episode ?: "Отдельный файл с текущими показаниями. Можно начать до пуска двигателя.",
                    13.sp, if (episode == null) C.Sub else C.Green, maxLines = 2)
                if (defogSupported || control.defog != null) {
                    SwitchRow("Эпизод по кнопке обогрева стекла",
                        "До отключения от ЭБУ. Каждое включение обогрева начинает или завершает эпизод.",
                        control.defog != null) { on ->
                        Repo.recording.compareAndSet(control, control.copy(defog = if (on) Any() else null))
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            var hours by remember { mutableIntStateOf(Repo.settings.logRetentionHours) }
            T("Хранить подробные логи:", 14.sp)
            Spacer(Modifier.height(6.dp))
            androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(24, 72, 168).forEach { h ->
                    Chip(if (h == 168) "7 дн" else "${h / 24} сут", hours == h, { hours = h; Repo.settings.logRetentionHours = h })
                    Spacer(Modifier.width(6.dp))
                }
            }
            SettingHint("Старые файлы удаляются автоматически раз в час, папка не больше 200 МБ. Графики расхода хранятся 35 дней, поездки и заправки — всегда.")
            Spacer(Modifier.height(8.dp))
            var pick by remember { mutableStateOf(false) }
            androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("Что писать в лог…", false, { pick = true })
                Spacer(Modifier.width(6.dp))
                Chip("Открыть CSV…", false, { runCatching { openCsv.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream")) } }, Lucide.FolderOpen)
            }
            if (pick) LogColumnsDialog { pick = false }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.FolderOpen, null, tint = C.Violet, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                T("Файлы", 15.sp, weight = androidx.compose.ui.text.font.FontWeight.Medium, modifier = Modifier.weight(1f))
                if (listing.count > 0) T("${listing.count} шт · ${fileSize(listing.bytes)}", 12.sp, C.Sub)
            }
            Spacer(Modifier.height(6.dp))
            T(if (listing.count == 0) "Запустите запись, чтобы появился первый файл." else "Нажмите на файл — откроются графики. Справа: скачать в «Загрузки», поделиться, удалить.", 12.sp, C.Sub)
            Spacer(Modifier.height(6.dp))
            }, roomyAt = 620.dp) {
                items(rows.size) { i ->
                    val row = rows[i]
                    if (row is LogListRow.Head) {
                        // a car's folder: its name and ECU, and how many logs it holds
                        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 6.dp, top = if (i > 0) 12.dp else 2.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Lucide.Car, null, tint = C.Violet, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            T(row.title, 13.sp, weight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 2, modifier = Modifier.weight(1f))
                            T("${row.count}", 12.sp, C.Sub)
                        }
                        return@items
                    }
                    val f = (row as LogListRow.Item).file
                    if (i > 0 && rows[i - 1] is LogListRow.Item) Box(Modifier.fillMaxWidth().height(1.dp).background(C.Border.copy(alpha = 0.6f)))
                    Row(Modifier.fillMaxWidth().background(C.CardHi).clickable { viewing = f }.padding(start = 10.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        val now = f.name == current || f.name == episode
                        Icon(if (now) Lucide.CirclePlay else Lucide.FileSpreadsheet, null,
                            tint = if (now) C.Green else C.Sub, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        // the date and time first and the size under it: the raw name and a size column beside it left
                        // «2026-11-1…» on a 7-8" unit, no day to tell the drives apart (Enderold, 2026-11-17)
                        Column(Modifier.weight(1f)) {
                            T(logLabel(f.name), 13.sp, maxLines = 1)
                            T(fileSize(row.bytes), 11.sp, C.Sub, maxLines = 1)
                        }
                        Spacer(Modifier.width(2.dp))
                        // no «›» after the buttons: the whole row opens the charts, and the room goes to the date
                        LogFileActions(f, small = true, scope = listScope) { revision++ }
                    }
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Panel(Modifier.weight(1f).fillMaxHeight()) {
            PanelTitle(Lucide.Activity, "Текущие значения")
            Spacer(Modifier.height(10.dp))
            val e = live.value
            val g by Repo.guard.collectAsStateWithLifecycle()
            val engine = listOf(
                LiveRow(Lucide.Gauge, "Обороты", e.rpm?.toString(), "об/мин"),
                LiveRow(Lucide.Car, "Скорость", e.speedKmh?.let { com.o2z.subidash.light.data.DistanceUnits.speed(it) }?.toString(), com.o2z.subidash.light.data.DistanceUnits.speedUnit),
                LiveRow(Lucide.Thermometer, "Темп. ОЖ", e.coolantC?.toString(), "°C"),
                LiveRow(Lucide.Wind, "Темп. впуска", e.intakeC?.toString(), "°C"),
                LiveRow(Lucide.BatteryCharging, "Напряжение", e.batteryV?.let { fmtF(it, 2) }, "В"),
                LiveRow(Lucide.Activity, "Дроссель", e.throttlePct?.let { fmtF(it) }, "%"),
                LiveRow(Lucide.Footprints, "Педаль газа", e.pedalPct?.let { fmtF(it, 0) }, "%"),
                LiveRow(Lucide.Weight, "Нагрузка", e.loadGRev?.let { fmtF(it, 2) }, "г/об"),
                LiveRow(Lucide.RotateCw, e.avcsTitle, e.avcsDeg?.let { fmtF(it, 0) }, "°"),
            )
            val fuel = listOf(
                LiveRow(Lucide.AirVent, "MAF", e.mafGs?.let { fmtF(it, 2) }, "г/с"),
                LiveRow(Lucide.Syringe, "Впрыск", e.injPwMs?.let { fmtF(it, 2) }, "мс"),
                LiveRow(Lucide.Percent, "Загрузка форсунок", e.injDutyPct?.let { fmtF(it, 0) }, "%"),
                LiveRow(Lucide.Crosshair, "Коррекция A/F", e.afCorrPct?.let { fmtF(it) }, "%"),
                LiveRow(Lucide.ChartLine, "Обучение A/F", e.afLearnPct?.let { fmtF(it) }, "%"),
                LiveRow(Lucide.FlaskConical, "AFR", e.afr?.let { fmtF(it) }, ""),
            )
            val ignition = listOf(
                LiveRow(Lucide.Zap, "УОЗ", e.timingDeg?.let { fmtF(it) }, "°"),
                LiveRow(Lucide.Flame, "P23: поправка УОЗ (сумма, не откат)", e.kcaDeg?.let { fmtF(it) }, "°"),
                LiveRow(Lucide.Scale, com.o2z.subidash.light.data.IamScale.label, g.iam?.let { com.o2z.subidash.light.data.IamScale.text(it) }, ""),
                LiveRow(Lucide.SquareActivity, "FBKC (откат)", g.fbkc?.let { fmtF(it) }, "°"),
                LiveRow(Lucide.Waves, "FLKC (обучение)", g.flkc?.let { fmtF(it) }, "°"),
            )
            val boost = listOf(
                LiveRow(Lucide.Mountain, "Атм. давление", e.atmKpa?.let { fmtF(it, 0) }, "кПа"),
                LiveRow(Lucide.Gauge, "Абс. давление", e.mapKpa?.let { fmtF(it, 0) }, "кПа"),
                LiveRow(Lucide.CircleArrowUp, "Наддув (отн.)", e.gaugeKpa?.let { fmtF(it, 0) }, "кПа"),
                LiveRow(Lucide.Target, "Целевой наддув", g.targetBoostKpa?.let { fmtF(it, 0) }, "кПа"),
                LiveRow(Lucide.Fan, "Wastegate", e.wastegatePct?.let { fmtF(it, 0) }, "%"),
            )
            Row(Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LiveGroup(Lucide.Gauge, "Двигатель", C.Blue, engine)
                    LiveGroup(Lucide.Zap, "Зажигание и детонация", C.Orange, ignition)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LiveGroup(Lucide.Fuel, "Топливо", C.Green, fuel)
                    LiveGroup(Lucide.Fan, "Наддув", C.Violet, boost)
                }
            }
        }
    }
}

/** A line of the list of files: a car's heading or one of its files. */
internal sealed class LogListRow {
    data class Head(val title: String, val count: Int) : LogListRow()
    data class Item(val file: File, val bytes: Long) : LogListRow()
}

internal data class LogListing(val rows: List<LogListRow>, val count: Int, val bytes: Long)

/** Read attributes once per entry on the IO dispatcher. Comparators never touch the filesystem. */
internal fun readLogListing(root: File, title: (String) -> String): LogListing {
    data class Folder(val name: String, val newest: Long, val files: List<LogListRow.Item>)
    fun attributes(f: File) = try {
        java.nio.file.Files.readAttributes(f.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java)
    } catch (_: java.io.IOException) {
        null // Retention or journal maintenance can remove a file during the scan.
    }
    val cars = ArrayList<Folder>()
    val loose = ArrayList<LogListRow.Item>()
    for (entry in root.listFiles().orEmpty()) {
        val attr = attributes(entry) ?: continue
        if (attr.isRegularFile && !entry.name.startsWith(".journal-")) {
            loose += LogListRow.Item(entry, attr.size())
        } else if (attr.isDirectory) {
            val items = ArrayList<LogListRow.Item>()
            var newest = Long.MIN_VALUE
            for (file in entry.listFiles().orEmpty()) {
                val info = attributes(file) ?: continue
                if (!info.isRegularFile) continue
                newest = maxOf(newest, info.lastModifiedTime().toMillis())
                items += LogListRow.Item(file, info.size())
            }
            if (items.isNotEmpty()) cars += Folder(entry.name, newest, items)
        }
    }
    val rows = ArrayList<LogListRow>()
    var bytes = 0L
    var count = 0
    fun append(items: List<LogListRow.Item>) {
        rows.addAll(items.sortedByDescending { it.file.name })
        count += items.size
        bytes += items.sumOf { it.bytes }
    }
    cars.sortWith(compareByDescending<Folder> { it.newest }.thenBy { it.name })
    for (car in cars) {
        rows += LogListRow.Head(title(car.name), car.files.size)
        append(car.files)
    }
    if (loose.isNotEmpty()) {
        if (cars.isNotEmpty()) rows += LogListRow.Head("Без машины и общие журналы", loose.size)
        append(loose)
    }
    return LogListing(rows, count, bytes)
}

/** The heading of a car's folder: its model when the base knows the ROM ID, and the ID itself. */
private fun carFolderTitle(ctx: android.content.Context, folder: String): String =
    if (folder == com.o2z.subidash.light.service.LogDirs.NO_ECU) "Блок двигателя не ответил"
    else com.o2z.subidash.light.ssm.EcuIds.car(ctx, folder)?.let { "$it · $folder" } ?: "ЭБУ $folder"

private class LiveRow(val icon: androidx.compose.ui.graphics.vector.ImageVector, val name: String, val value: String?, val unit: String)

/** One block of «Текущие значения»: a header with the group's icon, then the rows divided by thin lines. */
@Composable
private fun LiveGroup(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, tint: androidx.compose.ui.graphics.Color, rows: List<LiveRow>) {
    Column(
        Modifier.fillMaxWidth().clip(Rounded).background(C.CardHi)
            .border(1.dp, C.Border, Rounded).padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).clip(androidx.compose.foundation.shape.CircleShape).background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(10.dp))
            T(title, 15.sp, weight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        rows.forEachIndexed { i, r ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(C.Border.copy(alpha = 0.6f)))
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(r.icon, null, tint = C.Sub, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                FitText(r.name, LocalCar.current.secondary, Modifier.weight(1f), C.Sub)
                T(r.value ?: "—", 15.sp, if (r.value == null) C.Sub else C.Text, weight = androidx.compose.ui.text.font.FontWeight.Medium)
                if (r.unit.isNotEmpty() && r.value != null) {
                    Spacer(Modifier.width(4.dp))
                    T(r.unit, 12.sp, C.Sub)
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen() {
    var tab by remember { mutableIntStateOf(0) }
    var showSensorSettings by remember { mutableStateOf(Repo.settings.showSensorSettings) }
    val tabs = remember(showSensorSettings) { settingsTabs(showSensorSettings) }
    // Back from a tab goes to the first one, then out; it was out to Home at once
    androidx.activity.compose.BackHandler(enabled = tab != 0) { tab = 0 }
    Column(Modifier.fillMaxSize()) {
        // Equal-width tabs keep the settings navigation visually consistent.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tabs.forEachIndexed { i, t ->
                Chip(t.title, tab == i, { tab = i }, t.icon, Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.weight(1f)) {
            when (tabs[tab].id) {
                "look" -> AppearanceSettings()
                "car" -> CarAdapterSettings()
                "features" -> FeatureSettings()
                "sensors" -> ExtraSensorSettings()
                else -> SystemSettings { showSensorSettings = it }
            }
        }
    }
}


/** A tab of the settings, in the order the driver looks for them. */
class SettingsTab(val id: String, val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

val SETTINGS_TABS = listOf(
    SettingsTab("look", "Внешний вид", Lucide.Palette),
    SettingsTab("car", "Машина и адаптер", Lucide.Plug),
    SettingsTab("features", "Функции", Lucide.ToggleRight),
    SettingsTab("system", "Система", Lucide.Cog),
    SettingsTab("sensors", "Датчики и экраны", Lucide.Cpu),
)

/** The advanced hardware settings are available only after enabling them in «Разработчик». */
fun settingsTabs(showSensorSettings: Boolean): List<SettingsTab> =
    if (showSensorSettings) SETTINGS_TABS else SETTINGS_TABS.filterNot { it.id == "sensors" }

/** A heading inside a settings panel, with the room above it. */
@Composable
internal fun SettingsSection(title: String) {
    Spacer(Modifier.height(16.dp))
    val p = C.palette
    T(
        p.titled(title), 16.sp, C.titleColor(C.Violet), androidx.compose.ui.text.font.FontWeight.SemiBold,
        Modifier.fillMaxWidth().then(p.titleBand?.let { Modifier.background(it).padding(horizontal = 8.dp, vertical = 3.dp) } ?: Modifier),
        tracking = if (p.titleTracking > 0f) androidx.compose.ui.unit.TextUnit(p.titleTracking, androidx.compose.ui.unit.TextUnitType.Em) else androidx.compose.ui.unit.TextUnit.Unspecified,
    )
    Spacer(Modifier.height(8.dp))
}

/** «Единицы расстояния»: only what is shown changes, see [com.o2z.subidash.light.data.DistanceUnits]. */
@Composable
private fun DistanceUnitChooser() {
    val s = com.o2z.subidash.light.data.Repo.settings
    val miles = com.o2z.subidash.light.data.DistanceUnits.miles
    T("Единицы расстояния", 15.sp)
    SettingHint("Скорость, пробег, запас хода и расход. Топливо в литрах, давление и температура не меняются. Логи всегда в километрах")
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip("Километры", !miles, { s.distanceUnit = com.o2z.subidash.light.data.DistanceUnits.KM })
        Chip("Мили", miles, { s.distanceUnit = com.o2z.subidash.light.data.DistanceUnits.MI })
    }
}

/** «Внешний вид»: what the driver sees of the app. Left: the look; right: the screen's size and what is on it. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun AppearanceSettings() {
    Row(Modifier.fillMaxSize()) {
        Panel(Modifier.weight(1f).fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            PanelTitle(Lucide.Palette, "Язык и тема")
            Spacer(Modifier.height(12.dp))
            LanguageRow()
            Spacer(Modifier.height(12.dp))
            T("Тема", 15.sp)
            SettingHint("Оформление всего приложения. Кнопка с палитрой есть и в верхней строке")
            Spacer(Modifier.height(6.dp))
            UiThemeChooser()
            Spacer(Modifier.height(8.dp))
            Spacer(Modifier.height(14.dp))
            AccentSection()
            SettingsSection("Логотип и заставка")
            BrandSettings()
            SettingsSection("Кнопки запуска")
            ShortcutSettings()
        }
        Spacer(Modifier.width(12.dp))
        Panel(Modifier.weight(1f).fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            PanelTitle(Lucide.Monitor, "Экран")
            Spacer(Modifier.height(12.dp))
            ScreenSizeSettings()
            Spacer(Modifier.height(14.dp))
            val keepOn by Repo.keepScreenOn.collectAsStateWithLifecycle()
            SegSwitch(0, 1, "Не гасить экран", "Пока приложение на экране, телефон или планшет не засыпает и не блокируется, как с навигатором", keepOn) {
                Repo.settings.keepScreenOn = it
            }
            SettingsSection("Единицы")
            DistanceUnitChooser()
            SettingsSection("Меню и панели")
            var menu by remember { mutableStateOf(false) }
            T("Меню", 15.sp)
            SettingHint("Порядок экранов, что скрыть. Это же открывает долгое нажатие на меню")
            Spacer(Modifier.height(6.dp))
            Chip("Настроить меню", false, { menu = true }, Lucide.ListChecks)
            if (menu) MenuEditorDialog { menu = false }
            Spacer(Modifier.height(14.dp))
            val navPos by Repo.navPosition.collectAsStateWithLifecycle()
            T("Панель навигации", 15.sp)
            Spacer(Modifier.height(6.dp))
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("left" to "Слева", "right" to "Справа", "top" to "Сверху", "bottom" to "Снизу").forEach { (k, l) ->
                    Chip(l, navPos == k, { Repo.settings.navPosition = k })
                }
            }
            Spacer(Modifier.height(10.dp))
            val navStyle by Repo.navStyle.collectAsStateWithLifecycle()
            T("Вид панели", 15.sp)
            SettingHint("«Без подписей» оставляет одни значки. «Автоскрытие» убирает панель и кнопку: тап по центру края показывает кнопку на 10 секунд, тап по ней открывает панель поверх экрана (она прячется сама), тап по левому верхнему углу, где модель и логотип, открывает панель сразу")
            Spacer(Modifier.height(6.dp))
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("normal" to "Обычная", "icons" to "Без подписей", "auto" to "Автоскрытие").forEach { (k, l) ->
                    Chip(l, navStyle == k, { Repo.settings.navStyle = k })
                }
            }
            Spacer(Modifier.height(14.dp))
            MiniPlayerSetting()
            Spacer(Modifier.height(14.dp))
            // the bars are also edited by a long press on them; here without having to find that out
            var barEditor by remember { mutableStateOf("") }
            T("Верхняя и нижняя панели", 15.sp)
            SettingHint("Какие показатели выводить. Это же открывает долгое нажатие на панель")
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("Верхняя панель", false, { barEditor = "top" })
                Chip("Нижняя панель", false, { barEditor = "bottom" })
            }
            if (barEditor == "top") TopBarEditorDialog { barEditor = "" }
            if (barEditor == "bottom") BottomBarEditorDialog { barEditor = "" }
            Spacer(Modifier.height(14.dp))
            CarouselSettings()
            Spacer(Modifier.height(14.dp))
        }
    }
}

/** What the fuel count goes by: its own section of «Машина и адаптер». */
@Composable
internal fun FuelSettings() {
    val s = Repo.settings
    var tank by remember { mutableStateOf(fmt(s.tankL, 0)) }
    var price by remember { mutableStateOf(fmt(s.pricePerL, 1)) }
    var currency by remember { mutableStateOf(s.currency) }
    var k by remember { mutableStateOf(fmt(s.fuelK, 3)) }
    var cc by remember { mutableStateOf(s.injectorCc.takeIf { it > 0 }?.toString() ?: "") }
    var dead by remember { mutableStateOf(s.injectorDeadMs.takeIf { it > 0f }?.let { fmt(it.toDouble(), 2) } ?: "") }
    var left by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Field("Объём бака, л (0 — не учитывать)", tank) { tank = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { Field("Цена топлива за литр", price) { price = it } }
            Box(Modifier.width(120.dp)) {
                OutlinedTextField(
                    value = currency, onValueChange = { currency = it.take(6) }, singleLine = true,
                    label = { FieldLabel("Валюта") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = C.Text, unfocusedTextColor = C.Text,
                        focusedBorderColor = C.Purple, unfocusedBorderColor = C.Border,
                    ),
                )
            }
        }
        Field("Коэффициент расхода (калибровка)", k) { k = it }
        // the fuel count without a MAF (an old ECU that doesn't give it) goes by the injection time
        Field(
            // 380/260 are the Subaru's own; another car's size the driver has to know
            if (com.o2z.subidash.light.data.CarKind.other.collectAsStateWithLifecycle().value) "Форсунки, cc/мин (для расхода без MAF; впишите свои)"
            else "Форсунки, cc/мин (пусто — штатные 380 у турбо, 260 у атмо)", cc,
        ) { t -> cc = t.filter { it.isDigit() }.take(4) }
        // as in the Link's injector setup: the time at 14 V, the app follows the battery voltage by itself
        Field("Время открытия форсунок, мс (пусто — 0,6 при 14 В)", dead) { t -> dead = t.filter { it.isDigit() || it == '.' || it == ',' }.take(5) }
        Field("Сейчас в баке, л (если знаете точно)", left) { left = it }
    }
    Spacer(Modifier.height(14.dp))
    ActionButton("Сохранить", true) {
        tank.toD()?.let { s.tankL = it }
        price.toD()?.let { s.pricePerL = it }
        s.currency = currency
        k.toD()?.let { if (it in 0.7..1.4) s.fuelK = it }
        s.injectorCc = cc.toIntOrNull()?.takeIf { it in 100..3000 } ?: 0
        s.injectorDeadMs = dead.toD()?.toFloat()?.takeIf { it in com.o2z.subidash.light.service.FuelCalc.DEAD_RANGE } ?: 0f
        left.toD()?.let { s.fuelAtRefillL = it; s.usedSinceRefillL = 0.0; left = "" }
        Repo.touch()
        saved = "Сохранено"
    }
    Spacer(Modifier.height(8.dp))
    T(saved, 13.sp, C.Green)
}

/** «Система»: how the app lives on the unit, its copy and version, the exchange log for reports. */
@Composable
private fun SystemSettings(onShowSensorSettingsChanged: (Boolean) -> Unit) {
    val s = Repo.settings
    val init by Repo.ecuInit.collectAsStateWithLifecycle()
    val msg by Repo.linkMessage.collectAsStateWithLifecycle()
    var caps by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxSize()) {
        // EXPERIMENTAL (0.57-ui.6): both blocks of «Система» share the width equally
        Panel(Modifier.weight(1f).fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            PanelTitle(Lucide.Cog, "Система")
            Spacer(Modifier.height(12.dp))
            val ctx = androidx.compose.ui.platform.LocalContext.current
            var home by remember { mutableStateOf(isDefaultHome(ctx)) }
            SegSwitch(0, 1, "Главный экран магнитолы", "Открывать SubiDash Light кнопкой «Домой» вместо штатного лаунчера", home) {
                setDefaultHome(ctx, it); home = isDefaultHome(ctx)
            }
            Spacer(Modifier.height(14.dp))
            BackgroundSettings()
            SettingsSection("Звук")
            SoundSettings()
            Spacer(Modifier.height(14.dp))
            T("Мини-карта открывает", 15.sp)
            T("Приложение, которое запускается по нажатию на мини-карту", 11.sp, C.Sub)
            Spacer(Modifier.height(6.dp))
            MapAppChooser()
            Spacer(Modifier.height(14.dp))
            BackupSettings()
        }
        Spacer(Modifier.width(12.dp))
        Panel(Modifier.weight(1f).fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            UpdateSettings(onShowSensorSettingsChanged)
            Spacer(Modifier.height(10.dp))
            SettingsSection("Журнал обмена")
            ExchangeLogSettings()
            SettingsSection("Автомобиль и ЭБУ")
            val (carT, carS) = rememberCarHeader()
            InfoRow("Автомобиль", "$carT · $carS")
            if (com.o2z.subidash.light.data.CarKind.other.collectAsStateWithLifecycle().value && init == null) {
                // another car has no SSM ids: what OBD-II mode 09 told instead
                InfoRow("VIN", Repo.vin.collectAsStateWithLifecycle().value.ifEmpty { "—" })
                InfoRow("Блок двигателя (OBD)", Repo.obdEcu.collectAsStateWithLifecycle().value.ifEmpty { "—" })
            } else {
                InfoRow("SSM ID", init?.ssmId ?: "—")
                InfoRow("ROM ID", init?.romId ?: "—")
            }
            if (init != null && EcuCaps.hidden(LocalContext.current).isNotEmpty()) {
                Chip("ЭБУ скрывает датчики? (старые JECS)", false, { caps = true }, Lucide.EyeOff)
                if (caps) EcuCapsDialog { caps = false }
            }
            InfoRow("Связь", msg)
            InfoRow("Источник скорости", Repo.live.collectAsStateWithLifecycle().pick { it.speedSourceLabel })
            InfoRow("Поправка пробега по GPS", fmt(s.speedK, 3))
            InfoRow("Коэффициент расхода", fmt(s.fuelK, 3))
            Spacer(Modifier.height(14.dp))
            T(
                "Расход считается по MAF с учётом топливных коррекций. Коэффициент уточняется автоматически " +
                    "при заправках до полного бака. Если ЭБУ не передаёт уровень топлива, остаток считается от последней заправки.",
                13.sp, C.Sub,
            )
        }
    }
}


/** Where the mini player goes, or none. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MiniPlayerSetting() {
    val where by Repo.miniPlayer.collectAsStateWithLifecycle()
    T("Мини-плеер", 15.sp)
    SettingHint("Что играет и кнопки на всех экранах, кроме «Медиа» и тех, где включена карточка «Плеер»")
    Spacer(Modifier.height(6.dp))
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("bottom" to "Снизу", "top" to "Сверху", "off" to "Выключен").forEach { (k, l) ->
            Chip(l, where == k, { Repo.settings.miniPlayer = k })
        }
    }
}

/** Manual backup to a file the user picks, restore from one, and the daily automatic copy. */
@Composable
private fun BackupSettings() {
    val s = Repo.settings
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var auto by remember { mutableStateOf(s.autoBackup) }
    var msg by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var restoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var restoring by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val restoreScope = androidx.compose.runtime.rememberCoroutineScope()
    val backupScope = androidx.compose.runtime.rememberCoroutineScope()
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri == null || saving) return@rememberLauncherForActivityResult
        failed = false
        saving = true
        msg = "Создаю резервную копию…"
        backupScope.launch {
            val result = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO) {
                    (ctx.contentResolver.openOutputStream(uri) ?: throw java.io.IOException("Не удалось создать файл резервной копии"))
                        .use { com.o2z.subidash.light.data.Backup.write(ctx, it) }
                }
            }
            saving = false
            msg = result.fold(
                onSuccess = { "Копия сохранена" },
                onFailure = {
                    com.o2z.subidash.light.ssm.SsmTrace.log("backup: $it")
                    failed = true
                    "Не удалось сохранить: ${com.o2z.subidash.light.data.Failure.text(it)}"
                },
            )
        }
    }
    val open = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri -> restoreUri = uri }

    T("Резервная копия", 15.sp)
    SettingHint("Поездки, заправки, калибровка, раскладки экранов, свои дизайны и настройки в одном файле.")
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(if (saving) "Создаю копию…" else "Сохранить копию…", false, { if (!saving && !restoring) save.launch(com.o2z.subidash.light.data.Backup.suggestedName()) })
        Chip("Восстановить из файла…", false, { if (!saving && !restoring) open.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) })
    }
    if (msg.isNotEmpty()) T(msg, 12.sp, if (failed) C.Orange else C.Green)
    SegSwitch(0, 1, "Автокопия раз в сутки", "В папку Download/SubiDash Light, хранятся последние 7", auto, status = "Последняя: ${com.o2z.subidash.light.data.Backup.lastAutoText()}") {
        auto = it; s.autoBackup = it
    }
    restoreUri?.let { uri ->
        CarAlertDialog(
            onDismissRequest = { if (!restoring) restoreUri = null },
            title = { Text("Восстановить из копии?") },
            text = { Text(if (restoring) "Восстанавливаю данные. Не закрывайте приложение до завершения." else "Текущие поездки, заправки и настройки заменятся данными из файла. Приложение перезапустится.") },
            confirmButton = {
                androidx.compose.material3.TextButton({
                    if (restoring) return@TextButton
                    val selected = uri
                    failed = false
                    restoring = true
                    msg = "Восстанавливаю копию…"
                    restoreScope.launch {
                        val result = com.o2z.subidash.light.service.runSuspendCatching {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                (ctx.contentResolver.openInputStream(selected) ?: throw java.io.IOException("Не удалось открыть резервную копию"))
                                    .use { com.o2z.subidash.light.data.Backup.restore(ctx, it) } ?: ""
                            }
                        }
                        restoring = false
                        restoreUri = null
                        msg = result.getOrElse {
                            com.o2z.subidash.light.ssm.SsmTrace.log("restore: $it")
                            failed = true
                            "Не удалось восстановить: ${com.o2z.subidash.light.data.Failure.text(it)}"
                        }
                    }
                }, enabled = !restoring) { Text(if (restoring) "Восстанавливаю…" else "Восстановить") }
            },
            dismissButton = { if (!restoring) androidx.compose.material3.TextButton({ restoreUri = null }) { Text("Отмена") } },
        )
    }
}

/** Background work and autostart, with the system permissions they depend on. */
@Composable
private fun BackgroundSettings() {
    val s = Repo.settings
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var bg by remember { mutableStateOf(s.backgroundWork) }
    var auto by remember { mutableStateOf(s.autostartService) }
    var app by remember { mutableStateOf(s.autostartApp) }
    var music by remember { mutableStateOf(s.musicOnStart) }
    // re-read the system permissions when coming back from the system settings screens
    var resumed by remember { mutableIntStateOf(0) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumed++ }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    val overlay = remember(resumed) { android.provider.Settings.canDrawOverlays(ctx) }
    val unrestricted = remember(resumed) {
        ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    }

    T("Фон и автозапуск", 15.sp)
    Spacer(Modifier.height(6.dp))
    // one Material 3 segmented block
    Column(verticalArrangement = Arrangement.spacedBy(SegGap)) {
        SegSwitch(0, 4, "Работать в фоне", "Опрос ЭБУ, расход, поездки и логи продолжаются, когда приложение свёрнуто или открыто другое", bg) {
            bg = it; s.backgroundWork = it
        }
        SegSwitch(1, 4, "Запускать при включении", "Служба стартует при включении магнитолы или телефона и после сна (ACC)", auto) {
            auto = it; s.autostartService = it
        }
        SegSwitch(2, 4, "Открывать приложение при включении", "Показывать приборы сразу после включения", app) {
            app = it; s.autostartApp = it
        }
        SegSwitch(3, 4, "Включать музыку при запуске", "При включении магнитолы и при открытии приложения играет то, что выбрано в Медиа: USB, Bluetooth, радио или плеер", music) {
            music = it; s.musicOnStart = it
        }
    }
    Spacer(Modifier.height(6.dp))
    if (app && !overlay) {
        T("Для автооткрытия Android требует разрешение «Поверх других приложений».", 12.sp, C.Orange)
        Spacer(Modifier.height(4.dp))
        Chip("Разрешить", false, {
            ctx.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${ctx.packageName}".toUri())
            )
        })
        Spacer(Modifier.height(8.dp))
    }
    if ((auto || app) && com.o2z.subidash.light.service.Fyt.present(ctx)) {
        // FYT firmware (Teyes and others) stops third-party apps when it goes to sleep: nothing wakes them but the
        // driver, the launcher, or the firmware's own autostart list
        SettingHint("Если после сна магнитолы приложение не запускается само: в настройках магнитолы «Батарея» → «Управление " +
            "автозапуском» включите для SubiDash Light «автозапуск» и «вторичный запуск», а «Закрыть приложение после " +
            "блокировки экрана» выключите. Самый надёжный вариант — включить выше «Главный экран магнитолы»: " +
            "после сна магнитола всегда открывает главный экран.")
        Spacer(Modifier.height(8.dp))
    }
    if (bg && !unrestricted) {
        SettingHint("Система может останавливать приложение в фоне для экономии батареи (актуально для телефонов).")
        Spacer(Modifier.height(4.dp))
        Chip("Не ограничивать", false, {
            runCatching {
                ctx.startActivity(
                    android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${ctx.packageName}".toUri())
                )
            }
        })
    }
}

@Composable
private fun InfoRow(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        T(k, 14.sp, C.Sub, modifier = Modifier.weight(1f))
        T(v, 14.sp)
    }
}

@Composable
private fun Field(label: String, value: String, text: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        label = { FieldLabel(label) },
        // numbers by default; the plate needs letters (capitals, as on a real plate)
        keyboardOptions = if (text) KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters)
        else KeyboardOptions(keyboardType = KeyboardType.Decimal),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = C.Text, unfocusedTextColor = C.Text,
            focusedBorderColor = C.Purple, unfocusedBorderColor = C.Border,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun String.toD(): Double? = replace(',', '.').trim().toDoubleOrNull()

/** Every optional feature can be switched off by whoever does not need it. */
@Composable
private fun FeatureSettings() {
    val s = Repo.settings
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Repo.featureVersion.collectAsStateWithLifecycle().value
    // a row of a Material 3 segmented block: [i] of [n]
    @Composable
    fun F(id: String, title: String, sub: String, i: Int = 0, n: Int = 1) = SegSwitch(i, n, title, sub, s.feature(id)) { s.setFeature(id, it) }
    var shift by remember { mutableStateOf(s.shiftLight) }
    var rpm by remember { mutableStateOf(s.shiftRpm.toString()) }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel(Modifier.weight(1f).fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            PanelTitle(Lucide.HeartPulse, "Защита мотора и предупреждения")
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(SegGap)) {
                F("knock", "IAM и детонация", "Следить за IAM, FBKC, FLKC (читаются дополнительно, если есть в прошивке) и предупреждать о плохом бензине. После сброса ЭБУ и на малой нагрузке не пугает зря", 0, 12)
                F("turbo", "Турботаймер", "Сколько подождать на холостых перед выключением после нагрузки (только турбо)", 1, 12)
                F("warmup", "Прогрев", "Предупреждать о высоких оборотах, полном газе или наддуве на холодном масле", 2, 12)
                F("boost", "Наддув", "Перенаддув, отсечка топлива, недодув против обычного для машины, бедная смесь под наддувом (только турбо)", 3, 12)
                F("mixture", "Смесь и коррекции", "Подсос воздуха, богатая или бедная смесь, датчик состава смеси не работает, форсунки на пределе", 4, 12)
                F("idle", "Холостой ход", "Плавающие, высокие или низкие обороты прогретого мотора, AVCS не возвращается, слабое разрежение", 5, 12)
                F("cooling", "Охлаждение", "Горячо от 102°, перегрев от 105°, горячо на скорости, не включаются вентиляторы, резкий рост ОЖ, термостат", 6, 12)
                F("atf", "АКПП: ATF и гидротрансформатор", "Перегрев ATF, странный датчик, проскальзывание блокировки, аварийный режим на третьей", 7, 12)
                F("awd", "Полный привод и шины", "Передние и задние колёса крутятся с разной скоростью (разный износ или давление)", 8, 12)
                F("battAlert", "Аккумулятор", "Разряжен на стоянке (ниже 12,2 В), слабый пуск (ниже 9,6 В), долго не восстанавливается после пуска", 9, 12)
                F("altAlert", "Генератор", "Не заряжает (ниже 12,6 В, или с пуска ни разу не было 13,6 В) или перезаряд (выше 15 В). 12,5–13 В на ходу у Subaru 2001–2008 норма: умная зарядка", 10, 12)
                F("service", "Напоминания о ТО", "Раз в день при поездке, если подошёл срок по пробегу или дате", 11, 12)
            }
            Spacer(Modifier.height(14.dp))
            ThermostatSetting()
        }
        Panel(Modifier.weight(1f).fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            PanelTitle(Lucide.Timer, "Датчики и экраны")
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // the G-meter's «Обнулить» stays right under it: then it is a block of its own, the screens another
                val cal = s.feature("motion")
                Column(verticalArrangement = Arrangement.spacedBy(SegGap)) {
                    F("motion", "G-метр", "Перегрузки по акселерометру магнитолы, датчику VDC или GPS", 0, if (cal) 1 else 4)
                    if (cal) { Spacer(Modifier.height(10.dp - SegGap)); MotionCalibration(); Spacer(Modifier.height(10.dp - SegGap)) }
                    val o = if (cal) 0 else 1
                    val n = if (cal) 3 else 4
                    F("sensors", "Экран «Датчики»", "Все параметры ЭБУ из базы RomRaider", o, n)
                    F("health", "Экран «Мониторинг»", "Мотор, ТО и журнал предупреждений (сами предупреждения настраиваются слева)", o + 1, n)
                    F("mine", "Экран «Мой экран»", "Свой экран из любых карточек; выключите, если хватает главного", o + 2, n)
                }
                F("minmax", "Мин/макс за поездку на виджетах", "Справа от значения на карточках и метками на полосах и шкалах тахометра/спидометра")
                    var fine by remember { mutableStateOf(false) }
                    FoldRow("Тонкая настройка", "Опрос ЭБУ и АКПП, легенда мин/макс, цвет предупреждений", fine) { fine = !fine }
                    if (fine) Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        // SSM only (the fast poll, the transmission unit): another make has neither
                        if (!com.o2z.subidash.light.data.CarKind.other.collectAsStateWithLifecycle().value) TcuRateSetting()
                        if (s.feature("minmax")) {
                            Box(Modifier.fillMaxWidth().clip(Rounded).background(C.CardHi).padding(10.dp)) { MinMaxLegend() }
                            ExtremaButton(com.o2z.subidash.light.data.ExtremaGroup.CARDS)
                        }
                        WarnColorSetting()
                    }
                SegSwitch(0, 1, "Лампа переключения передач", "Полоса заполняется с 70 % порога. При достижении порога мигает рамка.", shift) { shift = it; s.shiftLight = it }
                if (shift) NumberField("Порог, об/мин (EJ20 турбо ~6300, EJ25 атмо ~5800)", rpm) {
                    rpm = it; it.toIntOrNull()?.takeIf { v -> v in 2000..9000 }?.let { v -> s.shiftRpm = v }
                }
            }
        }
    }
}

/**
 * «Звук» in «Система»: the buttons' click, the player's sound, the warnings' beep, access to the other players' sessions.
 * Each takes effect at once.
 */
@Composable
internal fun SoundSettings() {
    val s = Repo.settings
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var sound by remember { mutableStateOf(s.buttonSound) }
    var beep by remember { mutableStateOf(s.alertBeep) }
    var eq by remember { mutableStateOf(false) }
    // the click after the change: switching the sound off is silent
    SegSwitch(0, 1, "Звук кнопок", "Щелчок при нажатии кнопок, музыка не приглушается", sound) { sound = it; s.buttonSound = it }
    Spacer(Modifier.height(10.dp))
    Chip("Звук плеера (эквалайзер)", false, { eq = true }, Lucide.SlidersHorizontal)
    if (eq) SoundDialog { eq = false }
    Spacer(Modifier.height(10.dp))
    SegSwitch(0, 1, "Сигнал предупреждений", "Общий выключатель звука для всех групп предупреждений", beep) {
        beep = it; s.alertBeep = it
        if (it && !s.demo) com.o2z.subidash.light.service.Alerts.beep()
    }
    AlertGroupButton()
    Spacer(Modifier.height(12.dp))
    MediaAccessRow()
}

/** Which columns the CSV log gets; takes effect at once (a new file is started). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun LogColumnsDialog(onClose: () -> Unit) {
    var off by remember { mutableStateOf(Repo.settings.logOff) }
    val offered = com.o2z.subidash.light.service.LogColumns.offered()
    val groups = remember { columnGroups(offered, pickerFrame(), Repo.settings.gearbox != "mt") }
    CarAlertDialog(
        onDismissRequest = onClose, textScrolls = false,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.FileText, null, tint = C.Violet, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
                T("Что писать в лог", 20.sp, weight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            }
        },
        text = {
            Column(Modifier.cueScroll(C.DialogHi), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingHint("Время пишется всегда. Отмеченные параметры ЭБУ с экрана «Датчики» добавляются в конец. Новый выбор начинает новый файл.")
                // one tap: the tuner's usual set and nothing else (a short file the tuner reads at a glance)
                val keys = offered.map { it.key }
                val turbo by Repo.carTurbo.collectAsStateWithLifecycle()
                val tuner = com.o2z.subidash.light.service.LogColumns.tunerKeys(keys, turbo, Repo.settings.gearbox != "mt")
                val tunerOn = keys.filter { it !in off } == tuner
                Chip("Лог для настройщика", tunerOn, {
                    off = off - tuner.toSet() + (keys - tuner.toSet()); Repo.settings.logOff = off
                }, Lucide.Wrench)
                if (tunerOn) SettingHint("Как снять полезный лог: прогретый мотор, минута на холостых. Затем разгон в пол на 3-й или 4-й передаче " +
                    "от 2500 об/мин до отсечки (около 10 с) и разгон на половине газа 6–7 с. AFR пишется в единицах AFR, наддув в барах.")
                groups.forEach { (g, cols) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val icon = when (g) {
                            "Двигатель" -> Lucide.Gauge
                            "Топливо" -> Lucide.Fuel
                            "Зажигание и детонация" -> Lucide.Zap
                            "Наддув" -> Lucide.Fan
                            "GPS" -> Lucide.Satellite
                            "АКПП" -> Lucide.Cog
                            else -> Lucide.Droplets
                        }
                        Icon(icon, null, tint = C.Violet, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        T(g, 15.sp, weight = androidx.compose.ui.text.font.FontWeight.Medium, modifier = Modifier.weight(1f))
                        val allOn = cols.none { it.key in off }
                        T(if (allOn) "убрать все" else "все", 12.sp, C.Violet, modifier = Modifier.clickable {
                            off = if (allOn) off + cols.map { it.key } else off - cols.map { it.key }.toSet()
                            Repo.settings.logOff = off
                        })
                    }
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        cols.forEach { c ->
                            val on = c.key !in off
                            Chip(c.title, on, { off = if (on) off + c.key else off - c.key; Repo.settings.logOff = off },
                                icon = if (on) Lucide.Check else Lucide.Plus)
                        }
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClose) { Text("Готово", color = C.Violet) } },
        containerColor = C.Card, titleContentColor = C.Text, textContentColor = C.Text,
    )
}

/** How often the transmission unit is read, against the engine: the K-line is slow, the engine data matter more. */
@Composable
private fun TcuRateSetting() {
    val s = Repo.settings
    var every by remember { mutableIntStateOf(s.tcuEvery) }
    var atf by remember { mutableStateOf(s.tcuAtfOnly) }
    val ecu by Repo.ecuInit.collectAsStateWithLifecycle()
    val rom = ecu?.romId ?: s.lastRomId
    val sti = com.o2z.subidash.light.service.FastPollPolicy.needsOptIn(rom)
    var gentle by remember { mutableStateOf(s.gentleKLine) }
    Column {
        SegSwitch(0, 1, "Щадящий опрос (K-Line)", "Короткие запросы к ЭБУ с паузами. Данные обновляются реже. Прежняя настройка быстрого опроса вернётся при следующем подключении после выключения режима.", gentle) {
            gentle = it
            s.gentleKLine = it
        }
        if (!gentle) {
            Spacer(Modifier.height(10.dp))
            var fast by remember(rom) { mutableStateOf(s.fastPollFor(rom)) }
            SegSwitch(0, 1, "Быстрый опрос (K-Line)", "ЭБУ сам шлёт данные без запросов, как fast poll в RomRaider: в 3 раза чаще. " +
                "Если ЭБУ так не умеет, приложение само вернётся к обычному опросу", fast) {
                fast = it
                if (sti) s.stiFastPoll = it else s.fastPoll = it
            }
            if (sti) SettingHint(com.o2z.subidash.light.service.FastPollPolicy.NOTICE)
        }
        Spacer(Modifier.height(10.dp))
        LampNotesButton()
        Spacer(Modifier.height(10.dp))
        T("Опрос АКПП", 15.sp)
        SettingHint("Каждый N-й опрос двигателя (при быстром опросе: раз в N × 0,25 с). Реже — быстрее обновляются данные ЭБУ (K-Line медленная).")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(3 to "каждый 3-й", 10 to "10-й", 30 to "30-й").forEach { (n, l) -> Chip(l, every == n, { every = n; s.tcuEvery = n }) }
        }
        Spacer(Modifier.height(6.dp))
        SegSwitch(0, 1, "Только температура ATF", "Читать с АКПП лишь ATF и селектор: запрос короче, двигатель опрашивается чаще", atf) {
            atf = it; s.tcuAtfOnly = it
        }
    }
}

/**
 * «Карусель»: the screens a sideways swipe goes through, so a driver without buttons on the wheel can flick from
 * the dashboard to the music and back instead of aiming at the menu. Up to four, in the order picked.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CarouselSettings() {
    val saved by Repo.carousel.collectAsStateWithLifecycle()
    val showFirmware by Repo.showEcuFirmware.collectAsStateWithLifecycle()
    val list = if (showFirmware) saved else saved - Screen.EcuFirmware.name
    T("Карусель экранов", 15.sp)
    SettingHint("Свайп влево или вправо по экрану листает выбранные экраны по кругу. Меню слева остаётся. " +
        "Отметьте от двух до четырёх экранов в нужном порядке; ничего не отмечено, карусель выключена")
    Spacer(Modifier.height(6.dp))
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip("Выключена", list.size < 2, { Repo.settings.carousel = emptyList() })
        Screen.entries.filter { it != Screen.Settings && it != Screen.Video && it.developerAllowed(showFirmware) }.forEach { sc ->
            val i = list.indexOf(sc.name)
            Chip(if (i >= 0) "${i + 1}. ${sc.title}" else sc.title, i >= 0, {
                Repo.settings.carousel = if (i >= 0) list - sc.name else if (list.size < 4) list + sc.name else list
            }, sc.icon)
        }
    }
    if (list.size == 1) T("Отметьте ещё хотя бы один экран", 11.sp, C.Orange)
}

/** «Цвет предупреждений»: what everything over its warning line is drawn in (see [WarnColor]). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WarnColorSetting() {
    var picked by remember { mutableLongStateOf(WarnColor.current) }
    Column {
        T("Цвет предупреждений", 15.sp)
        SettingHint("Кольцо вокруг прибора, значок и цифры, когда значение выходит за порог")
        Spacer(Modifier.height(6.dp))
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WarnColor.choices.forEach { (v, name) ->
                Row(
                    Modifier.clip(Rounded).background(if (picked == v) C.Purple.copy(alpha = 0.3f) else C.CardHi)
                        .clickable { picked = v; WarnColor.set(v) }.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(14.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(if (v == 0L) C.Orange else androidx.compose.ui.graphics.Color(v)))
                    Spacer(Modifier.width(6.dp))
                    T(name, 13.sp, if (picked == v) C.Text else C.Sub)
                }
            }
        }
    }
}

/**
 * «Термостат»: with a colder one than the stock (TAMA 68°, 71°, 76°, the 78° some markets had) the coolant stays under
 * 80° on a winter highway. The cold-engine warning and the warm-up check go by it; overheating does not (see Warmup).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ThermostatSetting() {
    val s = Repo.settings
    var mods by remember { mutableStateOf(s.carMods) }
    T("Термостат", 15.sp)
    SettingHint("С холодным термостатом антифриз на трассе зимой держится ниже 80°. Предупреждение о холодном моторе и проверка термостата " +
        "считают прогрев по нему, перегрев считается как обычно")
    Spacer(Modifier.height(6.dp))
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        com.o2z.subidash.light.service.Warmup.CHOICES.forEach { th ->
            Chip(if (th == null) "штатный" else "$th°", mods.thermostat == th, {
                val m = mods.copy(thermostat = th)
                s.carMods = m; mods = m
            })
        }
    }
}

/**
 * «Обновление приложения»: the installed version, a look at the GitHub releases of SubiDash Light, what changed, and
 * download and install over this one. The check, the download and the install live in Updater, not here: leaving the
 * screen doesn't stop them and coming back shows the same one.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun UpdateSettings(onShowSensorSettingsChanged: (Boolean) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val s = Repo.settings
    val current = remember { com.o2z.subidash.light.data.Updater.current(ctx) }
    val st by com.o2z.subidash.light.data.Updater.state.collectAsStateWithLifecycle()
    var auto by remember { mutableStateOf(s.updateAuto) }
    val release = st.release
    val progress = st.progress
    val status = st.status
    T("Обновление приложения", 16.sp)
    Spacer(Modifier.height(6.dp))
    var versionTaps by remember { mutableIntStateOf(0) }
    var lastVersionTapAt by remember { mutableLongStateOf(0L) }
    var developerMenu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable {
            val now = android.os.SystemClock.uptimeMillis()
            versionTaps = if (now - lastVersionTapAt > 2_000L) 1 else versionTaps + 1
            lastVersionTapAt = now
            if (versionTaps >= 5) {
                versionTaps = 0
                lastVersionTapAt = 0L
                developerMenu = true
            }
        }.padding(vertical = 6.dp),
    ) {
        T("Установлена версия", 14.sp, C.Sub, modifier = Modifier.weight(1f))
        T(current, 14.sp)
    }
    if (developerMenu) {
        var showSensors by remember { mutableStateOf(s.showSensorSettings) }
        val showFirmware by Repo.showEcuFirmware.collectAsStateWithLifecycle()
        AlertDialog(
            onDismissRequest = { developerMenu = false },
            title = { T("Разработчик", 18.sp, C.Text, androidx.compose.ui.text.font.FontWeight.SemiBold) },
            text = {
                Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            T("Датчики и экраны", 14.sp)
                            T("Показывать расширенные настройки оборудования", 12.sp, C.Sub)
                        }
                        Switch(showSensors, {
                            showSensors = it
                            s.showSensorSettings = it
                            onShowSensorSettingsChanged(it)
                        }, colors = SwitchDefaults.colors(checkedTrackColor = C.Purple))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            T(Screen.EcuFirmware.title, 14.sp)
                            T("Показывать в меню редактор и запись прошивок ЭБУ", 12.sp, C.Sub)
                        }
                        Switch(showFirmware, { enabled ->
                            if (enabled) {
                                val menu = s.navMenu
                                if (Screen.EcuFirmware.name in menu.hiddenIds)
                                    s.navMenu = menu.copy(hiddenIds = menu.hiddenIds - Screen.EcuFirmware.name)
                            }
                            s.showEcuFirmware = enabled
                        }, colors = SwitchDefaults.colors(checkedTrackColor = C.Purple))
                    }
                }
            },
            confirmButton = { Chip("Готово", false, { developerMenu = false }) },
            // Material's default surface follows the platform light colour scheme, not SubiDash's
            // selected palette. Keep this popup in the same theme as the rest of the settings UI.
            containerColor = C.Sheet,
            titleContentColor = C.Text,
            textContentColor = C.Text,
        )
    }
    Spacer(Modifier.height(6.dp))
    // wraps: side by side they didn't fit the panel with a bigger system font, and the button was cut off
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip("Проверить обновления", false, { com.o2z.subidash.light.data.Updater.check(ctx) })
        release?.let {
            // a second press while it downloads only keeps showing the progress: one download per process
            Chip(when { st.cancelable -> "Скачиваю…"; progress != null && status.startsWith("Отменяю") -> "Отменяю…"; progress != null -> "Устанавливаю…"; else -> "Скачать и установить" },
                false, { com.o2z.subidash.light.data.Updater.downloadAndInstall(ctx) })
            if (st.cancelable) Chip("Отменить", false, { com.o2z.subidash.light.data.Updater.cancel() })
        }
    }
    progress?.let {
        Spacer(Modifier.height(6.dp))
        androidx.compose.material3.LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth(), color = C.Purple)
    }
    if (status.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        T(status, 13.sp, if (st.failed || status.startsWith("Не ") || status.startsWith("Связь")) C.Orange else if (release != null) C.Green else C.Sub)
    }
    release?.let { r ->
        Spacer(Modifier.height(6.dp))
        T(r.name, 13.sp)
        T(r.notes.replace(Regex("!\\[[^]]*]\\([^)]*\\)"), "").replace("**", "").trim().take(700), 11.sp, C.Sub, maxLines = 12)
    }
    Spacer(Modifier.height(6.dp))
    SegSwitch(0, 1, "Проверять обновления раз в день", "Приложение само посмотрит, нет ли новой версии, и скажет баннером. Без этого — только кнопкой выше", auto) {
        auto = it; s.updateAuto = it
    }
    SettingHint("Данные сохраняются: версии подписаны одним ключом. Обновление ставится, только если у релиза указана контрольная сумма SHA-256.")
}

/** The accelerometer's zero: was on «Замеры» → «G-метр», which the light build hasn't got. */
@Composable
private fun MotionCalibration() {
    val st by Repo.motion.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().clip(Rounded).background(C.CardHi).padding(10.dp)) {
        T(when {
            !st.hasSensor -> "В этом устройстве нет акселерометра: перегрузки считаются по скорости ЭБУ и повороту по GPS " +
                "(на SH и новее — по датчику VDC, если блок его отдаёт)."
            !st.calibrated -> "Датчик есть. Поставьте машину на ровное место и нажмите «Обнулить»: так приложение узнает, как стоит магнитола."
            else -> "Датчик откалиброван. Если переставили магнитолу или телефон — обнулите снова на ровном месте."
        }, 12.sp, C.Sub)
        if (st.hasSensor) {
            Spacer(Modifier.height(8.dp))
            ActionButton("Обнулить (машина стоит ровно)", true) { com.o2z.subidash.light.service.Motion.calibrate() }
        }
    }
}

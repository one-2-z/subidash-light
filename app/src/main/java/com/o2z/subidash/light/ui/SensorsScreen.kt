package com.o2z.subidash.light.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.ssm.RrParam
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private fun RrParam.matchesQuery(query: String): Boolean {
    if (query.isEmpty() || id.equals(query, ignoreCase = true)) return true
    val title = sensorTitle
    val alternate = if (title == name) nameEn else tr(title)
    return title.contains(query, ignoreCase = true) || alternate.contains(query, ignoreCase = true)
}

@Composable
private fun SensorTitle(row: SensorRow) {
    val p = row.param
    // At 800×480 the right exhaust cam needs a third line in Russian at the parked text size.
    T(p.sensorTitle, 14.sp, maxLines = if (p.actualCamRole != null) 3 else 2)
    row.definition?.let { T(it.label, 11.sp, if (it.caution) C.Orange else C.Sub) }
}

internal val sensorFilters = linkedMapOf("all" to "Все", "ecu" to "Двигатель", "tcu" to "АКПП",
    "sw" to "Переключатели", "ext" to "Расширенные", "own" to "Свои")

internal fun RrParam.inSensorGroup(group: String): Boolean = when (group) {
    "ecu" -> target != 2 && kind != RrParam.Kind.SWITCH
    "tcu" -> target == 2
    "sw" -> kind == RrParam.Kind.SWITCH
    "ext" -> kind == RrParam.Kind.EXT
    "own" -> desc == "свой адрес"
    else -> true
}

/**
 * Every parameter of the RomRaider logger definitions this car's units have, like a laptop logger:
 * tick what to watch on the left, see current / min / max on the right (also written to the CSV log).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SensorsScreen(full: Boolean, expand: (Boolean) -> Unit) {
    androidx.activity.compose.BackHandler(enabled = full) { expand(false) }
    val s = Repo.settings
    val avail by Repo.rrAvailable.collectAsStateWithLifecycle()
    val catalog by Repo.rrCatalog.collectAsStateWithLifecycle()
    val rows by remember { derivedStateOf { sensorRows(avail, catalog) } }
    val values by Repo.rrValues.collectAsStateWithLifecycle()
    val sample by Repo.live.collectAsStateWithLifecycle()
    val trustConflicts by Repo.rrTrustConflicts.collectAsStateWithLifecycle()
    val rrAgeTick by Repo.rrAgeTick.collectAsStateWithLifecycle()
    val polled by Repo.rrPolled.collectAsStateWithLifecycle()
    val init by Repo.ecuInit.collectAsStateWithLifecycle()
    val obd by Repo.obdMode.collectAsStateWithLifecycle()
    val watchVersion by Repo.watchVersion.collectAsStateWithLifecycle()
    // Read the selection in both the lazy item provider and its separately composed header.
    val watch by remember(s) { derivedStateOf { watchVersion; s.watchIds } }
    val ticked by remember { derivedStateOf { rows.filter { it.param.id in watch } } }
    var filter by remember { mutableStateOf("all") }
    var query by remember { mutableStateOf("") }
    val session by Repo.rrSession.collectAsStateWithLifecycle()
    val vin by Repo.vin.collectAsStateWithLifecycle()
    val definitions by Repo.defsVersion.collectAsStateWithLifecycle()
    val custom by Repo.customVersion.collectAsStateWithLifecycle()
    val rotating by Repo.rrRotating.collectAsStateWithLifecycle()
    val priorityVersion by Repo.priorityVersion.collectAsStateWithLifecycle()
    val priorities by remember(s) { derivedStateOf { priorityVersion; s.priorityIds } }
    val extrema = remember(session, vin, definitions, custom) { SensorExtrema() }
    val catalogScroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val polledById by remember { derivedStateOf { polled.groupBy { it.id } } }
    val readings by remember {
        derivedStateOf {
            rrAgeTick
            sample.timeMs
            val now = android.os.SystemClock.elapsedRealtime()
            ticked.associate { row ->
                val id = row.param.id
                row.key to row.reading(polledById[id].orEmpty(), values[id], id in trustConflicts, now)
            }
        }
    }
    val currentValues by remember {
        derivedStateOf { readings.mapNotNull { (key, reading) -> reading.value?.let { key to it } }.toMap() }
    }
    LaunchedEffect(extrema, currentValues) { extrema.include(currentValues) }

    val filters = remember(rows) {
        sensorFilters.filterKeys { key -> rows.any { it.param.inSensorGroup(key) } }
    }
    LaunchedEffect(filters) { if (filter !in filters) filter = "all" }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!full) Panel(Modifier.weight(1f).fillMaxHeight()) {
            var own by remember { mutableStateOf(false) }
            val q = query.trim().lowercase()
            val shown = remember(rows, filter, q) {
                rows.filter { it.param.inSensorGroup(filter) && it.param.matchesQuery(q) }
            }
            ListWithHead({
            PanelTitle(Lucide.ListChecks, "Все параметры ЭБУ") {
                Chip("Свой адрес", false, { own = true }, Lucide.Plus)
                Spacer(Modifier.width(6.dp))
            }
            if (own) CustomParamsDialog { own = false }
            Spacer(Modifier.height(4.dp))
            T(
                when {
                    obd -> "Машина отвечает только по стандартному OBD-II: параметров Subaru нет, а стандартных у неё ${avail.count { it.id.startsWith("OBD_") }}. " +
                        "Отметьте, что смотреть (каждый отмеченный замедляет опрос, особенно на K-Line)."
                    com.o2z.subidash.light.data.CanEcu.active -> "Спортивный ЭБУ по CAN: ${avail.size} значений из его потока и своих значений из CAN " +
                        "(Настройки, Машина и адаптер). Отметьте, что смотреть."
                    avail.any { it.externalSource == com.o2z.subidash.light.ssm.ReadingSource.MULTITRONICS } -> "Multitronics"
                    init == null -> "Список зависит от ЭБУ и его прошивки: подключитесь к машине (в демо-режиме его нет)."
                    else -> "ROM ${init?.romId}: доступно ${avail.size} (база RomRaider). Отметьте, что смотреть."
                },
                12.sp, C.Sub,
            )
            if (obd) ObdbPanel()
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                filters.forEach { (k, l) -> Chip(l, filter == k, { filter = k }) }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                label = { FieldLabel("Поиск") },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = C.Text, unfocusedTextColor = C.Text,
                    focusedBorderColor = C.Purple, unfocusedBorderColor = C.Border,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            }, state = catalogScroll) {
                items(shown, key = { it.key }) { row ->
                    val p = row.param
                    val on = p.id in watch
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable {
                                val current = s.watchIds
                                s.watchIds = if (p.id in current) current - p.id else current + p.id
                            }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(22.dp).clip(RoundedCornerShape(6.dp))
                                .background(if (on) C.Purple else C.CardHi),
                            contentAlignment = Alignment.Center,
                        ) { if (on) Icon(Lucide.Check, null, tint = C.Text, modifier = Modifier.size(16.dp)) }
                        Spacer(Modifier.width(10.dp))
                        Icon(Metrics.iconOf(p), null, tint = if (on) C.Violet else C.Sub, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            SensorTitle(row)
                            T(listOfNotNull(
                                p.id, p.nameEn.takeIf { p.sensorTitle == p.name && it != p.name && !com.o2z.subidash.light.data.I18n.english }, row.displayUnit.ifEmpty { null },
                                if (p.target == 2) "АКПП" else null,
                            ).joinToString(" · "), 11.sp, C.Sub, maxLines = 1)
                        }
                    }
                }
            }
        }
        SensorPanel(
            Modifier.weight(1.25f).fillMaxHeight(), full, expand, ticked, readings, extrema,
            rotating && init != null, priorities, catalog.isNotEmpty(),
        )
    }
}

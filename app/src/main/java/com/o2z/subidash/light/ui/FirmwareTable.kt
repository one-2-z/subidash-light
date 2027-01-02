package com.o2z.subidash.light.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.rom.*

private fun FirmwarePick.description(page: RomSheet): String {
    val field = page.fields.getValue(part)
    val cols = page.view.info.cols
    val where = if (part == RomPart.CELLS) "X ${to % cols + 1} · Y ${to / cols + 1}" else "$part ${to + 1}"
    val value = field.values?.get(to)?.toString() ?: page.view.values[0][0]
    val raw = field.raw?.get(to)?.let { "  ·  RAW $it" }.orEmpty()
    val count = count(cols)
    return (if (count > 1) "×$count  ·  " else "") + "$where  ·  $value ${field.units}$raw"
}

@Composable
internal fun FirmwareTable(state: FirmwareState, page: RomSheet) {
    val table = page.view
    val info = table.info
    var area by rememberSaveable { mutableStateOf(false) }
    var surface by rememberSaveable { mutableStateOf(false) }
    var zoom by rememberSaveable { mutableIntStateOf(100) }
    var first by rememberSaveable { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    val pick = state.pick
    val axes = remember(page) { RomKnock.from(page) }
    var pulls by remember(page, state.document) { mutableStateOf<ShownPulls?>(null) }
    var choosePeriod by remember(page, state.document) { mutableStateOf(false) }
    val overlay = pulls?.takeUnless { surface || state.dirty }
    val field = page.fields.getValue(pick?.part ?: RomPart.CELLS)
    val end = minOf(info.cols, first + 24)
    fun select(part: RomPart, index: Int) {
        if (state.busy || part !in page.fields) return
        state.pick = if (area && pick?.part == part) pick.copy(to = index) else FirmwarePick(part, index)
    }
    val title = listOfNotNull(info.name, info.units, table.x?.let { "X · ${it.name} ${it.units}" },
        table.y?.let { "Y · ${it.name} ${it.units}" }).filter { it.isNotBlank() }.joinToString("   ")
    T(I18n.raw(title), 16.sp, Modifier.horizontalScroll(rememberScrollState()), weight = FontWeight.Bold)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!surface && info.cols > 1 && info.rows > 1) {
            Chip("Откаты на карте", overlay != null, { choosePeriod = true }, enabled = !state.busy)
        }
        if (field.issue == null) {
            Chip("Изменить", pick != null, { editing = true }, enabled = pick != null && !state.busy)
        }
        if (info.cols * info.rows > 1) {
            Chip("Диапазон", area, { area = !area; state.pick = pick?.let { it.copy(from = it.to) } })
        }
        if (page.hasSurface) Chip(if (surface) "Сетка" else "3D", surface, {
            if (!surface && pick?.part != RomPart.CELLS) state.pick = null
            pulls = null
            surface = !surface
            if (!surface && pick?.part == RomPart.CELLS) first = pick.to % info.cols / 24 * 24
        })
        if (!surface) {
            if (info.cols > 24) {
                Chip("←", false, { first -= 24 }, enabled = first > 0)
                T("${first + 1}–$end / ${info.cols}", 14.sp, Modifier.align(Alignment.CenterVertically))
                Chip("→", false, { first += 24 }, enabled = end < info.cols)
            }
            Chip("−", false, { zoom -= 20 }, enabled = zoom > 80)
            Chip("$zoom%", false, { zoom = 100 })
            Chip("+", false, { zoom += 20 }, enabled = zoom < 160)
        }
    }
    field.issue?.let { T(I18n.raw(tr("Только просмотр") + " · " + tr(it.message())), 13.sp, C.Orange) }
    if (choosePeriod) state.document?.let { doc ->
        PullPeriodSheet(axes, doc, state.dirty, overlay, { choosePeriod = false }) {
            pulls = it
            choosePeriod = false
        }
    }
    if (overlay != null) PullLegend(overlay, pick?.takeIf { it.part == RomPart.CELLS }?.to) { pulls = null }
    if (pick != null) T(I18n.raw(pick.description(page)), 14.sp, C.Text, Modifier.horizontalScroll(rememberScrollState()))
    if (surface && page.hasSurface) {
        FirmwareSurface(page, pick) { select(RomPart.CELLS, it) }
    } else key(first) {
        val scroll = rememberScrollState()
        val width = (112 * zoom / 100).dp
        @Composable fun cell(value: String, part: RomPart, index: Int) {
            val header = part != RomPart.CELLS
            val selected = pick?.part == part && pick.contains(index, info.cols)
            val changed = page.fields[part]?.changed?.contains(index) == true
            val events = if (header) null else overlay?.layer?.cells?.get(index)
            val tint = if ((events?.deepest?.degrees ?: 0.0) <= -3.0) C.Red else C.Orange
            val fill = when {
                events != null -> tint.copy(alpha = if (selected) .35f else .19f)
                selected -> C.Violet.copy(alpha = .23f)
                header -> C.CardHi
                else -> C.Card
            }
            val ink = when {
                changed -> C.Orange
                header -> C.Violet
                else -> C.Text
            }
            Box(Modifier.width(width).heightIn(min = 48.dp).padding(1.dp).background(fill)
                .then(if (selected) Modifier.border(2.dp, C.Violet) else Modifier)
                .clickable(enabled = index >= 0 && part in page.fields && !state.busy) { select(part, index) }
                .padding(6.dp), contentAlignment = Alignment.Center) {
                if (events == null) T(I18n.raw(value), (14 * zoom / 100).sp, ink)
                else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    T(I18n.raw(value), (14 * zoom / 100).sp, ink)
                    T(I18n.raw("×${events.count}  ${pullDegrees(events)}"), 12.sp, tint, FontWeight.Bold)
                }
            }
        }
        table.x?.let { axis ->
            Row {
                if (table.y != null) cell("Y / X", RomPart.Y, -1)
                ScrollingCells(scroll) { for (c in first until end) cell(axis.labels[c], RomPart.X, c) }
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(info.rows) { r ->
                Row {
                    table.y?.let { cell(it.labels[r], RomPart.Y, r) }
                    ScrollingCells(scroll) {
                        for (c in first until end) cell(table.values[r][c], RomPart.CELLS, r * info.cols + c)
                    }
                }
            }
        }
    }
    if (editing && pick != null) EditSelection(state, page, pick) { editing = false }
}

@Composable
private fun RowScope.ScrollingCells(scroll: ScrollState, cells: @Composable RowScope.() -> Unit) {
    Row(Modifier.weight(1f).horizontalScroll(scroll), content = cells)
}

private enum class EditOp(val label: String, val number: Boolean = false) {
    SET("Задать", true), ADD("Прибавить", true), SCALE("Масштаб, %", true),
    UP("Шаг +"), DOWN("Шаг −"), ACROSS("По X"), VERTICAL("По Y"), BOTH("По X и Y"),
    PASTE("Вставить"), REVERT("Вернуть исходное"), SWITCH("Состояние")
}

@Composable
private fun EditSelection(state: FirmwareState, page: RomSheet, pick: FirmwarePick, dismiss: () -> Unit) {
    val field = page.fields.getValue(pick.part)
    val info = page.view.info
    val count = pick.count(info.cols)
    val switch = field.states.isNotEmpty()
    var op by remember { mutableStateOf(if (switch) EditOp.SWITCH else EditOp.SET) }
    var text by remember { mutableStateOf("") }
    var named by remember { mutableStateOf(if (switch) page.view.values[0][0] else "") }
    var confirm by remember { mutableStateOf(false) }
    val block = state.clipboard
    val number = if (op.number) try { parseRomNumber(text) } catch (_: RomFailure) { null } else null
    val across = if (pick.part == RomPart.CELLS) kotlin.math.abs(pick.to % info.cols - pick.from % info.cols) >= 2
        else pick.part == RomPart.X && count >= 3
    val down = if (pick.part == RomPart.CELLS) kotlin.math.abs(pick.to / info.cols - pick.from / info.cols) >= 2
        else pick.part == RomPart.Y && count >= 3
    fun applyEdit() {
        dismiss()
        state.edit(pick) {
            when (op) {
                EditOp.SET -> set(number!!)
                EditOp.ADD -> add(number!!)
                EditOp.SCALE -> scale(number!!)
                EditOp.UP -> step(1)
                EditOp.DOWN -> step(-1)
                EditOp.ACROSS -> interpolate(Interpolation.ACROSS)
                EditOp.VERTICAL -> interpolate(Interpolation.DOWN)
                EditOp.BOTH -> interpolate(Interpolation.BOTH)
                EditOp.PASTE -> paste(block!!)
                EditOp.REVERT -> revert()
                EditOp.SWITCH -> setState(named)
            }
        }
    }
    val owners = field.owners.joinToString()
    if (confirm) {
        val value = if (op.number) text else if (switch) named else ""
        ConfirmDialog("Применить групповую правку?",
            I18n.raw("${tr(op.label)} $value · ×$count\n$owners"), "Применить", ::applyEdit, { confirm = false }, danger = false)
        return
    }
    CarSheet(dismiss, 560.dp, scroll = true) {
        T(I18n.raw(info.name), 18.sp, weight = FontWeight.Bold)
        T(I18n.raw(pick.description(page)), 15.sp)
        if (pick.part != RomPart.CELLS) T(I18n.raw(tr("Связанные таблицы") + " · " + owners), 14.sp, C.Orange)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (switch) for (stateName in field.states) {
                Chip(I18n.raw(stateName), named == stateName && op == EditOp.SWITCH, { op = EditOp.SWITCH; named = stateName })
            }
            if (!switch) Chip("Копировать", false, { state.copySelection(pick); dismiss() })
            for (candidate in EditOp.entries) {
                if (switch && candidate != EditOp.REVERT) continue
                if (candidate == EditOp.SWITCH || candidate == EditOp.PASTE && block == null ||
                    candidate == EditOp.ACROSS && !across || candidate == EditOp.VERTICAL && !down ||
                    candidate == EditOp.BOTH && !(across && down)) continue
                Chip(candidate.label, op == candidate, { op = candidate })
            }
        }
        if (op.number) OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { T(I18n.raw(tr(op.label) + if (op == EditOp.SCALE) "" else " " + field.units)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = C.Text, unfocusedTextColor = C.Text, cursorColor = C.Text))
        if (op == EditOp.PASTE && block != null) T(I18n.raw("${block.cols} × ${block.rows} ${block.units}"))
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Применить", true, { if (count > 1 || field.owners.size > 1) confirm = true else applyEdit() },
                enabled = !state.busy && (!op.number || number != null))
            Chip("Отмена", false, dismiss)
        }
    }
}

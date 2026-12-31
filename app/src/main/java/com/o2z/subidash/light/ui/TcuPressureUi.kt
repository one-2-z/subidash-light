package com.o2z.subidash.light.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.service.EcuCommandKind
import com.o2z.subidash.light.service.EcuCommandResult
import com.o2z.subidash.light.service.EcuLink
import com.o2z.subidash.light.ssm.TcuAdjustmentSnapshotStore
import com.o2z.subidash.light.ssm.TcuPressure
import com.o2z.subidash.light.ssm.TcuPressure.Status
import com.o2z.subidash.light.ssm.TcuReset
import com.o2z.subidash.light.ssm.TcuReset.Adjustment
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

private val shifts = listOf("1→2", "2→3", "3→4", "4→3", "4→2", "3→2")

private fun name(a: Adjustment) = when (a.addrLow) {
    0x72 -> "Линейное давление"
    0x79 -> "Давление тормоза 2–4 (1)"
    in 0x73..0x78 -> "Линейное давление · ${shifts[a.addrLow - 0x73]}"
    else -> "Давление тормоза 2–4 (2) · ${shifts[a.addrLow - 0x7A]}"
}

@Composable
internal fun PressureDetails(a: Adjustment, raw: Int) {
    T("${tr(name(a))}  ·  ${TcuPressure.value(a, raw)}", 14.sp, weight = FontWeight.SemiBold)
    T("Заводское ${TcuPressure.value(a, a.rawDefault)} · пределы ${TcuPressure.value(a, a.rawMin)} … ${TcuPressure.value(a, a.rawMax)}", 12.sp, C.Sub)
}

private fun pressureLine(): TcuReset.Line {
    val state = resetLine()
    val channels = TcuPressure.engineChannels(Repo.ecuInitRaw.value ?: Repo.ecuInit.value, state.tcu)
    return state.copy(
        rpm = state.rpm.takeIf { channels },
        speedKmh = state.speedKmh.takeIf { channels },
        range = TcuReset.freshRangeAtElapsed(Repo.tcu.value, SystemClock.elapsedRealtime(), TcuPressure.TCU_AGE_MS),
    )
}

@Composable
internal fun TcuPressureSection(line: TcuReset.Line, recovery: TcuAdjustmentSnapshotStore, pending: Boolean) {
    var open by remember { mutableStateOf(false) }
    val reason = TcuPressure.block(pressureLine())
    ActionButton("Поправки давления АКПП", reason == null) { open = true }
    if (reason != null) T(reason, 12.sp, C.Sub)
    if (open) PressureDialog(line, recovery, pending) { open = false }
}

@Composable
private fun PressureDialog(
    line: TcuReset.Line, recovery: TcuAdjustmentSnapshotStore, pending: Boolean, close: () -> Unit,
) {
    val context = LocalContext.current
    val archive = remember(context) { TcuPressure.Archive(context) }
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf<TcuPressure.Reading?>(null) }
    var target by remember { mutableStateOf(emptyMap<Int, Int>()) }
    var review by remember { mutableStateOf<TcuPressure.Edit?>(null) }
    var parked by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var finished by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val client = remember { EcuLink.client }
    val unit = remember { line.tcu }

    LaunchedEffect(Unit) {
        val result = if (client == null) EcuCommandResult.NotSent else EcuLink.executeSsmCommandResult(
            EcuCommandKind.READ, expectedClient = client,
        ) { c ->
            val state = pressureLine()
            if (state.tcu !== unit || TcuPressure.block(state) != null) return@executeSsmCommandResult null
            markTransportStarted()
            TcuPressure.Reading.read(c, state)
        }
        val initial = (result as? EcuCommandResult.Completed)?.value
        reading = initial
        if (initial != null) target = initial.original
        else error = "Нет достоверного ответа от этого блока или значения вне пределов."
        busy = false
    }

    val sample = reading
    val edit = review
    val blocked = when {
        sample == null -> null
        client !== EcuLink.client || !sample.current(line) -> "Связь или блок изменились. Откройте редактор заново."
        pending -> "Сначала решите, что делать со снимком после сброса адаптаций."
        !sample.hasParkSignal -> "Блок не заявляет сигнал P/N. Доступно только чтение."
        else -> TcuPressure.block(line)
    }
    LaunchedEffect(blocked) { if (blocked != null) parked = false }

    fun submit(change: TcuPressure.Edit) {
        if (busy || finished || client == null || !parked || blocked != null) return
        busy = true
        val physical = parked
        scope.launch {
            val result = EcuLink.executeSsmCommandResult(EcuCommandKind.WRITE, expectedClient = client) {
                if (recovery.hasStoredValue()) return@executeSsmCommandResult false
                markTransportStarted()
                change.apply(confirmed = true, parked = physical, line = ::pressureLine,
                    persist = archive::save, active = { ensureActiveBeforeTransport() })
                true
            }
            error = when (result) {
                is EcuCommandResult.Completed -> if (result.value) change.reason else "Сначала решите, что делать со снимком после сброса адаптаций."
                else -> "Операция прервана. Перед дальнейшими действиями заново прочитайте блок."
            }
            finished = true
            busy = false
        }
    }

    CarAlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { T(if (finished) "Результат записи" else "Поправки давления АКПП", 18.sp, weight = FontWeight.SemiBold) },
        text = {
            Column {
                if (busy) T(if (edit == null) "Чтение поправок…" else "Запись и контрольное чтение…", 14.sp, C.Sub)
                error?.let { T(it, 14.sp, C.Orange) }
                if (sample != null) {
                    T("SSM · ROM   ${sample.id}", 12.sp, C.Sub)
                    if (!finished) blocked?.let { T(it, 13.sp, C.Orange) }
                    if (edit == null) {
                        val previous = remember(sample) { sample.previous(archive) }
                        if (previous != null) {
                            T("Последний исходный снимок · ${DateFormat.getDateTimeInstance().format(Date(previous.savedAtMs))}", 12.sp, C.Sub)
                        }
                        sample.fields.forEachIndexed { index, a ->
                            val v = target.getValue(a.addrLow)
                            Spacer(Modifier.height(10.dp))
                            PressureDetails(a, sample.original.getValue(a.addrLow))
                            if (previous != null) T("В снимке ${TcuPressure.value(a, previous.values[index])}", 12.sp, C.Sub)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton({ target = target + (a.addrLow to v - 1) }, enabled = blocked == null && v > a.rawMin) { T("−", 18.sp) }
                                T(TcuPressure.value(a, v), 16.sp, if (v != sample.original[a.addrLow]) C.Violet else C.Text)
                                TextButton({ target = target + (a.addrLow to v + 1) }, enabled = blocked == null && v < a.rawMax) { T("+", 18.sp) }
                            }
                        }
                    } else {
                        edit.changes.forEach { (a, v) ->
                            Spacer(Modifier.height(8.dp))
                            T(name(a), 14.sp)
                            T("${TcuPressure.value(a, sample.original.getValue(a.addrLow))} → ${TcuPressure.value(a, v)}", 15.sp, C.Violet)
                            if (finished) {
                                val status = edit.results.getValue(a)
                                T(when (status) {
                                    Status.VERIFIED -> "Подтверждено чтением"
                                    Status.UNKNOWN -> "Результат неизвестен"
                                    Status.REFUSED -> "Блок отклонил запись"
                                    Status.MISMATCH -> "Контрольное чтение не совпало"
                                    Status.NOT_SENT -> "Не отправлено"
                                }, 13.sp, if (status == Status.VERIFIED) C.Green else C.Orange)
                            }
                        }
                        if (!finished && !busy) {
                            T("Неверная поправка может повредить АКПП. Исходные значения сохранятся перед записью.", 13.sp, C.Orange)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(parked, { parked = it }, enabled = blocked == null)
                                T("Подтверждаю: селектор в P, стояночный тормоз затянут", 13.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                busy -> Unit
                finished || sample == null -> TextButton(close) { T("Закрыть", 15.sp) }
                edit == null -> TextButton({ review = sample.review(target) }, enabled = blocked == null && target != sample.original) {
                    T("Сравнить", 15.sp)
                }
                else -> TextButton({ submit(edit) }, enabled = parked && blocked == null) { T("Записать поправки", 15.sp, C.Red) }
            }
        },
        dismissButton = {
            if (!busy && !finished && sample != null) TextButton({
                if (edit == null) close() else { parked = false; review = null }
            }) { T(if (edit == null) "Отмена" else "Назад", 15.sp) }
        },
    )
}

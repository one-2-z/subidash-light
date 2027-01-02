package com.o2z.subidash.light.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.ecuflash.Refusal
import com.o2z.subidash.light.ecuflash.ChangeStage
import com.o2z.subidash.light.ecuflash.SimulationLog
import com.o2z.subidash.light.flash.FirmwareRecovery
import com.o2z.subidash.light.flash.SimulatedAdapter
import java.text.DateFormat
import java.util.Date

/** A separate entry point in both layouts, independent of saved navigation and menu visibility. */
@Composable
internal fun FirmwareRecoveryHost(recovery: FirmwareRecovery, content: @Composable () -> Unit) {
    val state by recovery.state.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ProgrammingStatus()
        if (state.log.blocked) {
            Row(
                Modifier.fillMaxWidth().background(C.CardHi).windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val text = if (state.log is SimulationLog.Entry) "Имитатор ЭБУ · сеанс прерван"
                    else "Имитатор ЭБУ · журнал недоступен"
                T(text, 15.sp, C.Orange, FontWeight.Medium, Modifier.weight(1f))
                Chip("Восстановление", true, { open = true })
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) { content() }
    }
    if (open) {
        val activity = LocalActivity.current as ComponentActivity
        val model = remember(activity) { ViewModelProvider(activity)[FirmwareState::class.java] }
        CarSheet({ open = false }, 480.dp, scroll = true) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FirmwareRecoveryDetails(model, state)
                Chip("Закрыть", false, { open = false })
            }
        }
    }
}

@Composable
internal fun FirmwareRecoveryDetails(model: FirmwareState, shown: FirmwareRecovery.State) {
    T("Восстановление имитатора", 18.sp, weight = FontWeight.Bold)
    when (val log = shown.log) {
        SimulationLog.Empty -> T("Нет незавершённых операций")
        SimulationLog.Damaged, SimulationLog.Unsupported -> {
            T(if (log == SimulationLog.Unsupported) "Неизвестная версия журнала" else "Не удалось прочитать журнал",
                15.sp, C.Orange)
            T("Журнал сохранён. Нужна помощь специалиста. Новое чтение заблокировано.")
        }
        is SimulationLog.Entry -> {
            val receipt = log.receipt
            val date = remember(receipt.savedAt) {
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(receipt.savedAt))
            }
            Panel(Modifier.fillMaxWidth(), padding = 12.dp) {
                T(I18n.raw("${receipt.id.profile.romId} · ${receipt.adapter} · #${log.operation.toString().take(8)}"),
                    16.sp, C.Violet, FontWeight.Bold)
                T(I18n.raw("${tr("Резервная копия")} · $date"), 14.sp, C.Sub)
                T(I18n.raw("SHA-256 ${receipt.id.hash}"), 13.sp, C.Sub)
            }
            val change = log.change
            if (change != null) {
                T(I18n.raw("${change.version.label} · SHA-256 ${change.version.hash.take(16)}"), 14.sp, C.Sub)
                T(when (change.stage) {
                    ChangeStage.ARMED -> "Итог записи неизвестен. Повтор не выполнялся."
                    ChangeStage.PARTIAL -> "Запись прервана. В памяти осталась часть образа."
                    ChangeStage.VERIFYING -> "Итоговая сверка не завершена."
                    ChangeStage.APPLIED -> "Образ записан в имитатор и проверен."
                    ChangeStage.RESTORING -> "Восстановление не завершено."
                    ChangeStage.RESTORED -> "Исходная память имитатора восстановлена и проверена."
                }, 15.sp, if (log.blocked) C.Orange else C.Green, FontWeight.Medium)
            }
            when {
                shown.step == FirmwareRecovery.Step.RESTORING -> T("Восстанавливаю память имитатора…")
                change?.stage == ChangeStage.RESTORED -> Unit
                change != null -> {
                    T("Возврат к исходной версии требует той же копии и повторного определения блока.", 14.sp, C.Sub)
                    shown.failure?.takeUnless { it == Refusal.INTERRUPTED }?.let {
                        T(if (it == Refusal.BACKUP || it == Refusal.DIFFERENT_PROFILE || it == Refusal.IMAGE)
                            "Блок или копия не совпадают с журналом. Нужна помощь специалиста."
                            else it.simulationMessage(), 14.sp, C.Red)
                    }
                    var selection by remember(shown) { mutableStateOf<SimulatedAdapter?>(null) }
                    var missing by remember(shown) { mutableStateOf(false) }
                    if (missing) T("Виртуальный адаптер недоступен. Повторите выбор позже.", 14.sp, C.Orange)
                    Chip("Вернуть исходную копию", true, {
                        selection = model.recovery.attachment(log)
                        missing = selection == null
                    }, Modifier.fillMaxWidth(), enabled = !shown.busy)
                    selection?.let { port ->
                        ConfirmDialog("Вернуть исходную память имитатора?",
                            I18n.raw("${receipt.id.profile.romId} · ${port.name}\nSHA-256 ${receipt.id.hash}"),
                            "Вернуть исходную копию", { model.reviewInterruption(shown, port) }, { selection = null })
                    }
                }
                !log.blocked -> T("Учебный сеанс завершён. Данные совпали с копией.", 15.sp, C.Green)
                shown.busy -> T(if (shown.step == FirmwareRecovery.Step.READING) "Сверяю блок и копию…"
                    else "Сохраняю запись в журнале…")
                else -> {
                    T("Учебный сеанс прерван. Сверьте исходные данные без записи в память блока.", 15.sp, C.Orange)
                    if (shown.matched) T("Данные совпали, но результат не сохранён. Сеанс остаётся открытым.")
                    when (shown.failure) {
                        Refusal.BACKUP, Refusal.IMAGE, Refusal.DIFFERENT_PROFILE ->
                            T("Блок или копия не совпадают с журналом. Нужна помощь специалиста.", 15.sp, C.Red)
                        else -> shown.failure?.let { T(it.simulationMessage(), 14.sp, C.Red) }
                    }
                    var selected by remember(shown) { mutableStateOf<SimulatedAdapter?>(null) }
                    var unavailable by remember(shown) { mutableStateOf(false) }
                    if (unavailable) T("Виртуальный адаптер недоступен. Повторите выбор позже.", 14.sp, C.Orange)
                    Chip(I18n.raw("${tr("Сверить с копией")} · ${receipt.adapter}"), true, {
                        selected = model.recovery.attachment(log)
                        unavailable = selected == null
                    }, Modifier.fillMaxWidth())
                    selected?.let { port ->
                        ConfirmDialog(
                            "Завершить учебный сеанс?",
                            "Имитатор заново определит блок и прочитает его память. Сеанс закроется только при полном совпадении с привязанной копией.",
                            "Сверить и завершить", { model.reviewInterruption(shown, port) },
                            { selected = null }, danger = false,
                        )
                    }
                }
            }
        }
    }
}

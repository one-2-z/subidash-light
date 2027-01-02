package com.o2z.subidash.light.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.ecuflash.ReadStage
import com.o2z.subidash.light.ecuflash.ChangeStage
import com.o2z.subidash.light.ecuflash.SimVersion
import com.o2z.subidash.light.flash.FirmwareRecovery
import com.o2z.subidash.light.ecuflash.Refusal
import com.o2z.subidash.light.ecuflash.SimulationLog
import com.o2z.subidash.light.ecuflash.SimulationReceipt
import com.o2z.subidash.light.flash.FirmwareSimulation
import java.text.DateFormat
import java.util.Date

@Composable
internal fun FirmwareSimulationSheet(
    model: FirmwareState,
    onCopy: (SimulationReceipt) -> Unit,
    onClose: () -> Unit,
) {
    val simulation = model.simulation
    val recovery by model.recovery.state.collectAsStateWithLifecycle()
    val review = recovery
    val state by simulation.state.collectAsStateWithLifecycle()
    val shown = state
    val profile = simulation.profile
    fun close() {
        model.recovery.decide(review, FirmwareRecovery.Decision.CANCEL)
        simulation.dismiss(shown)
        onClose()
    }
    CarSheet(::close, 480.dp, scroll = true, head = {
        T("Имитатор ЭБУ", 18.sp, weight = FontWeight.Bold)
        T(I18n.raw("${profile.controller} · ${profile.romId} · ${profile.length} B · ${profile.definitions}"), 14.sp, C.Violet)
    }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T("Виртуальное подключение без USB и автомобиля. Копия хранится в закрытом разделе приложения.", 14.sp, C.Sub)
            val stage = (review.log as? SimulationLog.Entry)?.change?.stage
            if (review.log.blocked || stage == ChangeStage.APPLIED) {
                FirmwareRecoveryDetails(model, review)
                Chip("Закрыть", false, ::close)
                return@Column
            }
            if (review.busy) {
                PendingTrial(model.recovery, review)
                return@Column
            }
            review.failure?.let { T(it.simulationMessage(), 14.sp, C.Red) }
            if (stage == ChangeStage.RESTORED && (review.log as? SimulationLog.Entry)?.receipt ==
                ((shown as? FirmwareSimulation.Ready)?.last ?: (shown as? FirmwareSimulation.Verified)?.receipt))
                T("Исходная память имитатора восстановлена и проверена.", 15.sp, C.Green)
            when (shown) {
                is FirmwareSimulation.Ready -> {
                    if (shown.adapters.isEmpty()) T("Нет свободных адаптеров имитатора", 15.sp, C.Orange)
                    else {
                        T("Выберите адаптер для чтения", 15.sp, weight = FontWeight.Medium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (adapter in shown.adapters) {
                                Chip(I18n.raw(adapter.name), false, { model.checkSimulation(shown, adapter) }, Modifier.weight(1f))
                            }
                        }
                    }
                }
                FirmwareSimulation.Checking -> T("Проверяю…")
                is FirmwareSimulation.Running -> {
                    val progress by shown.progress.collectAsStateWithLifecycle()
                    val title = when (progress.stage) {
                        ReadStage.PREPARING -> "Подключение к имитатору…"
                        ReadStage.READING -> "Чтение…"
                        ReadStage.SAVING -> "Сохранение копии…"
                        ReadStage.VERIFYING -> "Сверка с эталоном…"
                    }
                    T(I18n.raw("${shown.adapter} · ${tr(title)}"), 16.sp, weight = FontWeight.Medium)
                    ProgressBar(progress.received.toFloat() / profile.length, C.Accent, Modifier.fillMaxWidth())
                    T(I18n.raw("${progress.received} / ${profile.length} B"), 14.sp, C.Sub)
                    if (progress.stage == ReadStage.PREPARING || progress.stage == ReadStage.READING)
                        Chip("Отменить", false, { simulation.cancel(shown) })
                }
                is FirmwareSimulation.Verified -> {
                    T("Копия имитатора проверена. Длина и SHA-256 совпадают.", 15.sp, C.Green)
                }
                is FirmwareSimulation.Failed -> {
                    T(shown.reason.simulationMessage(), 15.sp, C.Red)
                    if (shown.reason == Refusal.UNFINISHED)
                        Chip("Сбросить отметку о прерывании", false, { model.acknowledgeSimulation(shown) })
                }
            }
            val copy = when (shown) {
                is FirmwareSimulation.Verified -> shown.receipt
                is FirmwareSimulation.Ready -> shown.last
                else -> null
            }
            if (copy != null) {
                val date = remember(copy.savedAt) {
                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(copy.savedAt))
                }
                Panel(Modifier.fillMaxWidth(), padding = 12.dp) {
                    T("Последняя проверенная копия", 15.sp, weight = FontWeight.Medium)
                    T(I18n.raw("${copy.adapter} · $date"), 14.sp, C.Violet)
                    T(I18n.raw("SHA-256 ${copy.id.hash}"), 13.sp, C.Sub)
                }
                TrialOptions(model, review, copy)
                Chip("В библиотеку", false, { close(); onCopy(copy) }, Modifier.fillMaxWidth())
                val completed = review.log as? SimulationLog.Entry
                if (completed != null && completed.change == null && completed.receipt == copy && completed.confirmedAt != null)
                    T("Учебный сеанс завершён. Данные совпали с копией.", 14.sp, C.Green)
                var confirm by remember(review, shown) { mutableStateOf(false) }
                Chip("Учебное прерывание", false, { confirm = true }, Modifier.fillMaxWidth())
                if (confirm) ConfirmDialog(
                    "Смоделировать прерывание?",
                    "Имитатор сохранит незавершённый сеанс. До сверки с этой копией новое чтение будет недоступно. Память блока не изменится.",
                    "Начать упражнение", { model.rehearseInterruption(review, copy) }, { confirm = false }, danger = false,
                )
            }
            Chip("Закрыть", false, ::close)
        }
    }
}

@Composable
private fun TrialOptions(model: FirmwareState, shown: FirmwareRecovery.State, copy: SimulationReceipt) {
    var version by remember(copy) { mutableStateOf(SimVersion.A) }
    var unavailable by remember(shown) { mutableStateOf(false) }
    T("Учебный образ", 16.sp, weight = FontWeight.Bold)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (candidate in SimVersion.entries) {
            Chip(candidate.label, candidate == version, { version = candidate }, Modifier.weight(1f))
        }
    }
    T("Изменятся 32 байта в двух областях имитатора. Проба не меняет память.", 14.sp, C.Sub)
    T(I18n.raw("0x40–4F · 0xC0–CF     00 → 0${version.value}"), 14.sp, C.Violet)
    T(I18n.raw("SHA-256 ${version.hash}"), 13.sp, C.Sub)
    if (unavailable) T("Виртуальный адаптер недоступен. Повторите выбор позже.", 14.sp, C.Orange)
    Chip(I18n.raw("${tr("Выполнить пробу")} · ${copy.adapter}"), true, {
        val port = model.recovery.attachment(copy)
        unavailable = port == null
        if (port != null) model.trial(shown, copy, port, version)
    }, Modifier.fillMaxWidth())
}

@Composable
private fun PendingTrial(recovery: FirmwareRecovery, shown: FirmwareRecovery.State) {
    val plan = shown.plan
    if (shown.step != FirmwareRecovery.Step.CONFIRM || plan == null) {
        T(when (shown.step) {
            FirmwareRecovery.Step.TRIAL -> "Проба на имитаторе…"
            FirmwareRecovery.Step.WRITING -> "Запись и сверка памяти имитатора…"
            else -> "Сохраняю запись в журнале…"
        })
        return
    }
    var decision by remember(shown) { mutableStateOf<FirmwareRecovery.Decision?>(null) }
    T("Проба прошла. Исходная память не изменилась.", 16.sp, C.Green, FontWeight.Bold)
    Panel(Modifier.fillMaxWidth(), padding = 12.dp) {
        T(I18n.raw("${plan.receipt.adapter} · ${plan.receipt.id.profile.romId} → ${plan.version.label}"), 16.sp, C.Violet)
        T(I18n.raw("0x40–4F · 0xC0–CF     00 → 0${plan.version.value}"), 14.sp)
        T(I18n.raw("SHA-256 ${plan.receipt.id.hash.take(16)} → ${plan.version.hash.take(16)}"), 13.sp, C.Sub)
    }
    T("Подтвердите действие в течение минуты. При потере связи потребуется новая проба.", 14.sp, C.Sub)
    Chip("Записать в имитатор", true, { decision = FirmwareRecovery.Decision.APPLY }, Modifier.fillMaxWidth())
    Chip("Сымитировать обрыв записи", false, { decision = FirmwareRecovery.Decision.INTERRUPT }, Modifier.fillMaxWidth())
    Chip("Отменить", false, { recovery.decide(shown, FirmwareRecovery.Decision.CANCEL) })
    decision?.let { action ->
        val stop = action == FirmwareRecovery.Decision.INTERRUPT
        ConfirmDialog(if (stop) "Прервать учебную запись?" else "Изменить память имитатора?",
            if (stop) "Запись остановится на середине. Для возврата потребуется исходная копия."
            else I18n.raw("${plan.receipt.id.profile.romId} · ${plan.receipt.adapter} → ${plan.version.label}\nSHA-256 ${plan.version.hash}"),
            if (stop) "Сымитировать обрыв" else "Записать в имитатор",
            { recovery.decide(shown, action) }, { decision = null })
    }
}

internal fun Refusal.simulationMessage() = when (this) {
    Refusal.BUSY -> "Уже выполняется другая прошивка. Дождитесь её завершения."
    Refusal.TRANSPORT, Refusal.STALE -> "Проверьте разрешение и заново выберите адаптер имитатора"
    Refusal.ADAPTER_BUSY -> "Адаптер имитатора занят или зарезервирован"
    Refusal.ADAPTER_TIMEOUT -> "Диагностика не успела освободить адаптер имитатора"
    Refusal.RECOVERY -> "Предыдущая операция не завершена"
    Refusal.RESOURCE -> "Эталон имитатора отсутствует или повреждён"
    Refusal.CONDITIONS -> "Имитатор не подтвердил стоянку, остановку двигателя или питание"
    Refusal.SPACE -> "Не удалось подтвердить свободное место для копии"
    Refusal.STORAGE -> "Хранилище копий недоступно для записи"
    Refusal.TIMEOUT -> "Имитатор не ответил вовремя"
    Refusal.DIFFERENT_PROFILE -> "Профиль имитатора не совпадает с выбранным"
    Refusal.IMAGE, Refusal.INCOMPLETE -> "Данные имитатора неполны или повреждены"
    Refusal.BACKUP -> "Не удалось проверить копию имитатора"
    Refusal.INTERRUPTED -> "Проверка имитатора прервана. Для повтора откройте имитатор заново."
    Refusal.BACKGROUND -> "Вернитесь в приложение и запустите проверку заново"
    Refusal.DEMO -> "Отключите деморежим и повторите проверку"
    Refusal.UPDATE -> "Дождитесь завершения обновления или выхода и повторите проверку"
    Refusal.RESTARTING -> "Дождитесь запуска службы или завершения восстановления и повторите проверку"
    Refusal.DEADLINE -> "Время проверки истекло. Откройте имитатор заново."
    Refusal.UNFINISHED -> "Чтение прервалось. Сбросьте отметку, чтобы открыть последнюю проверенную копию или начать заново."
    else -> "Операция недоступна для этого профиля"
}

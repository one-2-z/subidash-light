package com.o2z.subidash.light.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.Failure
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.service.EcuCommandKind
import com.o2z.subidash.light.service.EcuCommandResult
import com.o2z.subidash.light.service.EcuLink
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.EcuParams
import com.o2z.subidash.light.ssm.SsmExchangeResult
import com.o2z.subidash.light.ssm.SsmTrace
import com.o2z.subidash.light.ssm.TcuLearning
import com.o2z.subidash.light.ssm.TcuReset
import com.o2z.subidash.light.ssm.TcuAdjustmentSnapshot
import com.o2z.subidash.light.ssm.TcuAdjustmentSnapshotStore
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date

/** The line and the car as [TcuReset.block] needs them, read afresh: the settings and the transport are no flows. */
internal fun resetLine(): TcuReset.Line {
    val t = EcuLink.client?.transport
    val live = Repo.live.value
    val elapsedNow = android.os.SystemClock.elapsedRealtime()
    val sampleFresh = live.sampleElapsedMs > 0L && elapsedNow >= live.sampleElapsedMs &&
        elapsedNow - live.sampleElapsedMs <= DtcResetSafety.MAX_SAMPLE_AGE_MS &&
        (live.ages == null || (
            live.ageMs(EcuParams.SPEED) <= DtcResetSafety.MAX_SAMPLE_AGE_MS &&
                live.ageMs(EcuParams.RPM_H, EcuParams.RPM_L) <= DtcResetSafety.MAX_SAMPLE_AGE_MS
            ))
    return TcuReset.Line(
        demo = Repo.demoOn.value,
        obd = Repo.obdMode.value || EcuLink.obd != null,
        elm = TcuReset.viaElm(t),
        shared = Repo.settings.lineShared,
        otherTester = t?.passive == true,
        connected = t != null && Repo.link.value == LinkState.CONNECTED,
        tcu = Repo.tcuInit.value,
        rpm = live.rpm,
        speedKmh = live.speedKmh,
        sampleFresh = sampleFresh,
        range = TcuReset.freshRange(Repo.tcu.value),
    )
}

@Composable
private fun rememberSnapshotDateFormat(): SimpleDateFormat {
    val locale = LocalLocale.current.platformLocale
    return remember(locale) { SimpleDateFormat("dd.MM.yyyy HH:mm", locale) }
}

/**
 * «Сбросить адаптации АКПП» under the transmission's codes: FreeSSM's «Clear Memory 2», apart from the codes' own
 * clear (level 1). Greyed out with the reason while [TcuReset.block] says no.
 */
@Composable
fun TcuResetSection() {
    val context = LocalContext.current
    val snapshotDateFormat = rememberSnapshotDateFormat()
    val snapshotStore = remember(context) { TcuAdjustmentSnapshotStore.from(context) }
    val line by produceState(TcuReset.Line(connected = false)) {
        while (true) {
            value = resetLine()
            delay(500)
        }
    }
    val block = TcuReset.block(line)
    val savedSnapshot by produceState<TcuAdjustmentSnapshot?>(null, line.tcu) {
        while (true) {
            value = snapshotStore.load()?.takeIf { saved -> line.tcu?.let(saved::matches) == true }
            delay(500)
        }
    }
    val hasSavedValue by produceState(snapshotStore.hasStoredValue()) {
        while (true) {
            value = snapshotStore.hasStoredValue()
            delay(500)
        }
    }
    var open by remember { mutableStateOf(false) }
    var recoveryOpen by remember { mutableStateOf(false) }
    var corruptStatus by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Spacer(Modifier.height(18.dp))
    TcuPressureSection(line, snapshotStore, hasSavedValue)
    Spacer(Modifier.height(12.dp))
    T("Адаптации АКПП", 13.sp, C.Sub, FontWeight.SemiBold)
    Spacer(Modifier.height(6.dp))
    ActionButton("Сбросить адаптации АКПП", block == null && !hasSavedValue, danger = true) { open = true }
    block?.let {
        Spacer(Modifier.height(4.dp))
        T(it.text, 12.sp, C.Sub)
    }
    if (hasSavedValue) {
        Spacer(Modifier.height(6.dp))
        savedSnapshot?.let { snapshot ->
            T("Сохранены поправки этого блока от ${snapshotDateFormat.format(Date(snapshot.savedAtMs))}.", 12.sp, C.Violet)
            ActionButton("Восстановить сохранённые поправки", line.connected) { recoveryOpen = true }
        } ?: run {
            if (snapshotStore.isCorrupt()) {
                T("Снимок Adjustments повреждён или создан несовместимой версией и не может быть восстановлен.", 12.sp, C.Orange)
                TextButton({
                    scope.launch {
                        val removed = withContext(Dispatchers.IO) { snapshotStore.deleteCorrupt() }
                        corruptStatus = if (removed) "Повреждённый снимок удалён." else "Не удалось удалить повреждённый снимок."
                    }
                }) { T("Удалить повреждённый снимок", 13.sp, C.Orange) }
            } else {
                T("Есть снимок другого блока. Подключите исходный блок для ручного решения; новый сброс пока заблокирован.", 12.sp, C.Orange)
            }
            if (corruptStatus.isNotEmpty()) T(corruptStatus, 12.sp, C.Sub)
        }
    }
    if (open) TcuResetDialog(snapshotStore) { open = false }
    if (recoveryOpen) savedSnapshot?.let { TcuAdjustmentRecoveryDialog(it, snapshotStore) { recoveryOpen = false } }
}

/** Explicit recovery after process/app restart. Nothing is written until the user taps «Вернуть». */
@Composable
private fun TcuAdjustmentRecoveryDialog(
    snapshot: TcuAdjustmentSnapshot,
    store: TcuAdjustmentSnapshotStore,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val snapshotDateFormat = rememberSnapshotDateFormat()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var parkedConfirmed by remember { mutableStateOf(false) }
    var restoreAttempted by remember { mutableStateOf(snapshot.restoreAttempted) }
    val line by produceState(TcuReset.Line(connected = false)) {
        while (true) {
            value = resetLine()
            delay(500)
        }
    }
    val init = line.tcu
    val adj = init?.takeIf(snapshot::matches)?.let(TcuReset::adjustments).orEmpty()
    val addressesMatch = snapshot.matchesAdjustments(adj)
    val block = TcuReset.block(line)
    val restoreReady = TcuReset.restoreReady(line, snapshot, adj, parkedConfirmed)
    LaunchedEffect(line.tcu?.ssmId, line.tcu?.romId, block) { parkedConfirmed = false }

    CarAlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        containerColor = C.CardHi,
        title = { T("Сохранённые поправки АКПП", 18.sp, weight = FontWeight.SemiBold) },
        text = {
            Column {
                T("Снимок от ${snapshotDateFormat.format(Date(snapshot.savedAtMs))}.", 13.sp, C.Sub)
                Spacer(Modifier.height(8.dp))
                T("ROM ID: ${snapshot.romId} · SSM ID: ${snapshot.ssmId}", 12.sp, C.Sub)
                Spacer(Modifier.height(8.dp))
                T(
                    "Снимок сохранён до Clear Memory 2 и сам по себе не доказывает, что блок выполнил сброс. «Вернуть» запишет прежние значения; «Оставить текущие» ничего не запишет в блок и только удалит снимок.",
                    13.sp,
                )
                Spacer(Modifier.height(8.dp))
                if (addressesMatch) RestoreText(adj, snapshot.values.toIntArray())
                else T("Текущий блок или полный список адресов Adjustments не совпадает со снимком. Запись заблокирована.", 14.sp, C.Orange)
                block?.let { T(it.text, 13.sp, C.Orange) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = parkedConfirmed, onCheckedChange = { parkedConfirmed = it })
                    T("Подтверждаю: селектор в P, стояночный тормоз затянут", 13.sp)
                }
                if (error.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    T(error, 13.sp, C.Orange)
                }
                if (restoreAttempted) T("Восстановление уже начиналось. Часть значений могла записаться; повторите «Вернуть прежние поправки», чтобы завершить его. Заводские значения пока нельзя гарантировать.", 13.sp, C.Orange)
            }
        },
        confirmButton = {
            TextButton({
                if (restoreReady && !busy) {
                    busy = true
                    scope.launch {
                        val expectedClient = EcuLink.client
                        val queued = if (expectedClient == null) EcuCommandResult.NotSent else {
                            EcuLink.executeSsmCommandResult(
                                kind = EcuCommandKind.WRITE,
                                timeoutMs = 120_000L,
                                expectedClient = expectedClient,
                            ) { c ->
                                val currentLine = resetLine()
                                val current = currentLine.tcu
                                val currentAdj = current?.let(TcuReset::adjustments).orEmpty()
                                if (current == null || !TcuReset.restoreReady(currentLine, snapshot, currentAdj, parkedConfirmed)) false
                                else {
                                    val finalLine = resetLine()
                                    val finalInit = finalLine.tcu
                                    val finalAdj = finalInit?.let(TcuReset::adjustments).orEmpty()
                                    if (finalInit == null || !TcuReset.restoreReady(finalLine, snapshot, finalAdj, parkedConfirmed)) false
                                    else {
                                        ensureActiveBeforeTransport()
                                        if (!store.markRestoreAttempted(snapshot)) false
                                        else {
                                            // A restart-recovery restore is the same indivisible multi-write transaction
                                            // as the in-dialog restore path below.
                                            ensureActiveBeforeTransport()
                                            markTransportStarted()
                                            if (!TcuReset.restore(c, finalInit, snapshot)) false
                                            else store.delete()
                                        }
                                    }
                                }
                            }
                        }
                        val ok = when (queued) {
                            is EcuCommandResult.Completed -> queued.value
                            EcuCommandResult.NotSent, is EcuCommandResult.OutcomeUnknown, is EcuCommandResult.Failed -> false
                        }
                        restoreAttempted = withContext(Dispatchers.IO) { store.load()?.restoreAttempted == true }
                        busy = false
                        if (ok) onClose()
                        else error = "Восстановление не подтверждено или снимок не удалось удалить. Снимок сохранён; проверьте блок и повторите позже."
                    }
                }
            }, enabled = restoreReady && !busy) {
                T(if (busy) "Восстановление…" else "Вернуть прежние поправки", 15.sp, C.Violet)
            }
        },
        dismissButton = {
            if (restoreAttempted) {
                TextButton(onClose, enabled = !busy) { T("Позже", 15.sp, C.Text) }
            } else {
                TextButton({
                    if (!busy) scope.launch {
                        busy = true
                        val removed = withContext(Dispatchers.IO) { store.delete() }
                        busy = false
                        if (removed) onClose() else error = "Не удалось удалить снимок. Он останется доступен для следующего решения."
                    }
                }, enabled = !busy) { T("Оставить текущие значения", 15.sp, C.Text) }
            }
        },
    )
}

private enum class Step { CONFIRM, WORKING, FAILED, CYCLE, RESTORE, RESTORING, DONE }

/** What the read and the write gave: old adjustments, typed exchange result, and durable recovery point. */
private class Sent(
    val old: IntArray?,
    val result: SsmExchangeResult?,
    val snapshot: TcuAdjustmentSnapshot? = null,
    val error: String? = null,
    val unknownFailure: Throwable? = null,
)

@Composable
private fun TcuResetDialog(snapshotStore: TcuAdjustmentSnapshotStore, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(Step.CONFIRM) }
    var error by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var adj by remember { mutableStateOf(emptyList<TcuReset.Adjustment>()) }
    var old by remember { mutableStateOf<IntArray?>(null) }
    var savedSnapshot by remember { mutableStateOf<TcuAdjustmentSnapshot?>(null) }
    var cycle by remember { mutableStateOf<TcuReset.Cycle?>(null) }
    var resetEngine by remember { mutableStateOf<EcuInit?>(null) }
    var resetBox by remember { mutableStateOf<EcuInit?>(null) }
    var accepted by remember { mutableStateOf<TcuReset.ClearDisposition?>(null) }
    var guide by remember { mutableStateOf<TcuLearning?>(null) }
    var learning by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf(TcuReset.Stage.IGNITION_OFF) }
    var waitLeft by remember { mutableIntStateOf(0) }
    var parkedConfirmed by remember { mutableStateOf(false) }
    var restoreParkedConfirmed by remember { mutableStateOf(false) }
    var restoreAttempted by remember { mutableStateOf(false) }
    var deletingSnapshot by remember { mutableStateOf(false) }
    var uncertain by remember { mutableStateOf(false) }
    val confirmLine by produceState(TcuReset.Line(connected = false), step) {
        if (step == Step.CONFIRM) while (true) {
            value = resetLine()
            delay(500)
        }
    }
    val confirmBlock = TcuReset.block(confirmLine)
    val restoreLine by produceState(TcuReset.Line(connected = false), step) {
        if (step == Step.RESTORE) while (true) {
            value = resetLine()
            delay(500)
        }
    }
    val restoreBlock = TcuReset.block(restoreLine)
    LaunchedEffect(confirmLine.tcu?.ssmId, confirmLine.tcu?.romId, confirmBlock) { parkedConfirmed = false }
    LaunchedEffect(restoreLine.tcu?.ssmId, restoreLine.tcu?.romId, restoreBlock) { restoreParkedConfirmed = false }

    fun start() {
        if (!parkedConfirmed) {
            error = "Подтвердите физически: селектор в P, стояночный тормоз затянут."
            return
        }
        val physicalPConfirmed = parkedConfirmed
        TcuReset.block(resetLine())?.let { error = it.text; return }
        step = Step.WORKING
        scope.launch {
            val line = resetLine()
            TcuReset.block(line)?.let { error = it.text; step = Step.FAILED; return@launch }
            val init: EcuInit = line.tcu ?: return@launch
            val engine = Repo.ecuInitRaw.value
            val expectedClient = EcuLink.client
            val transport = expectedClient?.transport
            val list = TcuReset.adjustments(init)
            SsmTrace.log("TCU clear memory 2: SSM ID ${init.ssmId}, ROM ID ${init.romId}, ${list.size} adjustments", keep = true)
            var writeStarted = false
            var preflightOld: IntArray? = null
            var durableSnapshot: TcuAdjustmentSnapshot? = null
            val queued = if (expectedClient == null) EcuCommandResult.NotSent else {
                EcuLink.executeSsmCommandResult(
                    kind = EcuCommandKind.WRITE,
                    timeoutMs = 120_000L,
                    expectedClient = expectedClient,
                ) { c ->
                    val current = resetLine()
                    val sameUnit = current.tcu?.let { it.ssmId == init.ssmId && it.romId == init.romId } == true
                    val blocked = TcuReset.block(current)
                    if (!physicalPConfirmed) {
                        Sent(null, null, error = "Физическое подтверждение положения P отсутствует; сброс не отправлен")
                    } else if (snapshotStore.hasStoredValue()) {
                        Sent(null, null, error = "Есть незавершённый снимок Adjustments. Сначала откройте его и выберите восстановление или заводские значения.")
                    } else if (c.transport !== transport) {
                        Sent(null, null, error = "Сессия связи изменилась до отправки сброса; повторите проверку")
                    } else if (!sameUnit) {
                        Sent(null, null, error = "До отправки ответил другой блок АКПП; сброс не отправлен")
                    } else if (blocked != null) {
                        Sent(null, null, error = blocked.text)
                    } else {
                        // This is one indivisible SSM transaction: no other queued ECU command may run between
                        // preflight reads, durable snapshot, destructive clear, and its typed acknowledgement.
                        markTransportStarted()
                        val before = try {
                            TcuReset.readAdjustments(c, list)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            return@executeSsmCommandResult Sent(
                                null, null, error = Failure.text(failure, "Не удалось выполнить проверку до отправки"),
                            )
                        }
                        preflightOld = before
                        if (before == null) Sent(null, null)
                        else {
                            val needsSnapshot = TcuReset.offerRestore(list, before)
                            val snapshot = if (needsSnapshot) TcuAdjustmentSnapshot.create(init, list, before, System.currentTimeMillis()) else null
                            suspend fun sendAfterPreflight(): Sent {
                                val writeLine = resetLine()
                                val writeInit = writeLine.tcu
                                val writeBlock = TcuReset.block(writeLine)
                                val reason = when {
                                    !physicalPConfirmed -> "Физическое подтверждение положения P отсутствует; сброс не отправлен"
                                    writeInit == null || !writeInit.ssmId.equals(init.ssmId, true) || !writeInit.romId.equals(init.romId, true) ->
                                        "Перед записью ответил другой блок АКПП; сброс не отправлен"
                                    writeBlock != null -> writeBlock.text
                                    else -> null
                                }
                                if (reason != null) {
                                    if (snapshot != null) snapshotStore.delete()
                                    return Sent(before, null, snapshot, reason)
                                }
                                // A caller timeout/cancellation during preflight must never be followed by a write.
                                try {
                                    ensureActiveBeforeTransport()
                                    markTransportStarted()
                                } catch (cancelled: CancellationException) {
                                    // No destructive write has begun, so a snapshot saved for this attempt is no longer pending.
                                    if (snapshot != null) snapshotStore.delete()
                                    throw cancelled
                                }
                                writeStarted = true
                                val result = try { TcuReset.clearDetailed(c) }
                                catch (e: IOException) { SsmExchangeResult.TransportFailure(e) }
                                return Sent(before, result, snapshot)
                            }
                            when {
                                needsSnapshot && snapshot == null -> Sent(before, null, error = "Не удалось проверить снимок Adjustments; сброс не отправлен")
                                needsSnapshot && snapshot?.let { snapshotStore.save(it) } == true -> {
                                    durableSnapshot = snapshot
                                    sendAfterPreflight()
                                }
                                needsSnapshot -> Sent(before, null, error = "Не удалось надёжно сохранить поправки; Clear Memory 2 не отправлен")
                                else -> sendAfterPreflight()
                            }
                        }
                    }
                }
            }
            val sent = when (queued) {
                is EcuCommandResult.Completed -> queued.value
                EcuCommandResult.NotSent -> Sent(null, null, error = "Сессия ЭБУ изменилась до выполнения команды; запись не отправлена")
                is EcuCommandResult.OutcomeUnknown -> if (writeStarted) {
                    Sent(
                        preflightOld, null, durableSnapshot,
                        unknownFailure = queued.cause ?: IOException("TCU clear transaction outcome unknown"),
                    )
                } else {
                    val snapshotRemoved = durableSnapshot == null || withContext(Dispatchers.IO) { snapshotStore.delete() }
                    Sent(
                        preflightOld,
                        null,
                        durableSnapshot.takeUnless { snapshotRemoved },
                        error = if (snapshotRemoved) "Проверка прервана до записи; сброс не отправлен"
                        else "Проверка прервана до записи; сброс не отправлен. Не удалось удалить резервный снимок — он оставлен для ручного восстановления.",
                    )
                }
                is EcuCommandResult.Failed -> Sent(
                    null, null,
                    error = Failure.text(queued.cause, "Не удалось выполнить проверку до отправки"),
                )
            }
            val disposition = when {
                sent.unknownFailure != null -> TcuReset.ClearDisposition.UNKNOWN
                else -> sent.result?.let { TcuReset.clearDisposition(it) }
            }
            if (sent.snapshot != null && disposition in setOf(
                    TcuReset.ClearDisposition.REJECTED,
                    TcuReset.ClearDisposition.NOT_SENT,
                )) {
                // A definitive refusal means the clear did not happen; no recovery point is pending.
                withContext(Dispatchers.IO) { snapshotStore.delete() }
            }
            when {
                sent.error != null -> error = sent.error
                sent.old == null -> error = "Блок АКПП не ответил: сброс не отправлен"
                disposition == null -> error = "Команда сброса не отправлена: нет результата обмена"
                disposition == TcuReset.ClearDisposition.REJECTED -> {
                    error = when (val result = sent.result) {
                        is SsmExchangeResult.EcuRefused -> "Блок АКПП явно отклонил сброс (NRC 0x%02X). Команда не принята.".format(result.nrc)
                        is SsmExchangeResult.Reply -> "Блок АКПП ответил ${result.bytes.singleOrNull()?.toInt()?.and(0xFF)?.let { "0x%02X".format(it) } ?: "неверным эхом"} вместо 0x20: сброс не принят"
                        else -> "Блок АКПП отклонил команду сброса"
                    }
                }
                disposition == TcuReset.ClearDisposition.NOT_SENT -> {
                    error = "Команда сброса не отправлена: " + when (val result = sent.result) {
                        is SsmExchangeResult.AdapterRefused -> result.detail
                        is SsmExchangeResult.NoResponse -> result.reason.name
                        else -> "адаптер не готов"
                    }
                }
                disposition == TcuReset.ClearDisposition.UNKNOWN -> error = "Ответ на команду потерян; результат неизвестен"
                else -> error = ""
            }
            if (sent.old == null || disposition == null ||
                disposition == TcuReset.ClearDisposition.REJECTED || disposition == TcuReset.ClearDisposition.NOT_SENT
            ) {
                step = Step.FAILED
                return@launch
            }
            adj = list
            old = sent.old
            savedSnapshot = sent.snapshot
            uncertain = disposition == TcuReset.ClearDisposition.UNKNOWN
            // FreeSSM gives the unit 0.8 s before it asks for the ignition
            delay(800)
            resetEngine = engine
            resetBox = init
            accepted = disposition
            cycle = TcuReset.Cycle(init)
            step = Step.CYCLE
        }
    }

    LaunchedEffect(cycle) {
        val cy = cycle ?: return@LaunchedEffect
        while (true) {
            val now = System.currentTimeMillis()
            val tcu = Repo.tcuInit.value
            stage = cy.stage(Repo.link.value == LinkState.CONNECTED, tcu, now)
            waitLeft = cy.waitLeftS(now)
            when (stage) {
                TcuReset.Stage.SAME_UNIT -> {
                    SsmTrace.log("TCU clear memory 2: the unit is back after the ignition cycle, same ids", keep = true)
                    // the codes went with it: the check engine icon asks again
                    com.o2z.subidash.light.service.CodeWatch.ask()
                    if (uncertain) {
                        note = "Блок снова ответил с прежними SSM/ROM ID, но ответ на команду сброса был потерян. " +
                            "Нельзя достоверно подтвердить, выполнил ли он Clear Memory 2. Не повторяйте сброс: сначала " +
                            "прочитайте ошибки АКПП и проверьте её состояние."
                        step = Step.DONE
                    } else {
                        restoreParkedConfirmed = false
                        guide = resetBox?.let { before ->
                            TcuLearning.afterReset(accepted, stage, before, resetEngine, tcu, Repo.ecuInitRaw.value)
                        }
                        step = if (savedSnapshot != null) Step.RESTORE else Step.DONE
                    }
                    return@LaunchedEffect
                }
                TcuReset.Stage.OTHER_UNIT -> {
                    SsmTrace.log("TCU clear memory 2: another unit answered after the ignition cycle (ROM ID ${tcu?.romId})", keep = true)
                    note = if (uncertain) "После цикла зажигания ответил другой блок АКПП (ROM ${tcu?.romId}). " +
                        "Подтверждение Clear Memory 2 потеряно, поэтому результат неизвестен. Не повторяйте сброс до диагностики."
                    else "После включения ответил другой блок АКПП (ROM ${tcu?.romId}). FreeSSM в таком случае с блоком " +
                        "больше не работает, поэтому прежние поправки не возвращались."
                    step = Step.DONE
                    return@LaunchedEffect
                }
                else -> Unit
            }
            delay(250)
        }
    }

    fun restore() {
        if (!restoreParkedConfirmed || restoreBlock != null) return
        step = Step.RESTORING
        scope.launch {
            val backup = savedSnapshot
            if (backup == null) {
                note = "Сохранённый снимок больше не доступен. Обновите состояние блока и откройте восстановление снова."
                restoreParkedConfirmed = false
                step = Step.RESTORE
                return@launch
            }
            val expectedClient = EcuLink.client
            val queued = if (expectedClient == null) EcuCommandResult.NotSent else {
                EcuLink.executeSsmCommandResult(
                    kind = EcuCommandKind.WRITE,
                    timeoutMs = 120_000L,
                    expectedClient = expectedClient,
                ) { c ->
                    val currentLine = resetLine()
                    val current = currentLine.tcu
                    val currentAdj = current?.let(TcuReset::adjustments).orEmpty()
                    if (current == null ||
                        !TcuReset.restoreReady(currentLine, backup, currentAdj, restoreParkedConfirmed)) false
                    else {
                        val finalLine = resetLine()
                        val finalInit = finalLine.tcu
                        val finalAdj = finalInit?.let(TcuReset::adjustments).orEmpty()
                        if (finalInit == null || !TcuReset.restoreReady(finalLine, backup, finalAdj, restoreParkedConfirmed)) false
                        else {
                            ensureActiveBeforeTransport()
                            if (!snapshotStore.markRestoreAttempted(backup)) false
                            else {
                                // Keep the entire multi-byte restore and verification read-back inside one FIFO entry.
                                ensureActiveBeforeTransport()
                                markTransportStarted()
                                if (!TcuReset.restore(c, finalInit, backup)) false
                                else snapshotStore.delete()
                            }
                        }
                    }
                }
            }
            val ok = when (queued) {
                is EcuCommandResult.Completed -> queued.value
                EcuCommandResult.NotSent, is EcuCommandResult.OutcomeUnknown, is EcuCommandResult.Failed -> false
            }
            restoreAttempted = withContext(Dispatchers.IO) { snapshotStore.load()?.restoreAttempted == true }
            note = if (ok) "Прежние поправки возвращены, блок принял все значения; снимок удалён."
            else "Восстановление не подтверждено или снимок не удалось удалить. Снимок сохранён для повторной проверки. Проверьте Adjustments в FreeSSM."
            step = if (ok) Step.DONE else Step.RESTORE
        }
    }

    if (step == Step.DONE && learning) {
        guide?.let { TcuLearningDialog(it, onClose) }
        return
    }
    val busy = step == Step.WORKING || step == Step.RESTORING || deletingSnapshot
    CarAlertDialog(
        // a tap past the dialog closes it only where nothing is half done
        onDismissRequest = { if (!busy && (step == Step.CONFIRM || step == Step.FAILED || step == Step.RESTORE || step == Step.DONE)) onClose() },
        containerColor = C.CardHi,
        title = {
            T(
                when (step) {
                    Step.CONFIRM -> "Сбросить адаптации АКПП?"
                    Step.WORKING -> "Сброс…"
                    Step.FAILED -> "Сброс не выполнен"
                    Step.CYCLE -> if (uncertain) "Подтверждение сброса потеряно" else "Блок принял сброс"
                    Step.RESTORE, Step.RESTORING -> "Вернуть прежние поправки?"
                    Step.DONE -> if (uncertain) "Результат сброса неизвестен" else "Адаптации АКПП сброшены"
                },
                18.sp, weight = FontWeight.SemiBold,
            )
        },
        text = {
            Column {
                when (step) {
                    Step.CONFIRM -> ConfirmText(parkedConfirmed, confirmBlock?.text ?: error) { parkedConfirmed = it }
                    Step.WORKING -> T("Читаю поправки и отправляю «Clear Memory 2» блоку АКПП…", 15.sp)
                    Step.FAILED -> T(error, 15.sp, C.Orange)
                    Step.CYCLE -> CycleText(stage, waitLeft, uncertain)
                    Step.RESTORE, Step.RESTORING -> {
                        RestoreText(adj, old)
                        if (note.isNotEmpty()) T(note, 13.sp, C.Orange)
                        if (restoreAttempted) T("Восстановление уже начиналось. Часть значений могла записаться; повторите восстановление, чтобы завершить его. Заводские значения пока нельзя гарантировать.", 13.sp, C.Orange)
                        if (step == Step.RESTORE) {
                            restoreBlock?.let { T(it.text, 12.sp, C.Orange) }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = restoreParkedConfirmed, onCheckedChange = { restoreParkedConfirmed = it })
                                T("Подтверждаю: селектор в P, стояночный тормоз затянут", 13.sp)
                            }
                        }
                    }
                    Step.DONE -> {
                        DoneText(note, uncertain)
                        if (guide != null) {
                            Spacer(Modifier.height(8.dp))
                            ActionButton("Сверить применимость обучения 4EAT", true) { learning = true }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when (step) {
                Step.CONFIRM -> TextButton({ start() }, enabled = parkedConfirmed && confirmBlock == null) { T("Сбросить", 16.sp, if (parkedConfirmed && confirmBlock == null) C.Red else C.Sub) }
                Step.RESTORE -> TextButton({ restore() }, enabled = !deletingSnapshot && savedSnapshot?.let {
                    TcuReset.restoreReady(restoreLine, it, restoreLine.tcu?.let(TcuReset::adjustments).orEmpty(), restoreParkedConfirmed)
                } == true) { T("Вернуть", 16.sp, C.Violet) }
                Step.CYCLE -> TextButton(onClose) { T("Закрыть", 16.sp, C.Text) }
                else -> TextButton(onClose, enabled = !busy) { T(if (busy) "Подождите" else "Готово", 16.sp, if (busy) C.Sub else C.Violet) }
            }
        },
        dismissButton = {
            when (step) {
                Step.CONFIRM -> TextButton(onClose) { T("Отмена", 16.sp, C.Text) }
                Step.RESTORE -> if (restoreAttempted) {
                    TextButton(onClose) { T("Позже", 16.sp, C.Text) }
                } else {
                    TextButton({
                        if (!deletingSnapshot) scope.launch {
                            deletingSnapshot = true
                            val removed = withContext(Dispatchers.IO) { snapshotStore.delete() }
                            deletingSnapshot = false
                            if (removed) { note = "Поправки оставлены без изменений. Снимок удалён."; step = Step.DONE }
                            else note = "Не удалось удалить снимок. Повторите выбор; снимок пока сохранён."
                        }
                    }, enabled = !deletingSnapshot) { T(if (deletingSnapshot) "Удаление…" else "Оставить текущие значения", 16.sp, C.Text) }
                }
                else -> Unit
            }
        },
    )
}

@Composable
private fun ConfirmText(parkedConfirmed: Boolean, blockReason: String?, onParkedConfirmed: (Boolean) -> Unit) {
    T("Что делает", 15.sp, weight = FontWeight.SemiBold)
    T(
        "Блок АКПП стирает выученные значения переключений (адаптации), коды ошибок и поправки (Adjustments в FreeSSM). " +
            "Это «Clear Memory 2» из FreeSSM: запись 0x20 по адресу 0x000060, блок должен ответить тем же байтом.",
        14.sp,
    )
    Spacer(Modifier.height(10.dp))
    T("Риски", 15.sp, weight = FontWeight.SemiBold)
    T(
        "Пока блок заново не обучится, переключения могут быть жёстче или с задержкой. Поправки, если их выставляли " +
            "в FreeSSM, вернутся к заводским; после сброса приложение предложит вернуть прежние, как это делает FreeSSM.",
        14.sp,
    )
    Spacer(Modifier.height(10.dp))
    T("Перед сбросом", 15.sp, weight = FontWeight.SemiBold)
    T("Зажигание включено, двигатель заглушен, машина стоит, селектор в P, стояночный тормоз затянут. Данные SSM объединяют P и N, поэтому положение P нужно проверить самому.", 14.sp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = parkedConfirmed, onCheckedChange = onParkedConfirmed)
        T("Подтверждаю: селектор в P, стояночный тормоз затянут", 13.sp)
    }
    blockReason?.let { T(it, 12.sp, C.Orange) }
    Spacer(Modifier.height(10.dp))
    T("Для ускоренного обучения заранее сверьте сервисную процедуру и вывесьте все четыре колеса на подъёмнике до сброса.", 13.sp, C.Orange)
    T("После сброса приложение попросит выключить зажигание, подождать и включить его снова.", 14.sp, C.Sub)
}

@Composable
private fun CycleText(stage: TcuReset.Stage, waitLeft: Int, uncertain: Boolean) {
    T(
        if (uncertain) "Блок не подтвердил приём команды. Она могла быть выполнена, а ответ потерян. Не отправляйте её повторно."
        else "Блок АКПП ответил 0x20: команда принята.",
        14.sp, if (uncertain) C.Orange else C.Green,
    )
    Spacer(Modifier.height(10.dp))
    when (stage) {
        TcuReset.Stage.IGNITION_OFF -> T("Выключите зажигание и подождите, пока пропадёт связь с машиной.", 16.sp, weight = FontWeight.SemiBold)
        TcuReset.Stage.WAIT -> T("Связь пропала. Подождите ещё $waitLeft с, зажигание пока не включайте.", 16.sp, weight = FontWeight.SemiBold)
        else -> T("Включите зажигание (двигатель не заводите) и дождитесь, пока блок АКПП снова ответит.", 16.sp, weight = FontWeight.SemiBold)
    }
    Spacer(Modifier.height(10.dp))
    T("Так же делает FreeSSM: после сброса блок должен остаться без питания, а после включения приложение проверит, " +
        "что ответил тот же блок.", 13.sp, C.Sub)
}

@Composable
private fun RestoreText(adj: List<TcuReset.Adjustment>, old: IntArray?) {
    T("Сохранённые значения, отличающиеся от заводских", 14.sp)
    Spacer(Modifier.height(8.dp))
    if (old != null) adj.indices.filter { old[it] != adj[it].rawDefault }.forEach {
        val a = adj[it]
        if (a.addrLow in 0x72..0x7F) PressureDetails(a, old[it])
        else T("• ${a.title} · ${old[it]} (raw)", 13.sp, C.Sub)
    }
}

@Composable
private fun DoneText(note: String, uncertain: Boolean = false) {
    if (note.isNotEmpty()) {
        T(note, 14.sp)
        Spacer(Modifier.height(10.dp))
    }
    if (uncertain) {
        T("Не выполняйте повторный сброс, пока не проверите ошибки и поведение АКПП. При необходимости повторной диагностики сначала убедитесь, что блок отвечает стабильно.", 14.sp, C.Orange)
        return
    }
    T("Что дальше", 15.sp, weight = FontWeight.SemiBold)
    T("Пока блок не обучится заново, переключения могут быть жёстче или с задержкой: он учится по ходу езды.", 14.sp)
    Spacer(Modifier.height(8.dp))
    T("Процедура обучения зависит от модели и коробки. Следуйте сервисному руководству для вашего автомобиля.", 14.sp, C.Sub)
}

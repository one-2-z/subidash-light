package com.o2z.subidash.light.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.TextButton
import com.composables.icons.lucide.Flame
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Wind
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.service.EcuCommandKind
import com.o2z.subidash.light.service.EcuCommandResult
import com.o2z.subidash.light.service.EcuLink
import com.o2z.subidash.light.ssm.EngineId
import com.o2z.subidash.light.ssm.LearnedValues
import com.o2z.subidash.light.ssm.SsmTrace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * «Обучение»: the learned values table (LV in RomRaider): IAM, the stored A/F trims by airflow and the fine
 * learning knock correction by RPM and load, read on request. The last reading stays until the next one.
 */
@Composable
internal fun LearningTab() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val init by Repo.ecuInit.collectAsStateWithLifecycle()
    val obd by Repo.obdMode.collectAsStateWithLifecycle()
    var result by remember(init?.romId) {
        val last = runCatching { LearnedValues.Result.fromJson(JSONObject(Repo.settings.learnedLast)) }.getOrNull()
        val currentRom = init?.romId ?: EngineId.saved(ctx)?.romId
        mutableStateOf(LearnedValues.onlyForRom(last, currentRom))
    }
    var status by remember(init?.romId) { mutableStateOf(LearningReport.statusFor(result)) }
    var busy by remember { mutableStateOf(false) }
    var reportStatus by remember { mutableStateOf("") }
    fun readNow() {
        val i = init
        if (busy) return
        reportStatus = ""
        if (Repo.settings.demo) {
            result = LearnedValues.demo()
            status = "Демо-режим: пример, не ваша машина"
            return
        }
        if (i == null || obd || EcuLink.client == null) {
            status = "Нужна связь с ЭБУ по SSM: включите зажигание и подключите кабель"
            return
        }
        busy = true
        status = "Читаю из ЭБУ…"
        scope.launch {
            try {
                val job = currentCoroutineContext()[Job]
                var recoveredOverKline = false
                var readingInit: com.o2z.subidash.light.ssm.EcuInit? = null
                var readingOwner: String? = null
                // 0.61: a session being reopened leaves the old client closed for a moment: wait and ask once more with the new one
                val r = withContext(Dispatchers.IO) {
                    var res: Result<LearnedValues.Result> = Result.failure(IllegalStateException("Связь с ЭБУ потеряна"))
                    for (attempt in 1..2) {
                        val c = EcuLink.client
                        if (c == null) {
                            res = Result.failure(java.io.IOException("Связь с ЭБУ переоткрывается, повторите"))
                        } else {
                            val queued = EcuLink.executeSsmCommandResult(
                                kind = EcuCommandKind.LEARNING,
                                timeoutMs = 180_000L,
                                expectedClient = c,
                            ) {
                                // The init belongs to the exact session executing this command, not the one at button press.
                                val activeInit = Repo.ecuInit.value
                                    ?: return@executeSsmCommandResult Result.failure(IllegalStateException("ЭБУ ещё не завершил SSM init"))
                                readingInit = activeInit
                                readingOwner = LearningReport.owner(Repo.vin.value, c)
                                markTransportStarted()
                                try {
                                    Result.success(LearnedValues.read(ctx, c, activeInit, checkCancelled = { job?.ensureActive() }))
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Result.failure(e)
                                }
                            }
                            res = when (queued) {
                                is EcuCommandResult.Completed -> queued.value
                                EcuCommandResult.NotSent -> Result.failure(java.io.IOException("SSM session changed while Learning waited in the command queue"))
                                is EcuCommandResult.OutcomeUnknown -> Result.failure(
                                    queued.cause ?: java.io.IOException("Learning read outcome unknown after transport start"),
                                )
                                is EcuCommandResult.Failed -> Result.failure(queued.cause)
                            }
                        }
                        // The link failed: closed under the reading, or the adapter went down in the middle of it (then what
                        // was read is a result of its own, shown only if asking once more fails the same way)
                        val linkFailed = res.exceptionOrNull()?.let { it is java.io.IOException || it.cause is java.io.IOException } == true ||
                            res.getOrNull()?.transportError != null
                        if (!linkFailed) break
                        com.o2z.subidash.light.ssm.SsmTrace.log("learning: the link was reopening, retry $attempt")
                        kotlinx.coroutines.delay(2500)
                    }
                    val primary = res.getOrNull()
                    if (primary?.canRefused == true) {
                        val kline = EcuLink.requestLearningRecovery(readingInit ?: Repo.ecuInit.value ?: i)
                        if (kline != null) {
                            recoveredOverKline = true
                            Result.success(LearnedValues.mergeRecovery(primary, kline))
                        } else res
                    } else res
                }
                r.onSuccess {
                    result = it
                    // the unit's JSON may give nothing (Android's JSONObject.toString() returns null on its own error): the reading
                    // is on the screen, the last saved one stays
                    val saved = LearningReport.encode(it, readingOwner)
                    if (saved == null) com.o2z.subidash.light.ssm.SsmTrace.log("learning: the reading is not saved: the unit gave no text for it", keep = true)
                    else Repo.settings.learnedLast = saved
                    status = LearningReport.statusFor(it) + if (recoveredOverKline) " · повторено по K-line" else ""
                }.onFailure {
                    com.o2z.subidash.light.ssm.SsmTrace.log("learning read failed: ${it.javaClass.simpleName}")
                    status = com.o2z.subidash.light.data.Failure.text(it, "Не прочиталось")
                }
            } finally {
                busy = false
            }
        }
    }

    fun reportText(): String {
        val snapshot = result ?: return ""
        return LearningReport.format(snapshot, demo = status.startsWith("Демо-режим") || snapshot.romId.equals("DEMO", ignoreCase = true))
    }

    fun saveReport() {
        val report = reportText()
        scope.launch {
            reportStatus = "Сохраняю отчёт…"
            val saved = withContext(Dispatchers.IO) { SsmTrace.saveToDownloads(ctx, report, "learning") }
            reportStatus = saved ?: "Не удалось сохранить отчёт"
        }
    }

    fun shareReport() {
        val report = reportText()
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "SubiDash Light — Learning snapshot")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        runCatching {
            ctx.startActivity(Intent.createChooser(send, "Поделиться отчётом обучения").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { reportStatus = "Не удалось открыть меню отправки отчёта" }
    }
    val fmt = remember { SimpleDateFormat("dd.MM.yy HH:mm", Locale.getDefault()) }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel(Modifier.weight(0.9f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            PanelTitle(Lucide.Wind, "Обучение ЭБУ") {
                Chip(if (busy) "Читаю…" else "Прочитать", false, { readNow() })
            }
            Spacer(Modifier.height(10.dp))
            val r = result
            if (r == null) {
                T("То, что мозги выучили под ваш мотор и бензин: IAM, топливные коррекции по диапазонам расхода воздуха " +
                    "и таблица коррекции зажигания по детонации. Нажмите «Прочитать» с включённым зажиганием.", 13.sp, C.Sub)
            } else {
                Row(verticalAlignment = Alignment.Bottom) {
                    val iam = r.iam
                    T(iam?.let { com.o2z.subidash.light.data.IamScale.text(it, 3) } ?: "—", 40.sp,
                        if (iam == null) C.Sub else if (iam >= 0.95) C.Green else if (iam >= 0.75) C.Orange else C.Red, FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.padding(bottom = 7.dp)) {
                        T(com.o2z.subidash.light.data.IamScale.label, 13.sp, C.Sub)
                        T(fmt.format(Date(r.timeMs)), 12.sp, C.Sub)
                    }
                }
                T("ROM ${r.romId}" + (r.cal?.let { " · $it" } ?: ""), 12.sp, C.Sub)
                Spacer(Modifier.height(14.dp))
                T("Топливная коррекция (выученная), %", 14.sp, weight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                if (r.afBanks.isEmpty()) T("Для этой прошивки адресов нет", 13.sp, C.Sub)
                else {
                    val heads = r.afStarts?.map { "%.2f".format(it) } ?: listOf("A", "B", "C", "D")
                    Grid(
                        corner = if (r.afStarts != null) "MAF г/с" else "диапазон",
                        cols = heads,
                        rows = r.afBanks.indices.map { if (r.afBanks.size > 1) "банк ${it + 1}" else "" },
                        cell = { row, col -> r.afBanks[row].getOrNull(col) },
                        text = { "%.2f".format(it) },
                        color = { v -> if (kotlin.math.abs(v) >= 10) C.Red else if (kotlin.math.abs(v) >= 5) C.Orange else C.Text },
                        cellWidth = 64.dp,
                    )
                }
                Spacer(Modifier.height(12.dp))
                NoteBox("Коррекция в пределах ±5% это норма. Больше плюса: подсос воздуха или слабый бензонасос и форсунки, " +
                    "больше минуса: переобогащение (форсунки льют, датчик кислорода, MAF). " +
                    "Максимум IAM (1,0 или 16) означает полный угол зажигания. После детонации IAM может снижаться.")
            }
            if (status.isNotEmpty()) { Spacer(Modifier.height(8.dp)); T(status, 13.sp, C.Orange) }
            if (r != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { saveReport() }, enabled = !busy) { T("Сохранить отчёт", 13.sp, C.Violet) }
                    TextButton(onClick = { shareReport() }, enabled = !busy) { T("Поделиться", 13.sp, C.Violet) }
                }
                if (reportStatus.isNotBlank()) T(reportStatus, 11.sp, C.Sub)
            }
        }
        Panel(Modifier.weight(1.3f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            PanelTitle(Lucide.Flame, "Коррекция зажигания (FLKC), °")
            Spacer(Modifier.height(10.dp))
            val r = result
            val t = r?.flkc
            val axRpm = r?.rpmStarts
            val axLoad = r?.loadStarts
            // EXPERIMENTAL (0.58.1): the axes may be missing in a saved reading (an older format): show the text, never crash
            if (r == null || t == null || axRpm == null || axLoad == null) {
                T(if (r == null) "Появится после чтения." else r.axesError ?: r.flkcError ?: "Для прошивки ${r.romId} нет сетки таблицы в определениях, " +
                    "доступно только текущее значение FLKC на вкладке Мотор.", 13.sp, C.Sub)
            } else {
                Grid(
                    corner = "RPM \\ нагрузка г/об",
                    cols = axLoad.map { "%.2f".format(it) },
                    rows = axRpm.map { "%.0f".format(it) },
                    cell = { row, col -> t.getOrNull(row)?.getOrNull(col) },
                    text = { if (it == 0.0) "0" else "%.2f".format(it) },
                    color = { v -> if (v <= -2.8) C.Red else if (v < -0.1) C.Orange else if (v > 0.1) C.Green else C.Sub },
                    cellWidth = 64.dp,
                )
                Spacer(Modifier.height(12.dp))
                val worst = t.flatten().minOrNull() ?: 0.0
                NoteBox(if (worst >= -0.1) "Все ячейки по нулям: мозги не ловили детонацию, зажигание на месте."
                    else "Минус в ячейке значит мозги убирают там угол из за детонации. Пара ячеек до −1,4° бывает и на " +
                        "стоке; много ячеек или −2,8° и ниже: плохой бензин, перегрев, нагар или проблема с датчиком детонации.")
            }
        }
    }
}

/** A small table: [corner] above the row names, a header of [cols], then the cells coloured by value. */
@Composable
private fun Grid(
    corner: String,
    cols: List<String>,
    rows: List<String>,
    cell: (Int, Int) -> Double?,
    text: (Double) -> String,
    color: (Double) -> Color,
    cellWidth: Dp,
) {
    val first = 92.dp
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        Row {
            T(corner, 11.sp, C.Sub, modifier = Modifier.width(first), maxLines = 2)
            cols.forEach { T(it, 12.sp, C.Sub, FontWeight.Medium, Modifier.width(cellWidth), textAlign = TextAlign.Center) }
        }
        Spacer(Modifier.height(4.dp))
        rows.forEachIndexed { ri, name ->
            Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                T(name, 12.sp, C.Sub, modifier = Modifier.width(first))
                cols.indices.forEach { ci ->
                    val v = cell(ri, ci)
                    Box(
                        Modifier.width(cellWidth).padding(horizontal = 2.dp).clip(RoundedCornerShape(6.dp))
                            .background(if (v != null && color(v) != C.Sub && color(v) != C.Text) color(v).copy(alpha = 0.16f) else C.CardHi)
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) { T(v?.let(text) ?: "—", 13.sp, v?.let(color) ?: C.Sub, FontWeight.SemiBold) }
                }
            }
        }
    }
}

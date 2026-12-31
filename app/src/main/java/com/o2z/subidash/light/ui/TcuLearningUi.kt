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
import com.o2z.subidash.light.data.LinkState
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.service.EcuLink
import com.o2z.subidash.light.ssm.EcuInit
import com.o2z.subidash.light.ssm.SsmClient
import com.o2z.subidash.light.ssm.TcuLearning
import com.o2z.subidash.light.ssm.TcuLearning.Step
import com.o2z.subidash.light.ssm.TcuReset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun learningFrame(): TcuLearning.Frame {
    val line = resetLine().copy(connected = Repo.link.value == LinkState.CONNECTED)
    val engine = Repo.ecuInitRaw.value?.takeIf { EcuLink.client?.transport?.retired == false && Repo.settings.gearbox == "at" }
    val live = Repo.live.value
    val tcu = Repo.tcu.value
    return TcuLearning.Frame(SystemClock.elapsedRealtime(), line, engine, live, tcu,
        fault = (Repo.checkEngine.value?.gearbox ?: 0) > 0)
}

/** Only extra request made by the guide. A partial table or an empty scan cannot certify a clean TCU. */
internal suspend fun learningCodesClear(defs: List<DtcDef>, client: SsmClient, init: EcuInit): Boolean {
    if (defs.isEmpty() || client.transport.retired) return false
    val scan = DtcRepo.read(defs, SsmClient.TCU, client, init) ?: return false
    return !scan.partial && scan.hits.isEmpty() && scan.checks.isNotEmpty()
}

@Composable
internal fun TcuLearningDialog(guide: TcuLearning, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var model by remember { mutableStateOf("") }
    var transmission by remember { mutableStateOf("") }
    var verified by remember(model, transmission) { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var view by remember(guide) { mutableStateOf(guide.update(learningFrame())) }
    val step = view.step
    val plate = guide.applicable(model, transmission)
    val ready = step == Step.PREPARE && view.confirm && plate && verified && !checking
    LaunchedEffect(guide) {
        while (view.step != Step.STOPPED && view.step != Step.FINISHED) {
            delay(200)
            view = guide.update(learningFrame())
        }
    }

    fun start() {
        if (checking || !ready) return
        val frame = learningFrame()
        val init = frame.line.tcu ?: return
        val client = EcuLink.client ?: return
        if (!guide.update(frame).confirm || TcuReset.linkBlock(frame.line) != null) return
        checking = true
        failed = false
        scope.launch {
            val clean = try {
                withContext(Dispatchers.IO) { learningCodesClear(DtcRepo.defs(context, init), client, init) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            val current = learningFrame()
            failed = !clean || current.line.tcu !== init || EcuLink.client !== client
            view = guide.begin(current, model, transmission, verified, !failed)
            checking = false
        }
    }

    CarAlertDialog(
        onDismissRequest = onClose,
        title = { T("Ускоренное обучение 4EAT", 18.sp, weight = FontWeight.SemiBold) },
        text = {
            Column {
                if (step == Step.PREPARE) {
                    T("Только для сервиса. Сверьте табличку и установленную коробку с руководством Subaru G2390GE, раздел 4AT. Мастер только читает данные.", 14.sp)
                    T("До сброса нужно было поставить селектор в P, затянуть стояночный тормоз и вывесить все четыре колеса на подъёмнике. Если это не сделано, выйдите.", 13.sp, C.Orange)
                    Spacer(Modifier.height(8.dp))
                    TextFieldDark("Код модели с таблички", model) { if (!checking) model = it.trim().uppercase().take(12) }
                    TextFieldDark("Код коробки с таблички", transmission) { if (!checking) transmission = it.trim().uppercase().take(14) }
                    if (!plate) T("Доступно только для Legacy и Outback 2006 GEN с подходящей 4AT MP-T и SPORT.", 13.sp, C.Sub)
                    else Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(verified, { verified = it }, enabled = !checking)
                        T("Сверил применимость, штатную коробку и SPORT. Автомобиль на подъёмнике, P и стояночный тормоз проверены.", 13.sp)
                    }
                    if (checking) T("Читаю коды АКПП…", 13.sp, C.Violet)
                    if (failed) T("Не подтверждено отсутствие кодов АКПП.", 13.sp, C.Orange)
                } else {
                    if (step in Step.WARM..Step.FINAL_P) T("Шаг ${step.ordinal} из ${Step.FINAL_P.ordinal}", 13.sp, C.Sub)
                    if (step in Step.WAIT..Step.SPORT_END) T("Держите тормоз нажатым до упора.", 14.sp, C.Orange)
                    if (view.showAction) {
                        T(instruction(step), 16.sp, weight = FontWeight.SemiBold)
                    }
                    view.remainingMs?.let { ms ->
                        T("Осталось ${(ms + 999) / 1000} с", 17.sp, C.Violet)
                        if (step.position != null) T("Порядок после включения зажигания — P → R → N → D → N.", 13.sp, C.Sub)
                    }
                    if (step.position != null && view.confirm) {
                        T("SSM объединяет P и N. Проверьте положение вручную до начала отсчёта.", 13.sp, C.Orange)
                    }
                    if (step == Step.SPORT || step == Step.SPORT_END)
                        T("Если SPORT не мигает или мигает 4 раза в секунду, прекратите процедуру и следуйте руководству Subaru.", 13.sp, C.Orange)
                }
                view.reason?.let { T(it, 14.sp, C.Orange) }
                view.sample?.let { f ->
                    Spacer(Modifier.height(8.dp))
                    T("ATF ${f.tcu?.atfC} °C · ${f.tcu?.serviceRange} · ${f.live.rpm} об/мин · педаль ${f.live.pedalPct?.toInt()} %", 13.sp, C.Sub)
                }
            }
        },
        dismissButton = { TextButton(onClose) { T("Выйти", 15.sp, C.Text) } },
        confirmButton = {
            if (step == Step.PREPARE) {
                TextButton({ start() }, enabled = ready) { T("Проверить коды и начать", 15.sp, if (ready) C.Violet else C.Sub) }
            } else if (view.confirm) {
                TextButton({ view = guide.update(learningFrame(), step) }) {
                    T(confirmation(step), 15.sp, C.Violet)
                }
            }
        },
    )
}

private fun instruction(step: Step) = when (step) {
    Step.WARM -> "В P прогрейте двигатель до ATF 60–90 °C. Проверьте холостой ход."
    Step.REVERSE -> "Удерживая тормоз, выберите R и выключите все потребители."
    Step.OFF -> "В R выключите зажигание. При потере связи нажмите тормоз до упора и удерживайте."
    Step.WAIT -> "Зажигание выключено минимум 30 с. Дождитесь конца отсчёта и подтвердите выдержку."
    Step.RECONNECT -> "Включите зажигание без пуска двигателя. Дождитесь восстановления связи в R."
    Step.PARK, Step.BACK, Step.NEUTRAL, Step.DRIVE, Step.NEUTRAL_AGAIN ->
        "Выберите ${step.position} и удерживайте больше 3 с. Дождитесь следующего шага."
    Step.PRESS -> "В N с заглушённым двигателем медленно нажмите газ до упора."
    Step.RELEASE -> "Медленно полностью отпустите газ. Оставайтесь в N."
    Step.IDLE -> "В N запустите двигатель без газа. Проверьте холостой ход."
    Step.SPORT -> "На холостом ходу выберите D. Проверьте, что SPORT мигает дважды в секунду."
    Step.SPORT_END -> "Оставайтесь в D. Дождитесь, пока SPORT погаснет после мигания дважды в секунду."
    Step.FINAL_N -> "Выберите N. Проверьте положение вручную."
    Step.FINAL_OFF -> "В N выключите зажигание и подтвердите это вручную."
    Step.FINAL_P -> "При выключенном зажигании выберите P и проверьте положение вручную."
    Step.FINISHED -> "Инструкция пройдена по вашим отметкам. Блок не подтвердил результат обучения."
    Step.PREPARE, Step.STOPPED -> ""
}

private fun confirmation(step: Step) = when (step) {
    Step.OFF -> "Зажигание выключено, тормоз нажат"
    Step.WAIT -> "Выдержка соблюдена"
    Step.RECONNECT -> "Зажигание включено"
    Step.PARK, Step.FINAL_P -> "Подтверждаю P"
    Step.NEUTRAL, Step.NEUTRAL_AGAIN, Step.FINAL_N -> "Подтверждаю N"
    Step.IDLE -> "N и холостой ход"
    Step.SPORT -> "SPORT мигает 2 Гц"
    Step.SPORT_END -> "SPORT погас"
    Step.FINAL_OFF -> "Зажигание выключено"
    else -> "Подтверждаю"
}

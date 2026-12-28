package com.o2z.subidash.light.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.data.DeviceId
import com.o2z.subidash.light.service.LogUpload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Device id shown to the owner for finding the received report; tapping copies it. */
@Composable
private fun DeviceIdLine() {
    val ctx = LocalContext.current
    val clipboard = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    var id by remember { mutableStateOf("…") }
    var copied by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        id = withContext(Dispatchers.IO) { DeviceId.get(ctx) }
    }
    androidx.compose.runtime.LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1800)
            copied = false
        }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = LocalMinTap.current).clip(RoundedCornerShape(10.dp))
            .clickable {
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ID устройства", id))
                copied = true
            }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        T("ID устройства", 13.sp, C.Sub, modifier = Modifier.weight(1f), maxLines = 1)
        Spacer(Modifier.width(8.dp))
        T(if (copied) "Скопировано" else id, 15.sp, if (copied) C.Green else C.Text, FontWeight.Medium, maxLines = 1)
    }
}

/** Manual upload only: the exact scrubbed report is previewed and sent only after explicit confirmation. */
@Composable
internal fun LogUploadBlock() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var includeIdentifiers by remember { mutableStateOf(true) }
    var preview by remember { mutableStateOf<LogUpload.Prepared?>(null) }
    var result by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val available = LogUpload.canManual(LogUpload.LOG_ENDPOINT)

    SwitchRow(
        "Включать VIN и Bluetooth MAC в ручной отчёт",
        "Включено по умолчанию. Выключите, если хотите скрыть VIN и MAC адаптера. MAC BLE-датчиков, IP и USB serial скрываются всегда.",
        includeIdentifiers,
    ) { includeIdentifiers = it; preview = null }
    DeviceIdLine()
    SettingHint("Назовите этот ID разработчику, и он найдёт ваш журнал. Нажмите на него, чтобы скопировать.")
    Spacer(Modifier.height(6.dp))
    ActionButton("Показать и отправить разработчику", available && !sending) {
        scope.launch {
            result = ""
            try {
                preview = withContext(Dispatchers.IO) { LogUpload.prepareNow(ctx, includeIdentifiers) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                result = "Не удалось подготовить журнал"
            }
        }
    }
    if (!available) SettingHint("Отправка сейчас недоступна: адрес приёма не настроен.")
    if (result.isNotEmpty()) { Spacer(Modifier.height(4.dp)); T(result, 12.sp, C.Sub) }
    preview?.let { prepared ->
        CarSheet({ if (!sending) preview = null }, width = 640.dp, maxHeight = 560.dp) {
            T("Вот что уйдёт", 18.sp, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            SettingHint(if (includeIdentifiers) "VIN и MAC адаптера включены по вашему выбору." else "VIN и MAC адаптера скрыты.")
            SettingHint("IP, USB serial и MAC BLE-датчиков скрыты всегда. Ниже показан точный текст отчёта. Отправка выполняется только после нажатия кнопки.")
            Spacer(Modifier.height(6.dp))
            val lines = remember(prepared) { prepared.text.lines() }
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            LazyColumn(
                Modifier.weight(1f, fill = false).fillMaxWidth().scrollCue(listState, C.CardHi)
                    .clip(RoundedCornerShape(10.dp)).background(C.CardHi).padding(8.dp),
                state = listState,
            ) {
                items(lines.size) { index -> T(lines[index], 11.sp, C.Text) }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { ActionButton("Отмена", !sending) { preview = null } }
                Box(Modifier.weight(1f)) {
                    ActionButton(if (sending) "Отправляю…" else "Отправить", !sending) {
                        sending = true
                        scope.launch {
                            try {
                                val sent = withContext(Dispatchers.IO) { LogUpload.sendNow(ctx, prepared) }
                                result = if (sent.ok) "Отправлено"
                                else "Не вышло: ${sent.reason}. Ручной отчёт не поставлен в очередь: нажмите «Отправить» ещё раз позже."
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                result = "Не вышло: не удалось отправить журнал. Ручной отчёт не поставлен в очередь: нажмите «Отправить» ещё раз позже."
                            } finally {
                                sending = false
                                preview = null
                            }
                        }
                    }
                }
            }
        }
    }
}

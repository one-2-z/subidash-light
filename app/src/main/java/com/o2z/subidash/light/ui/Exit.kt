package com.o2z.subidash.light.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Power
import com.o2z.subidash.light.data.appUpdateGate
import com.o2z.subidash.light.data.tr
import com.o2z.subidash.light.service.EcuService
import com.o2z.subidash.light.service.LocalMusic

internal fun allowAppExit(ctx: Context): Boolean {
    if (appUpdateGate.requestExit()) return true
    Toast.makeText(ctx, tr("Дождитесь завершения операции в разделе «Прошивки ЭБУ»."),
        Toast.LENGTH_LONG).show()
    return false
}

/** Stops the service (polling, fuel, logs) and closes the app, so nothing keeps running on a phone. */
fun exitApp(ctx: Context) {
    if (!allowAppExit(ctx)) return
    com.o2z.subidash.light.RunTrail.note("exit by the user")
    ctx.stopService(Intent(ctx, EcuService::class.java))
    LocalMusic.stopForExit(ctx)
    (ctx as? Activity)?.finishAndRemoveTask()
}

/** Power icon for the top bar; asks first, a stray tap while driving would stop the logging. */
@Composable
fun ExitButton(size: Dp) {
    var ask by remember { mutableStateOf(false) }
    IconTap(Lucide.Power, com.o2z.subidash.light.data.I18n.pick("Выход", "Exit"), { ask = true }, tint = C.Sub, iconSize = size)
    if (ask) ExitDialog { ask = false }
}

@Composable
fun ExitDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    CarAlertDialog(
        onDismissRequest = onClose,
        containerColor = C.Card, titleContentColor = C.Text, textContentColor = C.Text,
        icon = { Icon(Lucide.Power, null, tint = C.Red, modifier = Modifier.size(26.dp)) },
        title = { T("Закрыть приложение?", 19.sp, weight = FontWeight.SemiBold) },
        text = { T("Опрос ЭБУ, подсчёт расхода, запись логов и музыка остановятся до следующего запуска.", 14.sp) },
        confirmButton = {
            androidx.compose.material3.TextButton({ onClose(); exitApp(ctx) }) {
                Text("Выйти", color = C.Red)
            }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClose) { Text("Отмена", color = C.Sub) } },
    )
}

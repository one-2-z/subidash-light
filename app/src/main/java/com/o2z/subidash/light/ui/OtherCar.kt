package com.o2z.subidash.light.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.o2z.subidash.light.data.CarKind
import com.o2z.subidash.light.data.Repo
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** «Тип машины» in Настройки → «Машина и адаптер»: found by itself, or said by hand. */
@Composable
fun CarKindSettings() {
    val s = Repo.settings
    Repo.carVersion.collectAsStateWithLifecycle().value
    val other by CarKind.other.collectAsStateWithLifecycle()
    val make by CarKind.make.collectAsStateWithLifecycle()
    val kind = s.carKind
    T("Тип машины", 15.sp)
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("auto" to "Авто", "subaru" to "Subaru", "other" to "Другая").forEach { (k, l) ->
            Chip(l, kind == k, { s.carKind = k })
        }
    }
    val now = if (other) "другая машина" + (make?.let { " (${it.name})" } ?: "") else "Subaru"
    T((if (kind == "auto") "Сейчас: $now. По VIN и по ответу ЭБУ. " else "") +
        "У другой машины скрыто то, что есть только у Subaru: экран АКПП, «Обучение», профили RomRaider и CarBerry.",
        11.sp, C.Sub)
}

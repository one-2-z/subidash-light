package com.o2z.subidash.light.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Monitor
import com.o2z.subidash.light.data.*

@Composable
fun ExtraSensorSettings() {
    var part by remember { mutableStateOf("box") }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("SensorBox", part == "box", { part = "box" })
            Chip("Цветной экран", part == "screen", { part = "screen" }, Lucide.Monitor)
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f)) {
            when (part) {
                "screen" -> UsbScreenSettings()
                else -> SensorBoxSettings()
            }
        }
    }
}


package com.o2z.subidash.light.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.o2z.subidash.light.data.MyBoard
import com.o2z.subidash.light.data.Repo
import com.o2z.subidash.light.data.SensorBox
import com.o2z.subidash.light.data.TileCfg
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Every value «Мой экран» can show (gaugeable), the extra cards, the SensorBox inputs set up in the settings. */
@Composable
private fun myCards(): CardNames {
    val slots by SensorBox.slots.collectAsStateWithLifecycle()
    Repo.customVersion.collectAsStateWithLifecycle().value // the own CAN channels
    return Metrics.builtIn.associate { it.id to (it.title to it.icon) } +
        Metrics.derivedNow().associate { it.id to (it.title to it.icon) } +
        slots.map(Metrics::ofBox).associate { it.id to (it.title to it.icon) } +
        com.o2z.subidash.light.data.CanChannels.list().map(Metrics::ofCan).associate { it.id to (it.title to it.icon) } + ExtraCards +
        com.o2z.subidash.light.data.Relays.channels.collectAsStateWithLifecycle().value.associate { "outw_${it.ch}" to (it.name to outIcon(it.icon)) }
}

/** Row heights of «Мой экран» (also used to draw the ready-made layouts); the extra cards first, their style is their own settings. */
fun myRowWeight(t: TileCfg) = when {
    t.id == "navcluster" -> 2.4f
    // the map and the tall selector want height, the player its cover, title, bar and buttons
    t.id == "navmap" || t.id == "gearsel" -> 2.4f
    t.id == "player" -> 1.6f
    t.id == "defi" || t.id in com.o2z.subidash.light.data.GAUGE_PANELS -> 2.2f
    t.id in com.o2z.subidash.light.data.EXTRA_CARDS -> 1.1f
    t.style.isNotEmpty() -> 1.6f
    t.id.startsWith("outw_") -> 1.0f
    else -> 0.8f
}

internal val MyEdit by lazy {
    BoardEdit(MyBoard, gaugeable = MyBoard.defaults.map { it.id }.filter { it !in com.o2z.subidash.light.data.EXTRA_CARDS && !it.startsWith("outw_") }.toSet(), rowWeight = ::myRowWeight)
}

/**
 * «Мой экран»: the driver picks what to see and how (a number, a bar or a dial in any of the designs), the author's
 * screens stay as they are. Long press to edit, as on the home screen; «Пресеты» puts a ready-made layout on it.
 */
@Composable
fun MyScreen() {
    val ctx = rememberMetricCtx()
    val avail by Repo.rrAvailable.collectAsStateWithLifecycle()
    val layout by Repo.myTiles.collectAsStateWithLifecycle()
    val names = myCards()
    Column(Modifier.fillMaxSize()) {
        if (layout.isEmpty()) PresetHint(MyEdit, ::myRowWeight, names,
            "Это ваш экран: удерживайте карточку, чтобы настроить его. Или начните с пресета", closable = false)
        BoardScreen(MyEdit, names, ::myRowWeight, leading = { PresetsChip(MyEdit, ::myRowWeight, names) }) { t, m ->
            if (t.id.startsWith("outw_")) { OutputWidget(t.id, m); return@BoardScreen }
            // the player is a card of its own here too: one per screen (see playerCardOnScreen), the same widget as on the home screen
            if (t.id == "player") { PlayerCard("home.player", m); return@BoardScreen }
            val info = "home.${t.id}"
            val ind = Metrics.of(t.id, avail)
            if (ind == null) {
                if (!ExtraCard(t.id, info, m, t.style)) Panel(m) { FitText(names[t.id]?.first ?: "Датчик не настроен", LocalCar.current.secondary, color = C.Sub, maxLines = 3) }
                return@BoardScreen
            }
            // this card's own value: a reading recomposes the cards whose number changed
            val v = metricSlot(ctx, t.id to avail) { ind.read(it) }
            ValueCard(CardValue(ind.icon, ind.title, null, ind.min, ind.max, ind.unit, ind.format, info, ind.warnAbove, live = v, warnRule = ind.warnRule), t.style, m) {
                MiniGauge(ind.icon, ind.title, v.value, ind.min, ind.max, ind.unit, ind.format, m, info = info, warnRule = ind.warnRule)
            }
        }
    }
}

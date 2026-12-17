package com.o2z.subidash.light.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.composables.icons.lucide.*
import com.o2z.subidash.light.service.InternetRadio
import com.o2z.subidash.light.service.LocalMusic
import com.o2z.subidash.light.service.RadioLogos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun InternetRadioHero() {
    val ctx = LocalContext.current
    val st by LocalMusic.state.collectAsStateWithLifecycle()
    val on = st.internetRadio
    Hero(
        cover = { GlowCover(if (on) st.art else null, Lucide.RadioTower, on && st.playing, it) },
        onNext = { if (on) LocalMusic.next(ctx) },
        onPrev = { if (on) LocalMusic.prev(ctx) },
        info = {
            TrackInfo(
                if (on) "Интернет-радио" else "Интернет-радио",
                if (on) st.title else "Каталог Radio Browser",
                if (on) st.artist else "Выберите станцию в списке",
                if (on) st.album else "",
                if (on) st.nextTitle else "",
            )
            if (st.error.isNotBlank() && on) {
                Spacer(Modifier.height(8.dp))
                T(st.error, 14.sp, C.Orange)
            }
        },
        middle = {
            OwnMiddle(
                if (on) st else st.copy(playing = false, durMs = 0),
                if (on) LocalMusic.position() else 0,
                if (on) ({ ms -> LocalMusic.seek(ctx, ms) }) else null,
            )
        },
        controls = {
            Control(Lucide.Shuffle, 54.dp, label = "Перемешать", active = on && st.shuffle) {
                if (on) LocalMusic.setShuffle(ctx, !st.shuffle)
            }
            Control(Lucide.SkipBack, 68.dp, label = "Предыдущая станция") { if (on) LocalMusic.prev(ctx) }
            Control(if (on && st.playing) Lucide.Pause else Lucide.Play, 96.dp, primary = true, label = "Играть / пауза") {
                if (on) LocalMusic.toggle(ctx) else InternetRadio.resume(ctx)
            }
            Control(Lucide.SkipForward, 68.dp, label = "Следующая станция") { if (on) LocalMusic.next(ctx) }
            Control(if (st.repeat == Player.REPEAT_MODE_ONE) Lucide.Repeat1 else Lucide.Repeat, 54.dp, label = "Повтор",
                active = on && st.repeat != Player.REPEAT_MODE_OFF) { if (on) LocalMusic.cycleRepeat(ctx) }
        },
    )
}

@Composable
internal fun InternetRadioPanel() {
    val ctx = LocalContext.current
    val st by LocalMusic.state.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf("popular") }
    var query by remember { mutableStateOf("") }
    var stations by remember { mutableStateOf<List<RadioLogos.Station>?>(null) }
    var error by remember { mutableStateOf("") }
    var country by remember { mutableStateOf(InternetRadio.country(ctx)) }

    LaunchedEffect(tab, query, country) {
        stations = null
        error = ""
        val q = query.trim()
        if (tab == "search" && q.length < 2) {
            stations = emptyList()
        } else {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    when (tab) {
                        "favorites" -> InternetRadio.favorites(ctx)
                        "recent" -> InternetRadio.recent(ctx)
                        "search" -> InternetRadio.search(ctx, q, country)
                        else -> InternetRadio.popular(ctx, country)
                    }
                }
            }
            stations = result.getOrNull()
            error = if (result.isFailure) "Не удалось загрузить каталог. Проверьте интернет." else ""
        }
    }

    PanelBox(Lucide.RadioTower, "Интернет-радио", trailing = {
        Pill("Избранное", Lucide.Star, tab == "favorites", 38.dp) { tab = "favorites" }
    }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("Популярное", Lucide.TrendingUp, tab == "popular", 38.dp) { tab = "popular" }
            Pill("Поиск", Lucide.Search, tab == "search", 38.dp) { tab = "search" }
            Pill("Избранное", Lucide.Star, tab == "favorites", 38.dp) { tab = "favorites" }
            Pill("Недавние", Lucide.Clock, tab == "recent", 38.dp) { tab = "recent" }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val countries = linkedMapOf("" to "Весь мир")
            RadioLogos.COUNTRIES.forEach { (code, name) -> countries[code] = name }
            if (country !in countries) countries[country] = Locale("", country).displayCountry
            countries.forEach { (code, name) ->
                Pill(name, null, country == code, 34.dp) { country = code }
            }
        }
        if (tab == "search") {
            Spacer(Modifier.height(8.dp))
            SearchLine(query, hint = "Название станции или жанр") { query = it }
        }
        Spacer(Modifier.height(8.dp))
        when {
            stations == null -> RadioMessage("Загружаю станции…")
            error.isNotBlank() -> RadioMessage(error)
            tab == "search" && query.trim().length < 2 -> RadioMessage("Введите не менее двух символов")
            stations!!.isEmpty() -> RadioMessage(when (tab) {
                "favorites" -> "Избранных станций пока нет"
                "recent" -> "Вы ещё не слушали станции"
                else -> "Станции не найдены"
            })
            else -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(stations!!, key = { it.id.ifBlank { it.url } }) { station ->
                    val favorite = InternetRadio.isFavorite(ctx, station)
                    val current = st.current == InternetRadio.mediaId(station)
                    val logo = rememberLogo(station.logo)
                    ListRow(
                        station.name,
                        station.tags,
                        current,
                        lead = {
                            Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                                if (logo != null) Image(logo.asImageBitmap(), null,
                                    Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit)
                                else Icon(Lucide.Radio, null, tint = C.Violet)
                            }
                        },
                        trail = {
                            Pill(if (favorite) "★" else "+", if (favorite) Lucide.Star else Lucide.Plus, favorite, 34.dp) {
                                InternetRadio.toggleFavorite(ctx, station)
                                if (tab == "favorites") stations = InternetRadio.favorites(ctx)
                            }
                        },
                    ) { InternetRadio.playQueue(ctx, stations.orEmpty(), stations.orEmpty().indexOf(station)) }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.RadioMessage(text: String) {
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        T(text, 14.sp, C.Sub)
    }
}

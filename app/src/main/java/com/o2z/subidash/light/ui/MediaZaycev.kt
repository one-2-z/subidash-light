package com.o2z.subidash.light.ui

import android.graphics.Bitmap
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.o2z.subidash.light.data.I18n
import com.o2z.subidash.light.service.LocalMusic
import com.o2z.subidash.light.service.Zaycev
import kotlinx.coroutines.flow.MutableStateFlow

// --- Zaycev.net: popular, new, search — no registration (service/Zaycev) ----------------------------------------

/** A cover of the track being played, loaded once; kept for as long as it is shown. */
@Composable
private fun rememberCover(id: Long?, url: String?): Bitmap? {
    val ctx = LocalContext.current
    var bmp by remember(id, url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(id, url) { if (!url.isNullOrEmpty()) bmp = withContext(Dispatchers.IO) { Zaycev.coverTrack(ctx, id, url, 400) } }
    return bmp
}

private val PERIODS = listOf("day" to "За день", "week" to "За неделю", "month" to "За месяц")

@Composable
internal fun ZaycevHero() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st by LocalMusic.state.collectAsStateWithLifecycle()
    val zy by Zaycev.ui.collectAsStateWithLifecycle()
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { pos = LocalMusic.position(); delay(500) } }
    val on = Zaycev.isZy(st.current)
    val t = if (on) Zaycev.trackOf(st.current) else null
    val cover = rememberCover(t?.id, t?.cover)
    Hero(
        cover = { GlowCover(if (on) cover else null, Lucide.Music, on && st.playing, it) },
        onNext = { if (on) LocalMusic.next(ctx) }, onPrev = { if (on) LocalMusic.prev(ctx) },
        info = {
            when {
                !on -> TrackInfo(
                    "Зайцев · без регистрации", if (zy.loading) "Загружаю…" else "Популярное за день",
                    if (zy.loading) "" else "Нажмите ▶ или выберите музыку в списке",
                )
                else -> TrackInfo(
                    I18n.raw(zy.from.ifBlank { "Зайцев" }), I18n.raw(st.title), I18n.raw(st.artist),
                    I18n.raw(st.album), if (st.repeat == androidx.media3.common.Player.REPEAT_MODE_ONE) "" else st.nextTitle,
                )
            }
            if (zy.error.isNotEmpty()) { Spacer(Modifier.height(8.dp)); T(zy.error, 14.sp, C.Orange) }
            else if (st.error.isNotEmpty() && on) { Spacer(Modifier.height(8.dp)); T(st.error, 14.sp, C.Orange) }
        },
        middle = { OwnMiddle(if (on) st else st.copy(playing = false, durMs = 0), if (on) pos else 0, if (on) { ms -> LocalMusic.seek(ctx, ms); pos = ms } else null) },
        controls = {
            Control(Lucide.Shuffle, 54.dp, label = "Перемешать", active = on && st.shuffle) { LocalMusic.setShuffle(ctx, !st.shuffle) }
            Control(Lucide.SkipBack, 68.dp, label = "Предыдущий", onLong = { if (on) LocalMusic.seekBy(ctx, -10_000) }) { if (on) LocalMusic.prev(ctx) }
            Control(if (on && st.playing) Lucide.Pause else Lucide.Play, 96.dp, primary = true, label = "Играть / пауза") {
                if (on) LocalMusic.toggle(ctx) else scope.launch {
                    val list = cachedPopular.value.ifEmpty { withContext(Dispatchers.IO) { runCatching { Zaycev.popular("day", 1).tracks }.getOrDefault(emptyList()) } }
                    if (list.isNotEmpty()) { cachedPopular.value = list; Zaycev.playQueue(ctx, list, 0, "Популярное") }
                }
            }
            Control(Lucide.SkipForward, 68.dp, label = "Следующий", onLong = { if (on) LocalMusic.seekBy(ctx, 10_000) }) { if (on) LocalMusic.next(ctx) }
            Control(if (st.repeat == androidx.media3.common.Player.REPEAT_MODE_ONE) Lucide.Repeat1 else Lucide.Repeat, 54.dp, label = "Повтор",
                active = st.repeat != androidx.media3.common.Player.REPEAT_MODE_OFF && on) { LocalMusic.cycleRepeat(ctx) }
        },
    )
}

/** The last first page of «Популярное», for ▶ before any section was opened. */
private var cachedPopular: MutableStateFlow<List<Zaycev.Track>> = MutableStateFlow(emptyList())

/** The right of «Зайцев»: the sections (popular with its periods, new), search, and the tracks of the open one. */
@Composable
internal fun ZaycevPanel() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var section by remember { mutableStateOf(Zaycev.prefs(ctx).getString("section", "top") ?: "top") }
    var period by remember { mutableStateOf(Zaycev.prefs(ctx).getString("period", "day") ?: "day") }
    var query by remember { mutableStateOf("") }
    PanelBox(Lucide.Music, "Зайцев", trailing = { Pill("Без входа", null, height = 36.dp) { } }) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                Triple("top", "Популярное", Lucide.TrendingUp), Triple("new", "Новинки", Lucide.Sparkles),
                Triple("search", "Поиск", Lucide.Search),
            ).forEach { (id, name, icon) ->
                Pill(name, icon, section == id, 40.dp) {
                    section = id
                    Zaycev.prefs(ctx).edit().putString("section", id).apply()
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        when (section) {
            "new" -> TrackPage("new", "Новинки", { Zaycev.new(it) })
            "search" -> Column(Modifier.weight(1f)) {
                SearchLine(query, hint = "Песня или исполнитель") { query = it }
                Spacer(Modifier.height(8.dp))
                if (query.trim().length < 2) T("Найдётся всё, что есть на zaycev.net", 13.sp, C.Sub, modifier = Modifier.padding(top = 6.dp))
                else TrackPage("s" + query.trim(), "Поиск: ${query.trim()}", { Zaycev.search(query.trim(), it) })
            }
            else -> {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PERIODS.forEach { (id, name) ->
                        Pill(name, null, period == id, 34.dp) {
                            period = id
                            Zaycev.prefs(ctx).edit().putString("period", id).apply()
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                TrackPage("top$period", "Популярное", { Zaycev.popular(period, it) })
            }
        }
    }
}

/** One section's list: the first page, then «Ещё» while the site has more. */
@Composable
private fun ColumnScope.TrackPage(key: String, from: String, load: suspend (Int) -> Zaycev.Page) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val st by LocalMusic.state.collectAsStateWithLifecycle()
    var tracks by remember(key) { mutableStateOf<List<Zaycev.Track>?>(null) }
    var more by remember(key) { mutableStateOf(false) }
    var nextPage by remember(key) { mutableStateOf(2) }
    var loadingMore by remember(key) { mutableStateOf(false) }
    var error by remember(key) { mutableStateOf("") }
    var emptyText by remember(key) { mutableStateOf("Здесь пока пусто") }

    LaunchedEffect(key) {
        val r = withContext(Dispatchers.IO) { runCatching { load(1) } }
        val page = r.getOrNull()
        tracks = page?.tracks
        more = page?.more ?: false
        nextPage = (page?.page ?: 1) + 1
        if (page?.fallback == true) emptyText = "Ничего не найдено"
        error = if (r.isFailure) Zaycev.message(r.exceptionOrNull()) else ""
        tracks?.let { if (key.startsWith("top")) cachedPopular.value = it }
    }

    val l = tracks
    when {
        l == null && error.isEmpty() -> CenteredText("Загружаю…")
        l == null -> CenteredText(error)
        l.isEmpty() -> CenteredText(emptyText)
        else -> ListWithHead({
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill("Слушать", Lucide.Play, height = 38.dp) { Zaycev.playQueue(ctx, l, 0, from) }
                Pill("", Lucide.Shuffle, height = 38.dp) { Zaycev.playQueue(ctx, l, 0, from, shuffle = true) }
                Spacer(Modifier.width(6.dp))
                T(if (more) "Треков: ${l.size}+" else "Треков: ${l.size}", 13.sp, C.Sub)
            }
            Spacer(Modifier.height(6.dp))
        }) {
            items(l.size, key = { "z$it" + l[it].id }) { i ->
                val t = l[i]
                val cur = st.current == Zaycev.PREFIX + t.id
                ZaycevTrackRow(t, cur, cur && st.playing) {
                    if (!t.playable) return@ZaycevTrackRow
                    if (cur) LocalMusic.toggle(ctx) else Zaycev.playQueue(ctx, l, i, from)
                }
            }
            if (more) item(key = "more") {
                ListRow(if (loadingMore) "Загружаю…" else "Ещё", lead = { IconTile(Lucide.ListMusic) }) {
                    if (loadingMore) return@ListRow
                    loadingMore = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { load(nextPage) } }
                        loadingMore = false
                        val page = r.getOrNull()
                        val add = page?.tracks
                        if (add != null) {
                            tracks = l + add
                            more = page.more
                            nextPage = page.page + 1
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.CenteredText(text: String) {
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { T(text, 14.sp, C.Sub, textAlign = TextAlign.Center) }
}

/** A track row: its cover (or a note tile), the title and the artist, the length on the right. */
@Composable
private fun ZaycevTrackRow(t: Zaycev.Track, current: Boolean, playing: Boolean, onClick: () -> Unit) {
    val len = if (t.durationMs > 0) "%d:%02d".format(t.durationMs / 60000, t.durationMs / 1000 % 60) else ""
    ListRow(
        t.title.ifBlank { "—" }, t.artist, current,
        lead = { if (current) Bars(playing) else IconTile(Lucide.Music) },
        trail = { if (len.isNotEmpty()) T(len, 13.sp, C.Sub) },
        onClick = onClick,
    )
}

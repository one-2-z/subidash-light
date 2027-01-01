package com.o2z.subidash.light.service

import android.content.Context
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Internet radio stations from Radio Browser, played by the same ExoPlayer and media session as local music,
 * Yandex Music and Zaycev. FM tuner code remains independent and untouched.
 */
object InternetRadio {
    const val PREFIX = "ir:"
    private const val PREFS = "internet_radio"

    /** Arbitrary community/user radio hosts are supported, but only ordinary HTTP(S) stream URLs are playable. */
    internal fun isPlayableStreamUrl(value: String): Boolean = runCatching {
        val uri = URI(value.trim())
        uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank() && uri.rawUserInfo == null
    }.getOrDefault(false)

    private val known = ConcurrentHashMap<String, RadioLogos.Station>()
    private val liveTracks = ConcurrentHashMap<String, Pair<String, String>>()
    private var artJob: Job? = null
    private var requestedArtId: String? = null

    fun onPlayerTrack(mediaId: String?) {
        if (!isRadio(mediaId)) {
            artJob?.cancel()
            artJob = null
            requestedArtId = null
        }
    }

    fun isRadio(mediaId: String?) = mediaId?.startsWith(PREFIX) == true

    fun stationOf(mediaId: String?): RadioLogos.Station? =
        mediaId?.takeIf(::isRadio)?.removePrefix(PREFIX)?.let(known::get)

    fun liveTrack(mediaId: String): Pair<String, String>? = liveTracks[mediaId]

    /** ICY metadata is timed metadata, separate from the station's static MediaItem metadata. */
    @androidx.annotation.OptIn(markerClass = [UnstableApi::class])
    fun onMetadata(metadata: Metadata) {
        val mediaId = LocalMusic.state.value.current?.takeIf(::isRadio) ?: return
        val icy = (0 until metadata.length()).mapNotNull { metadata[it] as? IcyInfo }.lastOrNull() ?: return
        val raw = icy.title?.trim().orEmpty()
        if (raw.isBlank()) return
        val split = raw.lastIndexOf(" - ")
        val artist = if (split > 0) raw.substring(0, split).trim() else ""
        val title = if (split > 0) raw.substring(split + 3).trim() else raw
        if (title.isBlank()) return
        liveTracks[mediaId] = title to artist
        LocalMusic.state.value = LocalMusic.state.value.copy(title = title, artist = artist)
    }

    /** Internet Radio is intentionally fixed to Russia; the country selector is not exposed in the UI. */
    fun country(ctx: Context): String = "RU"

    fun popular(ctx: Context, country: String = country(ctx)): List<RadioLogos.Station> =
        RadioLogos.popularStreams(ctx, country)

    fun search(ctx: Context, query: String, country: String = country(ctx)): List<RadioLogos.Station> =
        RadioLogos.searchStreams(ctx, country, query)

    fun favorites(ctx: Context): List<RadioLogos.Station> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("favorites", "[]") ?: "[]"
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { i ->
                runCatching { RadioLogos.Station.of(a.getJSONObject(i)) }.getOrNull()
            }.filter { isPlayableStreamUrl(it.url) }
        }.getOrDefault(emptyList())
    }

    fun recent(ctx: Context): List<RadioLogos.Station> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("recent", "[]") ?: "[]"
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { i ->
                runCatching { RadioLogos.Station.of(a.getJSONObject(i)) }.getOrNull()
            }.filter { isPlayableStreamUrl(it.url) }
        }.getOrDefault(emptyList())
    }

    private fun rememberRecent(ctx: Context, station: RadioLogos.Station) {
        val list = (listOf(station) + recent(ctx).filterNot { it.id == station.id || it.url == station.url }).take(30)
        val a = JSONArray()
        list.forEach { a.put(it.json()) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("recent", a.toString()) }
    }

    fun isFavorite(ctx: Context, station: RadioLogos.Station): Boolean =
        favorites(ctx).any { it.id == station.id || it.url == station.url }

    fun toggleFavorite(ctx: Context, station: RadioLogos.Station) {
        val list = favorites(ctx).toMutableList()
        val at = list.indexOfFirst { it.id == station.id || it.url == station.url }
        if (at >= 0) list.removeAt(at) else list.add(station)
        val a = JSONArray()
        list.forEach { a.put(it.json()) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("favorites", a.toString()) }
    }

    private fun key(station: RadioLogos.Station): String =
        station.id.ifBlank { station.url.hashCode().toUInt().toString(16) }

    fun mediaId(station: RadioLogos.Station): String = PREFIX + key(station)

    private fun item(station: RadioLogos.Station): MediaItem {
        val id = key(station)
        known[id] = station
        val metadata = MediaMetadata.Builder()
            .setTitle(station.name)
            .setArtist(station.tags)
            .setAlbumTitle(station.name)
            .setArtworkUri(station.logo.takeIf { it.startsWith("http") }?.toUri())
            .build()
        return MediaItem.Builder()
            .setUri(station.url.toUri())
            .setMediaId(PREFIX + id)
            .setMediaMetadata(metadata)
            .build()
    }

    fun playQueue(ctx: Context, stations: List<RadioLogos.Station>, index: Int, shuffle: Boolean = false) {
        val playable = stations.filter { isPlayableStreamUrl(it.url) }
        if (playable.isEmpty()) return
        val selected = stations.getOrNull(index)
        val selectedIndex = playable.indexOfFirst { it.id == selected?.id || it.url == selected?.url }.coerceAtLeast(0)
        val playIndex = if (shuffle) playable.indices.random() else selectedIndex
        playable[playIndex].let { rememberRecent(ctx, it) }
        val p = LocalMusic.player(ctx)
        LocalMusic.startService(ctx)
        p.shuffleModeEnabled = shuffle
        p.repeatMode = Player.REPEAT_MODE_ALL
        p.setMediaItems(playable.map(::item), playIndex, 0L)
        p.prepare()
        LocalMusic.play(p)
        LocalMusic.state.value = LocalMusic.state.value.copy(error = "")
    }

    /** Persist only station descriptors and the selected index; audio bytes are never cached. */
    fun save(ctx: Context, player: ExoPlayer) {
        val a = JSONArray()
        for (i in 0 until player.mediaItemCount) {
            val mediaId = player.getMediaItemAt(i).mediaId
            val station = stationOf(mediaId) ?: continue
            if (a.length() >= 100) break
            a.put(station.json())
        }
        if (a.length() > 0) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
                putString("queue", a.toString())
                putInt("index", player.currentMediaItemIndex)
                putBoolean("shuffle", player.shuffleModeEnabled)
                putInt("repeat", player.repeatMode)
            }
        }
    }

    /** Restore a saved station queue when Internet Radio is the selected source. */
    fun restore(ctx: Context, player: ExoPlayer): Boolean {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("queue", null) ?: return false
        val stations = runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { i ->
                runCatching { RadioLogos.Station.of(a.getJSONObject(i)) }.getOrNull()
            }.filter { isPlayableStreamUrl(it.url) }
        }.getOrDefault(emptyList())
        if (stations.isEmpty()) return false
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val index = prefs.getInt("index", 0).coerceIn(stations.indices)
        player.shuffleModeEnabled = prefs.getBoolean("shuffle", false)
        player.repeatMode = prefs.getInt("repeat", Player.REPEAT_MODE_ALL)
        player.setMediaItems(stations.map(::item), index, 0L)
        player.prepare()
        return true
    }

    /** Resume the restored stream queue, or start favorites / popular stations on a fresh install. */
    fun resume(ctx: Context): Boolean {
        val p = LocalMusic.player(ctx)
        if (isRadio(p.currentMediaItem?.mediaId)) {
            if (!p.isPlaying) LocalMusic.toggle(ctx)
            return true
        }
        // The player may already exist because another source was used earlier in this session.
        // In that case LocalMusic's one-time startup restore has already passed; restore this queue here.
        if (restore(ctx, p)) {
            LocalMusic.play(p)
            return true
        }
        val app = ctx.applicationContext
        LocalMusic.playbackScope.launch {
            val list = favorites(app).ifEmpty {
                withContext(Dispatchers.IO) { runSuspendCatching { popular(app) }.getOrDefault(emptyList()) }
            }
            if (list.isNotEmpty()) playQueue(app, list, 0)
        }
        return true
    }

    /** The station logo is loaded once and shared by Media, the mini-player and the home widget. */
    fun loadArt(ctx: Context, mediaId: String, logoUrl: String) {
        if (logoUrl.isBlank() || requestedArtId == mediaId) return
        requestedArtId = mediaId
        artJob?.cancel()
        val app = ctx.applicationContext
        artJob = LocalMusic.playbackScope.launch {
            val bitmap = withContext(Dispatchers.IO) { RadioLogos.bitmap(app, logoUrl) }
            if (bitmap != null && LocalMusic.state.value.current == mediaId) {
                LocalMusic.state.value = LocalMusic.state.value.copy(art = bitmap)
            }
        }
    }
}

package com.o2z.subidash.light.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import com.o2z.subidash.light.ssm.SsmTrace
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

/**
 * Zaycev.net in «Медиа», ported back from CarPulse 1.0-beta12 (no registration, the site's open external API).
 * Plays through the same player as the files and Yandex (LocalMusic): an item's URI is `zaycev://track/{id}`,
 * the player's data source asks [resolver] for the direct link just before it opens the item, so a link never
 * expires while the queue stands. Sections: popular for a day / a week / a month, new, search — as in the
 * original. No keys: the site asks only for a browser-like Referer, like any page.
 *
 * Weight: plain HttpURLConnection + the org.json the app already ships; no new dependency.
 */
object Zaycev {
    /** A zaycev item's media id: «zy:» + the track's id. */
    const val PREFIX = "zy:"
    const val SCHEME = "zaycev"
    private const val BASE = "https://zaycev.net"
    /** The same the original sent: the API is open but wants a browser Referer. */
    private const val UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0 Safari/537.36"
    private const val CONNECT_MS = 10_000
    private const val READ_MS = 15_000
    private const val LINK_TTL_MS = 15 * 60_000L

    /** An HTTP or API failure, as YaApi.Err: the code of the site's answer. */
    class Err(val code: Int, msg: String) : IOException(msg)

    /** What to tell the driver about a failure (the texts of the original). */
    fun message(e: Throwable?): String = when {
        e is Err && e.code == 451 -> "Этот трек недоступен для прослушивания"
        e is Err && e.code == 404 -> "Трек не найден на zaycev.net"
        e is Err && e.code == 403 -> "zaycev.net не пускает: возможно, недоступен в этой стране"
        e is Err && e.code >= 500 -> "zaycev.net не отвечает, попробуйте позже"
        e is IOException -> "Нет связи с zaycev.net: проверьте интернет"
        else -> "Не получилось, попробуйте ещё раз"
    }

    // ---- models -------------------------------------------------------------------------------------------

    data class Track(
        val id: Long, val title: String, val artist: String, val durationMs: Long, val cover: String,
        /** The site lets the track play (playbackEnabled). */
        val playable: Boolean = true,
    ) {
        fun save() = JSONObject().put("id", id).put("t", title).put("a", artist).put("d", durationMs).put("c", cover)

        companion object {
            fun load(o: JSONObject?) = o?.let {
                Track(it.optLong("id", 0), it.optString("t"), it.optString("a"), it.optLong("d"), it.optString("c"))
            }
        }
    }

    /** A page uses the site's 1-based page index and page count. */
    data class Page(
        val tracks: List<Track>,
        val page: Int = 1,
        val pages: Int = 1,
        val fallback: Boolean = false,
    ) {
        val more: Boolean get() = tracks.isNotEmpty() && page < pages
    }

    // ---- the API ------------------------------------------------------------------------------------------

    private fun read(c: HttpURLConnection): String {
        val code = c.responseCode
        val stream = if (code >= 400) c.errorStream else c.inputStream
        val body = stream?.use {
            if ("gzip".equals(c.contentEncoding, ignoreCase = true)) GZIPInputStream(it).readBytes().decodeToString()
            else it.readBytes().decodeToString()
        }.orEmpty()
        if (code >= 400) throw Err(code, body.take(512).ifBlank { "HTTP $code" })
        return body
    }

    private fun get(path: String): String {
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = CONNECT_MS
            c.readTimeout = READ_MS
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("Accept-Encoding", "gzip")
            c.setRequestProperty("Referer", "https://zaycev.net/")
            c.setRequestProperty("User-Agent", UA)
            return read(c)
        } finally { c.disconnect() }
    }

    private fun post(path: String, body: String): String {
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = CONNECT_MS
            c.readTimeout = READ_MS
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("Accept-Encoding", "gzip")
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("Referer", "https://zaycev.net/")
            c.setRequestProperty("User-Agent", UA)
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            return read(c)
        } finally { c.disconnect() }
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    /** Popular tracks. The current API is 1-based and requires limitRecommended=0. */
    fun popular(period: String, page: Int): Page {
        val p = page.coerceAtLeast(1)
        val raw = get("/api/external/pages/index/top?page=$p&limit=50&period=${enc(period)}&entity=track&limitRecommended=0")
        return prepare(parse(raw, p))
    }

    /** New tracks. The current API is 1-based and requires limitRecommended=0. */
    fun new(page: Int): Page {
        val p = page.coerceAtLeast(1)
        val raw = get("/api/external/pages/new?page=$p&limit=50&limitRecommended=0")
        return prepare(parse(raw, p))
    }

    /** Search. A popularInSearch response is a server fallback, not a genuine search result. */
    fun search(q: String, page: Int): Page {
        val p = page.coerceAtLeast(1)
        val raw = get("/api/external/pages/search/tracks?q=${enc(q.trim())}&page=$p&limit=20")
        return prepare(parse(raw, p, search = true))
    }

    private fun parse(text: String, requestedPage: Int, search: Boolean = false): Page {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return Page(emptyList(), requestedPage, requestedPage)
        val ids = o.optJSONArray("trackIds") ?: JSONArray()
        val info = o.optJSONObject("tracksInfo") ?: JSONObject()
        val page = o.optInt("page", requestedPage).coerceAtLeast(1)
        val fallback = search && o.optBoolean("popularInSearch", false)
        if (fallback) return Page(emptyList(), page, page, fallback = true)

        val out = ArrayList<Track>(ids.length())
        val seen = HashSet<Long>()
        for (i in 0 until ids.length()) {
            val id = ids.optLong(i, 0)
            if (id <= 0 || !seen.add(id)) continue
            val t = info.optJSONObject(id.toString()) ?: continue
            val title = t.optString("track").trim()
            val artist = t.optString("artistName").trim()
            if (title.isEmpty() && artist.isEmpty()) continue
            val cover = t.optString("imageJpg").trim().ifEmpty { t.optString("imageWebp").trim() }
                .takeIf { it.startsWith("http") }.orEmpty()
            out += Track(id, title, artist, duration(t.opt("duration")), cover, t.optBoolean("playbackEnabled", true))
        }
        val limit = if (search) 20 else 50
        val pages = o.optInt("pagesCount", if (out.size >= limit) page + 1 else page).coerceAtLeast(page)
        return Page(out, page, pages)
    }

    /** "3:25" / "205" / 205 (Number) → milliseconds; 0 when not told. */
    private fun duration(v: Any?): Long {
        val s = when (v) {
            is Number -> v.toLong().toString()
            is String -> v.trim()
            else -> ""
        }
        if (s.isEmpty()) return 0
        val p = s.split(':').map { it.toLongOrNull() ?: return@map 0L }
        val sec = when (p.size) {
            1 -> p[0]
            2 -> p[0] * 60 + p[1]
            3 -> p[0] * 3600 + p[1] * 60 + p[2]
            else -> 0
        }
        return sec * 1000
    }

    /** Batch-resolve the site's streaming hashes before a result page is offered for playback. */
    private fun hashes(ids: List<Long>): Map<Long, String> {
        val out = LinkedHashMap<Long, String>()
        for (chunk in ids.distinct().chunked(100)) {
            val idArray = JSONArray().apply { chunk.forEach { put(it) } }
            val body = JSONObject().put("trackIds", idArray).put("subscription", false).toString()
            val root = JSONObject(post("/api/external/track/filezmeta", body))
            val tracks = root.optJSONArray("tracks") ?: JSONArray()
            for (i in 0 until tracks.length()) {
                val t = tracks.optJSONObject(i) ?: continue
                val id = t.optLong("id", t.optLong("trackId", t.optLong("track_id", 0)))
                val hash = t.optString("streaming").trim()
                if (id > 0 && hash.isNotEmpty()) out[id] = hash
            }
        }
        out.forEach { (id, hash) -> streamHashes[id] = hash }
        return out
    }

    private fun prepare(page: Page): Page {
        if (page.fallback || page.tracks.isEmpty()) return page
        val ids = page.tracks.filter { it.playable }.map { it.id }
        if (ids.isEmpty()) return page
        // A temporary metadata/API failure must not make every song look blocked; the resolver will retry on play.
        val found = runCatching { hashes(ids) }.getOrElse { return page }
        return page.copy(tracks = page.tracks.map { t ->
            if (!t.playable) t else t.copy(playable = found[t.id]?.isNotBlank() == true)
        })
    }

    /** Resolve playback in two steps: track/filezmeta → track/play/{streaming hash}. */
    private fun link(id: Long): String {
        val hash = streamHashes[id] ?: hashes(listOf(id))[id]
            ?: throw Err(451, "track has no streaming hash")
        val root = JSONObject(get("/api/external/track/play/${enc(hash)}"))
        val url = root.optString("url").trim()
        return url.takeIf { it.startsWith("http") } ?: throw Err(404, "play URL not returned")
    }

    /** The track page may provide a larger image than the small catalogue thumbnail. */
    private fun bigCover(id: Long): String? {
        bigCovers[id]?.let { return it }
        val root = JSONObject(get("/api/external/pages/track?id=$id&othersLimit=1&limitPopular=1&limitMusicset=1"))
        val info = root.optJSONObject("info") ?: return null
        val url = info.optString("bigImageJpg").trim().ifEmpty { info.optString("bigImageWebp").trim() }
        return url.takeIf { it.startsWith("http") }?.also { bigCovers[id] = it }
    }

    /**
     * Download and decode a cover entirely in memory. Only the currently playing track is requested;
     * the decoded bitmap is bounded to [size] pixels on its longest side.
     */
    fun cover(ctx: Context, url: String, size: Int): Bitmap? {
        if (url.isBlank()) return null
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 8000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", UA)
            val bytes = c.inputStream.use { it.readBytes() }
            if (bytes.size !in 200..5_000_000) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val limit = size.coerceIn(128, 512)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > limit) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        } finally {
            c.disconnect()
        }
    }

    fun coverTrack(ctx: Context, id: Long?, fallback: String, size: Int): Bitmap? {
        val best = id?.let { runCatching { bigCover(it) }.getOrNull() }?.takeIf { it.isNotBlank() } ?: fallback
        return runCatching { cover(ctx, best, size) }.getOrNull()
    }

    /** Remove cover files written by older versions. Called once; no new cover files are created. */
    private var legacyCoversCleaned = false
    private fun cleanupLegacyCovers(ctx: Context) {
        if (legacyCoversCleaned) return
        synchronized(this) {
            if (legacyCoversCleaned) return
            runCatching { File(ctx.filesDir, "zaycev").deleteRecursively() }
            legacyCoversCleaned = true
        }
    }

    // ---- the state / the queue ----------------------------------------------------------------------------

    /** What the section shows about loading and failures. */
    data class Ui(val from: String = "", val loading: Boolean = false, val error: String = "")
    val ui = MutableStateFlow(Ui())

    private val known = ConcurrentHashMap<Long, Track>()
    /** id → the direct link and when it was asked, to stand a queue without new requests. */
    private val links = ConcurrentHashMap<Long, Pair<String, Long>>()
    private val streamHashes = ConcurrentHashMap<Long, String>()
    private val bigCovers = ConcurrentHashMap<Long, String>()
    private val failures = ConcurrentHashMap<Long, Throwable>()
    private val retried = HashSet<Long>()
    private var from = ""
    private var errors = 0

    fun isZy(mediaId: String?) = mediaId?.startsWith(PREFIX) == true
    fun trackOf(mediaId: String?): Track? = mediaId?.takeIf(::isZy)?.let { known[it.removePrefix(PREFIX).toLongOrNull()] }
    private fun idOf(mediaId: String?): Long? = mediaId?.takeIf(::isZy)?.removePrefix(PREFIX)?.toLongOrNull()

    /** The cover of the track being played, loaded in the background and shown when it's there (as YaMusic.loadArt). */
    private var artJob: kotlinx.coroutines.Job? = null
    private var requestedArtId: String? = null

    fun onPlayerTrack(mediaId: String?) {
        if (!isZy(mediaId)) {
            artJob?.cancel()
            artJob = null
            requestedArtId = null
        }
    }

    internal fun playerReleased() {
        onPlayerTrack(null)
        ui.value = ui.value.copy(loading = false)
    }

    fun loadArt(mediaId: String, cover: String) {
        val c = LocalMusic.appContext ?: return
        if (cover.isBlank() || requestedArtId == mediaId) return
        requestedArtId = mediaId
        artJob?.cancel()
        artJob = LocalMusic.playbackScope.launch {
            val b = withContext(Dispatchers.IO) {
                cleanupLegacyCovers(c)
                coverTrack(c, idOf(mediaId), cover, 512)
            }
            if (b != null && LocalMusic.state.value.current == mediaId) {
                LocalMusic.state.value = LocalMusic.state.value.copy(art = b)
            }
        }
    }

    fun item(t: Track): MediaItem {
        known[t.id] = t
        return MediaItem.Builder().setUri("$SCHEME://track/${t.id}".toUri()).setMediaId(PREFIX + t.id)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist)
                .setArtworkUri(t.cover.takeIf { it.isNotEmpty() }?.toUri()).build())
            .build()
    }

    /** The section / period chosen, kept in the app's own prefs (as the original did). */
    fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("zaycev", Context.MODE_PRIVATE)

    // ---- the link, on the player's loading thread ---------------------------------------------------------

    /**
     * The player's data source asks here before it opens an item: a `zaycev://` one becomes the direct link
     * (a browser UA on it — the site answers 403 to the default Java UA), anything else passes as it is.
     * Not found or not allowed isn't retried by the player ([FileNotFoundException]); the network is.
     */
    fun resolver(ctx: Context) = object : ResolvingDataSource.Resolver {
        @androidx.annotation.OptIn(markerClass = [UnstableApi::class])
        override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
            if (dataSpec.uri.scheme != SCHEME) return dataSpec
            val id = dataSpec.uri.lastPathSegment?.toLongOrNull() ?: throw FileNotFoundException("zaycev: no id")
            val now = android.os.SystemClock.elapsedRealtime()
            val url = links[id]?.takeIf { now - it.second < LINK_TTL_MS }?.first ?: try {
                link(id).also { links[id] = it to now }
            } catch (e: Throwable) {
                failures[id] = e
                SsmTrace.log("zaycev: no link for $id: ${(e as? Err)?.code ?: e.javaClass.simpleName}")
                throw if (e is Err && e.code in 400..499) FileNotFoundException("zaycev ${e.code}") else e as? IOException ?: IOException(e)
            }
            failures.remove(id)
            return dataSpec.withUri(url.toUri()).withAdditionalHeaders(mapOf("User-Agent" to UA))
        }
    }

    // ---- starting -----------------------------------------------------------------------------------------

    /** A section's tracks: [from] is its name (shown in the hero while it plays). */
    fun playQueue(ctx: Context, tracks: List<Track>, index: Int, from: String, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        this.from = from
        errors = 0
        retried.clear()
        ui.value = Ui(from = from)
        val playable = tracks.filter { it.playable }
        if (playable.isEmpty()) { fail(Err(451, "blocked")); return }
        val p = LocalMusic.player(ctx)
        LocalMusic.startService(ctx)
        p.shuffleModeEnabled = shuffle
        p.repeatMode = Player.REPEAT_MODE_ALL
        val selectedId = tracks.getOrNull(index)?.id
        val selectedIndex = playable.indexOfFirst { it.id == selectedId }
        val i = if (shuffle) playable.indices.random() else selectedIndex.takeIf { it >= 0 } ?: 0
        p.setMediaItems(playable.map(::item), i, 0)
        p.prepare()
        LocalMusic.play(p)
        ui.value = ui.value.copy(loading = false, error = "")
        LocalMusic.state.value = LocalMusic.state.value.copy(error = "")
        save(p)
    }

    /** Automatic resume only uses the active or saved queue. Popular tracks require a manual start. */
    fun resume(ctx: Context, allowPopular: Boolean = true): Boolean {
        val p = LocalMusic.playerOrNull()
        if (p != null && isZy(p.currentMediaItem?.mediaId)) { if (!p.isPlaying) LocalMusic.toggle(ctx); return true }
        if (restore(ctx)) return true
        if (!allowPopular) return false

        // No saved Zaycev queue yet: start with today's popular tracks, off the main thread.
        val c = ctx.applicationContext
        LocalMusic.playbackScope.launch {
            ui.value = Ui(from = "Популярное", loading = true)
            val result = withContext(Dispatchers.IO) { runSuspendCatching { popular("day", 1).tracks } }
            val tracks = result.getOrNull().orEmpty()
            if (tracks.isNotEmpty()) playQueue(c, tracks, 0, "Популярное")
            else ui.value = Ui(from = "Популярное", error = result.exceptionOrNull()?.let(::message).orEmpty())
        }
        return true
    }

    // ---- the player's events (main thread, from LocalMusic) ----------------------------------------------

    fun onError(p: ExoPlayer, e: PlaybackException): Boolean {
        val id = idOf(p.currentMediaItem?.mediaId) ?: return false
        val cause = failures[id]
        SsmTrace.log("zaycev: ${e.errorCodeName} on $id${cause?.let { " (" + ((it as? Err)?.code ?: it.javaClass.simpleName) + ")" }.orEmpty()}")
        if (id !in retried && (cause == null || cause !is Err || cause.code !in 400..499)) {
            // once more with a fresh link: the first one may have gone stale while the queue stood
            retried += id
            links.remove(id)
            p.prepare()
            p.playWhenReady = true
            return true
        }
        if (++errors >= 3) { fail(cause ?: Err(502, "playback")); return true }
        LocalMusic.playbackScope.launch {
            kotlinx.coroutines.delay(1200)
            if (LocalMusic.playerOrNull() !== p || !isZy(p.currentMediaItem?.mediaId)) return@launch
            if (p.hasNextMediaItem()) { p.seekToNextMediaItem(); p.prepare(); p.playWhenReady = true }
        }
        return true
    }

    private fun fail(e: Throwable?) {
        val msg = message(e)
        ui.value = ui.value.copy(loading = false, error = msg)
        LocalMusic.state.value = LocalMusic.state.value.copy(error = msg)
    }

    // ---- the place (resume) -------------------------------------------------------------------------------

    private fun saved(c: Context) = c.applicationContext.getSharedPreferences("zaycev_play", Context.MODE_PRIVATE)

    /** Kept by LocalMusic.save for a zaycev queue: five behind, sixty ahead, the track and its position. */
    fun save(p: Player) {
        val c = LocalMusic.appContext ?: return
        val i = p.currentMediaItemIndex
        if (i < 0 || !isZy(p.currentMediaItem?.mediaId)) return
        val lo = maxOf(0, i - 5)
        val hi = minOf(p.mediaItemCount, i + 60)
        val q = JSONArray()
        for (k in lo until hi) trackOf(p.getMediaItemAt(k).mediaId)?.let { q.put(it.save()) }
        val o = JSONObject().put("f", from).put("i", i - lo).put("p", p.currentPosition)
        saved(c).edit {
            putString("q", o.toString())
            putString("queue", q.toString())
        }
    }

    fun hasSaved(c: Context) = saved(c).contains("q")

    /** The saved queue back into the player; false when nothing was saved. */
    private fun restore(ctx: Context): Boolean {
        val sp = saved(ctx)
        val o = runCatching { JSONObject(sp.getString("q", null) ?: return false) }.getOrNull() ?: return false
        val q = runCatching { JSONArray(sp.getString("queue", "[]")) }.getOrDefault(JSONArray())
        val tracks = (0 until q.length()).mapNotNull { Track.load(q.optJSONObject(it)) }
        if (tracks.isEmpty()) return false
        from = o.optString("f", "")
        errors = 0
        retried.clear()
        ui.value = Ui(from = from)
        val p = LocalMusic.player(ctx)
        LocalMusic.startService(ctx)
        p.repeatMode = Player.REPEAT_MODE_ALL
        p.setMediaItems(tracks.map(::item), o.optInt("i", 0), maxOf(0L, o.optLong("p", 0)))
        p.prepare()
        LocalMusic.play(p)
        return true
    }

    fun forget(c: Context) = saved(c).edit { clear() }
}

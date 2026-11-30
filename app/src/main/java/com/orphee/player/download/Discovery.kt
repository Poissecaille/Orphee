package com.orphee.player.download

import android.content.Context
import android.util.Log
import com.orphee.player.data.Library
import com.orphee.player.data.MusicRepository
import com.orphee.player.data.PlayHistory
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

/** Album proposé : trouvé via Deezer, disponible en playlist YouTube. */
data class Suggestion(
    val key: String,
    val artist: String,
    val album: String,
    val year: String?,
    val coverUrl: String?,
    /** Pourquoi on le propose (« Similaire à X » / « Autre album de X »). */
    val reason: String,
    val youtubeUrl: String,
    val youtubeTitle: String,
)

data class DiscoverState(
    val current: Suggestion? = null,
    val loading: Boolean = false,
    val message: String? = null,
    val wishlist: List<Suggestion> = emptyList(),
)

/**
 * « Découvrir » : à partir des artistes de la bibliothèque (les plus écoutés d'abord),
 * propose des albums complets d'artistes similaires (Deezer /related) et les albums manquants
 * de tes artistes, à condition qu'une playlist YouTube de l'album existe.
 * Oui → liste « à télécharger » ; Non → jamais reproposé.
 */
class Discovery(
    private val context: Context,
    private val music: MusicRepository,
    private val history: PlayHistory,
    private val downloader: Downloader,
    private val scope: CoroutineScope,
) {
    private val file = File(context.filesDir, "discovery.json")
    private val decided = HashMap<String, String>()
    private val _state = MutableStateFlow(DiscoverState())
    val state: StateFlow<DiscoverState> = _state.asStateFlow()

    private val queue = ArrayDeque<Candidate>()
    private var sourceIndex = 0
    private var sources: List<String> = emptyList()
    private var job: Job? = null
    private var loaded = false

    private data class Candidate(val artist: String, val album: String, val year: String?, val cover: String?, val reason: String)

    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun keyOf(artist: String, album: String) = norm(artist) + "|" + norm(album)

    // ---------- Persistance ----------

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            if (!file.exists()) return
            val o = JSONObject(file.readText())
            o.optJSONObject("decided")?.let { d -> d.keys().forEach { decided[it] = d.getString(it) } }
            val wish = o.optJSONArray("wish") ?: JSONArray()
            val list = (0 until wish.length()).map { i ->
                val w = wish.getJSONObject(i)
                Suggestion(w.getString("key"), w.getString("artist"), w.getString("album"), w.optString("year").ifBlank { null },
                    w.optString("cover").ifBlank { null }, w.optString("reason"), w.getString("yt"), w.optString("ytTitle"))
            }
            _state.update { it.copy(wishlist = list) }
        }.onFailure { Log.w(TAG, "load", it) }
    }

    private fun save() {
        val snapshot = _state.value.wishlist
        val dec = HashMap(decided)
        scope.launch(Dispatchers.IO) {
            runCatching {
                val o = JSONObject()
                o.put("decided", JSONObject(dec as Map<*, *>))
                o.put("wish", JSONArray().apply {
                    snapshot.forEach { s ->
                        put(JSONObject().put("key", s.key).put("artist", s.artist).put("album", s.album).put("year", s.year ?: "")
                            .put("cover", s.coverUrl ?: "").put("reason", s.reason).put("yt", s.youtubeUrl).put("ytTitle", s.youtubeTitle))
                    }
                })
                file.writeText(o.toString())
            }
        }
    }

    // ---------- Interaction ----------

    /** Prépare la prochaine proposition si besoin. */
    fun start() {
        scope.launch(Dispatchers.IO) { load() }
        if (_state.value.current == null && job?.isActive != true) next()
    }

    fun answer(yes: Boolean) {
        val s = _state.value.current ?: return
        decided[s.key] = if (yes) "yes" else "no"
        _state.update { st ->
            st.copy(current = null, wishlist = if (yes) st.wishlist + s else st.wishlist)
        }
        save()
        next()
    }

    fun removeWish(key: String) {
        _state.update { it.copy(wishlist = it.wishlist.filterNot { w -> w.key == key }) }
        save()
    }

    /** Envoie des albums de la liste vers la file de téléchargement (artiste + album imposés). */
    fun download(items: List<Suggestion>) {
        items.forEach { s ->
            scope.launch {
                val outcome = downloader.search(s.youtubeUrl).getOrNull() ?: return@launch
                val named = outcome.copy(playlistTitle = s.album)
                val plId = downloader.playlistFor(named)
                named.results.forEachIndexed { i, r ->
                    downloader.enqueue(
                        r.url, r.title, null, albumOverride = s.album,
                        playlist = plId?.let { PlaylistLink(it, s.album, i) },
                        forcedArtist = s.artist,
                    )
                }
                removeWish(s.key)
            }
        }
    }

    /** Recommence l'analyse (après ajout de musique, par exemple). */
    fun refresh() {
        job?.cancel()
        queue.clear()
        sourceIndex = 0
        sources = emptyList()
        _state.update { it.copy(current = null, message = null) }
        next()
    }

    private fun next() {
        job?.cancel()
        job = scope.launch {
            _state.update { it.copy(loading = true, message = null) }
            val found = withContext(Dispatchers.IO) { runCatching { findNext() }.onFailure { Log.w(TAG, "next", it) }.getOrNull() }
            _state.update {
                it.copy(
                    current = found, loading = false,
                    message = if (found == null) "Plus de proposition pour l'instant. Ajoute de la musique ou réessaie plus tard." else null,
                )
            }
        }
    }

    // ---------- Recherche ----------

    private suspend fun findNext(): Suggestion? {
        load()
        if (!downloader.ensureReady()) throw IllegalStateException("Moteur yt-dlp indisponible")
        val lib = music.awaitLoaded()
        if (sources.isEmpty()) sources = rankArtists(lib)
        var guard = 0
        while (guard++ < 60) {
            val c = queue.removeFirstOrNull() ?: run {
                if (sourceIndex >= sources.size) return null
                fillFrom(sources[sourceIndex++], lib)
                null
            } ?: continue
            val key = keyOf(c.artist, c.album)
            if (decided.containsKey(key) || _state.value.wishlist.any { it.key == key }) continue
            val yt = findYoutubeAlbum(c.artist, c.album) ?: continue
            return Suggestion(key, c.artist, c.album, c.year, c.cover, c.reason, yt.first, yt.second)
        }
        return null
    }

    /** Artistes de la bibliothèque, les plus écoutés (30 j) puis les plus fournis. */
    private fun rankArtists(lib: Library): List<String> {
        val listened = history.events.value.mapNotNull { e -> lib.byId[e.trackId]?.artist?.let { it to e.listenedMs } }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
        return lib.artists.map { it.name }
            .filter { it != "Artiste inconnu" && it.isNotBlank() }
            .sortedWith(compareByDescending<String> { listened[it] ?: 0L }.thenByDescending { n -> lib.artists.first { it.name == n }.tracks.size })
            .take(20)
    }

    /** Ajoute à la file : albums manquants de l'artiste, puis 2 albums de chacun de ses artistes similaires. */
    private fun fillFrom(artistName: String, lib: Library) {
        val id = deezerArtistId(artistName) ?: return
        val owned = lib.albums.filter { it.artist.equals(artistName, true) }.map { norm(it.title) }.toSet()
        deezerAlbums(id).filter { norm(it.second) !in owned }.take(3).forEach { (_, title, year, cover) ->
            queue.addLast(Candidate(artistName, title, year, cover, "Autre album de $artistName"))
        }
        val libArtists = lib.artists.map { norm(it.name) }.toSet()
        val related = deezerRelated(id)
        related.forEach { (rid, rname) ->
            val alreadyHave = norm(rname) in libArtists
            deezerAlbums(rid).take(if (alreadyHave) 1 else 2).forEach { (_, title, year, cover) ->
                queue.addLast(Candidate(rname, title, year, cover, "Similaire à $artistName"))
            }
        }
    }

    private data class DzAlbum(val id: Long, val title: String, val year: String?, val cover: String?)

    private fun deezerArtistId(name: String): Long? {
        val data = JSONObject(get("https://api.deezer.com/search/artist?q=${enc(name)}&limit=5")).optJSONArray("data") ?: return null
        for (i in 0 until data.length()) {
            val a = data.getJSONObject(i)
            if (norm(a.optString("name")) == norm(name)) return a.optLong("id")
        }
        return data.optJSONObject(0)?.optLong("id")
    }

    private fun deezerRelated(id: Long): List<Pair<Long, String>> {
        val data = JSONObject(get("https://api.deezer.com/artist/$id/related?limit=6")).optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).map { i -> data.getJSONObject(i).let { it.optLong("id") to it.optString("name") } }
    }

    private fun deezerAlbums(id: Long): List<DzAlbum> {
        val data = JSONObject(get("https://api.deezer.com/artist/$id/albums?limit=50")).optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).map { data.getJSONObject(it) }
            .filter { it.optString("record_type") in setOf("album", "ep") }
            .map { DzAlbum(it.optLong("id"), it.optString("title"), it.optString("release_date").take(4).ifBlank { null },
                it.optString("cover_medium").ifBlank { null }) }
            .distinctBy { norm(it.title) }
    }

    /** Cherche une playlist YouTube de l'album (de préférence « Album - … » de YouTube Music). */
    private fun findYoutubeAlbum(artist: String, album: String): Pair<String, String>? {
        val url = "https://www.youtube.com/results?search_query=${enc("$artist $album album")}&sp=EgIQAw%3D%3D"
        val req = YoutubeDLRequest(url).addOption("--flat-playlist").addOption("-J").addOption("--no-warnings")
            .addOption("--playlist-end", "8")
        val json = JSONObject(YoutubeDL.getInstance().execute(req).out)
        val entries = json.optJSONArray("entries") ?: return null
        val nAlbum = norm(album)
        val nArtist = norm(artist)
        var best: Pair<String, String>? = null
        var bestScore = 0
        for (i in 0 until entries.length()) {
            val e = entries.optJSONObject(i) ?: continue
            val title = e.optString("title")
            val nt = norm(title)
            val channel = norm(e.optString("channel").ifBlank { e.optString("uploader") })
            if (!nt.contains(nAlbum)) continue
            var score = 1
            if (title.startsWith("Album - ", ignoreCase = true)) score += 3
            if (channel.contains(nArtist) || nt.contains(nArtist)) score += 2
            if (score > bestScore) {
                val link = e.optString("url").ifBlank { "https://www.youtube.com/playlist?list=" + e.optString("id") }
                best = link to title
                bestScore = score
            }
        }
        return best
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Orphee-Android/1.0")
        return try { c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
    }

    private companion object { const val TAG = "OrpheeDiscover" }
}

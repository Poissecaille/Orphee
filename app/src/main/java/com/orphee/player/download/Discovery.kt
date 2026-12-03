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
    /** Album Deezer (pour retrouver l'extrait). */
    val dzAlbumId: Long? = null,
    /** Morceau le plus populaire de l'album (rang Deezer) : null = pas encore cherché, -1 = aucun extrait. */
    val previewTrackId: Long? = null,
    val previewTitle: String? = null,
)

data class DiscoverState(
    /** Propositions en attente de réponse (remplies en arrière-plan). */
    val pool: List<Suggestion> = emptyList(),
    val searching: Boolean = false,
    val message: String? = null,
    val wishlist: List<Suggestion> = emptyList(),
    /** Toutes les sources ont été explorées (on repart dans 24 h). */
    val exhausted: Boolean = false,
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

    private data class Candidate(val artist: String, val album: String, val year: String?, val cover: String?, val reason: String, val dzId: Long)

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
            val list = (0 until wish.length()).map { i -> fromJson(wish.getJSONObject(i)) }
            val poolArr = o.optJSONArray("pool") ?: JSONArray()
            val pool = (0 until poolArr.length()).map { i -> fromJson(poolArr.getJSONObject(i)) }
            sourceIndex = o.optInt("sourceIndex", 0)
            exhaustedAt = o.optLong("exhaustedAt", 0L)
            _state.update { it.copy(wishlist = list, pool = pool) }
        }.onFailure { Log.w(TAG, "load", it) }
    }

    private fun fromJson(w: JSONObject) = Suggestion(
        w.getString("key"), w.getString("artist"), w.getString("album"), w.optString("year").ifBlank { null },
        w.optString("cover").ifBlank { null }, w.optString("reason"), w.getString("yt"), w.optString("ytTitle"),
        w.optLong("dzAlbum", 0L).takeIf { it != 0L }, w.optLong("pvId", 0L).takeIf { it != 0L },
        w.optString("pvTitle").ifBlank { null },
    )

    private fun toJson(s: Suggestion) = JSONObject().put("key", s.key).put("artist", s.artist).put("album", s.album)
        .put("year", s.year ?: "").put("cover", s.coverUrl ?: "").put("reason", s.reason).put("yt", s.youtubeUrl)
        .put("ytTitle", s.youtubeTitle).put("dzAlbum", s.dzAlbumId ?: 0L).put("pvId", s.previewTrackId ?: 0L)
        .put("pvTitle", s.previewTitle ?: "")

    private fun save() {
        val snapshot = _state.value.wishlist
        val pool = _state.value.pool
        val idx = sourceIndex
        val exh = exhaustedAt
        val dec = HashMap(decided)
        scope.launch(Dispatchers.IO) {
            runCatching {
                val o = JSONObject()
                o.put("decided", JSONObject(dec as Map<*, *>))
                o.put("wish", JSONArray().apply { snapshot.forEach { put(toJson(it)) } })
                o.put("pool", JSONArray().apply { pool.forEach { put(toJson(it)) } })
                o.put("sourceIndex", idx)
                o.put("exhaustedAt", exh)
                file.writeText(o.toString())
            }
        }
    }

    /** Restauration : contenu brut du fichier de découverte. */
    fun exportRaw(): String? = file.takeIf { it.exists() }?.readText()

    fun importRaw(raw: String) {
        job?.cancel()
        file.writeText(raw)
        decided.clear()
        queue.clear()
        sources = emptyList()
        loaded = false
        _state.value = DiscoverState()
        load()
    }

    // ---------- Interaction ----------

    /** Lance (ou relance) le remplissage en arrière-plan tant que l'app tourne. */
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { fillLoop(POOL_TARGET) }
    }

    /** Remplissage borné, utilisé par la tâche périodique (app fermée). */
    suspend fun fillOnce(max: Int) {
        if (job?.isActive == true) return
        fillLoop(minOf(POOL_TARGET, _state.value.pool.size + max))
    }

    fun answer(s: Suggestion, yes: Boolean) {
        decided[s.key] = if (yes) "yes" else "no"
        _state.update { st ->
            st.copy(pool = st.pool.filterNot { it.key == s.key }, wishlist = if (yes) st.wishlist + s else st.wishlist)
        }
        save()
        start()
    }

    fun removeWish(key: String) {
        _state.update { it.copy(wishlist = it.wishlist.filterNot { w -> w.key == key }) }
        save()
    }

    /** Envoie des albums de la liste vers la file de téléchargement (artiste + album imposés). */
    fun download(items: List<Suggestion>) {
        items.forEach { s ->
            // retiré immédiatement de la liste : un second appui ne peut plus le relancer
            removeWish(s.key)
            downloader.downloadAlbum(s.youtubeUrl, s.artist, s.album, s.year, emptyList())
        }
    }

    /** Repart de zéro dans les sources (après ajout de musique, par exemple). */
    fun refresh() {
        job?.cancel()
        queue.clear()
        sourceIndex = 0
        exhaustedAt = 0L
        sources = emptyList()
        _state.update { it.copy(message = null, exhausted = false) }
        save()
        start()
    }

    /**
     * Boucle douce : une proposition à la fois, avec des pauses (Deezer ≥ 1,5 s entre appels,
     * YouTube ≥ 20 s entre recherches). S'arrête quand la réserve est pleine.
     */
    private suspend fun fillLoop(target: Int) {
        withContext(Dispatchers.IO) { load() }
        if (exhaustedAt > 0 && System.currentTimeMillis() - exhaustedAt < 24 * 3600_000L) {
            _state.update { it.copy(exhausted = true) }
            return
        }
        // retire de la réserve ce qui est entre-temps arrivé dans la bibliothèque
        val lib = music.awaitLoaded()
        _state.update { st -> st.copy(pool = st.pool.filterNot { owned(it.artist, it.album, lib) }) }
        backfillPreviews()
        while (_state.value.pool.size < target) {
            _state.update { it.copy(searching = true, message = null) }
            val found = withContext(Dispatchers.IO) {
                runCatching { findNext() }.onFailure {
                    Log.w(TAG, "next", it)
                    _state.update { st -> st.copy(message = "Recherche interrompue : ${it.message?.take(100)}") }
                }.getOrNull()
            }
            if (found == null) {
                if (sourceIndex >= sources.size && queue.isEmpty() && sources.isNotEmpty()) {
                    exhaustedAt = System.currentTimeMillis()
                    _state.update { it.copy(exhausted = true) }
                }
                break
            }
            _state.update { it.copy(pool = it.pool + found) }
            save()
            kotlinx.coroutines.delay(YT_GAP_MS)
        }
        _state.update { it.copy(searching = false) }
        save()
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
            if (decided.containsKey(key) || _state.value.wishlist.any { it.key == key } || _state.value.pool.any { it.key == key }) continue
            if (owned(c.artist, c.album, lib) || inDownloads(c.artist, c.album)) continue
            val yt = findYoutubeAlbum(c.artist, c.album) ?: continue
            val top = runCatching { topTrack(c.dzId) }.getOrNull()
            return Suggestion(key, c.artist, c.album, c.year, c.cover, c.reason, yt.first, yt.second,
                c.dzId, top?.first ?: -1L, top?.second)
        }
        return null
    }

    /** Titre d'album sans les mentions d'édition (Deluxe, Remastered, année…). */
    private fun albumCore(s: String) = norm(
        s.replace(Regex("[\\(\\[][^\\)\\]]*[\\)\\]]"), " ")
            .replace(Regex("(?i)\\b(deluxe|edition|remaster(ed)?|expanded|bonus|version|anniversary|special)\\b"), " ")
    )

    private fun sameAlbum(a: String, b: String): Boolean {
        val x = albumCore(a); val y = albumCore(b)
        return x.isNotEmpty() && y.isNotEmpty() && (x == y || x.contains(y) || y.contains(x))
    }

    /** L'album est-il déjà dans la bibliothèque (pour cet artiste, ou sous n'importe quel artiste à titre identique) ? */
    private fun owned(artist: String, album: String, lib: Library): Boolean {
        val na = norm(artist)
        return lib.albums.any { a ->
            sameAlbum(a.title, album) && (norm(a.artist) == na || a.tracks.any { t -> norm(t.artist) == na } ||
                albumCore(a.title) == albumCore(album) && albumCore(album).length > 6)
        }
    }

    /** Album possédé (même tolérance que les propositions), pour l'onglet Artiste. */
    fun isOwnedAlbum(artist: String, album: String) = owned(artist, album, music.library.value)

    /** Ajout manuel à la liste « À télécharger » (onglet Artiste). */
    fun addWish(s: Suggestion) {
        if (_state.value.wishlist.any { it.key == s.key }) return
        scope.launch(Dispatchers.IO) { load() }
        decided[s.key] = "yes"
        _state.update { it.copy(wishlist = it.wishlist + s, pool = it.pool.filterNot { p -> p.key == s.key }) }
        save()
    }

    fun keyFor(artist: String, album: String) = keyOf(artist, album)

    /** Pour l'affichage : la proposition est-elle désormais dans la bibliothèque ? */
    fun isOwned(s: Suggestion) = owned(s.artist, s.album, music.library.value)

    /** Déjà dans la file de téléchargement (en cours ou terminé dans cette session) ? */
    private fun inDownloads(artist: String, album: String) = downloader.jobs.value.any { j ->
        val al = j.meta?.album ?: j.albumOverride
        val ar = j.meta?.artist ?: j.forcedArtist
        al != null && ar != null && j.status != JobStatus.CANCELED && j.status != JobStatus.ERROR &&
            sameAlbum(al, album) && norm(ar) == norm(artist)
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
        deezerAlbums(id).filterNot { owned(artistName, it.title, lib) }.take(3).forEach { (dz, title, year, cover) ->
            queue.addLast(Candidate(artistName, title, year, cover, "Autre album de $artistName", dz))
        }
        val libArtists = lib.artists.map { norm(it.name) }.toSet()
        val related = deezerRelated(id)
        related.forEach { (rid, rname) ->
            val alreadyHave = norm(rname) in libArtists
            deezerAlbums(rid).filterNot { owned(rname, it.title, lib) }.take(if (alreadyHave) 1 else 2).forEach { (dz, title, year, cover) ->
                queue.addLast(Candidate(rname, title, year, cover, "Similaire à $artistName", dz))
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

    // ---------- Extraits ----------

    /** Morceau le plus populaire de l'album selon le rang Deezer, avec un extrait disponible. */
    private fun topTrack(albumId: Long): Pair<Long, String>? {
        val data = JSONObject(get("https://api.deezer.com/album/$albumId/tracks?limit=100")).optJSONArray("data") ?: return null
        return (0 until data.length()).map { data.getJSONObject(it) }
            .filter { it.optString("preview").isNotBlank() && it.optBoolean("readable", true) }
            .maxByOrNull { it.optLong("rank") }
            ?.let { it.optLong("id") to it.optString("title_short").ifBlank { it.optString("title") } }
    }

    private fun findDeezerAlbum(artist: String, album: String): Long? {
        val q = enc("artist:\"$artist\" album:\"$album\"")
        val data = JSONObject(get("https://api.deezer.com/search/album?q=$q&limit=5")).optJSONArray("data") ?: return null
        val all = (0 until data.length()).map { data.getJSONObject(it) }
        return (all.firstOrNull { sameAlbum(it.optString("title"), album) } ?: all.firstOrNull())?.optLong("id")
    }

    /** Complète en douceur les propositions enregistrées avant l'arrivée des extraits. */
    private suspend fun backfillPreviews() = withContext(Dispatchers.IO) {
        for (s in _state.value.pool.filter { it.previewTrackId == null }) {
            val upd = runCatching {
                val dz = s.dzAlbumId ?: findDeezerAlbum(s.artist, s.album)
                val top = dz?.let { topTrack(it) }
                s.copy(dzAlbumId = dz, previewTrackId = top?.first ?: -1L, previewTitle = top?.second)
            }.getOrNull() ?: continue
            _state.update { st -> st.copy(pool = st.pool.map { if (it.key == s.key) upd else it }) }
        }
        save()
    }

    /** URL fraîche de l'extrait de 30 s (les liens Deezer expirent). */
    fun previewUrl(trackId: Long): String? =
        JSONObject(get("https://api.deezer.com/track/$trackId")).optString("preview").ifBlank { null }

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

    private var lastDeezer = 0L

    @Synchronized
    private fun get(url: String): String {
        // au moins 1,5 s entre deux appels Deezer
        val wait = lastDeezer + DEEZER_GAP_MS - System.currentTimeMillis()
        if (wait > 0) Thread.sleep(wait)
        lastDeezer = System.currentTimeMillis()
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Orphee-Android/1.0")
        return try { c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
    }

    private var exhaustedAt = 0L

    private companion object {
        const val TAG = "OrpheeDiscover"
        const val POOL_TARGET = 100
        const val YT_GAP_MS = 20_000L
        const val DEEZER_GAP_MS = 1_500L
    }
}

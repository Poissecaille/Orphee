package com.orphee.player.download

import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

data class DzArtist(val id: Long, val name: String, val picture: String?, val fans: Int, val albums: Int)

enum class ReleaseType(val label: String) { ALBUM("Albums"), EP("EP"), SINGLE("Singles"), COMPILE("Compilations") }

data class DzRelease(val id: Long, val title: String, val year: String?, val cover: String?, val type: ReleaseType)

/** Morceau trouvé chez un artiste : sur quelle sortie il figure. */
data class DzTrackHit(val albumId: Long, val albumTitle: String, val track: String)

data class DzAlbumDetail(val release: DzRelease, val artist: String, val tracks: List<String>)

/** Playlist YouTube candidate pour un album, avec le nombre de titres qui correspondent à Deezer. */
data class YtCandidate(val url: String, val title: String, val channel: String, val count: Int, val matched: Int, val official: Boolean)

/**
 * Parcours d'un artiste : recherche (Deezer), discographie, détail d'album, playlists YouTube candidates.
 * Ménagement des services : un appel Deezer au plus toutes les 0,7 s (toutes vues confondues),
 * un appel yt-dlp à la fois avec une pause, et tout est mis en cache pour la session.
 */
class ArtistBrowser {
    private val gate = Mutex()
    private var lastCall = 0L
    private val ytGate = Mutex()

    private val searchCache = ConcurrentHashMap<String, List<DzArtist>>()
    private val albumsCache = ConcurrentHashMap<Long, List<DzRelease>>()
    private val detailCache = ConcurrentHashMap<Long, DzAlbumDetail>()
    private class Box(val value: YtCandidate?)
    private val quickCache = ConcurrentHashMap<String, Box>()
    private val candidatesCache = ConcurrentHashMap<String, List<YtCandidate>>()

    fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()

    private suspend fun deezer(url: String): JSONObject = gate.withLock {
        val wait = lastCall + 700 - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        lastCall = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "Orphee-Android/1.0")
            try { JSONObject(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() }
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun cachedSearch(q: String) = searchCache[norm(q)]

    suspend fun searchArtists(q: String): List<DzArtist> {
        val key = norm(q)
        searchCache[key]?.let { return it }
        val data = deezer("https://api.deezer.com/search/artist?q=${enc(q)}&limit=8").optJSONArray("data")
        val list = if (data == null) emptyList() else (0 until data.length()).map { data.getJSONObject(it) }.map {
            DzArtist(it.optLong("id"), it.optString("name"), it.optString("picture_medium").ifBlank { null },
                it.optInt("nb_fan"), it.optInt("nb_album"))
        }
        searchCache[key] = list
        return list
    }

    suspend fun releases(artistId: Long): List<DzRelease> {
        albumsCache[artistId]?.let { return it }
        val data = deezer("https://api.deezer.com/artist/$artistId/albums?limit=100").optJSONArray("data")
        val list = if (data == null) emptyList() else (0 until data.length()).map { data.getJSONObject(it) }.map {
            DzRelease(
                it.optLong("id"), it.optString("title"), it.optString("release_date").take(4).ifBlank { null },
                it.optString("cover_medium").ifBlank { null },
                when (it.optString("record_type")) { "ep" -> ReleaseType.EP; "single" -> ReleaseType.SINGLE; "compile" -> ReleaseType.COMPILE; else -> ReleaseType.ALBUM },
            )
        }.distinctBy { norm(it.title) + it.type }.distinctBy { it.id }.sortedByDescending { it.year ?: "" }
        albumsCache[artistId] = list
        return list
    }

    private val trackCache = ConcurrentHashMap<String, List<DzTrackHit>>()

    /** Sorties de l'artiste qui contiennent un morceau dont le titre ressemble à [query]. */
    suspend fun findTrack(artist: String, query: String): List<DzTrackHit> {
        val key = norm(artist) + "|" + norm(query)
        trackCache[key]?.let { return it }
        val na = norm(artist)
        val nq = norm(query)
        fun parse(o: JSONObject): List<DzTrackHit> {
            val a = o.optJSONArray("data") ?: return emptyList()
            return (0 until a.length()).map { a.getJSONObject(it) }
                .filter { norm(it.optJSONObject("artist")?.optString("name").orEmpty()).let { n -> n.contains(na) || na.contains(n) } }
                .filter { norm(it.optString("title")).contains(nq) }
                .mapNotNull { t ->
                    val al = t.optJSONObject("album") ?: return@mapNotNull null
                    DzTrackHit(al.optLong("id"), al.optString("title"), t.optString("title"))
                }
        }
        var hits = parse(deezer("https://api.deezer.com/search/track?q=${enc("artist:\"$artist\" track:\"$query\"")}&limit=50"))
        if (hits.isEmpty()) hits = parse(deezer("https://api.deezer.com/search/track?q=${enc("$artist $query")}&limit=50"))
        trackCache[key] = hits
        return hits
    }

    suspend fun detail(release: DzRelease, artist: String): DzAlbumDetail {
        detailCache[release.id]?.let { return it }
        val o = deezer("https://api.deezer.com/album/${release.id}")
        val tracks = o.optJSONObject("tracks")?.optJSONArray("data")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).optString("title") } }.orEmpty()
        val d = DzAlbumDetail(release, o.optJSONObject("artist")?.optString("name") ?: artist, tracks)
        detailCache[release.id] = d
        return d
    }

    private suspend fun ytJson(url: String, extra: List<String> = emptyList()): JSONObject = ytGate.withLock {
        withContext(Dispatchers.IO) {
            val req = YoutubeDLRequest(url).addOption("--flat-playlist").addOption("-J").addOption("--no-warnings")
            extra.chunked(2).forEach { (k, v) -> req.addOption(k, v) }
            val out = YoutubeDL.getInstance().execute(req).out
            delay(1_500) // pause entre deux requêtes YouTube
            JSONObject(out)
        }
    }

    private suspend fun searchPlaylists(artist: String, album: String, max: Int): List<JSONObject> {
        val url = "https://www.youtube.com/results?search_query=${enc("$artist $album album")}&sp=EgIQAw%3D%3D"
        val entries = ytJson(url, listOf("--playlist-end", max.toString())).optJSONArray("entries") ?: return emptyList()
        return (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
    }

    private fun score(e: JSONObject, artist: String, album: String): Int {
        val title = e.optString("title")
        val nt = norm(title)
        if (!nt.contains(norm(album))) return 0
        var s = 1
        if (title.startsWith("Album - ", ignoreCase = true)) s += 3
        val ch = norm(e.optString("channel").ifBlank { e.optString("uploader") })
        if (ch.contains(norm(artist)) || nt.contains(norm(artist))) s += 2
        return s
    }

    private fun urlOf(e: JSONObject) = e.optString("url").ifBlank { "https://www.youtube.com/playlist?list=" + e.optString("id") }

    /** Badge de la grille : une seule recherche YouTube, meilleur résultat seulement. */
    suspend fun quickMatch(artist: String, album: String): YtCandidate? {
        val key = norm(artist) + "|" + norm(album)
        quickCache[key]?.let { return it.value }
        val best = runCatching { searchPlaylists(artist, album, 6) }.onFailure { Log.w(TAG, "quick", it) }.getOrDefault(emptyList())
            .map { it to score(it, artist, album) }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
        val c = best?.let { YtCandidate(urlOf(it), it.optString("title"), it.optString("channel"), 0, 0, it.optString("title").startsWith("Album - ", true)) }
        quickCache[key] = Box(c)
        return c
    }

    /** Fiche d'album : jusqu'à 3 candidates, avec le nombre de titres qui correspondent à la liste Deezer. */
    suspend fun candidates(d: DzAlbumDetail): List<YtCandidate> {
        val key = norm(d.artist) + "|" + norm(d.release.title)
        candidatesCache[key]?.let { return it }
        val wanted = d.tracks.map { norm(it) }
        val found = searchPlaylists(d.artist, d.release.title, 8)
            .map { it to score(it, d.artist, d.release.title) }.filter { it.second > 0 }
            .distinctBy { urlOf(it.first) }
            .sortedByDescending { it.second }.take(3)
            .map { (e, _) ->
                val url = urlOf(e)
                val entries = runCatching { ytJson(url).optJSONArray("entries") }.getOrNull()
                val titles = entries?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("title") } }.orEmpty().map { norm(it) }
                val matched = wanted.count { w -> titles.any { t -> t.contains(w) || (w.length > 4 && w.contains(t)) } }
                YtCandidate(url, e.optString("title"), e.optString("channel"), titles.size, matched, e.optString("title").startsWith("Album - ", true))
            }
            .distinctBy { it.url }
            .sortedWith(compareByDescending<YtCandidate> { it.matched }.thenByDescending { it.official })
        candidatesCache[key] = found
        return found
    }

    private companion object { const val TAG = "OrpheeArtist" }
}

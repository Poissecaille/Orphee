package com.orphee.player.download

import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Titre décrit par un service externe (Spotify / Deezer). */
data class ImportTrack(val title: String, val artist: String, val album: String?, val durationMs: Long)

data class ImportedList(val name: String, val source: String, val url: String, val tracks: List<ImportTrack>, val isAlbum: Boolean)

/**
 * Lecture d'une playlist ou d'un album Spotify / Deezer à partir de son lien, sans compte :
 * - Deezer : API publique (api.deezer.com) ;
 * - Spotify : données de la page « embed » publique (liste des titres et artistes).
 * Chaque titre est ensuite cherché sur YouTube par le téléchargeur.
 */
object PlaylistImporter {
    private const val TAG = "OrpheeImport"
    private val spotify = Regex("open\\.spotify\\.com/(?:intl-[a-z]+/)?(playlist|album)/([A-Za-z0-9]+)")
    private val deezer = Regex("deezer\\.com/(?:[a-z]{2}/)?(playlist|album)/(\\d+)")
    private val deezerShort = Regex("(?:link\\.deezer\\.com|deezer\\.page\\.link)/\\S+")

    fun isSupported(text: String) = spotify.containsMatchIn(text) || deezer.containsMatchIn(text) || deezerShort.containsMatchIn(text)

    /** Bloquant : à appeler hors du thread principal. */
    fun load(link: String): ImportedList {
        var url = link.trim()
        if (deezerShort.containsMatchIn(url)) url = resolveRedirect(url)
        deezer.find(url)?.let { m -> return loadDeezer(m.groupValues[1], m.groupValues[2], url) }
        spotify.find(url)?.let { m -> return loadSpotify(m.groupValues[1], m.groupValues[2], url) }
        error("Lien Spotify ou Deezer non reconnu")
    }

    private fun loadDeezer(kind: String, id: String, url: String): ImportedList {
        val head = JSONObject(get("https://api.deezer.com/$kind/$id"))
        head.optJSONObject("error")?.let { error("Deezer : ${it.optString("message")}") }
        val name = head.optString("title")
        val albumTitle = if (kind == "album") name else null
        val tracks = ArrayList<ImportTrack>()
        var next: String? = "https://api.deezer.com/$kind/$id/tracks?limit=100"
        while (next != null && tracks.size < 2000) {
            val page = JSONObject(get(next))
            val data = page.optJSONArray("data") ?: break
            for (i in 0 until data.length()) {
                val t = data.getJSONObject(i)
                tracks += ImportTrack(
                    title = t.optString("title"),
                    artist = t.optJSONObject("artist")?.optString("name").orEmpty(),
                    album = albumTitle ?: t.optJSONObject("album")?.optString("title"),
                    durationMs = t.optLong("duration") * 1000,
                )
            }
            next = page.optString("next").takeIf { it.startsWith("http") }
            if (next != null) Thread.sleep(400)
        }
        return ImportedList(name, "Deezer", url, tracks, kind == "album")
    }

    private fun loadSpotify(kind: String, id: String, url: String): ImportedList {
        val html = get("https://open.spotify.com/embed/$kind/$id", browser = true)
        val json = Regex("<script id=\"__NEXT_DATA__\" type=\"application/json\">(.+?)</script>", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1) ?: error("Page Spotify illisible (playlist privée ?)")
        val entity = JSONObject(json).optJSONObject("props")?.optJSONObject("pageProps")?.optJSONObject("state")
            ?.optJSONObject("data")?.optJSONObject("entity") ?: error("Données Spotify introuvables")
        val name = entity.optString("name").ifBlank { entity.optString("title") }
        val list = entity.optJSONArray("trackList") ?: error("Liste de titres Spotify vide")
        val tracks = (0 until list.length()).map { i ->
            val t = list.getJSONObject(i)
            ImportTrack(
                title = t.optString("title"),
                artist = t.optString("subtitle").split(",").first().trim(),
                album = if (kind == "album") name else null,
                durationMs = t.optLong("duration"),
            )
        }.filter { it.title.isNotBlank() }
        return ImportedList(name, "Spotify", url, tracks, kind == "album")
    }

    /** Album d'un titre via la recherche Deezer (pour les playlists Spotify, qui ne le donnent pas). */
    fun albumOf(artist: String, title: String): String? = runCatching {
        val q = URLEncoder.encode("artist:\"$artist\" track:\"$title\"", "UTF-8")
        val data = JSONObject(get("https://api.deezer.com/search?q=$q&limit=3")).optJSONArray("data") ?: return null
        (0 until data.length()).map { data.getJSONObject(it) }
            .firstOrNull { it.optJSONObject("artist")?.optString("name").equals(artist, ignoreCase = true) }
            ?.optJSONObject("album")?.optString("title")?.takeIf { it.isNotBlank() }
    }.onFailure { Log.w(TAG, "album", it) }.getOrNull()

    private fun resolveRedirect(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        c.setRequestProperty("User-Agent", UA)
        return try { c.getHeaderField("Location") ?: url } finally { c.disconnect() }
    }

    private fun get(url: String, browser: Boolean = false): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", if (browser) UA else "Orphee-Android/1.0")
        c.setRequestProperty("Accept-Language", "fr-FR,fr;q=0.9")
        return try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private const val UA = "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"
}

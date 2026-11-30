package com.orphee.player.lyrics

import android.content.Context
import android.util.Log
import com.orphee.player.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Paroles : lignes horodatées (ms) si synchronisées, sinon texte brut. */
data class Lyrics(val synced: List<Pair<Long, String>>?, val plain: String?) {
    val isEmpty get() = synced.isNullOrEmpty() && plain.isNullOrBlank()
}

/**
 * Paroles via LRCLIB (lrclib.net, API publique sans clé), mises en cache dans l'app.
 * Seuls l'artiste, le titre, l'album et la durée sont envoyés.
 */
class LyricsRepository(private val context: Context) {
    private val dir = File(context.filesDir, "lyrics").apply { mkdirs() }

    /** Source des dernières paroles renvoyées (pour l'affichage). */
    @Volatile var lastSource: String = ""
        private set

    suspend fun get(track: Track, allowNetwork: Boolean): Lyrics? = withContext(Dispatchers.IO) {
        // 1. paroles intégrées au fichier (prioritaires, disponibles hors ligne)
        EmbeddedLyrics.read(context, track.uri, track.displayName)?.let { lastSource = "fichier"; return@withContext it }
        lastSource = "LRCLIB"
        val cache = File(dir, "${track.id}.json")
        if (cache.exists()) return@withContext runCatching { fromJson(JSONObject(cache.readText())) }.getOrNull()
        if (!allowNetwork) return@withContext null
        val found = runCatching { fetch(track) }.onFailure { Log.w(TAG, "lrclib", it) }.getOrNull()
        // on mémorise aussi l'absence de paroles pour ne pas réinterroger le service
        runCatching { cache.writeText(toJson(found ?: Lyrics(null, null)).toString()) }
        found
    }

    fun forget(track: Track) { File(dir, "${track.id}.json").delete() }

    /** Paroles disponibles sans réseau : fichier, sinon cache. */
    suspend fun local(track: Track): Lyrics? = withContext(Dispatchers.IO) {
        EmbeddedLyrics.read(context, track.uri, track.displayName)
            ?: File(dir, "${track.id}.json").takeIf { it.exists() }?.let { runCatching { fromJson(JSONObject(it.readText())) }.getOrNull() }
    }

    /** Déjà traité (paroles en cache, ou absence déjà constatée) ? */
    fun isCached(track: Track) = File(dir, "${track.id}.json").exists()


    private fun fetch(t: Track): Lyrics? = fetch(t.artist, t.title, t.album, t.durationMs)

    /** Recherche LRCLIB (bloquant) : utilisée aussi par le téléchargeur pour intégrer les paroles au MP3. */
    fun fetch(artistName: String, trackTitle: String, album: String, durationMs: Long): Lyrics? {
        // « Artiste d'origine – Titre » (playlists regroupées) : on tente aussi ce couple
        val candidates = buildList {
            add(artistName to trackTitle)
            val sep = listOf(" – ", " - ").firstOrNull { trackTitle.contains(it) }
            if (sep != null) add(trackTitle.substringBefore(sep).trim() to trackTitle.substringAfter(sep).trim())
        }
        for ((artist, title) in candidates) {
            val q = "artist_name=${enc(artist)}&track_name=${enc(title)}&album_name=${enc(album)}&duration=${durationMs / 1000}"
            get("https://lrclib.net/api/get?$q")?.let { o -> parse(o)?.let { return it } }
            get("https://lrclib.net/api/search?track_name=${enc(title)}&artist_name=${enc(artist)}")?.let { body ->
                val arr = runCatching { JSONArray(body.toString()) }.getOrNull()
                if (arr != null) for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val dur = o.optDouble("duration", 0.0)
                    if (dur > 0 && durationMs > 0 && kotlin.math.abs(dur - durationMs / 1000.0) > 8) continue
                    parse(o)?.let { return it }
                }
            }
        }
        return null
    }

    private fun parse(o: Any): Lyrics? {
        if (o !is JSONObject) return null
        val synced = o.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }?.let(::parseLrc)
        val plain = o.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
        val l = Lyrics(synced?.takeIf { it.isNotEmpty() }, plain)
        return if (l.isEmpty) null else l
    }

    private fun get(url: String): Any? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Orphee-Android/1.0 (lecteur de musique)")
        return try {
            if (c.responseCode != 200) null
            else c.inputStream.bufferedReader().use { it.readText() }.let { s ->
                if (s.trimStart().startsWith("[")) JSONArray(s) else JSONObject(s)
            }
        } finally { c.disconnect() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun toJson(l: Lyrics) = JSONObject().apply {
        l.plain?.let { put("plain", it) }
        l.synced?.let { s -> put("synced", JSONArray().apply { s.forEach { (t, line) -> put(JSONObject().put("t", t).put("l", line)) } }) }
    }

    private fun fromJson(o: JSONObject): Lyrics? {
        val synced = o.optJSONArray("synced")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).let { j -> j.getLong("t") to j.getString("l") } } }
        val l = Lyrics(synced, o.optString("plain").ifBlank { null })
        return if (l.isEmpty) null else l
    }

    companion object {
        private const val TAG = "OrpheeLyrics"

        /** Paroles → texte .lrc (horodaté si synchronisé, sinon texte brut). */
        fun toLrc(l: Lyrics, track: Track): String = buildString {
            append("[ar:${track.artist}]\n[ti:${track.title}]\n[al:${track.album}]\n")
            val synced = l.synced
            if (!synced.isNullOrEmpty()) synced.forEach { (t, line) ->
                append("[%02d:%02d.%02d]%s\n".format(t / 60_000, (t / 1000) % 60, (t % 1000) / 10, line))
            } else append(l.plain.orEmpty())
        }

        private val tag = Regex("\\[(\\d+):(\\d{2})(?:[.:](\\d{1,3}))?]")

        /** Format LRC : [mm:ss.xx] texte (plusieurs horodatages possibles par ligne). */
        fun parseLrc(text: String): List<Pair<Long, String>> = text.lines().flatMap { line ->
            val tags = tag.findAll(line).toList()
            if (tags.isEmpty()) return@flatMap emptyList()
            val lyric = line.substring(tags.last().range.last + 1).trim()
            tags.map { m ->
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val frac = m.groupValues[3].let { f -> if (f.isEmpty()) 0L else f.padEnd(3, '0').take(3).toLong() }
                (min * 60_000 + sec * 1000 + frac) to lyric
            }
        }.sortedBy { it.first }
    }
}

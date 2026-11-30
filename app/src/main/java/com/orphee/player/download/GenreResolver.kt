package com.orphee.player.download

import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

/**
 * Déduction du style musical :
 * 1. mots-clés dans les hashtags / tags / titre YouTube (#metalcore, "lofi", "rap fr"…) ;
 * 2. recherche en ligne : iTunes Search API (primaryGenreName), puis Deezer (genre de l'album).
 * Les deux API sont publiques et sans clé ; seuls l'artiste et le titre sont envoyés.
 */
object GenreResolver {
    private const val TAG = "OrpheeGenre"

    /** Mot-clé (minuscules, sans accents) → style affiché. Les plus spécifiques d'abord. */
    private val keywords: List<Pair<String, String>> = listOf(
        "metalcore" to "Metalcore", "deathcore" to "Deathcore", "post-hardcore" to "Post-hardcore",
        "posthardcore" to "Post-hardcore", "hardcore" to "Hardcore", "nu metal" to "Nu metal", "numetal" to "Nu metal",
        "black metal" to "Black metal", "death metal" to "Death metal", "heavy metal" to "Metal", "metal" to "Metal",
        "pop punk" to "Pop punk", "poppunk" to "Pop punk", "punk" to "Punk", "grunge" to "Grunge",
        "indie rock" to "Indie rock", "hard rock" to "Rock", "rock" to "Rock", "indie" to "Indie",
        "drum and bass" to "Drum & bass", "drum & bass" to "Drum & bass", "dnb" to "Drum & bass",
        "dubstep" to "Dubstep", "techno" to "Techno", "tech house" to "House", "house" to "House",
        "trance" to "Trance", "hardstyle" to "Hardstyle", "synthwave" to "Synthwave", "retrowave" to "Synthwave",
        "chiptune" to "Chiptune", "8bit" to "Chiptune", "edm" to "Électro", "electro" to "Électro",
        "electronic" to "Électro", "lofi" to "Lo-fi", "lo-fi" to "Lo-fi", "ambient" to "Ambient",
        "rap fr" to "Rap français", "rap francais" to "Rap français", "drill" to "Drill", "trap" to "Trap",
        "hip hop" to "Hip-hop", "hiphop" to "Hip-hop", "hip-hop" to "Hip-hop", "rap" to "Rap",
        "r&b" to "R&B", "rnb" to "R&B", "soul" to "Soul", "funk" to "Funk", "disco" to "Disco",
        "jazz" to "Jazz", "blues" to "Blues", "reggaeton" to "Reggaeton", "reggae" to "Reggae",
        "dancehall" to "Dancehall", "afrobeats" to "Afrobeats", "afrobeat" to "Afrobeats", "k-pop" to "K-pop",
        "kpop" to "K-pop", "j-pop" to "J-pop", "jpop" to "J-pop", "anime" to "Anime", "variete" to "Variété française",
        "chanson francaise" to "Variété française", "pop" to "Pop", "folk" to "Folk", "country" to "Country",
        "classical" to "Classique", "classique" to "Classique", "orchestral" to "Classique",
        "soundtrack" to "Bande originale", "ost" to "Bande originale", "gospel" to "Gospel", "latin" to "Latino",
        "salsa" to "Salsa", "bossa nova" to "Bossa nova",
    )

    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    /** Cherche un style dans les hashtags, les tags puis le titre de la vidéo. */
    fun fromYoutube(info: JSONObject): String? {
        val hashtags = Regex("#([\\p{L}0-9&_-]+)").findAll(info.optString("title") + " " + info.optString("description"))
            .map { norm(it.groupValues[1]).replace('_', ' ') }.toList()
        val tags = info.optJSONArray("tags")?.let { a -> (0 until a.length()).map { norm(a.optString(it)) } }.orEmpty()
        val title = norm(info.optString("title"))
        for (source in listOf(hashtags, tags, listOf(title))) {
            for ((k, label) in keywords) {
                val re = Regex("(^|[^\\p{L}0-9])" + Regex.escape(k) + "($|[^\\p{L}0-9])")
                if (source.any { re.containsMatchIn(it) }) return label
            }
        }
        return null
    }

    /** Recherche en ligne (bloquant, à appeler hors du thread principal). */
    fun online(artist: String, title: String): String? =
        runCatching { itunes(artist, title) }.onFailure { Log.w(TAG, "itunes", it) }.getOrNull()
            ?: runCatching { deezer(artist, title) }.onFailure { Log.w(TAG, "deezer", it) }.getOrNull()

    private fun artistMatches(a: String, b: String): Boolean {
        val x = norm(a).replace(Regex("[^\\p{L}0-9]"), "")
        val y = norm(b).replace(Regex("[^\\p{L}0-9]"), "")
        return x.isNotEmpty() && y.isNotEmpty() && (x.contains(y) || y.contains(x))
    }

    private fun itunes(artist: String, title: String): String? {
        val q = URLEncoder.encode("$artist $title", "UTF-8")
        val json = JSONObject(get("https://itunes.apple.com/search?term=$q&entity=song&limit=8&country=FR"))
        val results = json.optJSONArray("results") ?: return null
        for (i in 0 until results.length()) {
            val r = results.getJSONObject(i)
            if (artistMatches(r.optString("artistName"), artist)) {
                return r.optString("primaryGenreName").takeIf { it.isNotBlank() && it != "Musique" && it != "Music" }
            }
        }
        return null
    }

    private fun deezer(artist: String, title: String): String? {
        val q = URLEncoder.encode("$artist $title", "UTF-8")
        val data = JSONObject(get("https://api.deezer.com/search?q=$q&limit=8")).optJSONArray("data") ?: return null
        for (i in 0 until data.length()) {
            val d = data.getJSONObject(i)
            if (!artistMatches(d.optJSONObject("artist")?.optString("name").orEmpty(), artist)) continue
            val albumId = d.optJSONObject("album")?.optLong("id") ?: continue
            val genres = JSONObject(get("https://api.deezer.com/album/$albumId")).optJSONObject("genres")?.optJSONArray("data")
            return genres?.optJSONObject(0)?.optString("name")?.takeIf { it.isNotBlank() }
        }
        return null
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 6000
        c.setRequestProperty("User-Agent", "Orphee-Android/1.0")
        return try { c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
    }
}

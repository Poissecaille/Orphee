package com.orphee.player.download

import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

/**
 * Vérifie sur Deezer qu'un titre d'une playlist convertie appartient bien à l'artiste commun imposé.
 * Évite de ranger chez l'artiste un titre d'un autre groupe glissé dans la playlist YouTube.
 */
object ArtistCheck {
    sealed interface Verdict
    /** Le titre existe chez l'artiste imposé. */
    data object Confirmed : Verdict
    /** Le titre n'existe que chez un autre artiste. */
    data class Other(val artist: String, val album: String?) : Verdict
    /** Rien de concluant (titre introuvable, pas de réseau…). */
    data object Unknown : Verdict
    /** Pas de vérification : nom de compilation, pas un artiste. */
    data object Skipped : Verdict

    private const val TAG = "ArtistCheck"
    private val lock = Any()
    private var last = 0L

    fun norm(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "")
        .replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
        .replace(Regex("\\s[-–]\\s.*(remaster|version|live|edit|mix).*$"), " ")
        .replace(Regex("[^\\p{L}0-9]"), "")

    private fun sameArtist(a: String, b: String): Boolean {
        val x = norm(a); val y = norm(b)
        return x.isNotEmpty() && y.isNotEmpty() && (x == y || x.contains(y) || y.contains(x))
    }

    private val realArtist = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /**
     * L'artiste imposé existe-t-il sur Deezer ? Sinon c'est un nom choisi pour une compilation
     * (« Rock 90s »…) : les titres d'autres artistes y sont voulus, on ne vérifie rien.
     */
    private fun isRealArtist(name: String): Boolean? {
        realArtist[norm(name)]?.let { return it }
        return runCatching {
            val arr = JSONObject(get("https://api.deezer.com/search/artist?q=${URLEncoder.encode(name, "UTF-8")}&limit=10"))
                .optJSONArray("data")
            arr != null && (0 until arr.length()).any { norm(arr.optJSONObject(it)?.optString("name").orEmpty()) == norm(name) }
        }.getOrNull()?.also { realArtist[norm(name)] = it }
    }

    fun verify(forcedArtist: String, title: String): Verdict = runCatching {
        val t = norm(title)
        if (t.isEmpty()) return Unknown
        when (isRealArtist(forcedArtist)) { false -> return Skipped; null -> return Unknown; true -> {} }
        fun hits(q: String): List<JSONObject> {
            val arr = JSONObject(get("https://api.deezer.com/search/track?q=${URLEncoder.encode(q, "UTF-8")}&limit=25"))
                .optJSONArray("data") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .filter { norm(it.optString("title")) == t || norm(it.optString("title_short")) == t }
        }
        fun artistOf(o: JSONObject) = o.optJSONObject("artist")?.optString("name").orEmpty()

        if (hits("artist:\"$forcedArtist\" track:\"$title\"").any { sameArtist(artistOf(it), forcedArtist) }) return Confirmed
        val any = hits("track:\"$title\"")
        when {
            any.isEmpty() -> Unknown
            any.any { sameArtist(artistOf(it), forcedArtist) } -> Confirmed
            else -> {
                // le plus populaire parmi les correspondances exactes
                val best = any.maxBy { it.optInt("rank") }
                Other(artistOf(best), best.optJSONObject("album")?.optString("title")?.takeIf { it.isNotBlank() })
            }
        }
    }.onFailure { Log.w(TAG, "verify", it) }.getOrDefault(Unknown)

    private fun get(url: String): String {
        // Deezer limite à ~50 requêtes / 5 s : on espace les appels (plusieurs titres en parallèle)
        synchronized(lock) {
            val wait = last + 150 - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            last = System.currentTimeMillis()
        }
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 6000
        c.setRequestProperty("User-Agent", "Orphee-Android/1.0")
        return try { c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
    }
}

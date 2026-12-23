package com.orphee.player.download

import com.orphee.player.data.Library
import org.json.JSONObject

/** Métadonnées finales écrites dans le MP3 et utilisées pour le classement. */
data class TrackMeta(
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val year: Int? = null,
    val trackNumber: Int? = null,
)

/**
 * Déduit titre / artiste / album / style à partir des infos yt-dlp (-J).
 * Les vidéos « YouTube Music » fournissent directement artist/album/track ; sinon on analyse
 * le titre (« Artiste - Titre (Official Video) ») et on se rabat sur la chaîne.
 */
object MetadataGuesser {
    const val UNKNOWN_GENRE = "Sans genre"

    private val noise = Regex(
        """\s*[\(\[【][^\)\]】]*(official|officiel|officielle|lyrics?|paroles|audio|video|vidéo|clip|visuali[sz]er|""" +
            """hd|hq|4k|mv|m/v|live session|full album)[^\)\]】]*[\)\]】]""",
        RegexOption.IGNORE_CASE,
    )
    private val separators = listOf(" - ", " – ", " — ", " | ", " ~ ")

    fun clean(text: String): String = text.replace(noise, "").replace(Regex("\\s{2,}"), " ").trim().trim('-', '|', ' ')

    /**
     * L'artiste vient-il d'une vraie source (tag YouTube Music, « Artiste - Titre ») ?
     * Sinon il n'est déduit que du nom de la chaîne, ce qui ne prouve rien.
     */
    fun hasExplicitArtist(info: JSONObject): Boolean {
        val field = info.optString("artist").isNotBlank() ||
            info.optJSONArray("artists")?.optString(0)?.isNotBlank() == true ||
            info.optString("creator").isNotBlank()
        val raw = info.optString("title")
        return field || separators.any { raw.contains(it) }
    }

    fun guess(info: JSONObject, playlistTitle: String?, library: Library): TrackMeta {
        val rawTitle = info.optString("title").ifBlank { "Sans titre" }
        val track = info.optString("track").takeIf { it.isNotBlank() }
        val artistField = info.optString("artist").takeIf { it.isNotBlank() }
            ?: info.optJSONArray("artists")?.optString(0)?.takeIf { it.isNotBlank() }
            ?: info.optString("creator").takeIf { it.isNotBlank() }

        var artist = artistField?.split(",")?.first()?.trim()
        var title = track

        if (artist == null || title == null) {
            val sep = separators.firstOrNull { rawTitle.contains(it) }
            if (sep != null) {
                val left = rawTitle.substringBefore(sep).trim()
                val right = rawTitle.substringAfter(sep).trim()
                if (artist == null) artist = left
                if (title == null) title = right
            }
        }
        val uploader = (info.optString("channel").ifBlank { info.optString("uploader") })
            .removeSuffix(" - Topic").removeSuffix("VEVO").trim()
        if (artist.isNullOrBlank()) artist = uploader.ifBlank { "Artiste inconnu" }
        if (title.isNullOrBlank()) title = rawTitle

        val album = info.optString("album").takeIf { it.isNotBlank() }
            ?: playlistTitle?.takeIf { it.isNotBlank() }
            ?: "Singles"

        val genre = info.optString("genre").takeIf { it.isNotBlank() }
            ?: library.artists.firstOrNull { it.name.equals(artist, ignoreCase = true) }
                ?.tracks?.map { it.genre }?.filter { it != UNKNOWN_GENRE }
                ?.groupingBy { it }?.eachCount()?.maxByOrNull { it.value }?.key
            ?: GenreResolver.fromYoutube(info)
            ?: UNKNOWN_GENRE

        val year = info.optInt("release_year", 0).takeIf { it > 0 }
            ?: info.optString("upload_date").take(4).toIntOrNull()

        val trackNo = info.optInt("track_number", 0).takeIf { it > 0 }
            ?: info.optInt("playlist_index", 0).takeIf { it > 0 && playlistTitle != null }

        return TrackMeta(
            title = clean(title!!),
            artist = clean(artist!!),
            album = clean(album),
            genre = genre,
            year = year,
            trackNumber = trackNo,
        )
    }
}

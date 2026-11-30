package com.orphee.player.data

import android.content.ContentUris
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val genre: String,
    val durationMs: Long,
    val trackNumber: Int,
    val year: Int,
    val volume: String,
    val relativePath: String,
    val dateAdded: Long,
    /** Nom du fichier (ex. « 01 Titre.mp3 »), pour la synchronisation. */
    val displayName: String = "",
    val sizeBytes: Long = 0,
    /** Clé de regroupement en album (= albumId, ou clé synthétique si l'album a été renommé dans l'app). */
    val albumKey: Long = albumId,
) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    val albumArtUri: Uri get() = ContentUris.withAppendedId(ALBUM_ART, albumId)
    val folderKey: String get() = "$volume|$relativePath"

    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setGenre(genre)
                .setTrackNumber(trackNumber.takeIf { it > 0 })
                .setArtworkUri(albumArtUri)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setExtras(Bundle().apply { putLong(EXTRA_ALBUM_ID, albumId) })
                .build()
        )
        .build()

    companion object {
        const val EXTRA_ALBUM_ID = "orphee.albumId"
        private val ALBUM_ART: Uri = Uri.parse("content://media/external/audio/albumart")
    }
}

data class Album(val id: Long, val title: String, val artist: String, val year: Int, val tracks: List<Track>)
data class Artist(val name: String, val albumCount: Int, val tracks: List<Track>)
data class Genre(val name: String, val tracks: List<Track>)
data class Folder(val key: String, val label: String, val tracks: List<Track>)

fun List<Track>.totalDurationMs() = sumOf { it.durationMs }

fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

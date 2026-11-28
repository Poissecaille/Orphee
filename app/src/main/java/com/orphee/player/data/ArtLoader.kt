package com.orphee.player.data

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Charge les pochettes (via MediaStore) et les réduit en petites images « pixel art ». */
class ArtLoader(private val context: Context) {
    private val cache = LruCache<String, Bitmap>(400)
    private val missing = HashSet<Long>()

    /** Renvoie la pochette réduite à [pixels]×[pixels] (sans lissage à l'affichage), ou null. */
    suspend fun load(track: Track, pixels: Int): Bitmap? {
        val key = "${track.albumId}:$pixels"
        cache.get(key)?.let { return it }
        synchronized(missing) { if (track.albumId in missing) return null }
        return withContext(Dispatchers.IO) {
            val src = runCatching {
                context.contentResolver.loadThumbnail(track.uri, Size(256, 256), null)
            }.getOrNull()
            if (src == null) {
                synchronized(missing) { missing += track.albumId }
                return@withContext null
            }
            val small = Bitmap.createScaledBitmap(src, pixels, pixels, true)
            if (small !== src) src.recycle()
            cache.put(key, small)
            small
        }
    }
}

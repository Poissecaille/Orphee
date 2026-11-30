package com.orphee.player.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Charge les pochettes et les réduit en petites images « pixel art ».
 * Priorité à une pochette choisie dans l'app (dossier covers/, par album), sinon celle du fichier via MediaStore.
 */
class ArtLoader(private val context: Context) {
    private val cache = LruCache<String, Bitmap>(400)
    private val missing = HashSet<Long>()
    private val dir = File(context.filesDir, "covers").apply { mkdirs() }

    /** Incrémenté à chaque changement de pochette, pour rafraîchir l'affichage. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun customFile(albumKey: Long) = File(dir, "$albumKey.jpg")

    fun hasCustom(albumKey: Long) = customFile(albumKey).exists()

    /** Renvoie la pochette réduite à [pixels]×[pixels] (sans lissage à l'affichage), ou null. */
    suspend fun load(track: Track, pixels: Int): Bitmap? {
        val key = "${track.albumKey}:$pixels"
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            val src = full(track) ?: return@withContext null
            val small = Bitmap.createScaledBitmap(src, pixels, pixels, true)
            cache.put(key, small)
            small
        }
    }

    /** Pochette en bonne définition (carte de partage, widget). */
    suspend fun full(track: Track): Bitmap? = withContext(Dispatchers.IO) {
        customFile(track.albumKey).takeIf { it.exists() }?.let { f -> BitmapFactory.decodeFile(f.absolutePath)?.let { return@withContext it } }
        synchronized(missing) { if (track.albumKey in missing) return@withContext null }
        runCatching { context.contentResolver.loadThumbnail(track.uri, Size(256, 256), null) }.getOrNull()
            ?: run { synchronized(missing) { missing += track.albumKey }; null }
    }

    /** Télécharge et enregistre une pochette pour l'album. */
    suspend fun setCustom(albumKey: Long, imageUrl: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(imageUrl).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000; c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", "Orphee-Android/1.0")
            val bytes = try { c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
            requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) { "Image illisible" }
            customFile(albumKey).writeBytes(bytes)
            invalidate(albumKey)
            true
        }.getOrDefault(false)
    }

    fun clearCustom(albumKey: Long) {
        customFile(albumKey).delete()
        invalidate(albumKey)
    }

    private fun invalidate(albumKey: Long) {
        cache.snapshot().keys.filter { it.startsWith("$albumKey:") }.forEach { cache.remove(it) }
        synchronized(missing) { missing -= albumKey }
        _version.value++
    }
}

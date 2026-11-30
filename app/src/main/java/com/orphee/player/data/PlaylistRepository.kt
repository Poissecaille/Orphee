package com.orphee.player.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** [source] = URL de la playlist YouTube d'origine, pour les playlists créées par le téléchargeur. */
data class Playlist(val id: String, val name: String, val trackIds: List<Long>, val source: String? = null)

/** Playlists stockées en JSON dans le stockage privé de l'app. "Favoris" est toujours présente. */
class PlaylistRepository(context: Context, private val scope: CoroutineScope) {
    private val file = File(context.filesDir, "playlists.json")
    private val _playlists = MutableStateFlow<List<Playlist>>(listOf(Playlist(FAVORITES_ID, "Favoris", emptyList())))
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    init {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { runCatching { read() }.getOrNull() }
            if (loaded != null) _playlists.value = ensureFavorites(loaded)
        }
    }

    fun create(name: String): String {
        val id = UUID.randomUUID().toString()
        update { it + Playlist(id, name.ifBlank { "Playlist" }, emptyList()) }
        return id
    }

    /** Playlist liée à une playlist YouTube : réutilisée si on retélécharge la même source. */
    fun findOrCreateForSource(source: String, name: String): String {
        _playlists.value.firstOrNull { it.source == source }?.let { return it.id }
        val id = UUID.randomUUID().toString()
        update { it + Playlist(id, name.ifBlank { "Playlist YouTube" }, emptyList(), source) }
        return id
    }

    fun setTracks(id: String, trackIds: List<Long>) = update { list ->
        list.map { if (it.id == id) it.copy(trackIds = trackIds.distinct()) else it }
    }

    fun get(id: String) = _playlists.value.firstOrNull { it.id == id }

    /** Restauration : remplace toutes les playlists. */
    fun replaceAll(list: List<Playlist>) = update { list }

    /** Fusionne des playlists (dans l'ordre donné, sans doublons) en une nouvelle playlist. */
    fun merge(ids: List<String>, name: String, deleteOriginals: Boolean): String {
        val tracks = ids.flatMap { id -> get(id)?.trackIds.orEmpty() }.distinct()
        val newId = UUID.randomUUID().toString()
        update { list ->
            val kept = if (deleteOriginals) list.filterNot { it.id in ids && it.id != FAVORITES_ID } else list
            kept + Playlist(newId, name, tracks)
        }
        return newId
    }

    fun rename(id: String, name: String) = update { list -> list.map { if (it.id == id) it.copy(name = name) else it } }
    fun delete(id: String) { if (id != FAVORITES_ID) update { list -> list.filterNot { it.id == id } } }

    fun add(id: String, trackIds: List<Long>) = update { list ->
        list.map { if (it.id == id) it.copy(trackIds = (it.trackIds + trackIds).distinct()) else it }
    }

    fun remove(id: String, trackId: Long) = update { list ->
        list.map { if (it.id == id) it.copy(trackIds = it.trackIds - trackId) else it }
    }

    fun move(id: String, from: Int, to: Int) = update { list ->
        list.map { p ->
            if (p.id != id || from !in p.trackIds.indices || to !in p.trackIds.indices) p
            else p.copy(trackIds = p.trackIds.toMutableList().apply { add(to, removeAt(from)) })
        }
    }

    fun isFavorite(trackId: Long) = _playlists.value.firstOrNull { it.id == FAVORITES_ID }?.trackIds?.contains(trackId) == true
    fun toggleFavorite(trackId: Long) = if (isFavorite(trackId)) remove(FAVORITES_ID, trackId) else add(FAVORITES_ID, listOf(trackId))

    private fun update(transform: (List<Playlist>) -> List<Playlist>) {
        val next = ensureFavorites(transform(_playlists.value))
        _playlists.value = next
        scope.launch(Dispatchers.IO) { runCatching { write(next) } }
    }

    private fun ensureFavorites(list: List<Playlist>) =
        if (list.any { it.id == FAVORITES_ID }) list else listOf(Playlist(FAVORITES_ID, "Favoris", emptyList())) + list

    private fun read(): List<Playlist>? {
        if (!file.exists()) return null
        val arr = JSONArray(file.readText())
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val ids = o.getJSONArray("tracks")
            Playlist(o.getString("id"), o.getString("name"), (0 until ids.length()).map { ids.getLong(it) },
                o.optString("source").takeIf { it.isNotBlank() })
        }
    }

    @Synchronized
    private fun write(list: List<Playlist>) {
        val arr = JSONArray()
        list.forEach { p ->
            val o = JSONObject().put("id", p.id).put("name", p.name).put("tracks", JSONArray(p.trackIds))
            if (p.source != null) o.put("source", p.source)
            arr.put(o)
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
    }

    companion object { const val FAVORITES_ID = "favorites" }
}

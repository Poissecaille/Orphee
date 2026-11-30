package com.orphee.player.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Corrections faites dans l'app pour un titre (null = inchangé). */
data class TrackOverride(
    val genre: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val title: String? = null,
) {
    fun merge(o: TrackOverride) = TrackOverride(o.genre ?: genre, o.artist ?: artist, o.album ?: album, o.title ?: title)
}

/**
 * Corrections mémorisées dans l'app (id du morceau → style / artiste / album / titre),
 * prioritaires sur les tags du fichier. Permet de reclasser sans réécrire les MP3.
 */
class GenreOverrides(context: Context, private val scope: CoroutineScope) {
    private val file = File(context.filesDir, "genres.json")
    private val _map = MutableStateFlow<Map<Long, TrackOverride>>(emptyMap())
    val map: StateFlow<Map<Long, TrackOverride>> = _map.asStateFlow()

    init {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    if (!file.exists()) emptyMap() else JSONObject(file.readText()).let { o ->
                        o.keys().asSequence().associate { k ->
                            val v = o.get(k)
                            // ancien format : simple chaîne = style
                            k.toLong() to if (v is JSONObject) TrackOverride(
                                v.optString("g").ifBlank { null }, v.optString("a").ifBlank { null },
                                v.optString("al").ifBlank { null }, v.optString("t").ifBlank { null },
                            ) else TrackOverride(genre = v.toString())
                        }
                    }
                }.getOrDefault(emptyMap())
            }
            _map.value = loaded + _map.value
        }
    }

    /** Style identique pour plusieurs titres. */
    fun set(trackIds: Collection<Long>, genre: String) = apply(trackIds.associateWith { TrackOverride(genre = genre.trim()) })
    /** Styles différents par titre. */
    fun set(values: Map<Long, String>) = apply(values.mapValues { TrackOverride(genre = it.value) })

    fun apply(changes: Map<Long, TrackOverride>) = update { cur ->
        cur + changes.mapValues { (id, o) -> (cur[id] ?: TrackOverride()).merge(o) }
    }

    fun clear(trackIds: Collection<Long>) = update { it - trackIds.toSet() }

    /** Restauration : remplace toutes les corrections. */
    fun replaceAll(map: Map<Long, TrackOverride>) = update { map }

    private fun update(f: (Map<Long, TrackOverride>) -> Map<Long, TrackOverride>) {
        val next = f(_map.value)
        _map.value = next
        scope.launch(Dispatchers.IO) {
            runCatching {
                val o = JSONObject()
                next.forEach { (k, v) ->
                    o.put(k.toString(), JSONObject().apply {
                        v.genre?.let { put("g", it) }; v.artist?.let { put("a", it) }
                        v.album?.let { put("al", it) }; v.title?.let { put("t", it) }
                    })
                }
                file.writeText(o.toString())
            }
        }
    }
}

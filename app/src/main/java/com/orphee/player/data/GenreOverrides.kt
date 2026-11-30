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

/**
 * Styles corrigés dans l'app (id du morceau → style), prioritaires sur le tag du fichier.
 * Permet de reclasser des titres sans réécrire les MP3.
 */
class GenreOverrides(context: Context, private val scope: CoroutineScope) {
    private val file = File(context.filesDir, "genres.json")
    private val _map = MutableStateFlow<Map<Long, String>>(emptyMap())
    val map: StateFlow<Map<Long, String>> = _map.asStateFlow()

    init {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    if (!file.exists()) emptyMap() else JSONObject(file.readText()).let { o ->
                        o.keys().asSequence().associate { it.toLong() to o.getString(it) }
                    }
                }.getOrDefault(emptyMap())
            }
            _map.value = loaded + _map.value
        }
    }

    fun set(trackIds: Collection<Long>, genre: String) = update { it + trackIds.associateWith { genre.trim() } }
    fun set(values: Map<Long, String>) = update { it + values }
    fun clear(trackIds: Collection<Long>) = update { it - trackIds.toSet() }

    private fun update(f: (Map<Long, String>) -> Map<Long, String>) {
        val next = f(_map.value)
        _map.value = next
        scope.launch(Dispatchers.IO) {
            runCatching {
                val o = JSONObject()
                next.forEach { (k, v) -> o.put(k.toString(), v) }
                file.writeText(o.toString())
            }
        }
    }
}

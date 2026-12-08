package com.orphee.player.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Repère les nouveautés : un titre ajouté depuis peu (après la date de référence) et jamais
 * lancé est « nouveau » ; l'indicateur disparaît dès sa première lecture.
 */
class NewTracks(context: Context, private val history: PlayHistory, private val scope: CoroutineScope) {
    private val file = File(context.filesDir, "new-tracks.json")
    private val _heard = MutableStateFlow<Set<Long>>(emptySet())
    val heard: StateFlow<Set<Long>> = _heard.asStateFlow()
    /** Ajouts antérieurs à cette date (ms) : jamais marqués comme nouveaux. */
    @Volatile var since: Long = Long.MAX_VALUE
        private set

    init {
        scope.launch {
            val (s, h) = withContext(Dispatchers.IO) {
                runCatching {
                    if (!file.exists()) null else JSONObject(file.readText()).let { o ->
                        val arr = o.optJSONArray("heard") ?: JSONArray()
                        o.getLong("since") to (0 until arr.length()).map { arr.getLong(it) }.toSet()
                    }
                }.getOrNull()
            } ?: run {
                // première fois : les ajouts des 14 derniers jours comptent comme nouveaux,
                // sauf ceux déjà écoutés d'après l'historique
                val events = kotlinx.coroutines.withTimeoutOrNull(3_000) { history.events.first { it.isNotEmpty() } } ?: emptyList()
                (System.currentTimeMillis() - 14 * 24 * 3600_000L) to events.map { it.trackId }.toSet()
            }
            since = s
            _heard.value = _heard.value + h
            save()
        }
    }

    fun isNew(t: Track, heardSet: Set<Long> = _heard.value): Boolean =
        t.dateAdded * 1000 >= since && t.id !in heardSet

    fun markHeard(id: Long) {
        if (id in _heard.value) return
        _heard.value = _heard.value + id
        save()
    }

    private fun save() {
        val s = since
        val h = _heard.value
        scope.launch(Dispatchers.IO) {
            runCatching {
                file.writeText(JSONObject().put("since", s).put("heard", JSONArray(h.toList())).toString())
            }
        }
    }
}

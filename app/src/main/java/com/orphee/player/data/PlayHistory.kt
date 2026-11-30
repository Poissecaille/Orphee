package com.orphee.player.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Une séance d'écoute d'un titre : début (horloge murale) et durée réellement écoutée. */
data class PlayEvent(val trackId: Long, val startedAt: Long, val listenedMs: Long) {
    /** Une écoute « compte » à partir de 30 s. */
    val counts get() = listenedMs >= 30_000
}

/**
 * Historique d'écoute local, fenêtre glissante de 30 jours (les événements plus anciens sont purgés).
 * Stocké uniquement sur le téléphone.
 */
class PlayHistory(context: Context, private val scope: CoroutineScope) {
    private val file = File(context.filesDir, "history.json")
    private val _events = MutableStateFlow<List<PlayEvent>>(emptyList())
    val events: StateFlow<List<PlayEvent>> = _events.asStateFlow()
    private var saveJob: Job? = null

    init {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { runCatching { read() }.getOrDefault(emptyList()) }
            _events.value = prune(loaded + _events.value)
        }
    }

    fun record(trackId: Long, startedAt: Long, listenedMs: Long) {
        if (listenedMs < 3_000) return
        val list = _events.value.toMutableList()
        val last = list.lastOrNull()
        // reprise du même titre juste après une pause : on cumule
        if (last != null && last.trackId == trackId && startedAt - (last.startedAt + last.listenedMs) < 10 * 60_000) {
            list[list.lastIndex] = last.copy(listenedMs = last.listenedMs + listenedMs)
        } else {
            list += PlayEvent(trackId, startedAt, listenedMs)
        }
        _events.value = prune(list)
        scheduleSave()
    }

    /** Restauration : remplace l'historique (toujours limité à 30 jours). */
    fun replaceAll(list: List<PlayEvent>) {
        _events.value = prune(list)
        scheduleSave()
    }

    private fun prune(list: List<PlayEvent>): List<PlayEvent> {
        val limit = System.currentTimeMillis() - WINDOW_MS
        return list.filter { it.startedAt >= limit }.sortedBy { it.startedAt }
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch(Dispatchers.IO) {
            delay(2_000)
            runCatching {
                val arr = JSONArray()
                _events.value.forEach { e ->
                    arr.put(JSONObject().put("t", e.trackId).put("s", e.startedAt).put("d", e.listenedMs))
                }
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(arr.toString())
                tmp.renameTo(file)
            }
        }
    }

    private fun read(): List<PlayEvent> {
        if (!file.exists()) return emptyList()
        val arr = JSONArray(file.readText())
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PlayEvent(o.getLong("t"), o.getLong("s"), o.getLong("d"))
        }
    }

    companion object {
        const val WINDOW_MS = 30L * 24 * 3600 * 1000
    }
}

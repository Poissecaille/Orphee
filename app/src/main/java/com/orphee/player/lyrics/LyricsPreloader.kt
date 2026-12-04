package com.orphee.player.lyrics

import com.orphee.player.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PreloadState(
    val running: Boolean = false,
    val total: Int = 0,
    val done: Int = 0,
    val found: Int = 0,
    val skipped: Int = 0,
    val current: String? = null,
)

/**
 * Préchargement des paroles en arrière-plan : ignore les titres qui ont déjà des paroles
 * (fichier ou cache) et interroge LRCLIB à rythme modéré (≈ 1 titre / 1,2 s).
 */
class LyricsPreloader(private val repo: LyricsRepository, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(PreloadState())
    val state: StateFlow<PreloadState> = _state.asStateFlow()
    private var job: Job? = null
    private val pending = LinkedHashMap<Long, Track>()
    /** Appelé à la fin d'un préchargement (résumé affiché à l'utilisateur). */
    @Volatile var onFinished: ((PreloadState) -> Unit)? = null

    /** Ajoute des titres à précharger (la file continue si un préchargement tourne déjà). */
    fun start(tracks: List<Track>) {
        synchronized(pending) { tracks.forEach { pending.putIfAbsent(it.id, it) } }
        _state.update { it.copy(total = it.done + pending.size, running = true) }
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = PreloadState(running = true, total = pending.size)
            while (isActive) {
                val t = synchronized(pending) { pending.entries.firstOrNull()?.also { pending.remove(it.key) }?.value } ?: break
                _state.update { it.copy(current = t.title) }
                if (repo.isCached(t) || repo.local(t) != null) {
                    _state.update { it.copy(done = it.done + 1, skipped = it.skipped + 1) }
                    continue
                }
                val l = repo.get(t, allowNetwork = true)
                _state.update { it.copy(done = it.done + 1, found = it.found + if (l != null) 1 else 0) }
                delay(1_200)
            }
            _state.update { it.copy(running = false, current = null) }
            onFinished?.invoke(_state.value)
        }
    }

    fun cancel() {
        job?.cancel()
        synchronized(pending) { pending.clear() }
        _state.update { it.copy(running = false, current = null) }
    }
}

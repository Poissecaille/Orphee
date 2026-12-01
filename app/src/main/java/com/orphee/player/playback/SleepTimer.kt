package com.orphee.player.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Minuteur actif : heure de fin et durée totale (pour l'affichage et le Glyph). */
data class SleepState(val endAt: Long = 0L, val totalMs: Long = 0L) {
    val active get() = endAt > 0L
    fun remainingMs(now: Long = System.currentTimeMillis()) = (endAt - now).coerceAtLeast(0L)
    /** Fraction écoulée (0 → 1). */
    fun elapsedFraction(now: Long = System.currentTimeMillis()) =
        if (!active || totalMs <= 0) 0f else (1f - remainingMs(now).toFloat() / totalMs).coerceIn(0f, 1f)
}

/** Minuteur de sommeil : baisse progressive du volume sur les 30 dernières secondes, puis pause. */
class SleepTimer(private val player: PlayerConnection, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(SleepState())
    val state: StateFlow<SleepState> = _state.asStateFlow()
    private var job: Job? = null

    fun start(minutes: Int) = startMs(minutes * 60_000L)

    /** S'arrête à la fin du titre en cours. */
    fun startEndOfTrack() {
        val left = (player.state.value.durationMs - player.positionMs).coerceAtLeast(5_000L)
        startMs(left)
    }

    private fun startMs(ms: Long) {
        cancel()
        _state.value = SleepState(System.currentTimeMillis() + ms, ms)
        job = scope.launch {
            while (true) {
                val left = _state.value.remainingMs()
                if (left <= 0L) break
                if (left < FADE_MS) player.setVolume(left.toFloat() / FADE_MS)
                delay(if (left < FADE_MS) 250 else 1_000)
            }
            player.pause()
            player.setVolume(1f)
            _state.value = SleepState()
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        if (_state.value.active) player.setVolume(1f)
        _state.value = SleepState()
    }

    private companion object { const val FADE_MS = 30_000L }
}

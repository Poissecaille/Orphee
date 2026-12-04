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

/**
 * Minuteur de sommeil : le volume baisse très doucement pendant les 3/4 de la durée jusqu'à un
 * niveau calme (35 %), y reste, puis s'éteint en fondu sur les 30 dernières secondes avant la pause.
 */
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
            var last = -1f
            while (true) {
                val st = _state.value
                val left = st.remainingMs()
                if (left <= 0L) break
                val frac = st.elapsedFraction()
                // descente exponentielle (perçue comme régulière par l'oreille), puis palier
                var level = if (frac < RAMP_PART) Math.pow(SLEEP_LEVEL.toDouble(), (frac / RAMP_PART).toDouble()).toFloat() else SLEEP_LEVEL
                if (left < FADE_MS) level *= left.toFloat() / FADE_MS
                if (kotlin.math.abs(level - last) > 0.002f) { player.setVolume(level); last = level }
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

    private companion object {
        const val FADE_MS = 30_000L
        /** Volume « pour dormir », relatif au volume du téléphone. */
        const val SLEEP_LEVEL = 0.35f
        /** Part de la durée consacrée à la descente. */
        const val RAMP_PART = 0.75f
    }
}

package com.orphee.player.playback

import android.content.Context
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** État de l'extrait en cours : clé de la proposition, chargement, avancement 0..1. */
data class PreviewState(val key: String? = null, val loading: Boolean = false, val progress: Float = 0f)

/**
 * Lecteur d'extraits de 30 s (Discover), séparé du lecteur principal :
 * un appui lance, un second appui arrête. Met la musique en pause pendant l'écoute.
 */
class PreviewPlayer(
    private val context: Context,
    private val main: PlayerConnection,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(PreviewState())
    val state: StateFlow<PreviewState> = _state.asStateFlow()
    private var exo: ExoPlayer? = null
    private var job: Job? = null

    private fun player(): ExoPlayer = exo ?: ExoPlayer.Builder(context).build().also { p ->
        p.setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
            /* handleAudioFocus = */ false,
        )
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) stop() }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                Log.w("OrpheePreview", "lecture", error); stop()
            }
        })
        exo = p
    }

    /** Lance l'extrait de [key], ou l'arrête s'il joue déjà. [resolveUrl] est appelé hors du thread principal. */
    fun toggle(key: String, resolveUrl: () -> String?) {
        if (_state.value.key == key) { stop(); return }
        stop()
        main.pause()
        _state.value = PreviewState(key, loading = true)
        job = scope.launch(Dispatchers.Main) {
            val url = withContext(Dispatchers.IO) { runCatching { resolveUrl() }.getOrNull() }
            if (url == null || _state.value.key != key) { if (_state.value.key == key) stop(); return@launch }
            val p = player()
            p.setMediaItem(MediaItem.fromUri(url))
            p.prepare()
            p.play()
            _state.value = PreviewState(key, loading = false)
            while (isActive && _state.value.key == key) {
                val d = p.duration.takeIf { it > 0 } ?: 30_000L
                _state.value = _state.value.copy(progress = (p.currentPosition.toFloat() / d).coerceIn(0f, 1f))
                delay(200)
            }
        }
    }

    fun stop() {
        job?.cancel(); job = null
        exo?.let { it.stop(); it.clearMediaItems() }
        _state.value = PreviewState()
    }

    /** Libère le lecteur (en quittant l'onglet). */
    fun release() {
        stop()
        exo?.release(); exo = null
    }
}

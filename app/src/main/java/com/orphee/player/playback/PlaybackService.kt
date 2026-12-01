package com.orphee.player.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.orphee.player.MainActivity
import com.orphee.player.OrpheeApp
import com.orphee.player.R
import com.orphee.player.data.ResumeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val container get() = (application as OrpheeApp).container
    private val handler = Handler(Looper.getMainLooper())
    private var restored = false

    // Séance d'écoute en cours (pour l'historique)
    private var segId: Long? = null
    private var segStartElapsed = 0L
    private var segStartWall = 0L

    private fun startSegment() {
        if (!player.isPlaying) return
        segId = player.currentMediaItem?.mediaId?.toLongOrNull()
        segStartElapsed = android.os.SystemClock.elapsedRealtime()
        segStartWall = System.currentTimeMillis()
    }

    private fun endSegment() {
        val id = segId ?: return
        container.history.record(id, segStartWall, android.os.SystemClock.elapsedRealtime() - segStartElapsed)
        segId = null
    }

    private val progressTick = object : Runnable {
        override fun run() {
            val d = player.duration
            container.glyph.progress = if (d > 0) (player.currentPosition.toFloat() / d).coerceIn(0f, 1f) else 0f
            handler.postDelayed(this, 1_000)
        }
    }

    private val saveTick = object : Runnable {
        override fun run() {
            saveState()
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val c = container
        val analyzer = c.analyzer

        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf<AudioProcessor>(TeeAudioProcessor(analyzer)))
                .build()
        }

        val audioSessionId = (getSystemService(Context.AUDIO_SERVICE) as AudioManager).generateAudioSessionId()

        player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        player.audioSessionId = audioSessionId
        c.equalizer.attach(audioSessionId)

        scope.launch {
            c.settings.settings.map { it.visualizerLatencyMs }.distinctUntilChanged().collect {
                analyzer.latencyNanos = it * 1_000_000L
            }
        }

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                c.glyph.setPlaying(isPlaying)
                if (isPlaying) startSegment() else endSegment()
                if (isPlaying) {
                    handler.removeCallbacks(saveTick)
                    handler.post(saveTick)
                } else {
                    handler.removeCallbacks(saveTick)
                    saveState()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                endSegment()
                startSegment()
                saveState()
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_MEDIA_METADATA_CHANGED)) updateWidget()
            }
        })

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(SessionCallback())
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply {
                setSmallIcon(R.drawable.ic_notification)
            }
        )

        restoreQueue()
        handler.post(progressTick)
    }

    /** Recharge la dernière file d'attente (sans lancer la lecture). */
    private fun restoreQueue() {
        scope.launch {
            val c = container
            val resume = c.settings.loadResume()
            val library = c.music.awaitLoaded()
            if (player.mediaItemCount > 0 || resume == null) { restored = true; return@launch }
            val items = resume.queueIds.mapNotNull { library.byId[it]?.toMediaItem() }
            if (items.isNotEmpty()) {
                val index = resume.index.coerceIn(0, items.size - 1)
                player.setMediaItems(items, index, resume.positionMs)
                player.prepare()
            }
            restored = true
        }
    }

    /** Met à jour le widget d'écran d'accueil (pochette pixelisée, titre, état). */
    private fun updateWidget() {
        val item = player.currentMediaItem
        val id = item?.mediaId?.toLongOrNull()
        val playing = player.isPlaying
        val md = item?.mediaMetadata
        scope.launch {
            val c = container
            val track = id?.let { c.music.library.value.byId[it] }
            val art = track?.let { runCatching { c.artLoader.load(it, 32) }.getOrNull() }
            c.glyph.setNowPlaying(track?.title ?: md?.title?.toString().orEmpty(),
                track?.artist ?: md?.artist?.toString().orEmpty(), track?.genre.orEmpty(), art)
            com.orphee.player.widget.PlayerWidget.push(
                this@PlaybackService,
                com.orphee.player.widget.WidgetState(
                    title = track?.title ?: md?.title?.toString() ?: "Orphée",
                    artist = track?.artist ?: md?.artist?.toString() ?: "",
                    isPlaying = playing,
                    art = art,
                    paletteId = c.settings.settings.value.paletteId,
                ),
            )
        }
    }

    private fun saveState() {
        if (!restored) return
        val ids = (0 until player.mediaItemCount).mapNotNull { player.getMediaItemAt(it).mediaId.toLongOrNull() }
        val state = ResumeState(ids, player.currentMediaItemIndex, player.currentPosition)
        container.scope.launch { container.settings.saveResume(state) }
    }

    private inner class SessionCallback : MediaSession.Callback {
        /** Les MediaItems reçus d'un contrôleur n'ont pas forcément d'URI : on les résout depuis la bibliothèque. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val lib = container.music.library.value
            val resolved = mediaItems.map { item ->
                if (item.localConfiguration != null) item
                else item.mediaId.toLongOrNull()?.let { lib.byId[it]?.toMediaItem() } ?: item
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val c = container
            val resume = c.settings.loadResume()
            val lib = c.music.awaitLoaded()
            val items = resume?.queueIds?.mapNotNull { lib.byId[it]?.toMediaItem() }.orEmpty()
            if (items.isEmpty()) {
                MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0)
            } else {
                MediaSession.MediaItemsWithStartPosition(
                    items, resume!!.index.coerceIn(0, items.size - 1), resume.positionMs,
                )
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) {
            saveState()
            stopSelf()
        }
    }

    override fun onDestroy() {
        endSegment()
        handler.removeCallbacks(progressTick)
        handler.removeCallbacks(saveTick)
        saveState()
        container.glyph.setPlaying(false)
        container.equalizer.release()
        session?.run {
            player.release()
            release()
        }
        session = null
        scope.cancel()
        super.onDestroy()
    }
}

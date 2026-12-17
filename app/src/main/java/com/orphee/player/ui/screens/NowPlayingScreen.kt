package com.orphee.player.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.orphee.player.data.formatDuration
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.Nav
import com.orphee.player.ui.Routes
import com.orphee.player.ui.components.AlbumArt
import com.orphee.player.ui.components.PixelButton
import com.orphee.player.ui.components.PixelIcon
import com.orphee.player.ui.components.PixelIconButton
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelSeekBar
import com.orphee.player.ui.components.pixelBox
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType
import com.orphee.player.ui.visualizer.PixelBarsVisualizer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NowPlayingScreen(nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val state by c.player.state.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val library by c.music.library.collectAsStateWithLifecycle()
    val playlists by c.playlists.playlists.collectAsStateWithLifecycle()
    val track = state.currentId?.let { library.byId[it] }
    val scope = rememberCoroutineScope()
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var sleepDialog by remember { mutableStateOf(false) }
    val sleep by c.sleepTimer.state.collectAsStateWithLifecycle()
    val favorite = track != null && playlists.firstOrNull { it.id == com.orphee.player.data.PlaylistRepository.FAVORITES_ID }
        ?.trackIds?.contains(track.id) == true

    var position by remember { mutableLongStateOf(0L) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(state.isPlaying, state.currentId) {
        while (true) {
            position = c.player.positionMs
            delay(if (state.isPlaying) 200 else 600)
        }
    }

    // Retour visuel des sauts (« +10s », « -5s »)
    var seekToast by remember { mutableStateOf<String?>(null) }
    var toastKey by remember { mutableLongStateOf(0L) }
    LaunchedEffect(toastKey) { if (seekToast != null) { delay(700); seekToast = null } }
    fun seek(sec: Int) {
        c.player.seekBy(sec * 1000L)
        position = (position + sec * 1000L).coerceIn(0, state.durationMs.coerceAtLeast(0))
        seekToast = (if (sec > 0) "+" else "") + "${sec}s"
        toastKey++
    }
    val steps = settings.skipSteps
    val gestureStep = steps.getOrElse(1) { 10 }

    // Glisser vers le bas pour fermer : l'écran suit le doigt, se ferme au-delà d'un quart
    // de hauteur ou sur un geste rapide, sinon revient en place.
    val dragY = remember { androidx.compose.animation.core.Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val swipeDown = Modifier.pointerInput(Unit) {
        val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
        detectVerticalDragGestures(
            onDragStart = { tracker.resetTracking() },
            onDragEnd = {
                val v = tracker.calculateVelocity().y
                if (!closing && (dragY.value > size.height * 0.25f || (v > 1500f && dragY.value > 40f))) {
                    closing = true; nav.back()
                } else scope.launch { dragY.animateTo(0f, androidx.compose.animation.core.spring()) }
            },
            onDragCancel = { scope.launch { dragY.animateTo(0f) } },
        ) { change, dy ->
            tracker.addPosition(change.uptimeMillis, change.position)
            change.consume()
            scope.launch { dragY.snapTo((dragY.value + dy).coerceAtLeast(0f)) }
        }
    }
    Column(
        Modifier.fillMaxSize().then(swipeDown)
            .offset { androidx.compose.ui.unit.IntOffset(0, dragY.value.toInt()) }
            .background(p.background).statusBarsPadding().navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Barre du haut
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIconButton(PixelIcons.Down, nav::back, size = 20.dp)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("EN LECTURE", style = PixelType.label, color = p.textDim, textAlign = TextAlign.Center)
                if (sleep.active) {
                    var left by remember { mutableLongStateOf(sleep.remainingMs()) }
                    LaunchedEffect(sleep.endAt) { while (true) { left = sleep.remainingMs(); delay(1000) } }
                    Text("☾ " + formatDuration(left), style = PixelType.small, color = p.accent)
                }
            }
            PixelIconButton(PixelIcons.Lyrics, { showLyrics = !showLyrics }, size = 18.dp,
                tint = if (showLyrics) p.accent else p.text)
            PixelIconButton(PixelIcons.Moon, { sleepDialog = true }, size = 18.dp,
                tint = if (sleep.active) p.accent else p.text)
            PixelIconButton(PixelIcons.Share, { if (track != null) sharing = true }, size = 18.dp)
            PixelIconButton(PixelIcons.Queue, { nav.open(Routes.QUEUE) }, size = 20.dp)
        }

        // Pochette : glisser horizontalement pour changer de morceau
        var dragX by remember { mutableStateOf(0f) }
        AlbumArt(
            track,
            Modifier
                .fillMaxWidth(0.62f)
                .padding(top = 8.dp)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (abs(dragX) > 120f) { if (dragX < 0) c.player.next() else c.player.previous() }
                            dragX = 0f
                        },
                        onDragCancel = { dragX = 0f },
                    ) { _, d -> dragX += d }
                },
            pixels = 48,
        )

        Spacer(Modifier.height(14.dp))
        Text(
            (track?.title ?: state.title).ifEmpty { "—" },
            style = PixelType.title, color = p.text, maxLines = 1,
            modifier = Modifier.padding(horizontal = 24.dp).basicMarquee(),
        )
        Text(
            listOfNotNull(track?.artist ?: state.artist, track?.album ?: state.album).filter { it.isNotEmpty() }.joinToString(" · "),
            style = PixelType.body, color = p.textDim, maxLines = 1,
            modifier = Modifier.padding(horizontal = 24.dp).basicMarquee(),
        )

        // Visualiseur : double-tap gauche / droite pour reculer / avancer
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .pointerInput(gestureStep) {
                    detectTapGestures(
                        onDoubleTap = { o -> seek(if (o.x < size.width / 2) -gestureStep else gestureStep) },
                        onTap = { c.player.togglePlay() },
                        onLongPress = {
                            // motif Glyph suivant
                            seekToast = "Glyph : " + c.glyph.nextPattern()
                            toastKey++
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            if (showLyrics) LyricsView(track, position, state.isPlaying, Modifier.fillMaxSize()) else PixelBarsVisualizer(
                analyzer = c.analyzer,
                palette = p,
                barCount = settings.barCount,
                crt = settings.crtEffect,
                reflection = settings.reflection,
                modifier = Modifier.fillMaxSize(),
            )
            val toast = seekToast
            if (toast != null) {
                Text(
                    toast, style = PixelType.display, color = p.onAccent,
                    modifier = Modifier.pixelBox(p.accent, p.accent).padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }

        // Progression
        val dur = state.durationMs.coerceAtLeast(1)
        val shownPos = scrub?.let { (it * dur).toLong() } ?: position
        PixelSeekBar(
            progress = (position.toFloat() / dur).coerceIn(0f, 1f),
            onSeek = { f -> val ms = (f * dur).toLong(); c.player.seekTo(ms); position = ms },
            onScrub = { scrub = it },
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
            Text(formatDuration(shownPos), style = PixelType.small, color = p.textDim)
            Spacer(Modifier.weight(1f))
            Text(formatDuration(state.durationMs), style = PixelType.small, color = p.textDim)
        }

        Spacer(Modifier.height(10.dp))
        // Sauts configurables : −30 −10 −5 | +5 +10 +30
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            steps.sortedDescending().forEach { s -> SkipButton("-$s", Modifier.weight(1f)) { seek(-s) } }
            Spacer(Modifier.size(4.dp))
            steps.sorted().forEach { s -> SkipButton("+$s", Modifier.weight(1f)) { seek(s) } }
        }

        Spacer(Modifier.height(12.dp))
        // Commandes principales
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PixelIconButton(PixelIcons.Shuffle, { c.player.toggleShuffle() }, size = 22.dp, tint = if (state.shuffle) p.accent else p.textDim)
            PixelIconButton(PixelIcons.Previous, { c.player.previous() }, size = 28.dp)
            PixelButton(onClick = { c.player.togglePlay() }, selected = true, contentPadding = 18.dp) { fg ->
                PixelIcon(if (state.isPlaying) PixelIcons.Pause else PixelIcons.Play, size = 30.dp, tint = fg)
            }
            PixelIconButton(PixelIcons.Next, { c.player.next() }, size = 28.dp, enabled = state.hasNext || state.repeatMode != Player.REPEAT_MODE_OFF)
            PixelIconButton(
                if (state.repeatMode == Player.REPEAT_MODE_ONE) PixelIcons.RepeatOne else PixelIcons.Repeat,
                { c.player.cycleRepeat() }, size = 22.dp,
                tint = if (state.repeatMode == Player.REPEAT_MODE_OFF) p.textDim else p.accent,
            )
        }

        // Actions secondaires
        var addDialog by remember { mutableStateOf(false) }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            PixelIconButton(if (favorite) PixelIcons.Heart else PixelIcons.HeartOutline,
                { track?.let { c.playlists.toggleFavorite(it.id) } }, size = 20.dp, tint = if (favorite) p.accent else p.textDim)
            PixelIconButton(PixelIcons.Equalizer, { nav.open(Routes.EQUALIZER) }, size = 20.dp,
                tint = if (settings.eqEnabled) p.accent else p.textDim)
            PixelIconButton(PixelIcons.Glyph, { nav.open(Routes.GLYPH) }, size = 20.dp,
                tint = if (settings.glyphEnabled) p.accent else p.textDim)
            PixelIconButton(PixelIcons.Playlist, { if (track != null) addDialog = true }, size = 20.dp, tint = p.textDim)
            PixelIconButton(PixelIcons.Settings, { nav.openOrReturn(Routes.SETTINGS) }, size = 20.dp, tint = p.textDim)
        }
        if (addDialog && track != null) AddToPlaylistDialog(listOf(track)) { addDialog = false }
        if (sharing && track != null) ShareCardDialog(track) { sharing = false }
        if (sleepDialog) SleepTimerDialog { sleepDialog = false }
    }
}

@Composable
private fun SkipButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    PixelButton(onClick, modifier, contentPadding = 8.dp) { fg ->
        Text(label, style = PixelType.small, color = fg, maxLines = 1)
    }
}

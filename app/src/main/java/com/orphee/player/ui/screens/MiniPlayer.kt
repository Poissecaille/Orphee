package com.orphee.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.components.AlbumArt
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelIconButton
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.delay

@Composable
fun MiniPlayer(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val state by c.player.state.collectAsStateWithLifecycle()
    val library by c.music.library.collectAsStateWithLifecycle()
    val track = state.currentId?.let { library.byId[it] }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(state.isPlaying, state.currentId, state.durationMs) {
        while (true) {
            progress = if (state.durationMs > 0) c.player.positionMs.toFloat() / state.durationMs else 0f
            if (!state.isPlaying) break
            delay(500)
        }
    }

    Column(modifier.fillMaxWidth().background(p.surface)) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(p.surfaceHigh)) {
            Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp).background(p.accent))
        }
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 10.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AlbumArt(track, Modifier.size(44.dp), pixels = 16, border = false)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                OneLine(state.title, PixelType.body, p.text)
                OneLine(state.artist, PixelType.bodySmall, p.textDim)
            }
            PixelIconButton(if (state.isPlaying) PixelIcons.Pause else PixelIcons.Play, { c.player.togglePlay() }, size = 22.dp)
            PixelIconButton(PixelIcons.Next, { c.player.next() }, size = 22.dp, enabled = state.hasNext)
        }
    }
}

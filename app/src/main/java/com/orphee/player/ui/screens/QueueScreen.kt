package com.orphee.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.Nav
import com.orphee.player.ui.components.AlbumArt
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelIconButton
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType

@Composable
fun QueueScreen(nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val state by c.player.state.collectAsStateWithLifecycle()
    val library by c.music.library.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) { if (state.currentIndex > 0) listState.scrollToItem(state.currentIndex - 1) }

    Column(Modifier.fillMaxSize().background(p.background)) {
        ScreenHeader("File d'attente", nav::back) {
            Text("${state.queueIds.size}", style = PixelType.label, color = p.textDim, modifier = Modifier.padding(end = 16.dp))
        }
        if (state.queueIds.isEmpty()) {
            EmptyState("La file est vide.", PixelIcons.Queue, mascot = true)
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            itemsIndexed(state.queueIds, key = { i, id -> "$i-$id" }) { i, id ->
                val t = library.byId[id]
                val current = i == state.currentIndex
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (current) p.surfaceHigh.copy(alpha = 0.5f) else p.background)
                        .clickable { c.player.playAt(i) }
                        .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AlbumArt(t, Modifier.size(40.dp), pixels = 16, border = false)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        OneLine(t?.title ?: "?", PixelType.body, if (current) p.accent else p.text)
                        OneLine(t?.artist ?: "", PixelType.bodySmall, p.textDim)
                    }
                    PixelIconButton(PixelIcons.Up, { c.player.moveItem(i, i - 1) }, size = 12.dp, tint = p.textDim, enabled = i > 0)
                    PixelIconButton(PixelIcons.DownArrow, { c.player.moveItem(i, i + 1) }, size = 12.dp, tint = p.textDim,
                        enabled = i < state.queueIds.size - 1)
                    PixelIconButton(PixelIcons.Close, { c.player.removeAt(i) }, size = 12.dp, tint = p.textDim)
                }
            }
        }
    }
}

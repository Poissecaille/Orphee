package com.orphee.player.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.orphee.player.data.Track
import com.orphee.player.lyrics.Lyrics
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.components.Mascot
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType

/** Paroles façon karaoké : la ligne en cours est mise en avant et centrée. */
@Composable
fun LyricsView(track: Track?, positionMs: Long, modifier: Modifier = Modifier) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    var lyrics by remember(track?.id) { mutableStateOf<Lyrics?>(null) }
    var loading by remember(track?.id) { mutableStateOf(true) }
    var retry by remember(track?.id) { mutableStateOf(0) }
    LaunchedEffect(track?.id, retry) {
        loading = true
        lyrics = track?.let { c.lyrics.get(it, c.settings.settings.value.lyricsOnline) }
        loading = false
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val l = lyrics
        when {
            loading -> Text("Recherche des paroles…", style = PixelType.body, color = p.textDim)
            l == null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Mascot(64.dp)
                Text("Pas de paroles trouvées.", style = PixelType.body, color = p.textDim)
                if (track != null) PixelTextButton("Réessayer", { c.lyrics.forget(track); retry++ })
            }
            !l.synced.isNullOrEmpty() -> Column(Modifier.fillMaxSize()) {
                Text("Source : ${c.lyrics.lastSource}", style = PixelType.small, color = p.textDim,
                    modifier = Modifier.align(Alignment.End).padding(end = 4.dp))
                SyncedLyrics(l.synced, positionMs)
            }
            else -> Text(
                l.plain.orEmpty(), style = PixelType.body, color = p.text, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
            )
        }
    }
}

@Composable
private fun SyncedLyrics(lines: List<Pair<Long, String>>, positionMs: Long) {
    val p = LocalPalette.current
    val state = rememberLazyListState()
    // petite avance pour compenser le délai d'affichage
    val current = lines.indexOfLast { it.first <= positionMs + 250 }.coerceAtLeast(0)
    LaunchedEffect(current) { state.animateScrollToItem((current - 2).coerceAtLeast(0)) }
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(vertical = 24.dp)) {
        itemsIndexed(lines) { i, (_, text) ->
            val active = i == current
            Text(
                text.ifBlank { "♪" },
                style = if (active) PixelType.title else PixelType.body,
                color = when {
                    active -> p.accent
                    i < current -> p.textDim
                    else -> p.text.copy(alpha = 0.7f)
                },
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp, horizontal = 8.dp),
            )
        }
    }
}

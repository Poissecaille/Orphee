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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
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
fun LyricsView(track: Track?, positionMs: Long, isPlaying: Boolean, modifier: Modifier = Modifier) {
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
                SyncedLyrics(l.synced, positionMs, isPlaying)
            }
            else -> Text(
                l.plain.orEmpty(), style = PixelType.body, color = p.text, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
            )
        }
    }
}

/** Ligne affichable : texte sans balises, et horodatages par caractère si le LRC est « étendu ». */
private class KaraokeLine(val start: Long, val end: Long, val text: String, val charTimes: List<Pair<Long, Int>>)

private val wordTag = Regex("<(\\d+):(\\d{2})(?:[.:](\\d{1,3}))?>")

private fun buildLines(lines: List<Pair<Long, String>>): List<KaraokeLine> = lines.mapIndexed { i, (start, raw) ->
    val next = lines.getOrNull(i + 1)?.first ?: (start + 4_000)
    // LRC étendu : <mm:ss.xx>mot → position du caractère dans le texte nettoyé
    val times = ArrayList<Pair<Long, Int>>()
    val clean = StringBuilder()
    var last = 0
    wordTag.findAll(raw).forEach { m ->
        clean.append(raw, last, m.range.first)
        val ms = m.groupValues[1].toLong() * 60_000 + m.groupValues[2].toLong() * 1000 +
            m.groupValues[3].let { f -> if (f.isEmpty()) 0L else f.padEnd(3, '0').take(3).toLong() }
        times += ms to clean.length
        last = m.range.last + 1
    }
    clean.append(raw.substring(last))
    KaraokeLine(start, next.coerceAtLeast(start + 300), clean.toString().trim(), times)
}

/** Nombre de caractères « chantés » à l'instant [now] (fractionnaire pour un remplissage fluide). */
private fun sungChars(l: KaraokeLine, now: Long): Float {
    if (now <= l.start) return 0f
    if (l.charTimes.isNotEmpty()) {
        val idx = l.charTimes.indexOfLast { it.first <= now }
        if (idx < 0) return 0f
        val (t0, c0) = l.charTimes[idx]
        val (t1, c1) = l.charTimes.getOrNull(idx + 1) ?: (l.end to l.text.length)
        val f = if (t1 > t0) ((now - t0).toFloat() / (t1 - t0)).coerceIn(0f, 1f) else 1f
        return c0 + (c1 - c0) * f
    }
    // pas d'horodatage par mot : on répartit sur la durée de la ligne (fin un peu avant la ligne suivante)
    val dur = ((l.end - l.start) * 0.9f).coerceAtLeast(300f)
    return (l.text.length * ((now - l.start) / dur)).coerceIn(0f, l.text.length.toFloat())
}

@Composable
private fun SyncedLyrics(lines: List<Pair<Long, String>>, positionMs: Long, isPlaying: Boolean) {
    val p = LocalPalette.current
    val state = rememberLazyListState()
    val karaoke = remember(lines) { buildLines(lines) }

    // Horloge fluide : la position arrive toutes les ~200 ms, on l'extrapole à chaque image
    var base by remember { mutableLongStateOf(positionMs) }
    var baseAt by remember { mutableLongStateOf(System.nanoTime()) }
    LaunchedEffect(positionMs) { base = positionMs; baseAt = System.nanoTime() }
    var now by remember { mutableLongStateOf(positionMs) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) { now = base; return@LaunchedEffect }
        while (true) withFrameNanos { now = base + (System.nanoTime() - baseAt) / 1_000_000 + 120 }
    }
    val t = if (isPlaying) now else base

    val current = karaoke.indexOfLast { it.start <= t }.coerceAtLeast(0)
    LaunchedEffect(current) { state.animateScrollToItem((current - 2).coerceAtLeast(0)) }
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(vertical = 24.dp)) {
        itemsIndexed(karaoke) { i, line ->
            val active = i == current && t >= line.start
            val text = line.text.ifBlank { "♪" }
            val styled = if (active) {
                // remplissage rouge progressif ; le caractère en cours est en dégradé
                val sung = sungChars(line, t)
                val full = sung.toInt().coerceAtMost(text.length)
                val partial = sung - full
                buildAnnotatedString {
                    withStyle(SpanStyle(color = p.accent)) { append(text.substring(0, full)) }
                    if (full < text.length) {
                        withStyle(SpanStyle(color = lerp(p.text, p.accent, partial))) { append(text[full]) }
                        withStyle(SpanStyle(color = p.text)) { append(text.substring(full + 1)) }
                    }
                }
            } else AnnotatedString(text)
            Text(
                styled,
                style = if (active) PixelType.title else PixelType.body,
                color = when {
                    active -> p.text
                    i < current -> p.accent.copy(alpha = 0.55f)
                    else -> p.text.copy(alpha = 0.7f)
                },
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp, horizontal = 8.dp),
            )
        }
    }
}

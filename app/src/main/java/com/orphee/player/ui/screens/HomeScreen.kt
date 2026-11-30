package com.orphee.player.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.data.Album
import com.orphee.player.data.Library
import com.orphee.player.data.PlayEvent
import com.orphee.player.data.PlaylistRepository
import com.orphee.player.data.Track
import com.orphee.player.data.formatDuration
import com.orphee.player.data.totalDurationMs
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.Nav
import com.orphee.player.ui.Routes
import com.orphee.player.ui.components.AlbumArt
import com.orphee.player.ui.components.Mascot
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelButton
import com.orphee.player.ui.components.PixelGlyph
import com.orphee.player.ui.components.PixelIcon
import com.orphee.player.ui.components.PixelIconButton
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.components.SectionTitle
import com.orphee.player.ui.components.pixelBox
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Calendar
import java.util.Locale
import kotlin.random.Random

/** Statistiques des 7 derniers jours, calculées depuis l'historique (fenêtre de 30 jours). */
private data class WeekStats(
    val totalMs: Long,
    val plays: Int,
    val topTrack: Track?,
    val topArtist: String?,
    val topGenre: String?,
    val perDayMs: List<Pair<String, Long>>,
)

private fun weekStats(events: List<PlayEvent>, lib: Library): WeekStats {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val from = today.minusDays(6)
    val week = events.filter { !Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate().isBefore(from) }
    fun <K> top(key: (PlayEvent) -> K?): K? = week.mapNotNull { e -> key(e)?.let { it to e.listenedMs } }
        .groupBy({ it.first }, { it.second }).maxByOrNull { it.value.sum() }?.key
    val perDay = (0..6).map { i ->
        val d = from.plusDays(i.toLong())
        val label = d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.FRENCH).uppercase()
        label to week.filter { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() == d }.sumOf { it.listenedMs }
    }
    return WeekStats(
        totalMs = week.sumOf { it.listenedMs },
        plays = week.count { it.counts },
        topTrack = top { lib.byId[it.trackId]?.id }?.let { lib.byId[it] },
        topArtist = top { lib.byId[it.trackId]?.artist },
        topGenre = top { lib.byId[it.trackId]?.genre?.takeIf { g -> g != "Sans genre" } },
        perDayMs = perDay,
    )
}

/** Mix du jour : stable sur la journée, orienté vers les styles les plus écoutés du mois. */
private fun dailyMix(events: List<PlayEvent>, lib: Library, size: Int = 25): List<Track> {
    if (lib.tracks.isEmpty()) return emptyList()
    val seed = LocalDate.now().toEpochDay()
    val rnd = Random(seed)
    val genreWeight = events.mapNotNull { e -> lib.byId[e.trackId]?.genre?.let { it to e.listenedMs } }
        .groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
    val favGenres = genreWeight.entries.sortedByDescending { it.value }.take(3).map { it.key }.toSet()
    val fromFav = lib.tracks.filter { it.genre in favGenres }.shuffled(rnd)
    val others = lib.tracks.filter { it.genre !in favGenres }.shuffled(rnd)
    val nFav = if (fromFav.isEmpty()) 0 else (size * 0.65).toInt()
    return (fromFav.take(nFav) + others).distinctBy { it.id }.take(size).shuffled(rnd)
}

@Composable
fun HomeScreen(nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val library by c.music.library.collectAsStateWithLifecycle()
    val events by c.history.events.collectAsStateWithLifecycle()
    val state by c.player.state.collectAsStateWithLifecycle()
    val jobs by c.downloader.jobs.collectAsStateWithLifecycle()

    val stats = remember(events, library) { weekStats(events, library) }
    val mix = remember(events.size / 20, library) { dailyMix(events, library) }
    val recentAlbums = remember(library) {
        library.tracks.sortedByDescending { it.dateAdded }.map { it.albumKey }.distinct().take(12)
            .mapNotNull { id -> library.albums.firstOrNull { it.id == id } }
    }
    val heard = remember(events) { events.map { it.trackId }.toSet() }
    val forgotten = remember(heard, library) {
        library.tracks.filter { it.id !in heard }.shuffled(Random(LocalDate.now().toEpochDay() + 7)).take(15)
    }
    val randomAlbums = remember(library) { library.albums.shuffled().take(10) }
    val current = state.currentId?.let { library.byId[it] }

    LazyColumn(Modifier.fillMaxSize().background(p.background), contentPadding = PaddingValues(bottom = 24.dp)) {
        // 2. Salutation + mascotte
        item {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(start = 8.dp, end = 16.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PixelIconButton(PixelIcons.Back, nav::back, size = 20.dp)
                Column(Modifier.weight(1f)) {
                    Text(greeting(), style = PixelType.display, color = p.text)
                    Text(
                        if (state.isPlaying) "Ça groove !" else "Qu'est-ce qu'on écoute ?",
                        style = PixelType.body, color = p.textDim,
                    )
                }
                Mascot(72.dp)
            }
        }

        // 1. Reprendre la lecture
        if (current != null) item {
            var progress by remember { mutableFloatStateOf(0f) }
            LaunchedEffect(state.isPlaying, state.currentId, state.durationMs) {
                while (true) {
                    progress = if (state.durationMs > 0) c.player.positionMs.toFloat() / state.durationMs else 0f
                    if (!state.isPlaying) break
                    delay(500)
                }
            }
            Row(
                Modifier.padding(16.dp).fillMaxWidth().pixelBox(p.accent, p.surface)
                    .clickable { nav.open(Routes.PLAYER) }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AlbumArt(current, Modifier.size(84.dp), pixels = 32)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (state.isPlaying) "EN COURS" else "REPRENDRE", style = PixelType.small, color = p.accent)
                    OneLine(current.title, PixelType.title, p.text)
                    OneLine(current.artist, PixelType.body, p.textDim)
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth().height(4.dp).background(p.surfaceHigh)) {
                        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp).background(p.accent))
                    }
                }
                Spacer(Modifier.width(8.dp))
                PixelButton({ c.player.togglePlay() }, selected = true, contentPadding = 12.dp) { fg ->
                    PixelIcon(if (state.isPlaying) PixelIcons.Pause else PixelIcons.Play, size = 22.dp, tint = fg)
                }
            }
        }

        // 3. Raccourcis
        item {
            val shortcuts: List<Triple<String, PixelGlyph, () -> Unit>> = listOf(
                Triple("Favoris", PixelIcons.Heart) { nav.collection(CollectionKind.PLAYLIST, PlaylistRepository.FAVORITES_ID) },
                Triple("Aléatoire", PixelIcons.Shuffle) { c.player.play(library.tracks, shuffle = true); nav.open(Routes.PLAYER) },
                Triple("Télécharger", PixelIcons.Download) { nav.open(Routes.DOWNLOAD) },
                Triple("Glyph", PixelIcons.Glyph) { nav.open(Routes.GLYPH) },
                Triple("Égaliseur", PixelIcons.Equalizer) { nav.open(Routes.EQUALIZER) },
                Triple("Bibliothèque", PixelIcons.Disc) { nav.back() },
            )
            Column(Modifier.padding(horizontal = 16.dp)) {
                SectionTitle("Raccourcis")
                shortcuts.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (label, glyph, action) ->
                            Column(
                                Modifier.weight(1f).pixelBox(p.surfaceHigh, p.surface).clickable(onClick = action).padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                PixelIcon(glyph, size = 22.dp, tint = p.accent)
                                Spacer(Modifier.height(6.dp))
                                Text(label, style = PixelType.small, color = p.text, textAlign = TextAlign.Center, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        // 4. Mix du jour
        if (mix.isNotEmpty()) item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                SectionTitle("Mix du jour", Modifier.padding(top = 12.dp))
                Row(
                    Modifier.fillMaxWidth().pixelBox(p.surfaceHigh, p.surface).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(84.dp)) {
                        // mosaïque 2×2 des pochettes du mix
                        mix.distinctBy { it.albumId }.take(4).forEachIndexed { i, t ->
                            AlbumArt(t, Modifier.size(42.dp).align(
                                when (i) { 0 -> Alignment.TopStart; 1 -> Alignment.TopEnd; 2 -> Alignment.BottomStart; else -> Alignment.BottomEnd }
                            ), pixels = 16, border = false)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${mix.size} titres · ${formatDuration(mix.totalDurationMs())}", style = PixelType.body, color = p.text)
                        Text(
                            stats.topGenre?.let { "Autour de $it et d'autres styles" } ?: "Une sélection au hasard, renouvelée chaque jour",
                            style = PixelType.bodySmall, color = p.textDim,
                        )
                        Spacer(Modifier.height(6.dp))
                        PixelTextButton("Lancer", { c.player.play(mix); nav.open(Routes.PLAYER) }, icon = PixelIcons.Play)
                    }
                }
            }
        }

        // 5. Ajouts récents
        if (recentAlbums.isNotEmpty()) item {
            SectionTitle("Ajouts récents", Modifier.padding(start = 16.dp, top = 12.dp))
            AlbumCarousel(recentAlbums, nav)
        }

        // 6. Ta semaine
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                SectionTitle("Ta semaine", Modifier.padding(top = 12.dp))
                Column(Modifier.fillMaxWidth().pixelBox(p.surfaceHigh, p.surface).padding(12.dp)) {
                    if (stats.totalMs == 0L) {
                        Text("Pas encore d'écoute cette semaine. Lance un morceau !", style = PixelType.body, color = p.textDim)
                    } else {
                        Row {
                            StatBox("Écoute", formatListen(stats.totalMs), Modifier.weight(1f))
                            StatBox("Titres", "${stats.plays}", Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(10.dp))
                        WeekChart(stats.perDayMs)
                        Spacer(Modifier.height(10.dp))
                        stats.topTrack?.let { TopLine("Titre", it.title) { c.player.play(listOf(it)) } }
                        stats.topArtist?.let { TopLine("Artiste", it) { nav.collection(CollectionKind.ARTIST, it) } }
                        stats.topGenre?.let { TopLine("Style", it) { nav.collection(CollectionKind.GENRE, it) } }
                    }
                    Text("Historique conservé 30 jours, uniquement sur ce téléphone.", style = PixelType.small,
                        color = p.textDim, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }

        // 9. Oubliés
        if (forgotten.isNotEmpty()) item {
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Pas écoutés depuis un mois", Modifier.weight(1f))
                PixelIconButton(PixelIcons.Play, { c.player.play(forgotten); nav.open(Routes.PLAYER) }, size = 16.dp)
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(forgotten, key = { it.id }) { t ->
                    Column(Modifier.width(96.dp).clickable { c.player.play(forgotten, forgotten.indexOf(t)) }) {
                        AlbumArt(t, Modifier.fillMaxWidth(), pixels = 24)
                        OneLine(t.title, PixelType.bodySmall, p.text)
                        OneLine(t.artist, PixelType.small, p.textDim)
                    }
                }
            }
        }

        // 10. Albums au hasard
        if (randomAlbums.isNotEmpty()) item {
            SectionTitle("Albums au hasard", Modifier.padding(start = 16.dp, top = 12.dp))
            AlbumCarousel(randomAlbums, nav)
        }

        // Stockage
        item {
            val storage = remember(library, events) { storageStats(library, events) }
            Column(Modifier.padding(horizontal = 16.dp)) {
                SectionTitle("Stockage", Modifier.padding(top = 12.dp))
                StorageCard(storage) { nav.open(Routes.STORAGE) }
            }
        }

        // 11. Bilan de la bibliothèque
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                SectionTitle("Ta bibliothèque", Modifier.padding(top = 12.dp))
                Column(Modifier.fillMaxWidth().pixelBox(p.surfaceHigh, p.surface).padding(12.dp)) {
                    Row {
                        StatBox("Titres", "${library.tracks.size}", Modifier.weight(1f))
                        StatBox("Albums", "${library.albums.size}", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row {
                        StatBox("Artistes", "${library.artists.size}", Modifier.weight(1f))
                        StatBox("Styles", "${library.genres.size}", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Durée totale : ${formatListen(library.tracks.totalDurationMs())}", style = PixelType.body, color = p.text)
                    val active = jobs.count { !it.finished }
                    if (active > 0) Text("$active téléchargement(s) en cours", style = PixelType.bodySmall, color = p.accent,
                        modifier = Modifier.clickable { nav.open(Routes.DOWNLOAD) })
                }
            }
        }
    }
}

@Composable
private fun AlbumCarousel(albums: List<Album>, nav: Nav) {
    val p = LocalPalette.current
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(albums, key = { it.id }) { a ->
            Column(Modifier.width(110.dp).clickable { nav.collection(CollectionKind.ALBUM, a.id.toString()) }) {
                AlbumArt(a.tracks.first(), Modifier.fillMaxWidth(), pixels = 32)
                OneLine(a.title, PixelType.bodySmall, p.text)
                OneLine(a.artist, PixelType.small, p.textDim)
            }
        }
    }
}

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Column(modifier) {
        Text(label.uppercase(), style = PixelType.small, color = p.textDim)
        Text(value, style = PixelType.title, color = p.text)
    }
}

@Composable
private fun TopLine(label: String, value: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$label ★", style = PixelType.small, color = p.accent, modifier = Modifier.width(80.dp))
        OneLine(value, PixelType.body, p.text, Modifier.weight(1f))
    }
}

/** Histogramme pixel des 7 derniers jours. */
@Composable
private fun WeekChart(days: List<Pair<String, Long>>) {
    val p = LocalPalette.current
    val max = (days.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
    Row(Modifier.fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        days.forEachIndexed { i, (label, ms) ->
            Column(Modifier.weight(1f).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.weight(1f).fillMaxWidth()) {
                    val blocks = 10
                    val gap = 2.dp.toPx()
                    val bh = (size.height - gap * (blocks - 1)) / blocks
                    val lit = ((ms.toFloat() / max) * blocks).toInt().let { if (ms > 0 && it == 0) 1 else it }
                    for (b in 0 until blocks) {
                        val y = size.height - (b + 1) * (bh + gap) + gap
                        drawRect(if (b < lit) (if (i == days.lastIndex) p.accent else p.primary) else p.surfaceHigh,
                            Offset(0f, y), Size(size.width, bh))
                    }
                }
                Text(label, style = PixelType.small, color = if (i == days.lastIndex) p.accent else p.textDim)
            }
        }
    }
}

private fun formatListen(ms: Long): String {
    val min = ms / 60_000
    return if (min < 60) "$min min" else "${min / 60} h ${"%02d".format(min % 60)}"
}

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "BONJOUR"
    in 12..17 -> "SALUT"
    in 18..22 -> "BONSOIR"
    else -> "BONNE NUIT"
}

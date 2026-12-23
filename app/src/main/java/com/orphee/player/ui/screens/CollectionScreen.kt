package com.orphee.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.data.PlaylistRepository
import com.orphee.player.data.Track
import com.orphee.player.data.formatDuration
import com.orphee.player.data.totalDurationMs
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.Nav
import com.orphee.player.ui.components.AlbumArt
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelIconButton
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.components.SectionTitle
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType

enum class CollectionKind { ALBUM, ARTIST, GENRE, FOLDER, PLAYLIST }

@Composable
fun CollectionScreen(nav: Nav, kind: CollectionKind, key: String) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val library by c.music.library.collectAsStateWithLifecycle()
    val playlists by c.playlists.playlists.collectAsStateWithLifecycle()

    var title = ""
    var subtitle = ""
    var tracks: List<Track> = emptyList()
    var playlistId: String? = null
    when (kind) {
        CollectionKind.ALBUM -> library.albums.firstOrNull { it.id.toString() == key }?.let {
            title = it.title; subtitle = it.artist + if (it.year > 0) " · ${it.year}" else ""; tracks = it.tracks
        }
        CollectionKind.ARTIST -> library.artists.firstOrNull { it.name == key }?.let {
            title = it.name; subtitle = "${it.albumCount} album(s)"; tracks = it.tracks
        }
        CollectionKind.GENRE -> library.genres.firstOrNull { it.name == key }?.let { title = it.name; tracks = it.tracks }
        CollectionKind.FOLDER -> library.folders.firstOrNull { it.key == key }?.let { title = it.label; tracks = it.tracks }
        CollectionKind.PLAYLIST -> playlists.firstOrNull { it.id == key }?.let { pl ->
            title = pl.name; playlistId = pl.id; tracks = pl.trackIds.mapNotNull { library.byId[it] }
        }
    }

    var sel by remember(kind, key) { mutableStateOf(setOf<Int>()) }
    var coverDialog by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().swipeBack(nav::back).background(p.background)) {
        ScreenHeader(title, nav::back) {
            if (playlistId != null && playlistId != PlaylistRepository.FAVORITES_ID) {
                PixelIconButton(PixelIcons.Settings, { renaming = true }, size = 18.dp)
                PixelIconButton(PixelIcons.Close, { confirmDelete = true }, size = 18.dp)
            }
        }
        if (sel.isNotEmpty()) {
            val current = tracks
            SelectionBar(
                count = sel.size, label = "sélectionné(s)",
                tracks = { sel.sorted().mapNotNull { current.getOrNull(it) } },
                onClear = { sel = emptySet() },
                onSelectAll = { sel = current.indices.toSet() },
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (kind == CollectionKind.ALBUM && tracks.isNotEmpty()) {
                item {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        AlbumArt(tracks.first(), Modifier.width(150.dp), pixels = 48)
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(title, style = PixelType.title, color = p.text)
                            Spacer(Modifier.height(4.dp))
                            Text(subtitle, style = PixelType.body, color = p.textDim,
                                modifier = Modifier.clickable { tracks.firstOrNull()?.let { nav.collection(CollectionKind.ARTIST, it.artist) } })
                            Spacer(Modifier.height(8.dp))
                            PixelTextButton("Pochette…", { coverDialog = true }, icon = PixelIcons.Disc)
                        }
                    }
                }
            } else if (subtitle.isNotEmpty()) {
                item { Text(subtitle, style = PixelType.body, color = p.textDim, modifier = Modifier.padding(horizontal = 16.dp)) }
            }
            if (kind == CollectionKind.ARTIST) {
                val albums = library.albums.filter { a -> a.tracks.any { it.artist == key } }
                if (albums.isNotEmpty()) {
                    item { SectionTitle("Albums", Modifier.padding(horizontal = 16.dp)) }
                    item {
                        LazyRow(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(albums, key = { it.id }) { a ->
                                Column(Modifier.width(110.dp).clickable { nav.collection(CollectionKind.ALBUM, a.id.toString()) }) {
                                    AlbumArt(a.tracks.first(), Modifier.fillMaxWidth(), pixels = 32)
                                    OneLine(a.title, PixelType.bodySmall, p.text)
                                }
                            }
                        }
                    }
                }
            }
            if (tracks.isEmpty()) {
                item { EmptyState(if (kind == CollectionKind.PLAYLIST) "Playlist vide.\nAjoute des titres depuis leur menu." else "Rien ici.", art = com.orphee.player.R.drawable.pl_empty_folder) }
            } else {
                item { PlayAllRow(tracks, "${tracks.size} titres · ${formatDuration(tracks.totalDurationMs())}",
                    showAddToPlaylist = kind != CollectionKind.PLAYLIST) }
                itemsIndexed(tracks, key = { i, t -> "$i-${t.id}" }) { i, t ->
                    val toggle = { sel = if (i in sel) sel - i else sel + i }
                    TrackRow(
                        t,
                        onClick = { if (sel.isNotEmpty()) toggle() else c.player.play(tracks, i) },
                        selected = if (sel.isNotEmpty()) i in sel else null,
                        onLongClick = toggle,
                        nav = nav,
                        showArt = kind != CollectionKind.ALBUM,
                        leading = if (kind == CollectionKind.ALBUM) (t.trackNumber % 1000).takeIf { it > 0 }?.toString() ?: "-" else null,
                        playlistId = playlistId,
                    )
                }
            }
        }
    }

    if (coverDialog) library.albums.firstOrNull { it.id.toString() == key }?.let { a ->
        CoverPickerDialog(a) { coverDialog = false }
    }

    val plId = playlistId
    if (renaming && plId != null) {
        var name by remember { mutableStateOf(title) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            containerColor = p.surface,
            title = { Text("RENOMMER", style = PixelType.title, color = p.text) },
            text = { PixelTextField(name, { name = it }, "Nom") },
            confirmButton = { PixelTextButton("OK", { if (name.isNotBlank()) c.playlists.rename(plId, name.trim()); renaming = false }) },
            dismissButton = { PixelTextButton("Annuler", { renaming = false }) },
        )
    }
    if (confirmDelete && plId != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = p.surface,
            title = { Text("SUPPRIMER ?", style = PixelType.title, color = p.text) },
            text = { Text("La playlist « $title » sera supprimée (pas les fichiers).", style = PixelType.body, color = p.textDim) },
            confirmButton = { PixelTextButton("Supprimer", { c.playlists.delete(plId); confirmDelete = false; nav.back() }) },
            dismissButton = { PixelTextButton("Annuler", { confirmDelete = false }) },
        )
    }
}

package com.orphee.player.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.data.Library
import com.orphee.player.data.PlaylistRepository
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.Nav
import com.orphee.player.ui.Routes
import com.orphee.player.ui.components.AlbumArt
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelGlyph
import com.orphee.player.ui.components.PixelIcon
import com.orphee.player.ui.components.PixelIconButton
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType

private enum class Tab(val label: String, val glyph: PixelGlyph) {
    TRACKS("Titres", PixelIcons.Note),
    ALBUMS("Albums", PixelIcons.Disc),
    ARTISTS("Artistes", PixelIcons.Person),
    GENRES("Styles", PixelIcons.Star),
    FOLDERS("Dossiers", PixelIcons.Folder),
    PLAYLISTS("Playlists", PixelIcons.Playlist),
}

@Composable
fun LibraryScreen(nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val library by c.music.library.collectAsStateWithLifecycle()
    val loaded by c.music.loaded.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize().background(p.background)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 4.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.clickable { nav.open(Routes.HOME) }, verticalAlignment = Alignment.CenterVertically) {
                Text("ORPHÉE", style = PixelType.display, color = p.text)
                Spacer(Modifier.width(6.dp))
                Box(Modifier.size(8.dp).background(p.accent))
            }
            Spacer(Modifier.weight(1f))
            val jobs by c.downloader.jobs.collectAsStateWithLifecycle()
            Box {
                PixelIconButton(PixelIcons.Download, { nav.open(Routes.DOWNLOAD) }, size = 20.dp)
                CountBadge(jobs.count { !it.finished }, Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 2.dp))
            }
            PixelIconButton(PixelIcons.Search, { nav.open(Routes.SEARCH) }, size = 20.dp)
            PixelIconButton(PixelIcons.Settings, { nav.open(Routes.SETTINGS) }, size = 20.dp)
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Tab.entries.forEachIndexed { i, t ->
                PixelTextButton(t.label, { tab = i }, selected = tab == i, icon = t.glyph)
            }
        }

        when {
            !loaded -> EmptyState("Recherche des musiques…", PixelIcons.Refresh, mascot = true)
            library.tracks.isEmpty() && Tab.entries[tab] != Tab.PLAYLISTS ->
                EmptyState("Aucune musique trouvée.\nAjoute un dossier dans les réglages\nou télécharge des titres.", PixelIcons.Folder, mascot = true)
            else -> when (Tab.entries[tab]) {
                Tab.TRACKS -> TracksTab(library, nav)
                Tab.ALBUMS -> AlbumsTab(library, nav)
                Tab.ARTISTS -> GroupList(library.artists.map { Triple(it.name, "${it.albumCount} album(s) · ${it.tracks.size} titres", it.name) }, PixelIcons.Person) {
                    nav.collection(CollectionKind.ARTIST, it)
                }
                Tab.GENRES -> GroupList(library.genres.map { Triple(it.name, "${it.tracks.size} titres", it.name) }, PixelIcons.Star) {
                    nav.collection(CollectionKind.GENRE, it)
                }
                Tab.FOLDERS -> GroupList(library.folders.map { Triple(it.label, "${it.tracks.size} titres", it.key) }, PixelIcons.Folder) {
                    nav.collection(CollectionKind.FOLDER, it)
                }
                Tab.PLAYLISTS -> PlaylistsTab(nav)
            }
        }
    }
}

@Composable
private fun TracksTab(library: Library, nav: Nav) {
    val player = LocalContainer.current.player
    var sel by remember { mutableStateOf(setOf<Long>()) }
    Column(Modifier.fillMaxSize()) {
        if (sel.isNotEmpty()) SelectionBar(
            count = sel.size, label = "sélectionné(s)",
            tracks = { library.tracks.filter { it.id in sel } },
            onClear = { sel = emptySet() },
            onSelectAll = { sel = library.tracks.map { it.id }.toSet() },
        )
        LazyColumn(Modifier.fillMaxSize()) {
            if (sel.isEmpty()) item { PlayAllRow(library.tracks, "${library.tracks.size} titres", showAddToPlaylist = false) }
            itemsIndexed(library.tracks, key = { _, t -> t.id }) { i, t ->
                val toggle = { sel = if (t.id in sel) sel - t.id else sel + t.id }
                TrackRow(
                    t,
                    onClick = { if (sel.isNotEmpty()) toggle() else player.play(library.tracks, i) },
                    nav = nav,
                    selected = if (sel.isNotEmpty()) t.id in sel else null,
                    onLongClick = toggle,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumsTab(library: Library, nav: Nav) {
    val p = LocalPalette.current
    var sel by remember { mutableStateOf(setOf<Long>()) }
    Column(Modifier.fillMaxSize()) {
        if (sel.isNotEmpty()) SelectionBar(
            count = sel.size, label = "album(s)",
            tracks = { library.albums.filter { it.id in sel }.flatMap { it.tracks } },
            onClear = { sel = emptySet() },
            onSelectAll = { sel = library.albums.map { it.id }.toSet() },
        )
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(library.albums, key = { it.id }) { album ->
                val selected = album.id in sel
                val toggle = { sel = if (selected) sel - album.id else sel + album.id }
                Column(
                    Modifier.combinedClickable(
                        onClick = { if (sel.isNotEmpty()) toggle() else nav.collection(CollectionKind.ALBUM, album.id.toString()) },
                        onLongClick = toggle,
                    )
                ) {
                    Box {
                        AlbumArt(album.tracks.first(), Modifier.fillMaxWidth().then(
                            if (selected) Modifier.background(p.accent).padding(3.dp) else Modifier
                        ), pixels = 32)
                        if (sel.isNotEmpty()) SelectBox(selected, Modifier.align(Alignment.TopEnd).padding(6.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    OneLine(album.title, PixelType.body, if (selected) p.accent else p.text)
                    OneLine("${album.artist} · ${album.tracks.size} titres", PixelType.bodySmall, p.textDim)
                }
            }
        }
    }
}

@Composable
private fun GroupList(rows: List<Triple<String, String, String>>, glyph: PixelGlyph, onOpen: (String) -> Unit) {
    val p = LocalPalette.current
    LazyColumn(Modifier.fillMaxSize()) {
        items(rows, key = { it.third }) { (title, subtitle, key) ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(key) }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PixelIcon(glyph, size = 22.dp, tint = p.accent)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    OneLine(title, PixelType.body, p.text)
                    OneLine(subtitle, PixelType.bodySmall, p.textDim)
                }
            }
        }
    }
}

@Composable
private fun PlaylistsTab(nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val playlists by c.playlists.playlists.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(16.dp)) {
                PixelTextButton("Nouvelle playlist", { creating = true }, icon = PixelIcons.Plus)
            }
        }
        items(playlists, key = { it.id }) { pl ->
            Row(
                Modifier.fillMaxWidth().clickable { nav.collection(CollectionKind.PLAYLIST, pl.id) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PixelIcon(if (pl.id == PlaylistRepository.FAVORITES_ID) PixelIcons.Heart else PixelIcons.Playlist, size = 22.dp, tint = p.accent)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    OneLine(pl.name, PixelType.body, p.text)
                    OneLine("${pl.trackIds.size} titres" + if (pl.source != null) " · YouTube" else "", PixelType.bodySmall, p.textDim)
                }
            }
        }
    }
    if (creating) {
        AlertDialog(
            onDismissRequest = { creating = false },
            containerColor = p.surface,
            title = { Text("NOUVELLE PLAYLIST", style = PixelType.title, color = p.text) },
            text = { PixelTextField(name, { name = it }, "Nom") },
            confirmButton = {
                PixelTextButton("Créer", {
                    if (name.isNotBlank()) c.playlists.create(name.trim())
                    name = ""; creating = false
                })
            },
            dismissButton = { PixelTextButton("Annuler", { creating = false }) },
        )
    }
}

package com.orphee.player.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import com.orphee.player.ui.components.pixelBox
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType

private enum class Tab(val label: String, val glyph: PixelGlyph) {
    TRACKS("Titres", PixelIcons.Note),
    ALBUMS("Albums", PixelIcons.Disc),
    DISCOS("Discos", PixelIcons.Queue),
    ARTISTS("Artistes", PixelIcons.Person),
    GENRES("Styles", PixelIcons.Tag),
    PLAYLISTS("Playlists", PixelIcons.Playlist),
}

@Composable
fun LibraryScreen(nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val library by c.music.library.collectAsStateWithLifecycle()
    val loaded by c.music.loaded.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    if (tab !in Tab.entries.indices) tab = 0
    // glisser horizontalement d'un onglet à l'autre
    val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = tab) { Tab.entries.size }
    val tabsRow = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.compose.runtime.LaunchedEffect(pager.currentPage) {
        tab = pager.currentPage
        tabsRow.animateScrollToItem((pager.currentPage - 1).coerceAtLeast(0))
    }

    Column(Modifier.fillMaxSize().background(p.background)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 4.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.clickable { nav.open(Routes.HOME) }, verticalAlignment = Alignment.CenterVertically) {
                Text("ORPHÉE", style = PixelType.display, color = p.text)
                Spacer(Modifier.width(6.dp))
                Box(Modifier.size(8.dp).background(p.accent))
                Spacer(Modifier.width(6.dp))
                Text("v${c.versionName}", style = PixelType.small, color = p.textDim,
                    modifier = Modifier.align(Alignment.Bottom).padding(bottom = 4.dp))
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
        androidx.compose.foundation.lazy.LazyRow(
            Modifier.fillMaxWidth(),
            state = tabsRow,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(Tab.entries.size) { i ->
                val t = Tab.entries[i]
                PixelTextButton(t.label, { scope.launch { pager.animateScrollToPage(i) } },
                    selected = pager.currentPage == i, icon = t.glyph)
            }
        }

        androidx.compose.foundation.pager.HorizontalPager(
            pager, Modifier.fillMaxSize(), key = { Tab.entries[it].name },
        ) { page -> when {
            !loaded -> EmptyState("Recherche des musiques…", PixelIcons.Refresh, mascot = true)
            library.tracks.isEmpty() && Tab.entries[page] != Tab.PLAYLISTS ->
                EmptyState("Aucune musique trouvée.\nAjoute un dossier dans les réglages\nou télécharge des titres.", PixelIcons.Folder, mascot = true)
            else -> when (Tab.entries[page]) {
                Tab.TRACKS -> TracksTab(library, nav)
                Tab.ALBUMS -> AlbumsTab(library, nav)
                Tab.DISCOS -> DiscosTab(library, nav)
                Tab.ARTISTS -> ArtistsTab(library, nav)
                Tab.GENRES -> GenresTab(library, nav)
                Tab.PLAYLISTS -> PlaylistsTab(nav)
            }
        } }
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
        val c = LocalContainer.current
        val settings by c.settings.settings.collectAsStateWithLifecycle()
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        // pincer = liste compacte (une ligne, sans pochette) ; écarter = liste normale
        val pm = rememberPinchMorph(!settings.tracksCompact) { normal -> scope.launch { c.settings.setTracksCompact(!normal) } }
        LazyColumn(Modifier.fillMaxSize().then(pm.modifier)) {
            if (sel.isEmpty()) item { PlayAllRow(library.tracks, "${library.tracks.size} titres", showAddToPlaylist = false) }
            itemsIndexed(library.tracks, key = { _, t -> t.id }) { i, t ->
                val toggle = { sel = if (t.id in sel) sel - t.id else sel + t.id }
                TrackRow(
                    t,
                    onClick = { if (sel.isNotEmpty()) toggle() else player.play(library.tracks, i) },
                    nav = nav,
                    selected = if (sel.isNotEmpty()) t.id in sel else null,
                    onLongClick = toggle,
                    density = pm.t.value,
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
        val c = LocalContainer.current
        val settings by c.settings.settings.collectAsStateWithLifecycle()
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val heard by c.newTracks.heard.collectAsStateWithLifecycle()
        PinchMorphGrid(
            library.albums, key = { it.id }, gridMode = !settings.albumsAsList,
            onModeChange = { grid -> scope.launch { c.settings.setAlbumsAsList(!grid) } },
        ) { album, t, cell ->
            val selected = album.id in sel
            val toggle = { sel = if (selected) sel - album.id else sel + album.id }
            val isNew = album.tracks.any { c.newTracks.isNew(it, heard) }
            MorphTile(
                t, cell,
                Modifier.background(if (selected) p.accent.copy(alpha = 0.22f) else androidx.compose.ui.graphics.Color.Transparent)
                    .combinedClickable(
                        onClick = { if (sel.isNotEmpty()) toggle() else nav.collection(CollectionKind.ALBUM, album.id.toString()) },
                        onLongClick = toggle,
                    ),
                cover = { m ->
                    Box(m) {
                        AlbumArt(album.tracks.first(), Modifier.fillMaxSize(), pixels = 32)
                        if (isNew) com.orphee.player.ui.components.NewBadge(Modifier.align(Alignment.TopStart).padding(4.dp))
                        if (sel.isNotEmpty()) SelectBox(selected, Modifier.align(Alignment.TopEnd).padding(4.dp))
                    }
                },
            ) {
                OneLine(album.title, PixelType.body, if (selected) p.accent else p.text)
                OneLine("${album.artist} · ${album.tracks.size} titres", PixelType.bodySmall, p.textDim)
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun GroupList(
    rows: List<Triple<String, String, String>>, glyph: PixelGlyph,
    header: (@Composable () -> Unit)? = null, onLongPress: ((String) -> Unit)? = null, onOpen: (String) -> Unit,
) {
    val p = LocalPalette.current
    LazyColumn(Modifier.fillMaxSize()) {
        header?.let { h -> item { h() } }
        items(rows, key = { it.third }) { (title, subtitle, key) ->
            Row(
                Modifier.fillMaxWidth()
                    .combinedClickable(onClick = { onOpen(key) }, onLongClick = onLongPress?.let { f -> { f(key) } })
                    .padding(horizontal = 16.dp, vertical = 12.dp),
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

/** Onglet Styles : appui long = renommer / fusionner ; détection auto des « Sans genre ». */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GenresTab(library: Library, nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    var editing by remember { mutableStateOf<String?>(null) }
    val fix by c.genreAutoFix.state.collectAsStateWithLifecycle()
    val unknown = library.genres.firstOrNull { it.name == com.orphee.player.download.MetadataGuesser.UNKNOWN_GENRE }
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    PinchMorphGrid(
        library.genres, key = { it.name }, gridMode = settings.genresAsGrid,
        onModeChange = { grid -> scope.launch { c.settings.setGenresAsGrid(grid) } },
        header = {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text("Appui long sur un style pour le renommer ou le fusionner.", style = PixelType.small, color = p.textDim)
                if (fix.running) {
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Détection des styles : ${fix.done}/${fix.total} · ${fix.found} trouvé(s)",
                            style = PixelType.bodySmall, color = p.accent, modifier = Modifier.weight(1f))
                        PixelTextButton("Arrêter", { c.genreAutoFix.cancel() }, icon = PixelIcons.Close)
                    }
                } else {
                    if (fix.finished) Text("Dernière détection : ${fix.found}/${fix.total} titre(s) reclassé(s).",
                        style = PixelType.bodySmall, color = p.textDim, modifier = Modifier.padding(top = 4.dp))
                    if (unknown != null) PixelTextButton(
                        "Détecter le style des ${unknown.tracks.size} « Sans genre »",
                        { c.genreAutoFix.run(unknown.tracks) }, icon = PixelIcons.Search,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        },
    ) { g, t, cell ->
        MorphTile(
            t, cell,
            Modifier.combinedClickable(
                onClick = { nav.collection(CollectionKind.GENRE, g.name) },
                onLongClick = { editing = g.name },
            ),
            listCover = 44.dp,
            cover = { m -> TrackMosaic(g.tracks, m.fillMaxSize(), empty = PixelIcons.Tag) },
        ) {
            OneLine(g.name, PixelType.body, p.text)
            OneLine("${g.tracks.size} titres", PixelType.bodySmall, p.textDim)
        }
    }
    editing?.let { name ->
        library.genres.firstOrNull { it.name == name }?.let { g ->
            StyleEditDialog(g.name, g.tracks, library.genres.map { it.name }) { editing = null }
        }
    }
}

/** « Discos » : chaque artiste avec la rangée de ses albums (du plus ancien au plus récent). */
@Composable
private fun DiscosTab(library: Library, nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val heard by c.newTracks.heard.collectAsStateWithLifecycle()
    val groups = remember(library) {
        library.albums.groupBy { it.artist }
            .map { (artist, albums) -> artist to albums.sortedWith(compareBy({ it.year.takeIf { y -> y > 0 } ?: 9999 }, { it.title.lowercase() })) }
            .sortedBy { it.first.lowercase() }
    }
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // pincement : petites pochettes (beaucoup d'artistes à l'écran) ⇄ grandes pochettes
    val pm = rememberPinchMorph(settings.discosLarge) { big -> scope.launch { c.settings.setDiscosLarge(big) } }
    val cover = androidx.compose.ui.unit.lerp(76.dp, 150.dp, pm.t.value)
    LazyColumn(Modifier.fillMaxSize().then(pm.modifier), contentPadding = PaddingValues(bottom = 16.dp)) {
        items(groups, key = { it.first }) { (artist, albums) ->
            Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                Row(
                    Modifier.fillMaxWidth().clickable { nav.collection(CollectionKind.ARTIST, artist) }
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        OneLine(artist, PixelType.title, p.text)
                        OneLine("${albums.size} album(s) · ${albums.sumOf { it.tracks.size }} titres", PixelType.small, p.textDim)
                    }
                    PixelIcon(PixelIcons.Next, size = 12.dp, tint = p.textDim)
                }
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(albums, key = { it.id }) { album ->
                        Column(Modifier.width(cover).clickable { nav.collection(CollectionKind.ALBUM, album.id.toString()) }) {
                            Box {
                                AlbumArt(album.tracks.first(), Modifier.size(cover), pixels = 24)
                                if (album.tracks.any { c.newTracks.isNew(it, heard) })
                                    com.orphee.player.ui.components.NewBadge(Modifier.align(Alignment.TopStart).padding(4.dp))
                            }
                            Spacer(Modifier.height(4.dp))
                            OneLine(album.title, PixelType.bodySmall, p.text)
                            OneLine(if (album.year > 0) "${album.year}" else "${album.tracks.size} titres", PixelType.small, p.textDim)
                        }
                    }
                }
            }
        }
    }
}

/** Mosaïque 2×2 des pochettes des albums de l'artiste (une seule pochette s'il n'a qu'un album). */
@Composable
private fun ArtistMosaic(a: com.orphee.player.data.Artist, modifier: Modifier = Modifier) = TrackMosaic(a.tracks, modifier)

/** Mosaïque 2×2 des pochettes d'albums distincts d'une liste de titres (icône si vide). */
@Composable
private fun TrackMosaic(
    tracks: List<com.orphee.player.data.Track>, modifier: Modifier = Modifier,
    empty: PixelGlyph = PixelIcons.Playlist,
) {
    val p = LocalPalette.current
    val covers = remember(tracks) { tracks.distinctBy { it.albumKey }.take(4) }
    Box(modifier.aspectRatio(1f)) {
        when {
            covers.isEmpty() -> Box(Modifier.fillMaxSize().background(p.surface), contentAlignment = Alignment.Center) {
                PixelIcon(empty, size = 22.dp, tint = p.accent)
            }
            covers.size < 4 -> AlbumArt(covers.first(), Modifier.fillMaxSize(), pixels = 32)
            else -> Column(Modifier.fillMaxSize()) {
                listOf(covers.take(2), covers.drop(2)).forEach { row ->
                    Row(Modifier.weight(1f)) {
                        row.forEach { t -> AlbumArt(t, Modifier.weight(1f).fillMaxHeight(), pixels = 16) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtistsTab(library: Library, nav: Nav) {
    val p = LocalPalette.current
    val c = LocalContainer.current
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var sel by remember { mutableStateOf(setOf<String>()) }
    val heard by c.newTracks.heard.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        if (sel.isNotEmpty()) SelectionBar(
            count = sel.size, label = "artiste(s)",
            tracks = { library.artists.filter { it.name in sel }.flatMap { it.tracks } },
            onClear = { sel = emptySet() },
            onSelectAll = { sel = library.artists.map { it.name }.toSet() },
        )
        PinchMorphGrid(
            library.artists, key = { it.name }, gridMode = settings.artistsAsGrid,
            onModeChange = { grid -> scope.launch { c.settings.setArtistsAsGrid(grid) } },
        ) { a, t, cell ->
            val selected = a.name in sel
            val toggle = { sel = if (selected) sel - a.name else sel + a.name }
            val isNew = a.tracks.any { c.newTracks.isNew(it, heard) }
            MorphTile(
                t, cell,
                Modifier.background(if (selected) p.accent.copy(alpha = 0.22f) else androidx.compose.ui.graphics.Color.Transparent)
                    .combinedClickable(
                        onClick = { if (sel.isNotEmpty()) toggle() else nav.collection(CollectionKind.ARTIST, a.name) },
                        onLongClick = toggle,
                    ),
                cover = { m ->
                    Box(m) {
                        ArtistMosaic(a, Modifier.fillMaxSize())
                        if (isNew) com.orphee.player.ui.components.NewBadge(Modifier.align(Alignment.TopStart).padding(4.dp))
                        if (sel.isNotEmpty()) SelectBox(selected, Modifier.align(Alignment.TopEnd).padding(4.dp))
                    }
                },
            ) {
                OneLine(a.name, PixelType.body, if (selected) p.accent else p.text)
                OneLine("${a.albumCount} album(s) · ${a.tracks.size} titres", PixelType.bodySmall, p.textDim)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistsTab(nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val playlists by c.playlists.playlists.collectAsStateWithLifecycle()
    val library by c.music.library.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    // sélection ordonnée (l'ordre de sélection = ordre de fusion)
    var sel by remember { mutableStateOf(listOf<String>()) }
    var merging by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        if (sel.isNotEmpty()) {
            androidx.activity.compose.BackHandler { sel = emptyList() }
            Column(Modifier.fillMaxWidth().background(p.surface).pixelBox(p.accent).padding(horizontal = 8.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PixelIconButton(PixelIcons.Close, { sel = emptyList() }, size = 14.dp)
                    val total = playlists.filter { it.id in sel }.flatMap { it.trackIds }.distinct().size
                    Text("${sel.size} playlist(s) · $total titres", style = PixelType.label, color = p.text, modifier = Modifier.weight(1f))
                    PixelTextButton("Tout", { sel = playlists.map { it.id } })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixelTextButton("Fusionner", { if (sel.size >= 2) merging = true }, icon = PixelIcons.Plus)
                    PixelTextButton("Supprimer", { deleting = true }, icon = PixelIcons.Trash)
                    PixelIconButton(PixelIcons.Play, {
                        val ids = sel.flatMap { id -> playlists.firstOrNull { it.id == id }?.trackIds.orEmpty() }.distinct()
                        c.player.play(ids.mapNotNull { library.byId[it] }); sel = emptyList()
                    }, size = 18.dp)
                }
                if (sel.size < 2) Text("Sélectionne au moins 2 playlists pour les fusionner.", style = PixelType.small, color = p.textDim)
            }
        }
        val settings by c.settings.settings.collectAsStateWithLifecycle()
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        PinchMorphGrid(
            playlists, key = { it.id }, gridMode = settings.playlistsAsGrid,
            onModeChange = { grid -> scope.launch { c.settings.setPlaylistsAsGrid(grid) } },
            header = if (sel.isEmpty()) ({
                Row(Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
                    PixelTextButton("Nouvelle playlist", { creating = true }, icon = PixelIcons.Plus)
                }
            }) else null,
        ) { pl, t, cell ->
            val index = sel.indexOf(pl.id)
            val selected = index >= 0
            val toggle = { sel = if (selected) sel - pl.id else sel + pl.id }
            val tracks = remember(pl.trackIds, library) { pl.trackIds.mapNotNull { library.byId[it] } }
            MorphTile(
                t, cell,
                Modifier.background(if (selected) p.accent.copy(alpha = 0.22f) else androidx.compose.ui.graphics.Color.Transparent)
                    .combinedClickable(
                        onClick = { if (sel.isNotEmpty()) toggle() else nav.collection(CollectionKind.PLAYLIST, pl.id) },
                        onLongClick = toggle,
                    ),
                listCover = 44.dp,
                cover = { m ->
                    Box(m) {
                        TrackMosaic(tracks, Modifier.fillMaxSize(),
                            empty = if (pl.id == PlaylistRepository.FAVORITES_ID) PixelIcons.Heart else PixelIcons.Playlist)
                        if (pl.id == PlaylistRepository.FAVORITES_ID && tracks.isNotEmpty())
                            PixelIcon(PixelIcons.Heart, size = 14.dp, tint = p.accent,
                                modifier = Modifier.align(Alignment.BottomEnd).background(p.background).padding(3.dp))
                        if (sel.isNotEmpty()) {
                            // numéro d'ordre de fusion
                            Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                                if (selected) Text("${index + 1}", style = PixelType.label, color = p.background,
                                    modifier = Modifier.background(p.accent).padding(horizontal = 5.dp, vertical = 1.dp))
                                else SelectBox(false)
                            }
                        }
                    }
                },
            ) {
                OneLine(pl.name, PixelType.body, if (selected) p.accent else p.text)
                OneLine("${pl.trackIds.size} titres" + if (pl.source != null) " · YouTube" else "", PixelType.bodySmall, p.textDim)
            }
        }
    }
    if (deleting) {
        val chosen = sel.mapNotNull { id -> playlists.firstOrNull { it.id == id } }
        val removable = chosen.filter { it.id != PlaylistRepository.FAVORITES_ID }
        AlertDialog(
            onDismissRequest = { deleting = false },
            containerColor = p.surface,
            title = { Text("SUPPRIMER ${removable.size} PLAYLIST(S) ?", style = PixelType.title, color = p.accent) },
            text = {
                Column {
                    Text(removable.take(8).joinToString("\n") { "• ${it.name} (${it.trackIds.size} titres)" } +
                        if (removable.size > 8) "\n… et ${removable.size - 8} autre(s)" else "",
                        style = PixelType.bodySmall, color = p.text)
                    Spacer(Modifier.height(8.dp))
                    Text("Seules les playlists sont supprimées : les musiques restent dans ta bibliothèque." +
                        if (removable.size < chosen.size) " Les Favoris ne sont jamais supprimés." else "",
                        style = PixelType.body, color = p.textDim)
                }
            },
            confirmButton = {
                PixelTextButton("Supprimer", {
                    removable.forEach { c.playlists.delete(it.id) }
                    deleting = false
                    sel = emptyList()
                }, icon = PixelIcons.Trash, selected = true)
            },
            dismissButton = { PixelTextButton("Annuler", { deleting = false }) },
        )
    }
    if (merging) {
        val chosen = sel.mapNotNull { id -> playlists.firstOrNull { it.id == id } }
        var mergeName by remember { mutableStateOf(chosen.joinToString(" + ") { it.name }.take(60)) }
        var deleteOriginals by remember { mutableStateOf(false) }
        val total = chosen.flatMap { it.trackIds }.distinct().size
        AlertDialog(
            onDismissRequest = { merging = false },
            containerColor = p.surface,
            title = { Text("FUSIONNER ${chosen.size} PLAYLISTS", style = PixelType.title, color = p.text) },
            text = {
                Column {
                    Text(chosen.joinToString("\n") { "• ${it.name} (${it.trackIds.size})" }, style = PixelType.bodySmall, color = p.textDim)
                    Spacer(Modifier.height(8.dp))
                    Text("$total titres (doublons retirés), dans l'ordre de sélection.", style = PixelType.bodySmall, color = p.textDim)
                    Spacer(Modifier.height(8.dp))
                    PixelTextField(mergeName, { mergeName = it }, "Nom de la nouvelle playlist")
                    ToggleRow("Supprimer les playlists d'origine", "Les Favoris ne sont jamais supprimés", deleteOriginals) { deleteOriginals = it }
                }
            },
            confirmButton = {
                PixelTextButton("Fusionner", {
                    val id = c.playlists.merge(chosen.map { it.id }, mergeName.trim().ifBlank { "Fusion" }, deleteOriginals)
                    merging = false
                    sel = emptyList()
                    nav.collection(CollectionKind.PLAYLIST, id)
                }, icon = PixelIcons.Check)
            },
            dismissButton = { PixelTextButton("Annuler", { merging = false }) },
        )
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

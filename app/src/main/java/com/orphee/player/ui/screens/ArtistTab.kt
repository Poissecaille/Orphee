package com.orphee.player.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.download.DzAlbumDetail
import com.orphee.player.download.DzArtist
import com.orphee.player.download.DzRelease
import com.orphee.player.download.ReleaseType
import com.orphee.player.download.Suggestion
import com.orphee.player.download.YtCandidate
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.components.Mascot
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelIcon
import com.orphee.player.ui.components.PixelIconButton
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.components.pixelBox
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.delay

/** Onglet « Artiste » : autocomplétion → discographie → fiche d'album avec playlists YouTube proposées. */
@Composable
fun ArtistTab(onQueued: () -> Unit) {
    var artist by remember { mutableStateOf<DzArtist?>(null) }
    var release by remember { mutableStateOf<DzRelease?>(null) }
    // titre recherché dans la discographie (surligné ensuite dans la fiche d'album)
    var trackQuery by rememberSaveable { mutableStateOf("") }
    BackHandler(enabled = artist != null) { if (release != null) release = null else { artist = null; trackQuery = "" } }
    when {
        artist == null -> ArtistSearch { artist = it }
        release == null -> Discography(artist!!, trackQuery, { trackQuery = it }, onBack = { artist = null; trackQuery = "" }) { release = it }
        else -> AlbumSheet(artist!!, release!!, trackQuery, onBack = { release = null }, onQueued = onQueued)
    }
}

// ---------------- 1. Recherche avec autocomplétion ----------------

@Composable
private fun ArtistSearch(onPick: (DzArtist) -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val library by c.music.library.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var remote by remember { mutableStateOf<List<DzArtist>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var offline by remember { mutableStateOf(false) }

    val q = c.artistBrowser.norm(query)
    val local = remember(q, library) {
        if (q.isEmpty()) library.artists.sortedByDescending { it.tracks.size }.take(12)
        else library.artists.filter { c.artistBrowser.norm(it.name).contains(q) }.take(8)
    }
    // pause de 400 ms après la frappe, puis une seule requête (annulée si on retape) ; résultats mis en cache
    LaunchedEffect(q) {
        offline = false
        if (q.length < 2) { remote = emptyList(); return@LaunchedEffect }
        c.artistBrowser.cachedSearch(query)?.let { remote = it; return@LaunchedEffect }
        delay(400)
        loading = true
        runCatching { c.artistBrowser.searchArtists(query) }
            .onSuccess { remote = it }
            .onFailure { offline = true; remote = emptyList() }
        loading = false
    }

    Column(Modifier.fillMaxSize()) {
        TextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            textStyle = PixelType.body.copy(color = p.text),
            placeholder = { Text("Nom d'un artiste…", style = PixelType.body, color = p.textDim) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { remote.firstOrNull()?.let(onPick) }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).pixelBox(p.textDim, p.surface).padding(2.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = p.surface, unfocusedContainerColor = p.surface,
                focusedIndicatorColor = p.surface, unfocusedIndicatorColor = p.surface, cursorColor = p.accent,
            ),
        )
        LazyColumn(Modifier.fillMaxSize()) {
            if (local.isNotEmpty()) {
                item { Text(if (q.isEmpty()) "TES ARTISTES" else "DANS TA BIBLIOTHÈQUE ✓", style = PixelType.small, color = p.accent,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
                items(local, key = { "l" + it.name }) { a ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            // un artiste local : on retrouve sa fiche Deezer (1 requête, en cache ensuite)
                            query = a.name
                        }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PixelIcon(PixelIcons.Person, size = 18.dp, tint = p.accent)
                        Spacer(Modifier.width(12.dp))
                        Text(highlight(a.name, query, p.accent), style = PixelType.body, color = p.text, modifier = Modifier.weight(1f), maxLines = 1)
                        Text("${a.tracks.size} titres", style = PixelType.small, color = p.textDim)
                    }
                }
            }
            if (q.length >= 2) {
                item {
                    Text(when {
                        loading -> "RECHERCHE DEEZER…"
                        offline -> "HORS LIGNE : seuls tes artistes s'affichent"
                        else -> "DEEZER"
                    }, style = PixelType.small, color = p.accent, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
                items(remote, key = { "d" + it.id }) { a ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(a) }.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RemoteCover(a.picture, a.name, Modifier.size(48.dp), pixels = 20)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(highlight(a.name, query, p.accent), style = PixelType.body, color = p.text, maxLines = 1)
                            Text("${fans(a.fans)} fans · ${a.albums} sorties", style = PixelType.small, color = p.textDim)
                        }
                        if (library.artists.any { c.artistBrowser.norm(it.name) == c.artistBrowser.norm(a.name) })
                            Text("✓", style = PixelType.label, color = p.accent)
                    }
                }
                if (!loading && !offline && remote.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Mascot(72.dp)
                        Text("Aucun artiste trouvé.", style = PixelType.body, color = p.textDim)
                    }
                }
            }
        }
    }
}

private fun fans(n: Int) = when { n >= 1_000_000 -> "%.1f M".format(n / 1e6); n >= 1000 -> "${n / 1000} k"; else -> "$n" }

/** Surligne en rouge la partie du nom qui correspond à la saisie. */
private fun highlight(name: String, query: String, color: androidx.compose.ui.graphics.Color) = buildAnnotatedString {
    val i = name.indexOf(query.trim(), ignoreCase = true)
    if (query.isBlank() || i < 0) append(name) else {
        append(name.substring(0, i))
        withStyle(SpanStyle(color = color)) { append(name.substring(i, i + query.trim().length)) }
        append(name.substring(i + query.trim().length))
    }
}

// ---------------- 2. Discographie ----------------

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Discography(artist: DzArtist, trackQuery: String, onTrackQuery: (String) -> Unit, onBack: () -> Unit, onOpen: (DzRelease) -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    var releases by remember(artist.id) { mutableStateOf<List<DzRelease>?>(null) }
    var hits by remember(artist.id) { mutableStateOf<List<com.orphee.player.download.DzTrackHit>?>(null) }
    var searchingTrack by remember { mutableStateOf(false) }
    var peek by remember { mutableStateOf<DzRelease?>(null) }
    // recherche d'un titre : 500 ms après la frappe, une seule requête Deezer (en cache ensuite)
    LaunchedEffect(trackQuery, artist.id) {
        if (c.artistBrowser.norm(trackQuery).length < 2) { hits = null; return@LaunchedEffect }
        delay(500)
        searchingTrack = true
        hits = runCatching { c.artistBrowser.findTrack(artist.name, trackQuery) }.getOrDefault(emptyList())
        searchingTrack = false
    }
    /** Titre correspondant sur cette sortie (par id Deezer, ou par nom d'album pour les rééditions). */
    fun hitFor(r: DzRelease): String? = hits?.firstOrNull { it.albumId == r.id || c.artistBrowser.norm(it.albumTitle) == c.artistBrowser.norm(r.title) }?.track
    var error by remember { mutableStateOf<String?>(null) }
    var types by rememberSaveable { mutableStateOf(setOf(ReleaseType.ALBUM.name, ReleaseType.EP.name)) }
    val badges = remember(artist.id) { mutableStateMapOf<Long, YtCandidate?>() }
    LaunchedEffect(artist.id) { runCatching { c.artistBrowser.releases(artist.id) }.onSuccess { releases = it }.onFailure { error = it.message } }
    val allShown = releases.orEmpty().filter { it.type.name in types }.distinctBy { it.id }
    val shown = if (hits == null) allShown else allShown.filter { hitFor(it) != null }

    // badges YouTube : un album à la fois, seulement pour ceux affichés et non possédés
    LaunchedEffect(shown.map { it.id }) {
        if (!c.downloader.ensureReady()) return@LaunchedEffect
        for (r in shown.take(24)) {
            if (badges.containsKey(r.id) || c.discovery.isOwnedAlbum(artist.name, r.title)) continue
            badges[r.id] = c.artistBrowser.quickMatch(artist.name, r.title)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIconButton(PixelIcons.Back, onBack, size = 16.dp)
            RemoteCover(artist.picture, artist.name, Modifier.size(40.dp), pixels = 20)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                OneLine(artist.name, PixelType.title, p.text)
                Text("${fans(artist.fans)} fans", style = PixelType.small, color = p.textDim)
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReleaseType.entries.forEach { t ->
                PixelTextButton(t.label, { types = if (t.name in types) types - t.name else types + t.name }, selected = t.name in types)
            }
        }
        // « dans quel album est ce titre ? »
        TextField(
            value = trackQuery, onValueChange = onTrackQuery, singleLine = true,
            textStyle = PixelType.body.copy(color = p.text),
            placeholder = { Text("Un titre que tu aimes ? (trouve son album)", style = PixelType.bodySmall, color = p.textDim) },
            trailingIcon = { if (trackQuery.isNotEmpty()) PixelIconButton(PixelIcons.Close, { onTrackQuery("") }, size = 12.dp, tint = p.textDim) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp).pixelBox(p.textDim, p.surface).padding(2.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = p.surface, unfocusedContainerColor = p.surface,
                focusedIndicatorColor = p.surface, unfocusedIndicatorColor = p.surface, cursorColor = p.accent,
            ),
        )
        val h = hits
        Text(
            when {
                searchingTrack -> "Recherche du titre…"
                h == null -> "Appui long sur une pochette : voir la liste des titres."
                shown.isNotEmpty() -> "${shown.size} sortie(s) contiennent « $trackQuery »."
                allShown.isNotEmpty() && h.isNotEmpty() -> "Ce titre n'est que sur des sorties non cochées (${h.mapNotNull { hit -> releases.orEmpty().firstOrNull { it.id == hit.albumId }?.type?.label }.distinct().joinToString().ifBlank { "single, compilation…" }})."
                else -> "Aucune sortie ne contient « $trackQuery »."
            },
            style = PixelType.small, color = if (h != null) p.accent else p.textDim,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        when {
            error != null -> Text("Erreur Deezer : $error", style = PixelType.body, color = p.accent, modifier = Modifier.padding(16.dp))
            releases == null -> Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Mascot(72.dp); Text("Chargement de la discographie…", style = PixelType.body, color = p.textDim)
            }
            else -> LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items(shown, key = { it.id }) { r ->
                    val owned = c.discovery.isOwnedAlbum(artist.name, r.title)
                    Column(Modifier.combinedClickable(onClick = { onOpen(r) }, onLongClick = { peek = r })) {
                        Box {
                            RemoteCover(r.cover, r.title, Modifier.fillMaxWidth().pixelBox(p.textDim, p.surface, 2.dp).padding(3.dp), pixels = 32)
                            val (label, color) = when {
                                owned -> "✓ POSSÉDÉ" to p.primary
                                c.downloader.isAlbumQueued(artist.name, r.title) -> "⬇ EN FILE" to p.primary
                                !badges.containsKey(r.id) -> "…" to p.textDim
                                badges[r.id] != null -> "▶ YOUTUBE" to p.accent
                                else -> "? INTROUVABLE" to p.textDim
                            }
                            Text(label, style = PixelType.small, color = p.onAccent,
                                modifier = Modifier.align(Alignment.TopStart).padding(6.dp).background(color).padding(horizontal = 4.dp, vertical = 2.dp))
                        }
                        Spacer(Modifier.height(4.dp))
                        OneLine(r.title, PixelType.body, p.text)
                        OneLine(listOfNotNull(r.year, r.type.label.removeSuffix("s")).joinToString(" · "), PixelType.small, p.textDim)
                        hitFor(r)?.let { OneLine("♪ $it", PixelType.small, p.accent) }
                    }
                }
            }
        }
    }
    peek?.let { r -> TracklistDialog(artist, r, trackQuery, onOpen = { peek = null; onOpen(r) }, onDismiss = { peek = null }) }
}

/** Aperçu rapide des titres d'une sortie (appui long sur sa pochette). */
@Composable
private fun TracklistDialog(artist: DzArtist, release: DzRelease, query: String, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    var tracks by remember(release.id) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(release.id) { tracks = runCatching { c.artistBrowser.detail(release, artist.name).tracks }.getOrDefault(emptyList()) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text(release.title, style = PixelType.title, color = p.text, maxLines = 2) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(listOfNotNull(release.year, release.type.label.removeSuffix("s"), tracks?.let { "${it.size} titres" }).joinToString(" · "),
                    style = PixelType.small, color = p.textDim)
                Spacer(Modifier.height(6.dp))
                TrackListText(tracks, query)
            }
        },
        confirmButton = { PixelTextButton("Ouvrir", onOpen, icon = PixelIcons.Next, selected = true) },
        dismissButton = { PixelTextButton("Fermer", onDismiss) },
    )
}

/** Liste numérotée des titres ; ceux qui contiennent [query] sont mis en avant. */
@Composable
private fun TrackListText(tracks: List<String>?, query: String) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    if (tracks == null) { Text("Chargement des titres…", style = PixelType.bodySmall, color = p.textDim); return }
    if (tracks.isEmpty()) { Text("Liste des titres indisponible.", style = PixelType.bodySmall, color = p.textDim); return }
    val nq = c.artistBrowser.norm(query)
    tracks.forEachIndexed { i, t ->
        val match = nq.length >= 2 && c.artistBrowser.norm(t).contains(nq)
        Text((if (match) "♪ " else "") + "${i + 1}. $t", style = if (match) PixelType.body else PixelType.bodySmall,
            color = if (match) p.accent else p.text, modifier = Modifier.padding(vertical = 2.dp))
    }
}

// ---------------- 3. Fiche d'album ----------------

@Composable
private fun AlbumSheet(artist: DzArtist, release: DzRelease, trackQuery: String, onBack: () -> Unit, onQueued: () -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var detail by remember(release.id) { mutableStateOf<DzAlbumDetail?>(null) }
    var candidates by remember(release.id) { mutableStateOf<List<YtCandidate>?>(null) }
    var manual by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(release.id) {
        val d = runCatching { c.artistBrowser.detail(release, artist.name) }.getOrNull() ?: return@LaunchedEffect
        detail = d
        if (c.downloader.ensureReady()) candidates = runCatching { c.artistBrowser.candidates(d) }.getOrDefault(emptyList())
    }
    val owned = c.discovery.isOwnedAlbum(artist.name, release.title)

    var queued by remember(release.id) { mutableStateOf(c.downloader.isAlbumQueued(artist.name, release.title)) }
    fun download(url: String) {
        if (queued) { message = "Album déjà lancé : il est dans la file."; return }
        val d = detail
        queued = true
        message = if (c.downloader.downloadAlbum(url, artist.name, release.title, release.year, d?.tracks.orEmpty()))
            "Ajouté aux téléchargements." else "Album déjà lancé : il est dans la file."
        onQueued()
    }
    fun wish(url: String, ytTitle: String) {
        c.discovery.addWish(Suggestion(c.discovery.keyFor(artist.name, release.title), artist.name, release.title, release.year,
            release.cover, "Choisi depuis l'onglet Artiste", url, ytTitle))
        message = "Ajouté à « À télécharger » (Découvrir)."
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                PixelIconButton(PixelIcons.Back, onBack, size = 16.dp)
                Text(artist.name, style = PixelType.label, color = p.textDim)
            }
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                RemoteCover(release.cover, release.title, Modifier.width(120.dp).pixelBox(p.textDim, p.surface, 2.dp).padding(3.dp), pixels = 40)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(release.title, style = PixelType.title, color = p.text, maxLines = 3)
                    Text(listOfNotNull(release.year, release.type.label.removeSuffix("s"), detail?.let { "${it.tracks.size} titres" }).joinToString(" · "),
                        style = PixelType.body, color = p.textDim)
                    if (owned) Text("✓ Déjà dans ta bibliothèque", style = PixelType.bodySmall, color = p.accent)
                }
            }
            message?.let { Text(it, style = PixelType.bodySmall, color = p.accent, modifier = Modifier.padding(horizontal = 16.dp)) }
            // titres de l'album en premier, pour vérifier que le morceau voulu y est
            var showTracks by remember(release.id) { mutableStateOf(true) }
            Row(Modifier.fillMaxWidth().clickable { showTracks = !showTracks }.padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("TITRES DE L'ALBUM" + (detail?.let { " (${it.tracks.size})" } ?: ""), style = PixelType.small, color = p.accent, modifier = Modifier.weight(1f))
                PixelIcon(if (showTracks) PixelIcons.Up else PixelIcons.DownArrow, size = 10.dp, tint = p.accent)
            }
            if (showTracks) Column(Modifier.padding(horizontal = 16.dp)) { TrackListText(detail?.tracks, trackQuery) }
            Text("PLAYLISTS YOUTUBE PROPOSÉES", style = PixelType.small, color = p.accent, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        val list = candidates
        when {
            list == null -> item { Text("Recherche sur YouTube… (vérification des titres de chaque playlist)", style = PixelType.bodySmall,
                color = p.textDim, modifier = Modifier.padding(horizontal = 16.dp)) }
            list.isEmpty() -> item { Text("Aucune playlist trouvée. Colle un lien ci-dessous.", style = PixelType.body, color = p.textDim,
                modifier = Modifier.padding(horizontal = 16.dp)) }
            else -> items(list, key = { it.url }) { cand ->
                val total = detail?.tracks?.size ?: 0
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                    .pixelBox(if (cand == list.first()) p.accent else p.surfaceHigh, p.surface).padding(10.dp)) {
                    OneLine((if (cand.official) "★ " else "") + cand.title, PixelType.body, p.text)
                    Text("${cand.channel.ifBlank { "YouTube" }} · ${cand.count} vidéos" +
                        if (total > 0) " · ${cand.matched}/$total titres reconnus" else "",
                        style = PixelType.small, color = if (total > 0 && cand.matched >= total * 0.8) p.accent else p.textDim)
                    Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PixelTextButton(if (queued) "En file ✓" else "Télécharger", { download(cand.url) },
                            selected = cand == list.first() && !queued, icon = if (queued) PixelIcons.Check else PixelIcons.Download)
                        PixelTextButton("Plus tard", { wish(cand.url, cand.title) }, icon = PixelIcons.Plus)
                        PixelIconButton(PixelIcons.Play, { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(cand.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }, size = 14.dp)
                        PixelIconButton(PixelIcons.Share, { copy(ctx, cand.url); message = "Lien copié." }, size = 14.dp)
                    }
                }
            }
        }
        item {
            Text("AUTRE LIEN", style = PixelType.small, color = p.accent, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                PixelTextField(manual, { manual = it }, "URL de playlist YouTube", Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                PixelTextButton("OK", { if (manual.startsWith("http")) download(manual.trim()) })
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

private fun copy(ctx: Context, text: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("YouTube", text))
}

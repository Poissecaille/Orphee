package com.orphee.player.ui.screens

import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.data.PlaylistRepository
import com.orphee.player.data.Track
import com.orphee.player.data.formatDuration
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.Nav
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

@Composable
fun ScreenHeader(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) PixelIconButton(PixelIcons.Back, onBack, size = 20.dp)
        else Spacer(Modifier.width(12.dp))
        OneLine(title.uppercase(), PixelType.title, p.text, Modifier.weight(1f))
        actions()
    }
}

/** Ligne d'en-tête avec un bouton « tout lire » et « aléatoire ». */
@Composable
fun PlayAllRow(tracks: List<Track>, subtitle: String? = null, showAddToPlaylist: Boolean = true) {
    val c = LocalContainer.current
    val player = c.player
    val p = LocalPalette.current
    val state by player.state.collectAsStateWithLifecycle()
    var addDialog by remember { mutableStateOf(false) }
    if (addDialog) AddToPlaylistDialog(tracks) { addDialog = false }
    // la lecture en cours vient-elle de cette liste ? (mêmes titres dans la file)
    val fromHere = remember(state.queueIds, tracks) {
        tracks.isNotEmpty() && state.queueIds.size == tracks.size && state.queueIds.toSet() == tracks.map { it.id }.toSet()
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (subtitle != null) Text(subtitle, style = PixelType.bodySmall, color = p.textDim, modifier = Modifier.padding(bottom = 6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PixelTextButton("Lire", { player.play(tracks) }, selected = fromHere && !state.shuffle, icon = PixelIcons.Play)
            PixelTextButton("Lecture aléatoire", { player.play(tracks, shuffle = true) }, selected = fromHere && state.shuffle,
                icon = PixelIcons.Shuffle)
            if (showAddToPlaylist) PixelIconButton(PixelIcons.Playlist, { addDialog = true }, size = 18.dp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    nav: Nav?,
    showArt: Boolean = true,
    leading: String? = null,
    playlistId: String? = null,
    /** Mode sélection : null = désactivé (appui long = menu). */
    selected: Boolean? = null,
    onLongClick: (() -> Unit)? = null,
    /** 1 = ligne normale, 0 = compacte (une ligne, sans pochette) ; intermédiaire pendant le pincement. */
    density: Float = 1f,
) {
    val container = LocalContainer.current
    val p = LocalPalette.current
    val state by container.player.state.collectAsStateWithLifecycle()
    val current = state.currentId == track.id
    val heard by container.newTracks.heard.collectAsStateWithLifecycle()
    val isNew = container.newTracks.isNew(track, heard)
    var menu by remember { mutableStateOf(false) }
    var addDialog by remember { mutableStateOf(false) }
    var genreDialog by remember { mutableStateOf(false) }
    var metaDialog by remember { mutableStateOf(false) }

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = androidx.compose.ui.unit.lerp(34.dp, 60.dp, density))
            .background(
                when {
                    selected == true -> p.accent.copy(alpha = 0.22f)
                    current -> p.surfaceHigh.copy(alpha = 0.5f)
                    else -> p.background
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick ?: { menu = true })
            .padding(start = 16.dp, end = 0.dp, top = androidx.compose.ui.unit.lerp(1.dp, 6.dp, density),
                bottom = androidx.compose.ui.unit.lerp(1.dp, 6.dp, density)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected != null) {
            SelectBox(selected)
            Spacer(Modifier.width(12.dp))
        }
        if (leading != null) {
            Text(leading, style = PixelType.label, color = p.textDim, modifier = Modifier.width(32.dp))
        } else if (showArt && density > 0.01f) {
            AlbumArt(track, Modifier.size(44.dp * density).graphicsLayer { alpha = density }, pixels = 16, border = false)
            Spacer(Modifier.width(12.dp * density))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isNew) { com.orphee.player.ui.components.NewBadge(); Spacer(Modifier.width(6.dp)) }
                OneLine(track.title, PixelType.body, if (current) p.accent else p.text, Modifier.weight(1f, fill = false))
                if (density < 0.5f) {
                    Spacer(Modifier.width(8.dp))
                    OneLine(track.artist, PixelType.bodySmall, p.textDim, Modifier.weight(1f, fill = false))
                }
            }
            if (density >= 0.5f) OneLine("${track.artist} · ${formatDuration(track.durationMs)}", PixelType.bodySmall, p.textDim,
                Modifier.graphicsLayer { alpha = ((density - 0.5f) * 2f).coerceIn(0f, 1f) })
        }
        if (current && state.isPlaying) PixelIcon(PixelIcons.Equalizer, size = 14.dp, tint = p.accent)
        if (selected == null) Box {
            PixelIconButton(PixelIcons.More, { menu = true }, size = 16.dp, tint = p.textDim)
            TrackMenu(
                expanded = menu,
                onDismiss = { menu = false },
                track = track,
                nav = nav,
                playlistId = playlistId,
                onAddToPlaylist = { addDialog = true },
                onChangeGenre = { genreDialog = true },
                onChangeMeta = { metaDialog = true },
            )
        }
    }
    if (addDialog) AddToPlaylistDialog(listOf(track)) { addDialog = false }
    if (genreDialog) GenreDialog(listOf(track)) { genreDialog = false }
    if (metaDialog) MetaEditDialog(listOf(track)) { metaDialog = false }
}

@Composable
fun TrackMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    track: Track,
    nav: Nav?,
    playlistId: String?,
    onAddToPlaylist: () -> Unit,
    onChangeGenre: () -> Unit = {},
    onChangeMeta: () -> Unit = {},
) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    DropdownMenu(expanded, onDismiss, Modifier.background(p.surface).pixelBox(p.textDim)) {
        MenuItem("Lire ensuite", PixelIcons.Next, onDismiss) { c.player.playNext(listOf(track)) }
        MenuItem("Ajouter à la file", PixelIcons.Queue, onDismiss) { c.player.enqueue(listOf(track)) }
        MenuItem("Ajouter à une playlist", PixelIcons.Playlist, onDismiss, onAddToPlaylist)
        MenuItem("Changer le style (${track.genre})", PixelIcons.Tag, onDismiss, onChangeGenre)
        MenuItem("Artiste / album…", PixelIcons.Person, onDismiss, onChangeMeta)
        val fav = c.playlists.isFavorite(track.id)
        MenuItem(if (fav) "Retirer des favoris" else "Ajouter aux favoris", if (fav) PixelIcons.HeartOutline else PixelIcons.Heart, onDismiss) {
            c.playlists.toggleFavorite(track.id)
        }
        if (nav != null) {
            MenuItem("Voir l'album", PixelIcons.Disc, onDismiss) { nav.collection(CollectionKind.ALBUM, track.albumKey.toString()) }
            MenuItem("Voir l'artiste", PixelIcons.Person, onDismiss) { nav.collection(CollectionKind.ARTIST, track.artist) }
        }
        if (playlistId != null) {
            MenuItem("Retirer de la playlist", PixelIcons.Close, onDismiss) { c.playlists.remove(playlistId, track.id) }
        }
    }
}

@Composable
fun MenuItem(label: String, glyph: PixelGlyph, onDismiss: () -> Unit, action: () -> Unit) {
    val p = LocalPalette.current
    DropdownMenuItem(
        text = { Text(label, style = PixelType.body, color = p.text) },
        leadingIcon = { PixelIcon(glyph, size = 14.dp, tint = p.accent) },
        onClick = { onDismiss(); action() },
    )
}

@Composable
fun AddToPlaylistDialog(tracks: List<Track>, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val playlists by c.playlists.playlists.collectAsStateWithLifecycle()
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("AJOUTER À…", style = PixelType.title, color = p.text) },
        text = {
            Column {
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(playlists, key = { it.id }) { pl ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                c.playlists.add(pl.id, tracks.map { it.id }); onDismiss()
                            }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PixelIcon(if (pl.id == PlaylistRepository.FAVORITES_ID) PixelIcons.Heart else PixelIcons.Playlist, size = 16.dp, tint = p.accent)
                            Spacer(Modifier.width(10.dp))
                            Text(pl.name, style = PixelType.body, color = p.text)
                        }
                    }
                }
                PixelTextField(newName, { newName = it }, "Nouvelle playlist")
            }
        },
        confirmButton = {
            PixelTextButton("Créer", {
                if (newName.isNotBlank()) {
                    val id = c.playlists.create(newName.trim())
                    c.playlists.add(id, tracks.map { it.id })
                    onDismiss()
                }
            })
        },
        dismissButton = { PixelTextButton("Annuler", onDismiss) },
    )
}

@Composable
fun PixelTextField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    TextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = PixelType.body.copy(color = p.text),
        placeholder = { Text(placeholder, style = PixelType.body, color = p.textDim) },
        modifier = modifier.fillMaxWidth().pixelBox(p.textDim, p.surface).padding(2.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = p.surface,
            unfocusedContainerColor = p.surface,
            focusedIndicatorColor = p.surface,
            unfocusedIndicatorColor = p.surface,
            cursorColor = p.accent,
        ),
    )
}

@Composable
fun EmptyState(text: String, glyph: PixelGlyph = PixelIcons.Note, @androidx.annotation.DrawableRes art: Int? = null, mascot: Boolean = false) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            mascot -> com.orphee.player.ui.components.Mascot(112.dp)
            art != null -> com.orphee.player.ui.components.PixelImage(art, Modifier.size(64.dp))
            else -> PixelIcon(glyph, size = 48.dp, tint = p.textDim)
        }
        Spacer(Modifier.size(16.dp))
        Text(text, style = PixelType.body, color = p.textDim)
    }
}


/** Case à cocher pixel. */
@Composable
fun SelectBox(checked: Boolean, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Box(
        modifier.size(22.dp).pixelBox(if (checked) p.accent else p.textDim, if (checked) p.accent else p.background),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) PixelIcon(PixelIcons.Check, size = 12.dp, tint = p.onAccent)
    }
}

/**
 * Barre d'actions de la sélection multiple : ajouter à une playlist, lire, lire ensuite, file d'attente.
 * [tracks] calcule les titres concernés (dans l'ordre).
 */
@Composable
fun SelectionBar(count: Int, label: String, tracks: () -> List<Track>, onClear: () -> Unit, onSelectAll: (() -> Unit)? = null) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    var addDialog by remember { mutableStateOf(false) }
    var genreDialog by remember { mutableStateOf(false) }
    var metaDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 2ᵉ confirmation : celle d'Android (suppression réelle des fichiers)
    val deleter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()
    ) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) { c.music.reload(); onClear() }
    }
    if (deleteDialog) {
        val list = tracks()
        val bytes = list.sumOf { it.sizeBytes }
        AlertDialog(
            onDismissRequest = { deleteDialog = false },
            containerColor = LocalPalette.current.surface,
            title = { Text("SUPPRIMER ${list.size} TITRE(S) ?", style = PixelType.title, color = LocalPalette.current.accent) },
            text = {
                Column {
                    Text(list.take(5).joinToString("\n") { "• ${it.artist} – ${it.title}" } +
                        if (list.size > 5) "\n… et ${list.size - 5} autre(s)" else "",
                        style = PixelType.bodySmall, color = LocalPalette.current.text)
                    Spacer(Modifier.height(8.dp))
                    Text("Les fichiers seront supprimés du téléphone (${com.orphee.player.ui.screens.formatBytes(bytes)}). " +
                        "Ils restent sur ton Google Drive s'ils y ont été synchronisés. Android va demander une dernière confirmation.",
                        style = PixelType.body, color = LocalPalette.current.textDim)
                }
            },
            confirmButton = {
                PixelTextButton("Supprimer", {
                    deleteDialog = false
                    runCatching {
                        val req = android.provider.MediaStore.createDeleteRequest(ctx.contentResolver, list.map { it.uri })
                        deleter.launch(androidx.activity.result.IntentSenderRequest.Builder(req.intentSender).build())
                    }
                }, icon = PixelIcons.Trash)
            },
            dismissButton = { PixelTextButton("Annuler", { deleteDialog = false }) },
        )
    }
    if (addDialog) AddToPlaylistDialog(tracks()) { addDialog = false; onClear() }
    if (genreDialog) GenreDialog(tracks()) { genreDialog = false; onClear() }
    if (metaDialog) MetaEditDialog(tracks()) { metaDialog = false; onClear() }
    androidx.activity.compose.BackHandler(onBack = onClear)
    Column(Modifier.fillMaxWidth().background(p.surface).pixelBox(p.accent).padding(horizontal = 8.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PixelIconButton(PixelIcons.Close, onClear, size = 14.dp)
            val n = tracks().size
            Text("$count $label · $n titres", style = PixelType.label, color = p.text, modifier = Modifier.weight(1f))
            if (onSelectAll != null) PixelTextButton("Tout", onSelectAll)
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PixelTextButton("Playlist", { addDialog = true }, icon = PixelIcons.Plus)
            PixelTextButton("Style", { genreDialog = true }, icon = PixelIcons.Tag)
            PixelTextButton("Artiste/Album", { metaDialog = true }, icon = PixelIcons.Person)
            PixelTextButton("Télécharger les paroles", {
                val list = tracks()
                c.lyricsPreloader.start(list)
                android.widget.Toast.makeText(ctx,
                    "Recherche des paroles de ${list.size} titre(s) en arrière-plan. Elles s'afficheront ensuite hors ligne dans le lecteur.",
                    android.widget.Toast.LENGTH_LONG).show()
                onClear()
            }, icon = PixelIcons.Lyrics)
            PixelIconButton(PixelIcons.Play, { c.player.play(tracks()); onClear() }, size = 18.dp)
            PixelIconButton(PixelIcons.Next, { c.player.playNext(tracks()); onClear() }, size = 18.dp)
            PixelIconButton(PixelIcons.Queue, { c.player.enqueue(tracks()); onClear() }, size = 18.dp)
            PixelIconButton(PixelIcons.Heart, { tracks().forEach { t -> if (!c.playlists.isFavorite(t.id)) c.playlists.toggleFavorite(t.id) }; onClear() }, size = 18.dp)
            PixelIconButton(PixelIcons.Trash, { if (tracks().isNotEmpty()) deleteDialog = true }, size = 18.dp, tint = LocalPalette.current.accent)
        }
    }
}

/**
 * Glisser horizontalement (vers la gauche ou la droite) pour revenir à l'écran précédent :
 * la page suit le doigt, se ferme au-delà d'un tiers de largeur ou sur un geste rapide.
 */
@Composable
fun Modifier.swipeBack(onBack: () -> Unit): Modifier {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val dx = remember { androidx.compose.animation.core.Animatable(0f) }
    var done by remember { mutableStateOf(false) }
    val back by androidx.compose.runtime.rememberUpdatedState(onBack)
    return this
        .pointerInput(Unit) {
            val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
            detectHorizontalDragGestures(
                onDragStart = { tracker.resetTracking() },
                onDragEnd = {
                    val v = tracker.calculateVelocity().x
                    val far = kotlin.math.abs(dx.value) > size.width / 3f
                    val fling = kotlin.math.abs(v) > 1500f && kotlin.math.abs(dx.value) > 40f && v * dx.value > 0
                    if (!done && (far || fling)) { done = true; back() }
                    else scope.launch { dx.animateTo(0f, androidx.compose.animation.core.spring()) }
                },
                onDragCancel = { scope.launch { dx.animateTo(0f) } },
            ) { change, d ->
                tracker.addPosition(change.uptimeMillis, change.position)
                change.consume()
                scope.launch { dx.snapTo(dx.value + d) }
            }
        }
        .offset { androidx.compose.ui.unit.IntOffset(dx.value.toInt(), 0) }
}

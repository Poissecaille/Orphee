package com.orphee.player.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.download.Suggestion
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.components.Mascot
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelButton
import com.orphee.player.ui.components.PixelIcon
import com.orphee.player.ui.components.PixelIconButton
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelImage
import com.orphee.player.ui.components.PixelLabArt
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.components.SectionTitle
import com.orphee.player.ui.components.pixelBox
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL

private val coverCache = LruCache<String, Bitmap>(60)

/** Pochette distante (Deezer), réduite et affichée sans lissage pour l'effet pixel. */
@Composable
internal fun RemoteCover(url: String?, seed: String, modifier: Modifier = Modifier, pixels: Int = 40) {
    var bmp by remember(url) { mutableStateOf(url?.let { coverCache.get(it) }) }
    LaunchedEffect(url) {
        if (url == null || bmp != null) return@LaunchedEffect
        bmp = withContext(Dispatchers.IO) {
            runCatching {
                val src = URL(url).openStream().use { BitmapFactory.decodeStream(it) }
                Bitmap.createScaledBitmap(src, pixels, pixels, true).also { coverCache.put(url, it) }
            }.getOrNull()
        }
    }
    Box(modifier.aspectRatio(1f)) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.None)
        else PixelImage(PixelLabArt.coverFor(seed.hashCode().toLong()), Modifier.fillMaxSize(), ContentScale.Crop)
    }
}

@Composable
fun DiscoverTab() {
    val c = LocalContainer.current
    val st by c.discovery.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { c.discovery.start() }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { c.preview.release() } }
    var showWish by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<Suggestion?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PixelTextButton("Propositions (${st.pool.size})", { showWish = false }, selected = !showWish, icon = PixelIcons.Search)
            PixelTextButton("À télécharger (${st.wishlist.size})", { showWish = true }, selected = showWish, icon = PixelIcons.Download)
        }
        if (!showWish) Proposals(st) { opened = it } else Wishlist(st.wishlist)
    }
    opened?.let { s -> AnswerDialog(s, onDismiss = { opened = null }) { yes ->
        if (c.preview.state.value.key == s.key) c.preview.stop()
        c.discovery.answer(s, yes); opened = null
    } }
}

@Composable
private fun Proposals(st: com.orphee.player.download.DiscoverState, onOpen: (Suggestion) -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val library by c.music.library.collectAsStateWithLifecycle()
    // filtre d'affichage : ce qui est entre-temps arrivé dans la bibliothèque disparaît
    val items = remember(st.pool, library) { st.pool.filterNot { c.discovery.isOwned(it) } }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        st.searching -> "Recherche en arrière-plan… (une proposition toutes les ~20 s)"
                        st.exhausted -> "Toutes tes sources ont été explorées. Nouvelle recherche dans 24 h."
                        else -> "Réserve pleine (100). La recherche reprend quand tu réponds."
                    } + "\nGlisse → pour « À télécharger », ← pour oublier." + (st.message?.let { "\n$it" } ?: ""),
                    style = PixelType.small, color = p.textDim, modifier = Modifier.weight(1f),
                )
                PixelIconButton(PixelIcons.Refresh, { c.discovery.refresh() }, size = 14.dp, tint = p.textDim)
            }
        }
        if (items.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Mascot(96.dp)
                Text(
                    if (st.searching) "Les premières propositions arrivent…" else "Aucune proposition pour l'instant.",
                    style = PixelType.body, color = p.textDim, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
        items(items, key = { it.key }) { s ->
            SwipeProposal(s, onOpen)
        }
    }
}

/** Ligne de proposition : glisser vers la droite = « À télécharger », vers la gauche = oublier (comme « Non »). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SwipeProposal(s: Suggestion, onOpen: (Suggestion) -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    // le geste ne fait que proposer : une fenêtre demande confirmation (évite les glissements accidentels)
    var pending by remember { mutableStateOf<Boolean?>(null) }
    val state = androidx.compose.material3.rememberSwipeToDismissBoxState(
        confirmValueChange = { v ->
            when (v) {
                androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd -> pending = true
                androidx.compose.material3.SwipeToDismissBoxValue.EndToStart -> pending = false
                else -> {}
            }
            false
        },
        // il faut glisser franchement (40 % de la largeur) pour éviter les gestes accidentels
        positionalThreshold = { it * 0.4f },
    )
    androidx.compose.material3.SwipeToDismissBox(
        state = state,
        backgroundContent = {
            val dir = state.dismissDirection
            val yes = dir == androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd
            if (dir != androidx.compose.material3.SwipeToDismissBoxValue.Settled) Row(
                Modifier.fillMaxSize().background(if (yes) p.accent else p.surfaceHigh).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (yes) Arrangement.Start else Arrangement.End,
            ) {
                val fg = if (yes) p.onAccent else p.text
                PixelIcon(if (yes) PixelIcons.Download else PixelIcons.Close, size = 16.dp, tint = fg)
                Spacer(Modifier.width(10.dp))
                Text(if (yes) "À TÉLÉCHARGER" else "OUBLIER", style = PixelType.title, color = fg)
            }
        },
    ) {
        Row(
            Modifier.fillMaxWidth().background(p.background).clickable { onOpen(s) }.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RemoteCover(s.coverUrl, s.key, Modifier.size(56.dp), pixels = 24)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                OneLine(s.album, PixelType.body, p.text)
                OneLine(s.artist + (s.year?.let { " · $it" } ?: ""), PixelType.bodySmall, p.textDim)
                OneLine(s.reason, PixelType.small, p.accent)
                PreviewButton(s, Modifier.padding(top = 4.dp))
            }
            PixelIcon(PixelIcons.Next, size = 12.dp, tint = p.textDim)
        }
    }
    pending?.let { yes ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = p.surface,
            title = { Text(if (yes) "À TÉLÉCHARGER ?" else "OUBLIER ?", style = PixelType.title, color = if (yes) p.text else p.accent) },
            text = {
                Text(
                    "« ${s.album} » de ${s.artist}\n\n" +
                        if (yes) "Il sera ajouté à la liste « À télécharger »."
                        else "Il ne sera plus jamais proposé.",
                    style = PixelType.body, color = p.textDim,
                )
            },
            confirmButton = {
                PixelTextButton(if (yes) "Ajouter" else "Oublier", {
                    if (c.preview.state.value.key == s.key) c.preview.stop()
                    c.discovery.answer(s, yes)
                    pending = null
                }, icon = if (yes) PixelIcons.Download else PixelIcons.Close, selected = true)
            },
            dismissButton = { PixelTextButton("Annuler", { pending = null }) },
        )
    }
}

/**
 * Bouton d'extrait : ▶ + nom du morceau le plus populaire de l'album (rang Deezer).
 * Un appui lance les 30 s, un second arrête ; le fond se remplit avec l'avancement.
 */
@Composable
private fun PreviewButton(s: Suggestion, modifier: Modifier = Modifier) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val id = s.previewTrackId
    if (id == null) { OneLine("Extrait en préparation…", PixelType.small, p.textDim, modifier); return }
    if (id <= 0L || s.previewTitle == null) return
    val pv by c.preview.state.collectAsStateWithLifecycle()
    val mine = pv.key == s.key
    Box(
        modifier
            .pixelBox(if (mine) p.accent else p.textDim, p.surface, 2.dp)
            .clickable { c.preview.toggle(s.key) { c.discovery.previewUrl(id) } },
    ) {
        if (mine && pv.progress > 0f) Box(Modifier.matchParentSize().padding(2.dp)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(pv.progress).background(p.accent.copy(alpha = 0.35f)))
        }
        Row(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(if (mine && !pv.loading) PixelIcons.Pause else PixelIcons.Play, size = 10.dp, tint = if (mine) p.accent else p.text)
            Spacer(Modifier.width(8.dp))
            OneLine(if (mine && pv.loading) "Chargement…" else s.previewTitle, PixelType.bodySmall, p.text)
        }
    }
}

/** Carte Oui / Non d'une proposition. */
@Composable
private fun AnswerDialog(s: Suggestion, onDismiss: () -> Unit, onAnswer: (Boolean) -> Unit) {
    val p = LocalPalette.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text(s.reason.uppercase(), style = PixelType.small, color = p.accent) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                RemoteCover(s.coverUrl, s.key, Modifier.fillMaxWidth(0.8f).pixelBox(p.textDim, p.surface, 2.dp).padding(4.dp), pixels = 48)
                Spacer(Modifier.height(10.dp))
                Text(s.album, style = PixelType.title, color = p.text, textAlign = TextAlign.Center, maxLines = 2)
                Text(s.artist + (s.year?.let { " · $it" } ?: ""), style = PixelType.body, color = p.textDim)
                OneLine("YouTube : ${s.youtubeTitle}", PixelType.small, p.textDim, Modifier.padding(top = 4.dp))
                PreviewButton(s, Modifier.fillMaxWidth().padding(top = 8.dp))
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PixelButton({ onAnswer(false) }, Modifier.weight(1f), contentPadding = 14.dp) { fg ->
                        PixelIcon(PixelIcons.Close, size = 16.dp, tint = fg)
                        Spacer(Modifier.width(8.dp))
                        Text("NON", style = PixelType.title, color = fg)
                    }
                    PixelButton({ onAnswer(true) }, Modifier.weight(1f), selected = true, contentPadding = 14.dp) { fg ->
                        PixelIcon(PixelIcons.Check, size = 16.dp, tint = fg)
                        Spacer(Modifier.width(8.dp))
                        Text("OUI", style = PixelType.title, color = fg)
                    }
                }
                Text("Oui = « À télécharger ». Non = plus jamais proposé.", style = PixelType.small, color = p.textDim,
                    modifier = Modifier.padding(top = 8.dp), textAlign = TextAlign.Center)
            }
        },
        confirmButton = {},
        dismissButton = { PixelTextButton("Plus tard", onDismiss) },
    )
}

@Composable
private fun Wishlist(items: List<Suggestion>) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    if (items.isEmpty()) { EmptyState("Aucun album en attente.\nRéponds « Oui » à des propositions.", PixelIcons.Download); return }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${items.size} album(s)", style = PixelType.body, color = p.text, modifier = Modifier.weight(1f))
                PixelTextButton("Tout télécharger", { c.discovery.download(items) }, icon = PixelIcons.Download)
            }
        }
        items(items, key = { it.key }) { s ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RemoteCover(s.coverUrl, s.key, Modifier.size(52.dp), pixels = 24)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    OneLine(s.album, PixelType.body, p.text)
                    OneLine(s.artist + (s.year?.let { " · $it" } ?: ""), PixelType.bodySmall, p.textDim)
                    OneLine(s.reason, PixelType.small, p.textDim)
                }
                PixelIconButton(PixelIcons.Download, { c.discovery.download(listOf(s)) }, size = 16.dp)
                PixelIconButton(PixelIcons.Close, { c.discovery.removeWish(s.key) }, size = 12.dp, tint = p.textDim)
            }
        }
    }
}


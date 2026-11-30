package com.orphee.player.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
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
private fun RemoteCover(url: String?, seed: String, modifier: Modifier = Modifier, pixels: Int = 40) {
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
    val p = LocalPalette.current
    val st by c.discovery.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { c.discovery.start() }
    var showWish by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PixelTextButton("Propositions", { showWish = false }, selected = !showWish, icon = PixelIcons.Search)
            PixelTextButton("À télécharger (${st.wishlist.size})", { showWish = true }, selected = showWish, icon = PixelIcons.Download)
        }
        if (!showWish) Proposal(st.current, st.loading, st.message)
        else Wishlist(st.wishlist)
    }
}

@Composable
private fun Proposal(s: Suggestion?, loading: Boolean, message: String?) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            s != null -> {
                Text(s.reason.uppercase(), style = PixelType.small, color = p.accent)
                Spacer(Modifier.height(8.dp))
                RemoteCover(s.coverUrl, s.key, Modifier.fillMaxWidth(0.72f).pixelBox(p.textDim, p.surface, 2.dp).padding(4.dp), pixels = 48)
                Spacer(Modifier.height(12.dp))
                Text(s.album, style = PixelType.title, color = p.text, textAlign = TextAlign.Center, maxLines = 2)
                Text(s.artist + (s.year?.let { " · $it" } ?: ""), style = PixelType.body, color = p.textDim)
                OneLine("YouTube : ${s.youtubeTitle}", PixelType.small, p.textDim, Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    PixelButton({ c.discovery.answer(false) }, Modifier.weight(1f), contentPadding = 16.dp) { fg ->
                        PixelIcon(PixelIcons.Close, size = 18.dp, tint = fg)
                        Spacer(Modifier.width(10.dp))
                        Text("NON", style = PixelType.title, color = fg)
                    }
                    PixelButton({ c.discovery.answer(true) }, Modifier.weight(1f), selected = true, contentPadding = 16.dp) { fg ->
                        PixelIcon(PixelIcons.Check, size = 18.dp, tint = fg)
                        Spacer(Modifier.width(10.dp))
                        Text("OUI", style = PixelType.title, color = fg)
                    }
                }
                Text("Oui = ajouté à « À télécharger ». Non = ne sera plus proposé.", style = PixelType.small, color = p.textDim,
                    modifier = Modifier.padding(top = 8.dp), textAlign = TextAlign.Center)
            }
            loading -> {
                Spacer(Modifier.height(24.dp))
                Mascot(112.dp)
                Text("Recherche d'albums similaires…", style = PixelType.body, color = p.textDim, modifier = Modifier.padding(top = 12.dp))
                Text("Deezer (artistes liés) → YouTube (playlists d'albums)", style = PixelType.small, color = p.textDim)
            }
            else -> {
                Spacer(Modifier.height(24.dp))
                Mascot(96.dp)
                Text(message ?: "Rien à proposer.", style = PixelType.body, color = p.textDim, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(12.dp))
                PixelTextButton("Relancer la recherche", { c.discovery.refresh() }, icon = PixelIcons.Refresh)
            }
        }
    }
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


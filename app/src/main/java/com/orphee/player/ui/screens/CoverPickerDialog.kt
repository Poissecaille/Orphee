package com.orphee.player.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.orphee.player.data.Album
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.components.pixelBox
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private data class CoverHit(val url: String, val thumb: String, val title: String, val artist: String, val source: String)

/** Deux requêtes au total (Deezer puis iTunes), jamais à chaque frappe. */
private fun searchCovers(artist: String, album: String): List<CoverHit> {
    fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Orphee-Android/1.0")
        return try { JSONObject(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() }
    }
    val q = URLEncoder.encode("$artist $album", "UTF-8")
    val out = ArrayList<CoverHit>()
    runCatching {
        val data = get("https://api.deezer.com/search/album?q=$q&limit=6").optJSONArray("data")
        if (data != null) for (i in 0 until data.length()) {
            val a = data.getJSONObject(i)
            val big = a.optString("cover_xl").ifBlank { a.optString("cover_big") }
            if (big.isNotBlank()) out += CoverHit(big, a.optString("cover_medium").ifBlank { big }, a.optString("title"),
                a.optJSONObject("artist")?.optString("name").orEmpty(), "Deezer")
        }
    }
    runCatching {
        val res = get("https://itunes.apple.com/search?term=$q&entity=album&limit=6&country=FR").optJSONArray("results")
        if (res != null) for (i in 0 until res.length()) {
            val a = res.getJSONObject(i)
            val small = a.optString("artworkUrl100")
            if (small.isNotBlank()) out += CoverHit(small.replace("100x100bb", "600x600bb"), small, a.optString("collectionName"),
                a.optString("artistName"), "iTunes")
        }
    }
    return out.distinctBy { it.url }
}

/** Choix d'une pochette pour un album (Deezer / iTunes), appliquée dans l'app. */
@Composable
fun CoverPickerDialog(album: Album, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var hits by remember { mutableStateOf<List<CoverHit>?>(null) }
    var applying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(album.id) { hits = withContext(Dispatchers.IO) { searchCovers(album.artist, album.title) } }
    val hasCustom = c.artLoader.hasCustom(album.id)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("POCHETTE · ${album.title}", style = PixelType.label, color = p.text, maxLines = 2) },
        text = {
            Column {
                val list = hits
                when {
                    list == null -> Text("Recherche sur Deezer et iTunes…", style = PixelType.body, color = p.textDim)
                    list.isEmpty() -> Text("Aucune pochette trouvée pour « ${album.artist} – ${album.title} ».", style = PixelType.body, color = p.textDim)
                    else -> LazyVerticalGrid(GridCells.Fixed(3), Modifier.heightIn(max = 380.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(list, key = { it.url }) { h ->
                            Column(Modifier.clickable(enabled = !applying) {
                                applying = true
                                scope.launch {
                                    if (c.artLoader.setCustom(album.id, h.url)) onDismiss() else error = "Téléchargement de l'image impossible."
                                    applying = false
                                }
                            }) {
                                RemoteCover(h.thumb, h.url, Modifier.fillMaxWidth().pixelBox(p.surfaceHigh, p.surface, 1.dp).padding(2.dp), pixels = 32)
                                OneLine(h.title, PixelType.small, p.text)
                                OneLine("${h.artist} · ${h.source}", PixelType.small, p.textDim)
                            }
                        }
                    }
                }
                if (applying) Text("Application…", style = PixelType.bodySmall, color = p.accent)
                error?.let { Text(it, style = PixelType.bodySmall, color = p.accent) }
            }
        },
        confirmButton = {
            if (hasCustom) PixelTextButton("Remettre celle du fichier", { c.artLoader.clearCustom(album.id); onDismiss() })
        },
        dismissButton = { PixelTextButton("Fermer", onDismiss) },
    )
}

package com.orphee.player.ui.screens

import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.data.Library
import com.orphee.player.data.PlayEvent
import com.orphee.player.data.Track
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.Nav
import com.orphee.player.ui.components.AlbumArt
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.components.pixelBox
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType

/** Chiffres de stockage de la musique et du téléphone. */
data class StorageStats(
    val musicBytes: Long,
    val trackCount: Int,
    val downloadsBytes: Long,
    val deviceTotal: Long,
    val deviceFree: Long,
    val topArtists: List<Pair<String, Long>>,
    val unheard: List<Track>,
) {
    val unheardBytes get() = unheard.sumOf { it.sizeBytes }
}

fun storageStats(lib: Library, events: List<PlayEvent>): StorageStats {
    val fs = runCatching { StatFs(Environment.getExternalStorageDirectory().absolutePath) }.getOrNull()
    val heard = events.map { it.trackId }.toSet()
    return StorageStats(
        musicBytes = lib.tracks.sumOf { it.sizeBytes },
        trackCount = lib.tracks.size,
        downloadsBytes = lib.tracks.filter { it.relativePath.startsWith("${Environment.DIRECTORY_MUSIC}/Orphee/") }.sumOf { it.sizeBytes },
        deviceTotal = fs?.totalBytes ?: 0L,
        deviceFree = fs?.availableBytes ?: 0L,
        topArtists = lib.artists.map { a -> a.name to a.tracks.sumOf { it.sizeBytes } }.sortedByDescending { it.second }.take(5),
        unheard = lib.tracks.filter { it.id !in heard }.sortedByDescending { it.sizeBytes },
    )
}

fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f Go".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.0f Mo".format(b / (1L shl 20).toDouble())
    else -> "%.0f Ko".format(b / 1024.0)
}

/** Carte « Stockage » de la page d'accueil. */
@Composable
fun StorageCard(stats: StorageStats, onManage: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().pixelBox(p.surfaceHigh, p.surface).padding(12.dp)) {
        Row {
            Column(Modifier.weight(1f)) {
                Text("MUSIQUE", style = PixelType.small, color = p.textDim)
                Text(formatBytes(stats.musicBytes), style = PixelType.title, color = p.text)
                Text("${stats.trackCount} titres", style = PixelType.small, color = p.textDim)
            }
            Column(Modifier.weight(1f)) {
                Text("LIBRE", style = PixelType.small, color = p.textDim)
                Text(formatBytes(stats.deviceFree), style = PixelType.title, color = p.text)
                Text("sur ${formatBytes(stats.deviceTotal)}", style = PixelType.small, color = p.textDim)
            }
        }
        Spacer(Modifier.height(10.dp))
        // jauge pixel : musique / autres données / libre
        val total = stats.deviceTotal.coerceAtLeast(1)
        val musicF = stats.musicBytes.toFloat() / total
        val usedF = (total - stats.deviceFree).toFloat() / total
        Canvas(Modifier.fillMaxWidth().height(14.dp)) {
            val cells = 40
            val gap = 2.dp.toPx()
            val w = (size.width - gap * (cells - 1)) / cells
            for (i in 0 until cells) {
                val f = (i + 0.5f) / cells
                val col = when {
                    f <= musicF -> p.accent
                    f <= usedF -> p.textDim
                    else -> p.surfaceHigh
                }
                drawRect(col, Offset(i * (w + gap), 0f), Size(w, size.height))
            }
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Legend(p.accent, "Musique ${"%.1f".format(musicF * 100)} %")
            Legend(p.textDim, "Autres")
            Legend(p.surfaceHigh, "Libre")
        }
        Spacer(Modifier.height(10.dp))
        Text("Téléchargements Orphée : ${formatBytes(stats.downloadsBytes)}", style = PixelType.body, color = p.text)
        if (stats.topArtists.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("PLUS GROS ARTISTES", style = PixelType.small, color = p.textDim)
            val max = stats.topArtists.first().second.coerceAtLeast(1)
            stats.topArtists.forEach { (name, bytes) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    OneLine(name, PixelType.bodySmall, p.text, Modifier.width(120.dp))
                    Canvas(Modifier.weight(1f).height(8.dp)) {
                        drawRect(p.surfaceHigh)
                        drawRect(p.primary, Offset.Zero, Size(size.width * bytes / max, size.height))
                    }
                    Text(" " + formatBytes(bytes), style = PixelType.small, color = p.textDim)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Pas écoutés depuis 30 jours : ${stats.unheard.size} titres · ${formatBytes(stats.unheardBytes)}",
            style = PixelType.body, color = p.text)
        Spacer(Modifier.height(6.dp))
        PixelTextButton("Libérer de l'espace", onManage, icon = PixelIcons.Close)
    }
}

@Composable
private fun Legend(color: androidx.compose.ui.graphics.Color, label: String) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(8.dp).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, style = PixelType.small, color = p.textDim)
    }
}

/** Écran « Libérer de l'espace » : titres pas écoutés depuis 30 j, du plus lourd au plus léger. */
@Composable
fun StorageScreen(nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val library by c.music.library.collectAsStateWithLifecycle()
    val events by c.history.events.collectAsStateWithLifecycle()
    val stats = remember(library, events) { storageStats(library, events) }
    var sel by remember { mutableStateOf(setOf<Long>()) }
    var confirm by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val selected = stats.unheard.filter { it.id in sel }

    val deleter = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        result = if (r.resultCode == android.app.Activity.RESULT_OK) "${selected.size} fichier(s) supprimé(s)." else "Suppression annulée."
        if (r.resultCode == android.app.Activity.RESULT_OK) { sel = emptySet(); c.music.reload() }
    }

    Column(Modifier.fillMaxSize().background(p.background)) {
        ScreenHeader("Libérer de l'espace", nav::back)
        Text("Titres pas écoutés depuis 30 jours, les plus lourds en premier. Coche ceux à supprimer du téléphone.",
            style = PixelType.bodySmall, color = p.textDim, modifier = Modifier.padding(horizontal = 16.dp))
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${sel.size} sélectionné(s) · ${formatBytes(selected.sumOf { it.sizeBytes })}", style = PixelType.body, color = p.text,
                modifier = Modifier.weight(1f))
            PixelTextButton(if (sel.isEmpty()) "Tout" else "Aucun", {
                sel = if (sel.isEmpty()) stats.unheard.map { it.id }.toSet() else emptySet()
            })
            PixelTextButton("Supprimer", { if (sel.isNotEmpty()) confirm = true }, selected = sel.isNotEmpty(), icon = PixelIcons.Close)
        }
        result?.let { Text(it, style = PixelType.bodySmall, color = p.accent, modifier = Modifier.padding(horizontal = 16.dp)) }
        LazyColumn(Modifier.fillMaxSize()) {
            items(stats.unheard, key = { it.id }) { t ->
                val checked = t.id in sel
                Row(
                    Modifier.fillMaxWidth().clickable { sel = if (checked) sel - t.id else sel + t.id }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SelectBox(checked)
                    Spacer(Modifier.width(10.dp))
                    AlbumArt(t, Modifier.size(40.dp), pixels = 16, border = false)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        OneLine(t.title, PixelType.body, p.text)
                        OneLine(t.artist, PixelType.bodySmall, p.textDim)
                    }
                    Text(formatBytes(t.sizeBytes), style = PixelType.small, color = p.textDim)
                }
            }
        }
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        containerColor = p.surface,
        title = { Text("SUPPRIMER ${selected.size} FICHIER(S) ?", style = PixelType.title, color = p.accent) },
        text = {
            Text("${formatBytes(selected.sumOf { it.sizeBytes })} seront libérés. Les fichiers sont supprimés du téléphone " +
                "(pas du Drive). Android va te demander une dernière confirmation.", style = PixelType.body, color = p.textDim)
        },
        confirmButton = {
            PixelTextButton("Supprimer", {
                confirm = false
                val req = MediaStore.createDeleteRequest(ctx.contentResolver, selected.map { it.uri })
                deleter.launch(IntentSenderRequest.Builder(req.intentSender).build())
            }, icon = PixelIcons.Close)
        },
        dismissButton = { PixelTextButton("Annuler", { confirm = false }) },
    )
}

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
fun StorageCard(stats: StorageStats) {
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

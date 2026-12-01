package com.orphee.player.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.data.Track
import com.orphee.player.data.TrackOverride
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType

/**
 * Regroupe des titres sous un artiste et/ou un album communs (corrections mémorisées dans l'app).
 * Option : garder l'artiste d'origine en préfixe du titre.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MetaEditDialog(tracks: List<Track>, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val library by c.music.library.collectAsStateWithLifecycle()
    val commonArtist = tracks.map { it.artist }.distinct().singleOrNull()
    val commonAlbum = tracks.map { it.album }.distinct().singleOrNull()
    val mostArtist = tracks.groupingBy { it.artist }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
    var artist by remember { mutableStateOf(commonArtist ?: mostArtist) }
    var album by remember { mutableStateOf(commonAlbum.orEmpty()) }
    var keepOriginal by remember { mutableStateOf(true) }
    // titres du type « Label - Titre » : proposer de retirer le préfixe
    val prefixed = tracks.count { t -> listOf(" - ", " – ").any { t.title.contains(it) } }
    var stripPrefix by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("ARTISTE / ALBUM · ${tracks.size}", style = PixelType.title, color = p.text) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                Text("Artiste commun", style = PixelType.small, color = p.textDim)
                PixelTextField(artist, { artist = it }, "Artiste")
                val suggestions = tracks.map { it.artist }.distinct().take(8)
                if (suggestions.size > 1) {
                    Spacer(Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        suggestions.forEach { a -> PixelTextButton(a, { artist = a }, selected = a == artist) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Album (vide = inchangé)", style = PixelType.small, color = p.textDim)
                PixelTextField(album, { album = it }, "Album")
                val albumSuggestions = (tracks.map { it.album } + library.albums.filter { it.artist == artist }.map { it.title })
                    .distinct().take(6)
                if (albumSuggestions.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        albumSuggestions.forEach { a -> PixelTextButton(a, { album = a }, selected = a == album) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                ToggleRow("Garder l'artiste d'origine", "Titre renommé « Artiste d'origine – Titre »", keepOriginal) { keepOriginal = it }
                if (prefixed > 0) ToggleRow("Nettoyer les titres", "Retire le début « … - » de $prefixed titre(s) (ex. « Thriller Records - »)", stripPrefix) {
                    stripPrefix = it
                    if (it) keepOriginal = false
                }
            }
        },
        confirmButton = {
            PixelTextButton("Appliquer", {
                val a = artist.trim().takeIf { it.isNotEmpty() }
                val al = album.trim().takeIf { it.isNotEmpty() }
                if (a != null || al != null || stripPrefix) {
                    c.genreOverrides.apply(tracks.associate { t ->
                        val rename = keepOriginal && a != null && !t.artist.equals(a, true) &&
                            !t.title.startsWith(t.artist, ignoreCase = true)
                        val sep = listOf(" - ", " – ").firstOrNull { t.title.contains(it) }
                        val cleaned = if (stripPrefix && sep != null) t.title.substringAfter(sep).trim() else null
                        t.id to TrackOverride(
                            artist = a,
                            album = al,
                            title = cleaned ?: if (rename) "${t.artist} – ${t.title}" else null,
                        )
                    })
                }
                onDismiss()
            })
        },
        dismissButton = { PixelTextButton("Annuler", onDismiss) },
    )
}

/** Fenêtre « Tout télécharger » d'une playlist : artiste commun et album (= nom de la playlist). */
@Composable
fun PlaylistBatchDialog(
    playlistTitle: String,
    count: Int,
    suggestedArtist: String,
    onDismiss: () -> Unit,
    onConfirm: (artist: String, album: String) -> Unit,
) {
    val p = LocalPalette.current
    var artist by remember { mutableStateOf(suggestedArtist) }
    var album by remember { mutableStateOf(playlistTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("PLAYLIST · $count TITRES", style = PixelType.title, color = p.text) },
        text = {
            Column {
                Text("Tous les titres seront rangés sous cet artiste :", style = PixelType.bodySmall, color = p.textDim)
                PixelTextField(artist, { artist = it }, "Artiste commun")
                Spacer(Modifier.height(10.dp))
                Text("Album :", style = PixelType.bodySmall, color = p.textDim)
                PixelTextField(album, { album = it }, "Album")
                Spacer(Modifier.height(8.dp))
                Text("L'artiste détecté pour chaque vidéo est gardé dans le titre (« Wardruna – Helvegen »).",
                    style = PixelType.bodySmall, color = p.textDim)
            }
        },
        confirmButton = {
            PixelTextButton("Tout télécharger", {
                if (artist.isNotBlank()) onConfirm(artist.trim(), album.trim().ifBlank { playlistTitle })
            })
        },
        dismissButton = { PixelTextButton("Annuler", onDismiss) },
    )
}

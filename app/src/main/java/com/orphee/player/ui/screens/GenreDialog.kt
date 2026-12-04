package com.orphee.player.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.data.Track
import com.orphee.player.download.GenreResolver
import com.orphee.player.download.MetadataGuesser
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Renomme un style, ou le fusionne dans un autre : tous ses titres suivent. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StyleEditDialog(name: String, tracks: List<Track>, allStyles: List<String>, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    var target by remember { mutableStateOf(if (name == MetadataGuesser.UNKNOWN_GENRE) "" else name) }
    val others = allStyles.filter { it != name && it != MetadataGuesser.UNKNOWN_GENRE }
    val merging = others.any { it.equals(target.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("STYLE « ${name.uppercase()} »", style = PixelType.title, color = p.text) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text("Renommer (${tracks.size} titre(s)) :", style = PixelType.bodySmall, color = p.textDim)
                PixelTextField(target, { target = it }, "Nouveau nom")
                if (others.isNotEmpty()) {
                    Text("Ou fusionner dans :", style = PixelType.bodySmall, color = p.textDim, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        others.forEach { o -> PixelTextButton(o, { target = o }, selected = o.equals(target.trim(), ignoreCase = true)) }
                    }
                }
                if (merging) Text("Les ${tracks.size} titre(s) rejoindront « ${target.trim()} ».",
                    style = PixelType.bodySmall, color = p.accent, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            PixelTextButton(if (merging) "Fusionner" else "Renommer", {
                val t = target.trim()
                if (t.isNotEmpty() && t != name) c.genreOverrides.set(tracks.map { it.id }, t)
                onDismiss()
            }, selected = true)
        },
        dismissButton = { PixelTextButton("Annuler", onDismiss) },
    )
}

/**
 * Change le style d'un ou plusieurs titres : saisie manuelle, suggestions,
 * ou détection automatique en ligne (iTunes / Deezer) titre par titre.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GenreDialog(tracks: List<Track>, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val library by c.music.library.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val common = tracks.map { it.genre }.distinct().singleOrNull()?.takeIf { it != MetadataGuesser.UNKNOWN_GENRE }
    var genre by remember { mutableStateOf(common.orEmpty()) }
    var detecting by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!detecting) onDismiss() },
        containerColor = p.surface,
        title = { Text("STYLE · ${tracks.size} titre(s)", style = PixelType.title, color = p.text) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                PixelTextField(genre, { genre = it }, "Style (ex. Metalcore)")
                Spacer(Modifier.height(8.dp))
                val suggestions = library.genres.sortedByDescending { it.tracks.size }.map { it.name }
                    .filter { it != MetadataGuesser.UNKNOWN_GENRE }.take(12)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    suggestions.forEach { g -> PixelTextButton(g, { genre = g }, selected = g == genre) }
                }
                Spacer(Modifier.height(12.dp))
                PixelTextButton(if (detecting) "Détection…" else "Détecter en ligne", {
                    if (detecting) return@PixelTextButton
                    detecting = true
                    scope.launch {
                        var found = 0
                        val results = HashMap<Long, String>()
                        tracks.forEachIndexed { i, t ->
                            report = "Recherche ${i + 1}/${tracks.size} : ${t.title}"
                            val g = withContext(Dispatchers.IO) { GenreResolver.online(t.artist, t.title) }
                            if (g != null) { results[t.id] = g; found++ }
                        }
                        c.genreOverrides.set(results)
                        report = "$found/${tracks.size} titres reclassés (iTunes / Deezer)." +
                            if (found < tracks.size) " Les autres : choisis un style ci-dessus." else ""
                        detecting = false
                        if (found == tracks.size) onDismiss()
                    }
                }, icon = PixelIcons.Search)
                report?.let { Text(it, style = PixelType.bodySmall, color = p.textDim) }
            }
        },
        confirmButton = {
            PixelTextButton("Appliquer", {
                if (genre.isNotBlank()) {
                    c.genreOverrides.set(tracks.map { it.id }, genre.trim())
                    onDismiss()
                }
            })
        },
        dismissButton = { PixelTextButton("Fermer", { if (!detecting) onDismiss() }) },
    )
}

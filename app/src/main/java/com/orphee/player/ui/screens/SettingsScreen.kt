package com.orphee.player.ui.screens

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.BuildConfigInfo
import com.orphee.player.data.ArtStyle
import com.orphee.player.data.MusicFolder
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.Nav
import com.orphee.player.ui.Routes
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelButton
import com.orphee.player.ui.components.PixelIcon
import com.orphee.player.ui.components.PixelIconButton
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelSwitch
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.components.SectionTitle
import com.orphee.player.ui.components.pixelBox
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.Palettes
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.launch

/** Convertit un dossier choisi via le sélecteur système en volume MediaStore + chemin relatif. */
internal fun treeToFolder(uri: Uri): MusicFolder? {
    val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
    val i = docId.indexOf(':')
    if (i < 0) return null
    val vol = docId.substring(0, i)
    val path = docId.substring(i + 1).trim('/')
    val volume = if (vol.equals("primary", true)) MusicFolder.PRIMARY_VOLUME else vol.lowercase()
    return MusicFolder(volume, if (path.isEmpty()) "" else "$path/")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val s by c.settings.settings.collectAsStateWithLifecycle()
    val scanning by c.music.scanning.collectAsStateWithLifecycle()
    val library by c.music.library.collectAsStateWithLifecycle()
    val glyphStatus by c.glyph.status.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(::treeToFolder)?.let { f -> scope.launch { c.settings.addFolder(f) } }
    }

    Column(Modifier.fillMaxSize().background(p.background)) {
        ScreenHeader("Réglages", nav::back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {

            SectionTitle("Dossiers de musique")
            ToggleRow("Toute la mémoire", "Ignore la liste ci-dessous", s.scanAll) { v -> scope.launch { c.settings.setScanAll(v) } }
            if (!s.scanAll) {
                if (s.folders.isEmpty()) Text("Aucun dossier.", style = PixelType.body, color = p.textDim)
                s.folders.forEach { f ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        PixelIcon(PixelIcons.Folder, size = 18.dp, tint = p.accent)
                        Spacer(Modifier.width(10.dp))
                        OneLine(f.label.ifEmpty { "Racine" }, PixelType.body, p.text, Modifier.weight(1f))
                        PixelIconButton(PixelIcons.Close, { scope.launch { c.settings.removeFolder(f) } }, size = 12.dp, tint = p.textDim)
                    }
                }
                Spacer(Modifier.height(6.dp))
                PixelTextButton("Ajouter un dossier", { picker.launch(null) }, icon = PixelIcons.Plus)
            }
            Spacer(Modifier.height(10.dp))
            Label("Durée minimale d'un titre")
            Choices(listOf(0, 15, 30, 60), s.minDurationSec, { if (it == 0) "Aucune" else "${it}s" }) { v ->
                scope.launch { c.settings.setMinDuration(v) }
            }
            Label("Durée maximale d'un titre")
            Choices(listOf(20, 30, 45, 60, 0), s.dlMaxMinutes, { if (it == 0) "Aucune" else "$it min" }) { v ->
                scope.launch { c.settings.setDlMaxMinutes(v) }
            }
            Text("Au téléchargement, les vidéos plus longues sont ignorées : ce sont souvent des albums entiers en un seul fichier. Les vidéos en direct sont toujours ignorées.",
                style = PixelType.small, color = p.textDim, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
            Label("Téléchargements en parallèle")
            Choices(listOf(1, 2, 3, 4), s.dlParallel, { "$it" }) { v ->
                scope.launch { c.settings.setDlParallel(v) }
            }
            Text("Nombre de titres téléchargés en même temps. Plus c'est haut, plus une playlist va vite, mais le téléphone chauffe et la batterie descend plus vite. 2 ou 3 conseillé.",
                style = PixelType.small, color = p.textDim, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
            ToggleRow("Masquer les doublons",
                "Copies identiques (titre, artiste, album, durée) cachées, fichiers conservés" +
                    if (s.hideDuplicates && library.hiddenDuplicates > 0) " · ${library.hiddenDuplicates} masquée(s)" else "",
                s.hideDuplicates) { v -> scope.launch { c.settings.setHideDuplicates(v) } }
            var dupDialog by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            PixelTextButton("Rechercher les doublons probables", { dupDialog = true }, icon = PixelIcons.Search,
                modifier = Modifier.padding(top = 6.dp))
            Text("Même artiste, titre très proche (« Official Video », « Remastered »… ignorés) et durée quasi identique. Rien n'est supprimé sans confirmation.",
                style = PixelType.small, color = p.textDim, modifier = Modifier.padding(top = 4.dp))
            if (dupDialog) DuplicatesDialog { dupDialog = false }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PixelTextButton(if (scanning) "Scan…" else "Rescanner", { c.music.rescan() }, icon = PixelIcons.Refresh)
                Spacer(Modifier.width(12.dp))
                Text(
                    when (val d = library.hiddenDuplicates) {
                        0 -> "Aucun doublon"
                        1 -> "1 doublon"
                        else -> "$d doublons"
                    } + if (s.hideDuplicates && library.hiddenDuplicates > 0) " (masqués)" else "",
                    style = PixelType.body, color = p.textDim,
                )
            }

            SectionTitle("Lecture", Modifier.padding(top = 16.dp))
            Label("Durées de saut (secondes)")
            val stepSets = listOf(listOf(5, 10, 30), listOf(5, 15, 30), listOf(10, 30, 60), listOf(5, 10, 15))
            Choices(stepSets, s.skipSteps, { it.joinToString("/") }) { v -> scope.launch { c.settings.setSkipSteps(v) } }
            Text("Double-tap sur le visualiseur : ±${s.skipSteps.getOrElse(1) { 10 }}s. Glisser la pochette : titre suivant / précédent.",
                style = PixelType.bodySmall, color = p.textDim, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(10.dp))
            PixelTextButton("Égaliseur", { nav.open(Routes.EQUALIZER) }, icon = PixelIcons.Equalizer)

            SectionTitle("Thème", Modifier.padding(top = 16.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Palettes.all.forEach { pal ->
                    PixelButton({ scope.launch { c.settings.setPalette(pal.id) } }, selected = pal.id == s.paletteId) { fg ->
                        Row {
                            pal.bars.take(4).forEach { col -> Box(Modifier.size(10.dp).background(col)) }
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(pal.name, style = PixelType.label, color = fg)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Label("Mascotte")
            com.orphee.player.ui.components.PixelLabArt.mascots.keys.chunked(4).forEach { rowIds ->
            Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowIds.forEach { id ->
                    val selected = id == s.mascot
                    Column(
                        Modifier.weight(1f)
                            .pixelBox(if (selected) p.accent else p.surfaceHigh, p.surfaceHigh)
                            .clickable { scope.launch { c.settings.setMascot(id) } }
                            .padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        com.orphee.player.ui.components.Mascot(56.dp, id = id)
                        Text(com.orphee.player.ui.components.PixelLabArt.mascotLabels[id] ?: id,
                            style = PixelType.label, color = if (selected) p.accent else p.text)
                    }
                }
                // cases vides pour garder la même largeur sur la dernière ligne
                repeat(4 - rowIds.size) { Spacer(Modifier.weight(1f)) }
            }
            }
            Spacer(Modifier.height(10.dp))
            Label("Pochettes")
            Choices(ArtStyle.entries.toList(), s.artStyle, { if (it == ArtStyle.PIXEL) "Pixelisées" else "Couleurs du thème" }) { v ->
                scope.launch { c.settings.setArtStyle(v) }
            }

            SectionTitle("Visualiseur", Modifier.padding(top = 16.dp))
            Label("Nombre de barres")
            Choices(listOf(16, 24, 32, 48), s.barCount, { it.toString() }) { v -> scope.launch { c.settings.setBarCount(v) } }
            ToggleRow("Effet CRT", "Lignes de balayage rétro", s.crtEffect) { v -> scope.launch { c.settings.setCrt(v) } }
            ToggleRow("Reflet", "Miroir sous les barres", s.reflection) { v -> scope.launch { c.settings.setReflection(v) } }
            Label("Synchro image / son")
            Choices(listOf(0, 100, 150, 250, 400), s.visualizerLatencyMs, { "${it}ms" }) { v -> scope.launch { c.settings.setLatency(v) } }

            SectionTitle("Paroles", Modifier.padding(top = 16.dp))
            val preload by c.lyricsPreloader.state.collectAsStateWithLifecycle()
            ToggleRow("Recherche en ligne (LRCLIB)", "Artiste, titre, album et durée envoyés quand le fichier n'a pas de paroles", s.lyricsOnline) { v ->
                scope.launch { c.settings.setLyricsOnline(v) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!preload.running) PixelTextButton("Précharger toute la bibliothèque", { c.lyricsPreloader.start(library.tracks) }, icon = PixelIcons.Lyrics)
                else PixelTextButton("Arrêter", { c.lyricsPreloader.cancel() }, icon = PixelIcons.Close)
            }
            if (preload.total > 0) Text(
                "${preload.done}/${preload.total} · ${preload.found} trouvée(s) · ${preload.skipped} déjà disponible(s)" +
                    (preload.current?.let { "\n♪ $it" } ?: if (!preload.running) " · terminé" else ""),
                style = PixelType.bodySmall, color = p.textDim, modifier = Modifier.padding(top = 4.dp),
            )
            Text("Les paroles préchargées restent disponibles hors ligne. Tu peux aussi précharger une sélection (appui long → Paroles).",
                style = PixelType.bodySmall, color = p.textDim)

            SectionTitle("Google Drive", Modifier.padding(top = 16.dp))
            Text(s.driveRootPath?.let { "Mon Drive$it" } ?: "Non configuré", style = PixelType.body, color = p.text)
            Spacer(Modifier.height(6.dp))
            PixelTextButton("Google Drive (envoi et restauration)", { nav.open(Routes.DRIVE) }, icon = PixelIcons.Folder)

            SectionTitle("Glyph Interface (Nothing)", Modifier.padding(top = 16.dp))
            ToggleRow("Glyph réactif", "Les LED suivent la musique", s.glyphEnabled) { v -> scope.launch { c.settings.setGlyph(v) } }
            Text("État : $glyphStatus", style = PixelType.bodySmall, color = p.textDim)
            Spacer(Modifier.height(6.dp))
            PixelTextButton("Motifs et réglages du Glyph", { nav.open(Routes.GLYPH) }, icon = PixelIcons.Glyph)

            val ctx = androidx.compose.ui.platform.LocalContext.current
            var crash by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(com.orphee.player.CrashLogger.read(ctx)) }
            crash?.let { report ->
                SectionTitle("Dernier plantage", Modifier.padding(top = 16.dp))
                Text(report.lines().take(6).joinToString("\n"), style = PixelType.small, color = p.accent,
                    modifier = Modifier.fillMaxWidth().pixelBox(p.surfaceHigh).padding(8.dp))
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixelTextButton("Copier le rapport", {
                        (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                            .setPrimaryClip(android.content.ClipData.newPlainText("Plantage Orphée", report))
                    }, icon = PixelIcons.Share)
                    PixelTextButton("Effacer", { com.orphee.player.CrashLogger.clear(ctx); crash = null }, icon = PixelIcons.Close)
                }
            }

            SectionTitle("À propos", Modifier.padding(top = 16.dp))
            Text("Orphée ${BuildConfigInfo.versionName(c)}\nPolices : Silkscreen & VT323 (SIL OFL).",
                style = PixelType.bodySmall, color = p.textDim)
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = PixelType.body, color = LocalPalette.current.text, modifier = Modifier.padding(bottom = 6.dp))
}

@Composable
fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = PixelType.body, color = p.text)
            if (subtitle != null) Text(subtitle, style = PixelType.bodySmall, color = p.textDim)
        }
        PixelSwitch(checked, onChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Choices(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> PixelTextButton(label(o), { onSelect(o) }, selected = o == selected) }
    }
}

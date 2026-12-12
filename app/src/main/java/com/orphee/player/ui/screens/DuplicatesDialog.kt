package com.orphee.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.orphee.player.data.DuplicateFinder
import com.orphee.player.data.DuplicateGroup
import com.orphee.player.data.formatDuration
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelIconButton
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.components.pixelBox
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Doublons probables : groupes de fichiers très ressemblants. Le plus gros fichier de chaque
 * groupe est gardé par défaut, les autres sont cochés ; rien n'est supprimé sans double confirmation.
 */
@Composable
fun DuplicatesDialog(onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var groups by remember { mutableStateOf<List<DuplicateGroup>?>(null) }
    var toDelete by remember { mutableStateOf(setOf<Long>()) }
    var ignored by remember { mutableStateOf(setOf<Long>()) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val found = withContext(Dispatchers.Default) { DuplicateFinder.find(c.music.allWithDuplicates) }
        groups = found
        toDelete = found.flatMap { g -> g.tracks.drop(1).map { it.id } }.toSet()
    }
    val deleter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()
    ) { r -> if (r.resultCode == android.app.Activity.RESULT_OK) { c.music.reload(); onDismiss() } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(p.background).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PixelIconButton(PixelIcons.Back, onDismiss, size = 16.dp)
                Text("DOUBLONS PROBABLES", style = PixelType.title, color = p.text, modifier = Modifier.weight(1f))
            }
            val list = groups?.filter { g -> g.tracks.first().id !in ignored }
            when {
                list == null -> Text("Analyse de la bibliothèque…", style = PixelType.body, color = p.textDim, modifier = Modifier.padding(16.dp))
                list.isEmpty() -> Text("Aucun doublon probable trouvé.", style = PixelType.body, color = p.textDim, modifier = Modifier.padding(16.dp))
                else -> {
                    val selected = list.flatMap { it.tracks }.filter { it.id in toDelete }
                    Text("${list.size} groupe(s). Coche les copies à supprimer : le fichier le plus lourd (souvent la meilleure qualité) est gardé par défaut. ▶ pour écouter et comparer.",
                        style = PixelType.bodySmall, color = p.textDim, modifier = Modifier.padding(horizontal = 16.dp))
                    LazyColumn(Modifier.weight(1f)) {
                        items(list, key = { it.tracks.first().id }) { g ->
                            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).pixelBox(p.surfaceHigh, p.surface).padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(g.tracks.first().artist + " · " + g.reason, style = PixelType.small, color = p.accent, modifier = Modifier.weight(1f))
                                    PixelTextButton("Pas un doublon", {
                                        ignored = ignored + g.tracks.first().id
                                        toDelete = toDelete - g.tracks.map { it.id }.toSet()
                                    })
                                }
                                g.tracks.forEach { t ->
                                    val del = t.id in toDelete
                                    Row(
                                        Modifier.fillMaxWidth().clickable { toDelete = if (del) toDelete - t.id else toDelete + t.id }.padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        SelectBox(del)
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            OneLine(t.title, PixelType.body, if (del) p.textDim else p.text)
                                            OneLine("${t.album} · ${formatDuration(t.durationMs)} · ${formatBytes(t.sizeBytes)}", PixelType.small, p.textDim)
                                            OneLine(t.relativePath + t.displayName, PixelType.small, p.textDim)
                                        }
                                        Text(if (del) "SUPPR." else "GARDÉ", style = PixelType.small, color = if (del) p.accent else p.primary)
                                        PixelIconButton(PixelIcons.Play, { c.player.play(listOf(t)) }, size = 14.dp)
                                    }
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PixelTextButton("Supprimer ${selected.size} fichier(s)", { if (selected.isNotEmpty()) confirm = true },
                            icon = PixelIcons.Trash, selected = selected.isNotEmpty())
                    }
                    if (confirm) AlertDialog(
                        onDismissRequest = { confirm = false },
                        containerColor = p.surface,
                        title = { Text("SUPPRIMER ${selected.size} FICHIER(S) ?", style = PixelType.title, color = p.accent) },
                        text = {
                            Text("Les copies cochées (${formatBytes(selected.sumOf { it.sizeBytes })}) seront supprimées du téléphone. " +
                                "Elles restent sur ton Google Drive si elles y ont été synchronisées. Android va demander une dernière confirmation.",
                                style = PixelType.body, color = p.textDim)
                        },
                        confirmButton = {
                            PixelTextButton("Supprimer", {
                                confirm = false
                                runCatching {
                                    val req = android.provider.MediaStore.createDeleteRequest(ctx.contentResolver, selected.map { it.uri })
                                    deleter.launch(androidx.activity.result.IntentSenderRequest.Builder(req.intentSender).build())
                                }
                            }, icon = PixelIcons.Trash)
                        },
                        dismissButton = { PixelTextButton("Annuler", { confirm = false }) },
                    )
                }
            }
        }
    }
}

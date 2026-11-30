package com.orphee.player.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.auth.api.identity.Identity
import com.orphee.player.drive.DriveApi
import com.orphee.player.drive.DriveFolder
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.Nav
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelButton
import com.orphee.player.ui.components.PixelIcon
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.components.SectionTitle
import com.orphee.player.ui.components.pixelBox
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
fun DriveScreen(nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val s by c.settings.settings.collectAsStateWithLifecycle()
    val sync by c.drive.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var authError by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var confirmBackup by remember { mutableStateOf(false) }
    var choosingBackup by remember { mutableStateOf(false) }
    var toRestore by remember { mutableStateOf<com.orphee.player.drive.DriveFileItem?>(null) }
    var backupMsg by remember { mutableStateOf<String?>(null) }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        runCatching { Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(res.data) }
            .onSuccess { c.drive.onAuthorized(it); authError = null }
            .onFailure { authError = "Autorisation refusée ou annulée (${it.message?.take(120)})" }
    }

    fun connect() {
        scope.launch {
            runCatching { Identity.getAuthorizationClient(ctx).authorize(c.drive.request).await() }
                .onSuccess { r ->
                    val pi = r.pendingIntent
                    if (r.hasResolution() && pi != null) consent.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                    else { c.drive.onAuthorized(r); authError = null }
                }
                .onFailure { authError = "Connexion impossible : ${it.message?.take(160)}\nVérifie la configuration Google Cloud ci-dessous." }
        }
    }

    Column(Modifier.fillMaxSize().background(p.background)) {
        ScreenHeader("Google Drive", nav::back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            SectionTitle("Compte")
            if (s.driveAccount == null) {
                Text("Non connecté.", style = PixelType.body, color = p.textDim)
                Spacer(Modifier.height(6.dp))
                PixelTextButton("Connecter Google Drive", ::connect, icon = PixelIcons.Plus)
            } else {
                Text(s.driveAccount!!, style = PixelType.body, color = p.text)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixelTextButton("Reconnecter", ::connect, icon = PixelIcons.Refresh)
                    PixelTextButton("Déconnecter", { c.drive.disconnect() }, icon = PixelIcons.Close)
                }
            }
            authError?.let { Text(it, style = PixelType.bodySmall, color = p.accent, modifier = Modifier.padding(top = 6.dp)) }

            SectionTitle("Dossier racine sur le Drive", Modifier.padding(top = 14.dp))
            Text(s.driveRootPath?.let { "Mon Drive$it" } ?: "Aucun dossier choisi", style = PixelType.body, color = p.text)
            Text("Les dossiers du téléphone (ex. Music/Orphee/Artiste/Album) sont reproduits dans ce dossier.",
                style = PixelType.bodySmall, color = p.textDim)
            Spacer(Modifier.height(6.dp))
            PixelTextButton("Choisir / créer un dossier", { if (s.driveAccount == null) connect() else picking = true }, icon = PixelIcons.Folder)

            SectionTitle("Synchronisation", Modifier.padding(top = 14.dp))
            ToggleRow("Seulement les téléchargements", "Sinon : toute la bibliothèque locale", s.driveOnlyDownloads) { v ->
                scope.launch { c.settings.setDriveOnlyDownloads(v) }
            }
            ToggleRow("Paroles avec les musiques", "Envoie un fichier .lrc à côté de chaque titre qui a des paroles (fichier ou préchargées)", s.driveSyncLyrics) { v ->
                scope.launch { c.settings.setDriveSyncLyrics(v) }
            }
            ToggleRow("Synchro automatique", "Envoie les nouveaux titres après chaque série de téléchargements", s.driveAutoSync) { v ->
                scope.launch { c.settings.setDriveAutoSync(v) }
            }
            Spacer(Modifier.height(8.dp))
            PixelTextButton(if (sync.running) "Synchronisation…" else "Synchroniser maintenant", {
                if (!sync.running) c.drive.startSync()
            }, icon = PixelIcons.Refresh)
            if (sync.running || sync.message != null) {
                Column(Modifier.padding(top = 8.dp).fillMaxWidth().pixelBox(p.surfaceHigh, p.surface).padding(10.dp)) {
                    if (sync.total > 0) {
                        Text("${sync.done}/${sync.total} · ${sync.uploaded} envoyé(s) · ${sync.skipped} déjà présent(s)" +
                            (if (sync.lyricsUploaded > 0) " · ${sync.lyricsUploaded} .lrc" else "") +
                            if (sync.errors > 0) " · ${sync.errors} erreur(s)" else "", style = PixelType.body, color = p.text)
                        Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(6.dp).background(p.surfaceHigh)) {
                            Box(Modifier.fillMaxWidth(sync.done.toFloat() / sync.total).height(6.dp).background(p.accent))
                        }
                    }
                    sync.current?.let { OneLine("↑ $it", PixelType.bodySmall, p.textDim) }
                    sync.message?.let { Text(it, style = PixelType.bodySmall, color = if (it.startsWith("Échec")) p.accent else p.textDim) }
                }
            }
            if (s.driveLastSync > 0) Text(
                "Dernière synchro : " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(s.driveLastSync)),
                style = PixelType.bodySmall, color = p.textDim, modifier = Modifier.padding(top = 6.dp),
            )

            SectionTitle("Sauvegarde de l'app", Modifier.padding(top = 14.dp))
            Text("Playlists, corrections (styles, artistes, albums), historique d'écoute, propositions et réglages. " +
                "Dossier : Mon Drive${s.driveRootPath ?: ""}/${com.orphee.player.drive.BackupManager.FOLDER_NAME}",
                style = PixelType.bodySmall, color = p.textDim)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PixelTextButton("Sauvegarder…", { if (s.driveAccount == null) connect() else confirmBackup = true }, icon = PixelIcons.Download)
                PixelTextButton("Restaurer…", { if (s.driveAccount == null) connect() else choosingBackup = true }, icon = PixelIcons.Refresh)
            }
            backupMsg?.let { Text(it, style = PixelType.bodySmall, color = if (it.startsWith("Échec")) p.accent else p.text,
                modifier = Modifier.padding(top = 6.dp)) }

            SectionTitle("Configuration Google (une seule fois)", Modifier.padding(top = 14.dp))
            Text(
                "1. console.cloud.google.com → nouveau projet.\n" +
                    "2. API et services → activer « Google Drive API ».\n" +
                    "3. Écran de consentement OAuth → Externe, puis ajoute ton adresse Gmail comme utilisateur test.\n" +
                    "4. Identifiants → Créer un ID client OAuth → Android :\n" +
                    "   • Nom du package : com.orphee.player\n" +
                    "   • SHA-1 : 1D:46:56:C9:12:B5:6C:E3:A6:6E:ED:34:B2:1C:E6:7F:B2:F6:86:4A\n" +
                    "5. Reviens ici et touche « Connecter Google Drive ». Google affichera « application non validée » : c'est normal en mode test, continue.",
                style = PixelType.bodySmall, color = p.textDim,
                modifier = Modifier.fillMaxWidth().pixelBox(p.surfaceHigh).padding(10.dp),
            )
            Spacer(Modifier.height(40.dp))
        }
    }

    // ---- Sauvegarde : confirmation ----
    if (confirmBackup) AlertDialog(
        onDismissRequest = { confirmBackup = false },
        containerColor = p.surface,
        title = { Text("SAUVEGARDER ?", style = PixelType.title, color = p.text) },
        text = {
            Text("Une nouvelle sauvegarde sera envoyée dans Mon Drive${s.driveRootPath ?: ""}/" +
                "${com.orphee.player.drive.BackupManager.FOLDER_NAME}. Les sauvegardes précédentes sont conservées.",
                style = PixelType.body, color = p.textDim)
        },
        confirmButton = {
            PixelTextButton("Sauvegarder", {
                confirmBackup = false
                backupMsg = "Sauvegarde en cours…"
                scope.launch {
                    backupMsg = runCatching { c.backup.backup() }.fold(
                        { "Sauvegarde envoyée : $it" }, { "Échec de la sauvegarde : ${it.message?.take(150)}" })
                }
            }, icon = PixelIcons.Check)
        },
        dismissButton = { PixelTextButton("Annuler", { confirmBackup = false }) },
    )

    // ---- Restauration : choix de la sauvegarde ----
    if (choosingBackup) {
        var files by remember { mutableStateOf<List<com.orphee.player.drive.DriveFileItem>?>(null) }
        var err by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(Unit) { runCatching { c.backup.list() }.onSuccess { files = it }.onFailure { err = it.message } }
        AlertDialog(
            onDismissRequest = { choosingBackup = false },
            containerColor = p.surface,
            title = { Text("CHOISIR UNE SAUVEGARDE", style = PixelType.title, color = p.text) },
            text = {
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    val list = files
                    when {
                        err != null -> item { Text("Erreur : $err", style = PixelType.bodySmall, color = p.accent) }
                        list == null -> item { Text("Chargement…", style = PixelType.body, color = p.textDim) }
                        list.isEmpty() -> item { Text("Aucune sauvegarde trouvée.", style = PixelType.body, color = p.textDim) }
                        else -> items(list, key = { it.id }) { f ->
                            Column(Modifier.fillMaxWidth().clickable { toRestore = f; choosingBackup = false }.padding(vertical = 10.dp)) {
                                OneLine(f.name.removePrefix("orphee-sauvegarde-").removeSuffix(".json").replace('_', ' '), PixelType.body, p.text)
                                Text("${f.size / 1024} Ko", style = PixelType.small, color = p.textDim)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { PixelTextButton("Annuler", { choosingBackup = false }) },
        )
    }

    // ---- Restauration : double confirmation ----
    toRestore?.let { f ->
        var understood by remember(f.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { toRestore = null },
            containerColor = p.surface,
            title = { Text("RESTAURER ?", style = PixelType.title, color = p.accent) },
            text = {
                Column {
                    Text("Sauvegarde : ${f.name}", style = PixelType.bodySmall, color = p.text)
                    Spacer(Modifier.height(8.dp))
                    Text("Tes playlists, corrections, historique, propositions et réglages ACTUELS seront remplacés " +
                        "par ceux de la sauvegarde. Tes fichiers de musique ne sont pas touchés. " +
                        "Une copie de l'état actuel est gardée dans l'app par sécurité.",
                        style = PixelType.body, color = p.textDim)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth().clickable { understood = !understood }, verticalAlignment = Alignment.CenterVertically) {
                        SelectBox(understood)
                        Spacer(Modifier.width(10.dp))
                        Text("Je comprends que mes données actuelles seront remplacées", style = PixelType.bodySmall, color = p.text)
                    }
                }
            },
            confirmButton = {
                PixelButton({
                    if (!understood) return@PixelButton
                    toRestore = null
                    backupMsg = "Restauration en cours…"
                    scope.launch {
                        backupMsg = runCatching { c.backup.restore(f) }.fold(
                            { r -> "Restauré : ${r.playlists} playlists, ${r.corrections} corrections, ${r.history} écoutes" +
                                if (r.missing > 0) " · ${r.missing} titre(s) introuvable(s) sur ce téléphone" else "" },
                            { "Échec de la restauration : ${it.message?.take(150)}" })
                    }
                }, enabled = understood, selected = understood) { fg ->
                    Text("RESTAURER", style = PixelType.label, color = fg)
                }
            },
            dismissButton = { PixelTextButton("Annuler", { toRestore = null }) },
        )
    }

    if (picking) DriveFolderPicker(
        onDismiss = { picking = false },
        onPick = { id, path -> scope.launch { c.settings.setDriveRoot(id, path) }; picking = false },
    )
}

/** Explorateur de dossiers du Drive : naviguer, créer un dossier, choisir le dossier courant. */
@Composable
private fun DriveFolderPicker(onDismiss: () -> Unit, onPick: (String, String) -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    // pile de navigation : (id, nom)
    var stack by remember { mutableStateOf(listOf(DriveApi.ROOT to "Mon Drive")) }
    var folders by remember { mutableStateOf<List<DriveFolder>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    val currentId = stack.last().first
    val currentPath = stack.drop(1).joinToString("") { "/" + it.second }

    LaunchedEffect(currentId, reload) {
        folders = null; error = null
        runCatching { withContext(Dispatchers.IO) { c.drive.api().listFolders(currentId) } }
            .onSuccess { folders = it }
            .onFailure { error = it.message?.take(200) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("Mon Drive$currentPath", style = PixelType.label, color = p.text, maxLines = 2) },
        text = {
            Column {
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    if (stack.size > 1) item {
                        Row(Modifier.fillMaxWidth().clickable { stack = stack.dropLast(1) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            PixelIcon(PixelIcons.Back, size = 14.dp, tint = p.textDim)
                            Spacer(Modifier.width(10.dp))
                            Text("..", style = PixelType.body, color = p.textDim)
                        }
                    }
                    val list = folders
                    when {
                        error != null -> item { Text("Erreur : $error", style = PixelType.bodySmall, color = p.accent) }
                        list == null -> item { Text("Chargement…", style = PixelType.body, color = p.textDim) }
                        list.isEmpty() -> item { Text("Aucun sous-dossier.", style = PixelType.body, color = p.textDim) }
                        else -> items(list, key = { it.id }) { f ->
                            Row(Modifier.fillMaxWidth().clickable { stack = stack + (f.id to f.name) }.padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                PixelIcon(PixelIcons.Folder, size = 16.dp, tint = p.accent)
                                Spacer(Modifier.width(10.dp))
                                OneLine(f.name, PixelType.body, p.text)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PixelTextField(newName, { newName = it }, "Nouveau dossier", Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    PixelTextButton("Créer", {
                        val name = newName.trim()
                        if (name.isNotEmpty()) scope.launch {
                            runCatching { withContext(Dispatchers.IO) { c.drive.api().createFolder(name, currentId) } }
                                .onSuccess { f -> newName = ""; stack = stack + (f.id to f.name) }
                                .onFailure { error = it.message?.take(200) }
                        }
                    })
                }
            }
        },
        confirmButton = { PixelTextButton("Choisir ce dossier", { onPick(currentId, currentPath) }, icon = PixelIcons.Check) },
        dismissButton = { PixelTextButton("Annuler", onDismiss) },
    )
}

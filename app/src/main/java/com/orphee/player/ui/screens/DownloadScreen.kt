package com.orphee.player.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.data.DlLayout
import com.orphee.player.data.formatDuration
import com.orphee.player.download.DownloadJob
import com.orphee.player.download.EngineState
import com.orphee.player.download.JobStatus
import com.orphee.player.download.SearchOutcome
import com.orphee.player.download.SearchResult
import com.orphee.player.download.TrackMeta
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.Nav
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelIcon
import com.orphee.player.ui.components.PixelIconButton
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.components.SectionTitle
import com.orphee.player.ui.components.pixelBox
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.launch

private enum class DlTab { SEARCH, ARTIST, DISCOVER, QUEUE, OPTIONS }

@Composable
fun DownloadScreen(nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val dl = c.downloader
    val engine by dl.engine.collectAsStateWithLifecycle()
    val jobs by dl.jobs.collectAsStateWithLifecycle()
    val shared by dl.sharedUrl.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var tab by rememberSaveable { mutableStateOf(DlTab.SEARCH) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<SearchOutcome?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    // résultat en cours d'édition des métadonnées
    var editing by remember { mutableStateOf<Pair<SearchResult, TrackMeta?>?>(null) }
    var batch by remember { mutableStateOf<SearchOutcome?>(null) }
    var imported by remember { mutableStateOf<com.orphee.player.download.ImportedList?>(null) }
    var confirmImport by remember { mutableStateOf(false) }
    // titres à retirer de la liste affichée (confirmation)
    var removing by remember { mutableStateOf<List<SearchResult>?>(null) }

    LaunchedEffect(Unit) { if (dl.ensureReady()) dl.autoUpdateIfDue() }

    fun runSearch() {
        if (query.isBlank()) return
        searching = true; error = null; outcome = null; imported = null
        if (com.orphee.player.download.PlaylistImporter.isSupported(query)) {
            scope.launch {
                runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.orphee.player.download.PlaylistImporter.load(query) } }
                    .onSuccess { imported = it }
                    .onFailure { error = it.message ?: "Import impossible" }
                searching = false
            }
            return
        }
        scope.launch {
            dl.search(query).fold(
                onSuccess = { outcome = it },
                onFailure = { error = it.message?.lines()?.lastOrNull { l -> l.isNotBlank() } ?: "Erreur" },
            )
            searching = false
        }
    }

    /** Lien playlist Orphée pour un résultat issu d'une playlist YouTube (position = ordre d'origine). */
    fun linkFor(o: SearchOutcome?, r: SearchResult): com.orphee.player.download.PlaylistLink? {
        o ?: return null
        val id = dl.playlistFor(o) ?: return null
        return com.orphee.player.download.PlaylistLink(id, o.playlistTitle ?: "", o.results.indexOf(r))
    }

    fun pick(r: SearchResult) {
        val playlist = outcome?.playlistTitle
        if (!settings.dlAskMetadata) {
            dl.enqueue(r.url, r.title, null, playlist, linkFor(outcome, r))
            return
        }
        editing = r to null
        scope.launch {
            val meta = dl.guess(r.url, playlist).getOrNull()
                ?: TrackMeta(r.title, r.channel.ifBlank { "Artiste inconnu" }, playlist ?: "Singles", "Sans genre")
            if (editing?.first == r) editing = r to meta
        }
    }

    LaunchedEffect(shared) {
        shared?.let { query = it; dl.sharedUrl.value = null; tab = DlTab.SEARCH; runSearch() }
    }

    Column(Modifier.fillMaxSize().background(p.background)) {
        ScreenHeader("Télécharger", nav::back)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PixelTextButton("Chercher", { tab = DlTab.SEARCH }, selected = tab == DlTab.SEARCH, icon = PixelIcons.Search)
            PixelTextButton("Artiste", { tab = DlTab.ARTIST }, selected = tab == DlTab.ARTIST, icon = PixelIcons.Person)
            PixelTextButton("Découvrir", { tab = DlTab.DISCOVER }, selected = tab == DlTab.DISCOVER, icon = PixelIcons.Disc)
            val active = jobs.count { !it.finished }
            PixelTextButton(if (active > 0) "File ($active)" else "File", { tab = DlTab.QUEUE }, selected = tab == DlTab.QUEUE, icon = PixelIcons.Queue)
            PixelTextButton("Options", { tab = DlTab.OPTIONS }, selected = tab == DlTab.OPTIONS, icon = PixelIcons.Settings)
        }
        EngineLine(engine)

        when (tab) {
            DlTab.SEARCH -> Column(Modifier.fillMaxSize()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = PixelType.body.copy(color = p.text),
                        placeholder = { Text("Recherche ou lien YouTube", style = PixelType.body, color = p.textDim) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                        modifier = Modifier.weight(1f).pixelBox(p.textDim, p.surface).padding(2.dp),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = p.surface, unfocusedContainerColor = p.surface,
                            focusedIndicatorColor = p.surface, unfocusedIndicatorColor = p.surface, cursorColor = p.accent,
                        ),
                    )
                    PixelIconButton(PixelIcons.Search, ::runSearch, size = 20.dp, enabled = !searching)
                }
                when {
                    searching -> EmptyState("Recherche…", PixelIcons.Refresh, mascot = true)
                    error != null -> Column(Modifier.padding(16.dp)) {
                        Text("Erreur : $error", style = PixelType.body, color = p.accent)
                        Spacer(Modifier.height(8.dp))
                        PixelTextButton("Mettre à jour yt-dlp", { dl.updateEngine() }, icon = PixelIcons.Refresh)
                    }
                    imported != null -> ImportPreview(imported!!) { confirmImport = true }
                    outcome == null -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        com.orphee.player.ui.components.Mascot(96.dp, Modifier.padding(top = 24.dp))
                        Text(
                        "Tape une recherche, colle un lien YouTube (vidéo ou playlist) ou un lien de playlist / album Spotify ou Deezer, " +
                            "ou partage depuis ces apps vers Orphée.\n\n" +
                            "Ne télécharge que des contenus que tu as le droit de copier.",
                        style = PixelType.bodySmall, color = p.textDim, modifier = Modifier.padding(16.dp),
                    )
                    }
                    else -> {
                        val o = outcome!!
                        LazyColumn(Modifier.fillMaxSize()) {
                            if (o.playlistTitle != null) item {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        OneLine(o.playlistTitle, PixelType.title, p.text)
                                        Text("${o.results.size} titres · album = nom de la playlist",
                                            style = PixelType.bodySmall, color = p.textDim)
                                    }
                                    PixelTextButton("Tout", { batch = o }, icon = PixelIcons.Download)
                                }
                            }
                            if (o.results.size > 1) item {
                                Column(Modifier.padding(horizontal = 16.dp)) {
                                    Text("Glisse un titre vers la gauche ou la droite pour le retirer de la liste.",
                                        style = PixelType.small, color = p.textDim)
                                    val dead = o.results.filter { it.unavailable }
                                    if (dead.isNotEmpty()) PixelTextButton("Retirer les ${dead.size} indisponible(s)",
                                        { removing = dead }, icon = PixelIcons.Trash, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
                                }
                            }
                            items(o.results, key = { it.url }) { r ->
                                val queued = jobs.any { it.url == r.url && it.status != JobStatus.CANCELED && it.status != JobStatus.ERROR }
                                SwipeRemove(onRemove = { removing = listOf(r) }) {
                                Row(
                                    Modifier.fillMaxWidth().background(p.background).clickable(enabled = !queued && !r.unavailable) { pick(r) }
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    PixelIcon(PixelIcons.Note, size = 18.dp, tint = p.accent)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        OneLine(r.title, PixelType.body, if (r.unavailable) p.textDim else p.text)
                                        OneLine(
                                            listOf(r.channel, if (r.durationSec > 0) formatDuration(r.durationSec * 1000L) else "")
                                                .filter { it.isNotBlank() }.joinToString(" · "),
                                            PixelType.bodySmall, p.textDim,
                                        )
                                    }
                                    PixelIcon(if (queued) PixelIcons.Check else PixelIcons.Download, size = 18.dp, tint = if (queued) p.accent else p.text)
                                }
                                }
                            }
                        }
                    }
                }
            }
            DlTab.ARTIST -> ArtistTab(onQueued = {})
            DlTab.DISCOVER -> DiscoverTab()
            DlTab.QUEUE -> QueueTab(jobs)
            DlTab.OPTIONS -> OptionsTab { nav.open(com.orphee.player.ui.Routes.DRIVE) }
        }
    }

    if (confirmImport) imported?.let { list ->
        AlertDialog(
            onDismissRequest = { confirmImport = false },
            containerColor = p.surface,
            title = { Text("IMPORTER ${list.tracks.size} TITRES ?", style = PixelType.title, color = p.text) },
            text = {
                Text("« ${list.name} » (${list.source}) : chaque titre sera cherché sur YouTube puis converti en MP3, " +
                    "rangé sous son artiste et son album d'origine" +
                    ". Compte environ 30 s à 1 min par titre. Le résultat YouTube peut parfois être une autre version du morceau.",
                    style = PixelType.body, color = p.textDim)
            },
            confirmButton = {
                PixelTextButton("Importer", {
                    dl.importList(list)
                    confirmImport = false
                    imported = null
                    tab = DlTab.QUEUE
                }, icon = PixelIcons.Download)
            },
            dismissButton = { PixelTextButton("Annuler", { confirmImport = false }) },
        )
    }

    batch?.let { o ->
        val suggested = o.playlistChannel
            ?: o.results.map { it.channel.removeSuffix(" - Topic") }.filter { it.isNotBlank() }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            ?: o.playlistTitle.orEmpty()
        PlaylistBatchDialog(
            playlistTitle = o.playlistTitle.orEmpty(),
            count = o.results.count { !it.unavailable },
            suggestedArtist = suggested,
            onDismiss = { batch = null },
        ) { artist, album ->
            o.results.filterNot { it.unavailable }.forEach { r -> dl.enqueue(r.url, r.title, null, album, linkFor(o, r), forcedArtist = artist) }
            batch = null
            tab = DlTab.QUEUE
        }
    }

    removing?.let { list ->
        AlertDialog(
            onDismissRequest = { removing = null },
            containerColor = p.surface,
            title = { Text(if (list.size == 1) "RETIRER CE TITRE ?" else "RETIRER ${list.size} TITRES ?", style = PixelType.title, color = p.accent) },
            text = {
                Text((if (list.size == 1) "« ${list[0].title} »\n\n" else "") +
                    "Retiré de cette liste : il ne sera pas téléchargé avec « Tout ». Rien n'est supprimé sur YouTube.",
                    style = PixelType.body, color = p.textDim)
            },
            confirmButton = {
                PixelTextButton("Retirer", {
                    val gone = list.map { it.url }.toSet()
                    outcome = outcome?.let { o -> o.copy(results = o.results.filter { it.url !in gone }) }
                    removing = null
                }, icon = PixelIcons.Trash, selected = true)
            },
            dismissButton = { PixelTextButton("Annuler", { removing = null }) },
        )
    }

    editing?.let { (r, meta) ->
        MetaDialog(r, meta, onDismiss = { editing = null }) { m ->
            dl.enqueue(r.url, r.title, m, playlist = linkFor(outcome, r))
            editing = null
        }
    }
}

@Composable
private fun EngineLine(engine: EngineState) {
    val p = LocalPalette.current
    val text = when (engine) {
        EngineState.Idle, EngineState.Initializing -> "Démarrage du moteur yt-dlp…"
        is EngineState.Ready -> "yt-dlp ${engine.version ?: ""} prêt"
        is EngineState.Failed -> "Moteur en erreur : ${engine.message}"
    }
    Text(text, style = PixelType.small, color = if (engine is EngineState.Failed) p.accent else p.textDim,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
}

@Composable
private fun QueueTab(jobs: List<DownloadJob>) {
    val dl = LocalContainer.current.downloader
    val p = LocalPalette.current
    if (jobs.isEmpty()) { EmptyState("Aucun téléchargement.", PixelIcons.Download, art = com.orphee.player.R.drawable.pl_empty_download); return }
    val paused by dl.paused.collectAsStateWithLifecycle()
    var confirmStop by remember { mutableStateOf(false) }
    var confirmClearErrors by remember { mutableStateOf(false) }
    val pending = jobs.count { !it.finished }
    LazyColumn(Modifier.fillMaxSize()) {
        if (pending > 0) item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                val waitingNet by dl.waitingNetwork.collectAsStateWithLifecycle()
                Text(
                    when {
                        paused -> "En pause · $pending titre(s) en attente"
                        waitingNet -> "Pas d'Internet · reprise automatique au retour du réseau ($pending en attente)"
                        else -> "$pending titre(s) en cours ou en attente"
                    },
                    style = PixelType.small, color = if (paused || waitingNet) p.accent else p.textDim,
                )
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (paused) PixelTextButton("Reprendre", { dl.resumeAll() }, icon = PixelIcons.Play, selected = true)
                    else PixelTextButton("Tout mettre en pause", { dl.pauseAll() }, icon = PixelIcons.Pause)
                    PixelTextButton("Tout arrêter", { confirmStop = true }, icon = PixelIcons.Close)
                }
            }
        }
        val errors = jobs.count { it.status == JobStatus.ERROR }
        val done = jobs.count { it.status == JobStatus.DONE }
        if (errors > 0 || done > 0) item {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (errors > 0) PixelTextButton("Réessayer les erreurs ($errors)", { dl.retryErrors() }, icon = PixelIcons.Refresh, selected = true)
                if (errors > 0) PixelTextButton("Supprimer les erreurs ($errors)", { confirmClearErrors = true }, icon = PixelIcons.Trash)
                if (done > 0) PixelTextButton("Effacer les terminés ($done)", { dl.clearFinished() }, icon = PixelIcons.Close)
            }
        }
        item {
            val skipped by dl.skippedLong.collectAsStateWithLifecycle()
            val maxMin = LocalContainer.current.settings.settings.collectAsStateWithLifecycle().value.dlMaxMinutes
            if (skipped > 0 && maxMin > 0) Text("$skipped vidéo(s) de plus de $maxMin min ignorée(s) (albums en un seul fichier). Réglable dans Options.",
                style = PixelType.small, color = p.accent, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
            Text("Glisse un titre → pour le relancer, ← pour le retirer de la liste.",
                style = PixelType.small, color = p.textDim, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        }
        items(jobs, key = { it.id }) { j -> SwipeJob(j) }
    }
    if (confirmClearErrors) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmClearErrors = false },
        containerColor = p.surface,
        title = { Text("SUPPRIMER LES ERREURS ?", style = PixelType.title, color = p.accent) },
        text = {
            Text("Les ${jobs.count { it.status == JobStatus.ERROR }} titre(s) en erreur seront retirés de la file. " +
                "Aucun fichier n'est supprimé ; tu pourras toujours les relancer depuis YouTube.",
                style = PixelType.body, color = p.textDim)
        },
        confirmButton = { PixelTextButton("Supprimer", { dl.clearErrors(); confirmClearErrors = false }, icon = PixelIcons.Trash, selected = true) },
        dismissButton = { PixelTextButton("Annuler", { confirmClearErrors = false }) },
    )
    if (confirmStop) StopAllDialog(pending, { confirmStop = false }) { dl.cancelAll(); confirmStop = false }
}

@Composable
private fun StopAllDialog(count: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val p = LocalPalette.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("TOUT ARRÊTER ?", style = PixelType.title, color = p.accent) },
        text = {
            Text("Les $count téléchargement(s) en cours ou en attente seront annulés. " +
                "Les titres déjà terminés sont conservés. Tu pourras relancer chaque titre à la main.",
                style = PixelType.body, color = p.text)
        },
        confirmButton = { PixelTextButton("Oui, tout arrêter", onConfirm, selected = true) },
        dismissButton = { PixelTextButton("Annuler", onDismiss) },
    )
}

/** Ligne de résultat : glisser dans un sens ou l'autre = demander à la retirer (jamais sans confirmation). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SwipeRemove(onRemove: () -> Unit, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    val state = androidx.compose.material3.rememberSwipeToDismissBoxState(
        confirmValueChange = { v ->
            if (v != androidx.compose.material3.SwipeToDismissBoxValue.Settled) onRemove()
            false
        },
        positionalThreshold = { it * 0.35f },
    )
    androidx.compose.material3.SwipeToDismissBox(
        state = state,
        backgroundContent = {
            val dir = state.dismissDirection
            if (dir != androidx.compose.material3.SwipeToDismissBoxValue.Settled) Row(
                Modifier.fillMaxSize().background(p.surfaceHigh).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (dir == androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd) Arrangement.Start else Arrangement.End,
            ) {
                PixelIcon(PixelIcons.Trash, size = 16.dp, tint = p.accent)
                Spacer(Modifier.width(10.dp))
                Text("RETIRER", style = PixelType.title, color = p.accent)
            }
        },
    ) { content() }
}

/** Carte de la file : glisser → = relancer, ← = retirer de la liste (toujours avec confirmation). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SwipeJob(j: DownloadJob) {
    val dl = LocalContainer.current.downloader
    val p = LocalPalette.current
    val canRetry = j.status == JobStatus.ERROR || j.status == JobStatus.CANCELED || j.status == JobStatus.DONE
    var pending by remember { mutableStateOf<Boolean?>(null) } // true = relancer, false = retirer
    val state = androidx.compose.material3.rememberSwipeToDismissBoxState(
        confirmValueChange = { v ->
            when (v) {
                androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd -> if (canRetry) pending = true
                androidx.compose.material3.SwipeToDismissBoxValue.EndToStart -> pending = false
                else -> {}
            }
            false
        },
        positionalThreshold = { it * 0.4f },
    )
    androidx.compose.material3.SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = canRetry,
        backgroundContent = {
            val dir = state.dismissDirection
            val retry = dir == androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd
            if (dir != androidx.compose.material3.SwipeToDismissBoxValue.Settled) Row(
                Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp)
                    .background(if (retry) p.accent else p.surfaceHigh).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (retry) Arrangement.Start else Arrangement.End,
            ) {
                val fg = if (retry) p.onAccent else p.text
                PixelIcon(if (retry) PixelIcons.Refresh else PixelIcons.Trash, size = 16.dp, tint = fg)
                Spacer(Modifier.width(10.dp))
                Text(if (retry) "RELANCER" else "RETIRER", style = PixelType.title, color = fg)
            }
        },
    ) { Box(Modifier.background(p.background)) { JobCard(j) } }
    pending?.let { retry ->
        val name = j.meta?.title ?: j.displayTitle
        val running = !j.finished && j.status != JobStatus.QUEUED
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = p.surface,
            title = { Text(if (retry) "RELANCER ?" else "RETIRER ?", style = PixelType.title, color = if (retry) p.text else p.accent) },
            text = {
                Text("« $name »\n\n" + when {
                    retry -> "Le titre est remis dans la file et retéléchargé."
                    running -> "Le téléchargement en cours est arrêté et le titre retiré de la file."
                    else -> "Le titre est retiré de la file. Un fichier déjà téléchargé reste dans ta bibliothèque."
                }, style = PixelType.body, color = p.textDim)
            },
            confirmButton = {
                PixelTextButton(if (retry) "Relancer" else "Retirer", {
                    if (retry) dl.retry(j.id) else dl.remove(j.id)
                    pending = null
                }, icon = if (retry) PixelIcons.Refresh else PixelIcons.Trash, selected = true)
            },
            dismissButton = { PixelTextButton("Annuler", { pending = null }) },
        )
    }
}

@Composable
private fun JobCard(j: DownloadJob) {
    val dl = LocalContainer.current.downloader
    val p = LocalPalette.current
    // étape atteinte au moment de l'échec : déduite du dernier statut connu (message) — sinon la première
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .pixelBox(if (j.status == JobStatus.ERROR) p.accent else p.surfaceHigh, p.surface).padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                OneLine(j.meta?.title ?: j.displayTitle, PixelType.body, p.text)
                OneLine(
                    j.meta?.let { "${it.artist} · ${it.album} · ${it.genre}" } ?: "Métadonnées auto",
                    PixelType.bodySmall, p.textDim,
                )
            }
            when {
                j.status == JobStatus.ERROR || j.status == JobStatus.CANCELED ->
                    PixelIconButton(PixelIcons.Refresh, { dl.retry(j.id) }, size = 14.dp)
                !j.finished -> PixelIconButton(PixelIcons.Close, { dl.cancel(j.id) }, size = 12.dp, tint = p.textDim)
                else -> PixelIcon(PixelIcons.Check, size = 16.dp, tint = p.accent)
            }
        }
        if (j.status != JobStatus.CANCELED) StageStepper(j)
        val running = !j.finished && j.status != JobStatus.QUEUED
        val elapsed = rememberElapsed(j.stageStartedAt, running)
        val label = when (j.status) {
            JobStatus.DOWNLOADING -> "${j.status.label} ${(j.progress * 100).toInt()}% · $elapsed"
            JobStatus.QUEUED, JobStatus.DONE, JobStatus.ERROR, JobStatus.CANCELED -> j.status.label
            else -> "${j.status.label}… $elapsed"
        }
        Text(label + (j.message?.let { " — $it" } ?: ""), style = PixelType.bodySmall,
            color = if (j.status == JobStatus.ERROR) p.accent else p.textDim, modifier = Modifier.padding(top = 4.dp))
        if (running) StageBar(j)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionsTab(navToDrive: () -> Unit) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val s by c.settings.settings.collectAsStateWithLifecycle()
    val updating by c.downloader.updating.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            scope.launch {
                c.settings.setDlFolder(uri.toString())
                // le dossier cible est ajouté à la bibliothèque
                treeToFolder(uri)?.let { f -> if (!s.scanAll && s.folders.none { f.relativePath.startsWith(it.relativePath) && f.volume == it.volume }) c.settings.addFolder(f) }
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        SectionTitle("Dossier cible")
        Text(
            s.dlFolderUri?.let { folderLabel(Uri.parse(it)) } ?: "Interne / Music/Orphee (par défaut)",
            style = PixelType.body, color = p.text,
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PixelTextButton("Choisir", { picker.launch(null) }, icon = PixelIcons.Folder)
            if (s.dlFolderUri != null) PixelTextButton("Par défaut", { scope.launch { c.settings.setDlFolder(null) } })
        }

        SectionTitle("Classement automatique", Modifier.padding(top = 14.dp))
        Choices(DlLayout.entries.toList(), s.dlLayout, { it.label }) { v -> scope.launch { c.settings.setDlLayout(v) } }
        Text("Les tags MP3 (titre, artiste, album, style, année, pochette) sont écrits dans tous les cas : la bibliothèque classe aussi par album, artiste et style.",
            style = PixelType.bodySmall, color = p.textDim, modifier = Modifier.padding(top = 6.dp))

        SectionTitle("Égalisation du volume", Modifier.padding(top = 14.dp))
        Choices(listOf(-14, -16, -11, 0), s.dlLoudness, {
            when (it) { -14 -> "-14 LUFS (standard)"; -16 -> "-16 (doux)"; -11 -> "-11 (fort)"; else -> "Désactivée" }
        }) { v -> scope.launch { c.settings.setDlLoudness(v) } }
        Text("Chaque MP3 est normalisé (EBU R128, filtre loudnorm de ffmpeg) à l'enregistrement : tous les titres sonnent au même niveau.",
            style = PixelType.bodySmall, color = p.textDim, modifier = Modifier.padding(top = 6.dp))

        SectionTitle("Métadonnées", Modifier.padding(top = 14.dp))
        ToggleRow("Vérifier avant de télécharger", "Corrige titre / artiste / album / style", s.dlAskMetadata) { v ->
            scope.launch { c.settings.setDlAsk(v) }
        }

        SectionTitle("Google Drive", Modifier.padding(top = 14.dp))
        Text(s.driveRootPath?.let { "Dossier : Mon Drive$it" } ?: "Non configuré", style = PixelType.body, color = p.text)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PixelTextButton("Réglages Drive", { navToDrive() }, icon = PixelIcons.Settings)
            if (s.driveRootId != null) PixelTextButton("Envoyer sur le Drive", { c.drive.startSync() }, icon = PixelIcons.Download)
        }

        SectionTitle("Paroles", Modifier.padding(top = 14.dp))
        ToggleRow("Intégrer les paroles aux MP3", "Recherche LRCLIB à la conversion ; texte + version synchronisée dans le fichier", s.dlEmbedLyrics) { v ->
            scope.launch { c.settings.setDlEmbedLyrics(v) }
        }

        SectionTitle("Style musical", Modifier.padding(top = 14.dp))
        ToggleRow("Recherche en ligne du style", "Si YouTube ne le donne pas : iTunes puis Deezer (artiste + titre envoyés)", s.dlOnlineGenre) { v ->
            scope.launch { c.settings.setDlOnlineGenre(v) }
        }
        Text("Ordre de détection : tag YouTube → style de l'artiste dans ta bibliothèque → hashtags / tags de la vidéo (#metalcore…) → iTunes → Deezer.",
            style = PixelType.bodySmall, color = p.textDim, modifier = Modifier.padding(top = 4.dp))


        SectionTitle("Moteur yt-dlp", Modifier.padding(top = 14.dp))
        val engine by c.downloader.engine.collectAsStateWithLifecycle()
        val updateMsg by c.downloader.updateMessage.collectAsStateWithLifecycle()
        Text(
            "Version : " + when (val e = engine) {
                is EngineState.Ready -> e.version ?: "?"
                is EngineState.Failed -> "erreur"
                else -> "chargement…"
            },
            style = PixelType.body, color = p.text,
        )
        Text(
            "Dernière vérification : " + if (s.dlLastUpdate == 0L) "jamais"
            else java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                .format(java.util.Date(s.dlLastUpdate)),
            style = PixelType.bodySmall, color = p.textDim,
        )
        Spacer(Modifier.height(8.dp))
        Choices(listOf("stable", "nightly"), s.dlChannel, { if (it == "stable") "Stable" else "Nightly (plus récent)" }) { v ->
            scope.launch { c.settings.setDlChannel(v) }
        }
        ToggleRow("Mise à jour automatique", "Vérifie chaque semaine à l'ouverture", s.dlAutoUpdate) { v ->
            scope.launch { c.settings.setDlAutoUpdate(v) }
        }
        PixelTextButton(if (updating) "Mise à jour…" else "Mettre à jour maintenant", { c.downloader.updateEngine() }, icon = PixelIcons.Refresh)
        if (updating) {
            Spacer(Modifier.height(6.dp))
            StageBar(DownloadJob("update", "", "", null, status = JobStatus.CONVERTING))
        }
        updateMsg?.let { Text(it, style = PixelType.body, color = if (it.startsWith("Échec")) p.accent else p.text, modifier = Modifier.padding(top = 6.dp)) }
        Text("YouTube change régulièrement : en cas d'échec des téléchargements, mets à jour (ou essaie le canal Nightly).",
            style = PixelType.bodySmall, color = p.textDim, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(40.dp))
    }
}

private fun folderLabel(uri: Uri): String {
    val f = treeToFolder(uri) ?: return uri.toString()
    return f.label.ifEmpty { "Racine" }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetaDialog(result: SearchResult, initial: TrackMeta?, onDismiss: () -> Unit, onConfirm: (TrackMeta) -> Unit) {
    val p = LocalPalette.current
    val library by LocalContainer.current.music.library.collectAsStateWithLifecycle()
    var title by remember(initial) { mutableStateOf(initial?.title.orEmpty()) }
    var artist by remember(initial) { mutableStateOf(initial?.artist.orEmpty()) }
    var album by remember(initial) { mutableStateOf(initial?.album.orEmpty()) }
    var genre by remember(initial) { mutableStateOf(initial?.genre.orEmpty()) }
    var year by remember(initial) { mutableStateOf(initial?.year?.toString().orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface,
        title = { Text("TÉLÉCHARGER", style = PixelType.title, color = p.text) },
        text = {
            if (initial == null) {
                Column {
                    OneLine(result.title, PixelType.body, p.text)
                    Spacer(Modifier.height(8.dp))
                    Text("Analyse des métadonnées…", style = PixelType.body, color = p.textDim)
                }
            } else {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Field("Titre", title) { title = it }
                    Field("Artiste", artist) { artist = it }
                    Field("Album", album) { album = it }
                    Field("Style", genre) { genre = it }
                    val suggestions = library.genres.sortedByDescending { it.tracks.size }.map { it.name }
                        .filter { it != "Sans genre" }.take(8)
                    if (suggestions.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        suggestions.forEach { g -> PixelTextButton(g, { genre = g }, selected = g == genre) }
                    }
                    Field("Année", year) { year = it.filter(Char::isDigit).take(4) }
                }
            }
        },
        confirmButton = {
            PixelTextButton("Télécharger", {
                if (initial != null) onConfirm(initial.copy(
                    title = title.trim().ifBlank { initial.title },
                    artist = artist.trim().ifBlank { initial.artist },
                    album = album.trim().ifBlank { "Singles" },
                    genre = genre.trim().ifBlank { "Sans genre" },
                    year = year.toIntOrNull(),
                ))
            }, icon = PixelIcons.Download)
        },
        dismissButton = { PixelTextButton("Annuler", onDismiss) },
    )
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    Column {
        Text(label, style = PixelType.small, color = p.textDim)
        PixelTextField(value, onChange, label)
    }
}



/** Aperçu d'une playlist / d'un album Spotify ou Deezer avant import. */
@Composable
private fun ImportPreview(list: com.orphee.player.download.ImportedList, onImport: () -> Unit) {
    val p = LocalPalette.current
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    OneLine(list.name, PixelType.title, p.text)
                    Text("${list.source} · ${if (list.isAlbum) "album" else "playlist"} · ${list.tracks.size} titres",
                        style = PixelType.bodySmall, color = p.textDim)
                }
                PixelTextButton("Importer", onImport, icon = PixelIcons.Download)
            }
        }
        items(list.tracks.withIndex().toList(), key = { it.index }) { (i, t) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", style = PixelType.label, color = p.textDim, modifier = Modifier.width(32.dp))
                Column(Modifier.weight(1f)) {
                    OneLine(t.title, PixelType.body, p.text)
                    OneLine(listOfNotNull(t.artist, t.album).joinToString(" · "), PixelType.bodySmall, p.textDim)
                }
                if (t.durationMs > 0) Text(formatDuration(t.durationMs), style = PixelType.small, color = p.textDim)
            }
        }
    }
}

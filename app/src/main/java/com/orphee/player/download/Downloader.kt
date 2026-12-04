package com.orphee.player.download

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.orphee.player.data.MusicRepository
import com.orphee.player.data.PlaylistRepository
import com.orphee.player.data.SettingsRepository
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class SearchResult(
    val url: String,
    val title: String,
    val channel: String,
    val durationSec: Int,
)

data class SearchOutcome(
    val results: List<SearchResult>,
    val playlistTitle: String?,
    val playlistUrl: String? = null,
    /** Chaîne qui publie la playlist (suggestion d'artiste commun). */
    val playlistChannel: String? = null,
)

/** Lien vers une playlist Orphée : position du titre dans la playlist YouTube d'origine. */
data class PlaylistLink(val playlistId: String, val name: String, val index: Int)

enum class JobStatus(val label: String) {
    QUEUED("En attente"),
    ANALYZING("Analyse"),
    DOWNLOADING("Téléchargement"),
    CONVERTING("Conversion + égalisation"),
    EMBEDDING("Pochette, tags, paroles"),
    SAVING("Enregistrement"),
    DONE("Terminé"),
    ERROR("Erreur"),
    CANCELED("Annulé"),
}

data class DownloadJob(
    val id: String,
    val url: String,
    val displayTitle: String,
    /** Métadonnées validées ; null = à deviner pendant le traitement. */
    val meta: TrackMeta?,
    val albumOverride: String? = null,
    val playlist: PlaylistLink? = null,
    /** Artiste commun imposé (conversion d'une playlist entière). */
    val forcedArtist: String? = null,
    /** Préfixer le titre par l'artiste détecté (playlists mélangées) ; non pour un album d'un seul artiste. */
    val keepOriginalArtist: Boolean = true,
    val status: JobStatus = JobStatus.QUEUED,
    val progress: Float = 0f,
    val message: String? = null,
    /** Début de l'étape en cours (pour afficher le temps écoulé). */
    val stageStartedAt: Long = System.currentTimeMillis(),
    /** Étape pendant laquelle l'erreur est survenue. */
    val failedStage: JobStatus? = null,
) {
    val finished get() = status == JobStatus.DONE || status == JobStatus.ERROR || status == JobStatus.CANCELED
}

sealed interface EngineState {
    data object Idle : EngineState
    data object Initializing : EngineState
    data class Ready(val version: String?) : EngineState
    data class Failed(val message: String) : EngineState
}

/**
 * Téléchargement YouTube → MP3 via yt-dlp + ffmpeg (bibliothèque youtubedl-android),
 * avec égalisation du volume (filtre loudnorm EBU R128) et rangement automatique.
 */
class Downloader(
    private val context: Context,
    private val settings: SettingsRepository,
    private val music: MusicRepository,
    private val playlists: PlaylistRepository,
    private val scope: CoroutineScope,
    private val lyrics: com.orphee.player.lyrics.LyricsRepository,
) {
    /** Titre terminé en attente d'apparaître dans MediaStore pour être ajouté à sa playlist. */
    private data class PendingLink(val link: PlaylistLink, val title: String, val artist: String, val savedAt: Long)
    private val pending = mutableListOf<PendingLink>()
    /** playlistId → (position YouTube → id du morceau). */
    private val resolved = HashMap<String, java.util.TreeMap<Int, Long>>()

    init {
        // Dès que la bibliothèque change, on rattache les nouveaux fichiers à leur playlist
        scope.launch { music.library.collect { resolveLinks(it) } }
    }

    private fun resolveLinks(lib: com.orphee.player.data.Library) = synchronized(pending) {
        if (pending.isEmpty()) return
        val touched = HashSet<String>()
        val it = pending.iterator()
        while (it.hasNext()) {
            val p = it.next()
            val track = lib.tracks.filter { t ->
                t.title.equals(p.title, ignoreCase = true) && t.artist.equals(p.artist, ignoreCase = true) &&
                    t.dateAdded * 1000 >= p.savedAt - 120_000
            }.maxByOrNull { t -> t.dateAdded } ?: continue
            resolved.getOrPut(p.link.playlistId) { java.util.TreeMap() }[p.link.index] = track.id
            touched += p.link.playlistId
            it.remove()
        }
        for (id in touched) {
            val ordered = resolved[id]?.values?.toList().orEmpty()
            val others = playlists.get(id)?.trackIds.orEmpty().filterNot { it in ordered }
            playlists.setTracks(id, ordered + others)
        }
    }

    /**
     * Import d'une playlist / d'un album Spotify ou Deezer : chaque titre est cherché sur YouTube
     * (« artiste titre audio ») et téléchargé avec les métadonnées d'origine, dans l'ordre.
     */
    fun importList(list: ImportedList) {
        val plId = if (settings.settings.value.dlCreatePlaylist) playlists.findOrCreateForSource(list.url, list.name) else null
        list.tracks.forEachIndexed { i, t ->
            val meta = TrackMeta(
                title = t.title, artist = t.artist, album = t.album.orEmpty(),
                genre = MetadataGuesser.UNKNOWN_GENRE,
                trackNumber = if (list.isAlbum) i + 1 else null,
            )
            enqueue(
                url = "ytsearch1:${t.artist} ${t.title} audio",
                title = "${t.artist} – ${t.title}",
                meta = meta,
                playlist = plId?.let { PlaylistLink(it, list.name, i) },
            )
        }
    }

    /**
     * Téléchargement d'un album choisi dans l'onglet Artiste : si la playlist YouTube a autant de titres
     * que l'album Deezer, on reprend les titres et numéros Deezer ; sinon artiste + album imposés.
     */
    private val albumsInFlight = java.util.Collections.synchronizedSet(HashSet<String>())

    private fun albumKey(artist: String, album: String) =
        (artist + "|" + album).lowercase().replace(Regex("[^\\p{L}0-9|]+"), "")

    /** Album déjà lancé pendant cette session ? (pour griser les boutons) */
    fun isAlbumQueued(artist: String, album: String) = albumKey(artist, album) in albumsInFlight

    /**
     * Téléchargement d'un album (onglet Artiste, Découvrir) : verrou par album — un second appui est ignoré.
     * Si la playlist YouTube a autant de titres que l'album Deezer, on reprend titres et numéros Deezer ;
     * sinon artiste + album imposés, sans préfixer les titres par la chaîne YouTube (souvent un label).
     * Renvoie false si l'album était déjà lancé.
     */
    fun downloadAlbum(youtubeUrl: String, artist: String, album: String, year: String?, deezerTracks: List<String>): Boolean {
        if (!albumsInFlight.add(albumKey(artist, album))) return false
        scope.launch {
            val outcome = search(youtubeUrl).getOrNull()
            if (outcome == null) { albumsInFlight.remove(albumKey(artist, album)); return@launch }
            val named = outcome.copy(playlistTitle = album)
            val plId = playlistFor(named)
            // association vidéo → titre Deezer par ressemblance des titres (jamais par position)
            val matches = matchTracks(named.results.map { it.title }, deezerTracks, artist)
            named.results.forEachIndexed { i, r ->
                val link = plId?.let { PlaylistLink(it, album, i) }
                val d = matches[i]
                if (d != null) enqueue(r.url, r.title, TrackMeta(deezerTracks[d], artist, album, MetadataGuesser.UNKNOWN_GENRE,
                    year?.toIntOrNull(), d + 1), playlist = link)
                else enqueue(r.url, r.title, null, albumOverride = album, playlist = link, forcedArtist = artist,
                    keepOriginalArtist = false)
            }
        }
        return true
    }

    /**
     * Pour chaque titre de vidéo, index du titre Deezer correspondant (ou null si aucun n'est assez proche).
     * Comparaison sur les mots, sans accents, après retrait de l'artiste et des mentions (Official Audio…).
     */
    private fun matchTracks(videoTitles: List<String>, deezer: List<String>, artist: String): List<Int?> {
        if (deezer.isEmpty()) return videoTitles.map { null }
        fun words(s: String): Set<String> {
            val n = java.text.Normalizer.normalize(MetadataGuesser.clean(s).lowercase(), java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ")
            val a = java.text.Normalizer.normalize(artist.lowercase(), java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").split(" ").filter { it.isNotBlank() }.toSet()
            return n.split(" ").filter { it.isNotBlank() && it !in a && it !in setOf("official", "audio", "video", "lyric", "lyrics", "hd", "topic") }.toSet()
        }
        val dz = deezer.map { words(it) }
        // tous les couples (vidéo, titre Deezer) notés, puis attribution gloutonne du meilleur score sans réutilisation
        val scored = ArrayList<Triple<Int, Int, Double>>()
        videoTitles.forEachIndexed { v, t ->
            val w = words(t)
            dz.forEachIndexed { d, dw ->
                if (w.isEmpty() || dw.isEmpty()) return@forEachIndexed
                val inter = (w intersect dw).size.toDouble()
                // part du titre Deezer retrouvée dans la vidéo (Jaccard pondéré vers le titre Deezer)
                val score = 0.7 * inter / dw.size + 0.3 * inter / (w union dw).size
                if (score >= 0.6) scored += Triple(v, d, score)
            }
        }
        val result = arrayOfNulls<Int>(videoTitles.size)
        val usedD = HashSet<Int>()
        scored.sortedByDescending { it.third }.forEach { (v, d, _) ->
            if (result[v] == null && d !in usedD) { result[v] = d; usedD += d }
        }
        return result.toList()
    }

    /** Prépare (ou retrouve) la playlist Orphée correspondant à une playlist YouTube. */
    fun playlistFor(outcome: SearchOutcome): String? {
        if (!settings.settings.value.dlCreatePlaylist) return null
        val title = outcome.playlistTitle ?: return null
        return playlists.findOrCreateForSource(outcome.playlistUrl ?: title, title)
    }

    private val _engine = MutableStateFlow<EngineState>(EngineState.Idle)
    val engine: StateFlow<EngineState> = _engine.asStateFlow()
    private val _updating = MutableStateFlow(false)
    val updating: StateFlow<Boolean> = _updating.asStateFlow()

    private val _jobs = MutableStateFlow<List<DownloadJob>>(emptyList())
    val jobs: StateFlow<List<DownloadJob>> = _jobs.asStateFlow()

    /** Appelé à chaque titre enregistré (animation Glyph). */
    @Volatile var onTrackDone: (() -> Unit)? = null

    /** Lien partagé depuis une autre app (YouTube → Partager → Orphée). */
    val sharedUrl = MutableStateFlow<String?>(null)

    private val initLock = Mutex()
    private val running = AtomicBoolean(false)
    private val saver = TrackSaver(context)
    private val workDir get() = File(context.cacheDir, "downloads").apply { mkdirs() }

    // ---------------- Moteur ----------------

    suspend fun ensureReady(): Boolean = initLock.withLock {
        if (_engine.value is EngineState.Ready) return true
        _engine.value = EngineState.Initializing
        return withContext(Dispatchers.IO) {
            runCatching {
                YoutubeDL.getInstance().init(context)
                FFmpeg.getInstance().init(context)
                YoutubeDL.getInstance().versionName(context)
            }.fold(
                onSuccess = { v -> _engine.value = EngineState.Ready(v); true },
                onFailure = { e ->
                    Log.e(TAG, "init", e)
                    _engine.value = EngineState.Failed(describe(e))
                    false
                },
            )
        }
    }

    private val _updateMessage = MutableStateFlow<String?>(null)
    /** Résultat de la dernière mise à jour, affiché dans l'interface. */
    val updateMessage: StateFlow<String?> = _updateMessage.asStateFlow()

    /** Met à jour yt-dlp (YouTube change souvent : à faire en cas d'erreur). */
    fun updateEngine(automatic: Boolean = false) {
        if (_updating.value) return
        scope.launch {
            _updating.value = true
            if (!automatic) _updateMessage.value = null
            if (ensureReady()) {
                val before = (engine.value as? EngineState.Ready)?.version
                val channel = if (settings.settings.value.dlChannel == "nightly") YoutubeDL.UpdateChannel._NIGHTLY
                else YoutubeDL.UpdateChannel._STABLE
                val result = withContext(Dispatchers.IO) {
                    runCatching { YoutubeDL.getInstance().updateYoutubeDL(context, channel) }
                }
                val after = withContext(Dispatchers.IO) { runCatching { YoutubeDL.getInstance().versionName(context) }.getOrNull() }
                _engine.value = EngineState.Ready(after)
                result.fold(
                    onSuccess = { status ->
                        settings.setDlLastUpdate(System.currentTimeMillis())
                        _updateMessage.value = when (status) {
                            YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Déjà à jour (${after ?: "?"})"
                            else -> "Mis à jour : ${before ?: "?"} → ${after ?: "?"}"
                        }
                    },
                    onFailure = { e ->
                        Log.w(TAG, "update", e)
                        _updateMessage.value = "Échec de la mise à jour : ${e.message?.lines()?.firstOrNull() ?: "réseau ?"}"
                    },
                )
            }
            _updating.value = false
        }
    }

    /** Mise à jour automatique au plus une fois par semaine. */
    fun autoUpdateIfDue() {
        val s = settings.settings.value
        if (s.dlAutoUpdate && System.currentTimeMillis() - s.dlLastUpdate > 7L * 24 * 3600 * 1000) updateEngine(automatic = true)
    }

    // ---------------- Recherche ----------------

    private fun isUrl(q: String) = q.startsWith("http://") || q.startsWith("https://") || q.contains("youtu.be/") || q.contains("youtube.com/")

    suspend fun search(query: String): Result<SearchOutcome> {
        if (!ensureReady()) return Result.failure(IllegalStateException(
            "Moteur indisponible (${(engine.value as? EngineState.Failed)?.message ?: "?"})"))
        val q = query.trim()
        return withContext(Dispatchers.IO) {
            runCatching {
                val target = if (isUrl(q)) q else "ytsearch25:$q"
                val req = YoutubeDLRequest(target)
                    .addOption("--flat-playlist")
                    .addOption("-J")
                    .addOption("--no-warnings")
                val json = JSONObject(YoutubeDL.getInstance().execute(req).out)
                val entries = json.optJSONArray("entries")
                if (entries == null) {
                    SearchOutcome(listOf(json.toResult(q)), null)
                } else {
                    val list = (0 until entries.length()).mapNotNull { i -> entries.optJSONObject(i)?.toResult(null) }
                    val plTitle = if (isUrl(q)) json.optString("title").takeIf { it.isNotBlank() } else null
                    val plUrl = if (plTitle != null) json.optString("webpage_url").ifBlank { q } else null
                    val plChannel = (json.optString("channel").ifBlank { json.optString("uploader") })
                        .removeSuffix(" - Topic").trim().takeIf { it.isNotBlank() }
                    SearchOutcome(list, plTitle, plUrl, plChannel)
                }
            }
        }
    }

    private fun JSONObject.toResult(fallbackUrl: String?): SearchResult {
        val id = optString("id")
        val url = optString("webpage_url").ifBlank { optString("url") }.ifBlank { fallbackUrl ?: "https://www.youtube.com/watch?v=$id" }
            .let { if (it.startsWith("http")) it else "https://www.youtube.com/watch?v=$id" }
        return SearchResult(
            url = url,
            title = optString("title").ifBlank { id },
            channel = optString("channel").ifBlank { optString("uploader") },
            durationSec = optDouble("duration", 0.0).toInt(),
        )
    }

    /** Récupère les infos complètes d'une vidéo et devine ses métadonnées. */
    suspend fun guess(url: String, playlistTitle: String? = null): Result<TrackMeta> {
        if (!ensureReady()) return Result.failure(IllegalStateException("Moteur indisponible"))
        return withContext(Dispatchers.IO) {
            runCatching { withOnlineGenre(MetadataGuesser.guess(fetchInfo(url), playlistTitle, music.library.value)) }
        }
    }

    /**
     * Playlist convertie en bloc : artiste commun, album = nom de la playlist,
     * l'artiste détecté est conservé en préfixe du titre (« Wardruna – Helvegen »).
     */
    private fun unify(g: TrackMeta, forced: String, job: DownloadJob): TrackMeta {
        val original = g.artist.trim()
        val keep = job.keepOriginalArtist && original.isNotBlank() && !original.equals(forced, true) &&
            original != "Artiste inconnu" && !g.title.startsWith("$original ", ignoreCase = true)
        return g.copy(
            artist = forced,
            title = if (keep) "$original – ${g.title}" else g.title,
            album = job.albumOverride ?: g.album,
            trackNumber = job.playlist?.let { it.index + 1 } ?: g.trackNumber,
        )
    }

    /** Complète le style via iTunes / Deezer si rien n'a été trouvé localement. */
    private fun withOnlineGenre(meta: TrackMeta): TrackMeta {
        if (meta.genre != MetadataGuesser.UNKNOWN_GENRE || !settings.settings.value.dlOnlineGenre) return meta
        return GenreResolver.online(meta.artist, meta.title)?.let { meta.copy(genre = it) } ?: meta
    }

    private fun fetchInfo(url: String): JSONObject {
        val req = YoutubeDLRequest(url).addOption("-J").addOption("--no-playlist").addOption("--no-warnings")
        return JSONObject(YoutubeDL.getInstance().execute(req).out)
    }

    // ---------------- File de téléchargement ----------------

    /** Ajoute un titre à la file ; ignoré (false) si la même vidéo y est déjà (en attente, en cours ou terminée). */
    fun enqueue(
        url: String, title: String, meta: TrackMeta?, albumOverride: String? = null,
        playlist: PlaylistLink? = null, forcedArtist: String? = null, keepOriginalArtist: Boolean = true,
    ): Boolean {
        val job = DownloadJob(UUID.randomUUID().toString(), url, title, meta, albumOverride, playlist, forcedArtist,
            keepOriginalArtist = keepOriginalArtist)
        var added = false
        _jobs.update { list ->
            if (list.any { it.url == url && it.status != JobStatus.ERROR && it.status != JobStatus.CANCELED }) list
            else { added = true; list + job }
        }
        if (added) startService()
        return added
    }

    fun cancel(id: String) {
        val job = _jobs.value.firstOrNull { it.id == id } ?: return
        if (job.status == JobStatus.QUEUED) update(id) { it.copy(status = JobStatus.CANCELED) }
        else if (!job.finished) runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
    }

    fun retry(id: String) {
        update(id) { it.copy(status = JobStatus.QUEUED, progress = 0f, message = null) }
        startService()
    }

    private val _paused = MutableStateFlow(false)
    /** File en pause : le titre en cours est interrompu et remis en attente. */
    val paused: StateFlow<Boolean> = _paused.asStateFlow()
    @Volatile private var pausingId: String? = null

    fun pauseAll() {
        _paused.value = true
        _jobs.value.firstOrNull { !it.finished && it.status != JobStatus.QUEUED }?.let { cur ->
            pausingId = cur.id
            runCatching { YoutubeDL.getInstance().destroyProcessById(cur.id) }
        }
    }

    fun resumeAll() {
        _paused.value = false
        pausingId = null
        if (_jobs.value.any { it.status == JobStatus.QUEUED }) startService()
    }

    /** Arrêt définitif : tout ce qui est en attente ou en cours est annulé. */
    fun cancelAll() {
        _paused.value = false
        pausingId = null
        val current = _jobs.value.firstOrNull { !it.finished && it.status != JobStatus.QUEUED }
        _jobs.update { l -> l.map { if (it.status == JobStatus.QUEUED) it.copy(status = JobStatus.CANCELED, message = null) else it } }
        current?.let { cur -> runCatching { YoutubeDL.getInstance().destroyProcessById(cur.id) } }
    }

    /** Retire de la liste les titres terminés avec succès (les erreurs et annulations restent). */
    fun clearFinished() = _jobs.update { list -> list.filterNot { it.status == JobStatus.DONE } }

    /** Relance d'un coup tous les titres en erreur. */
    fun retryErrors() {
        var any = false
        _jobs.update { list -> list.map { if (it.status == JobStatus.ERROR) { any = true; it.copy(status = JobStatus.QUEUED, progress = 0f, message = null) } else it } }
        if (any && !_paused.value) startService()
    }

    private fun update(id: String, f: (DownloadJob) -> DownloadJob) =
        _jobs.update { list ->
            list.map { old ->
                if (old.id != id) old else f(old).let { new ->
                    when {
                        new.status == old.status -> new
                        new.status == JobStatus.ERROR -> new.copy(stageStartedAt = System.currentTimeMillis(), failedStage = old.status)
                        else -> new.copy(stageStartedAt = System.currentTimeMillis(), failedStage = null)
                    }
                }
            }
        }

    private fun startService() {
        ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
    }

    /** Traite la file séquentiellement (appelé par DownloadService). */
    suspend fun runQueue(onProgress: (DownloadJob?, Int) -> Unit) {
        if (!running.compareAndSet(false, true)) return
        try {
            if (!ensureReady()) {
                _jobs.update { l -> l.map { if (it.status == JobStatus.QUEUED) it.copy(status = JobStatus.ERROR, message = "Moteur indisponible") else it } }
                return
            }
            while (!_paused.value) {
                val next = _jobs.value.firstOrNull { it.status == JobStatus.QUEUED } ?: break
                onProgress(next, _jobs.value.count { it.status == JobStatus.QUEUED })
                process(next) { onProgress(_jobs.value.firstOrNull { it.id == next.id }, _jobs.value.count { it.status == JobStatus.QUEUED }) }
            }
        } finally {
            running.set(false)
            onProgress(null, 0)
            music.reload()
        }
    }

    private suspend fun process(job: DownloadJob, tick: () -> Unit) = withContext(Dispatchers.IO) {
        val s = settings.settings.value
        val out = File(workDir, job.id)
        try {
            val meta: TrackMeta = job.meta?.let { known ->
                // import Spotify/Deezer : métadonnées connues, on complète album et style
                var m = known
                if (m.album.isBlank()) m = m.copy(album = PlaylistImporter.albumOf(m.artist, m.title) ?: "Singles")
                withOnlineGenre(m).also { done -> if (done != known) update(job.id) { it.copy(meta = done) } }
            } ?: run {
                update(job.id) { it.copy(status = JobStatus.ANALYZING) }; tick()
                val guessed = withOnlineGenre(MetadataGuesser.guess(fetchInfo(job.url), job.albumOverride, music.library.value))
                    .let { g -> job.forcedArtist?.let { forced -> unify(g, forced, job) } ?: g }
                update(job.id) { it.copy(meta = guessed) }
                guessed
            }
            update(job.id) { it.copy(status = JobStatus.DOWNLOADING, progress = 0f) }; tick()

            val ff = buildList {
                if (s.dlLoudness != 0) add("-af loudnorm=I=${s.dlLoudness}:TP=-1.5:LRA=11")
                add("-ar 44100")
                add("-id3v2_version 3")
                add(metaArg("title", meta.title))
                add(metaArg("artist", meta.artist))
                add(metaArg("album_artist", meta.artist))
                add(metaArg("album", meta.album))
                add(metaArg("genre", meta.genre))
                meta.year?.let { add(metaArg("date", it.toString())) }
                meta.trackNumber?.let { add(metaArg("track", it.toString())) }
            }.joinToString(" ")

            val req = YoutubeDLRequest(job.url)
                .addOption("--no-playlist")
                .addOption("--no-warnings")
                .addOption("-f", "bestaudio/best")
                .addOption("-x")
                .addOption("--audio-format", "mp3")
                .addOption("--audio-quality", "0")
                .addOption("--embed-thumbnail")
                .addOption("--convert-thumbnails", "jpg")
                .addOption("--postprocessor-args", "ThumbnailsConvertor+ffmpeg_o:-vf crop=ih:ih")
                .addOption("--postprocessor-args", "ExtractAudio:$ff")
                .addOption("--no-mtime")
                .addOption("-o", File(out, "track.%(ext)s").absolutePath)

            YoutubeDL.getInstance().execute(req, job.id) { progress, _, line ->
                when {
                    line.contains("[EmbedThumbnail]") ->
                        update(job.id) { it.copy(status = JobStatus.EMBEDDING, progress = 1f) }
                    line.contains("[ExtractAudio]") ->
                        update(job.id) { it.copy(status = JobStatus.CONVERTING, progress = 1f) }
                    progress > 0f -> update(job.id) { it.copy(progress = (progress / 100f).coerceIn(0f, 1f)) }
                }
                tick()
            }

            val mp3 = out.listFiles()?.firstOrNull { it.extension.equals("mp3", true) }
                ?: error("Fichier MP3 introuvable après conversion")
            // Paroles intégrées au MP3 (USLT texte + SYLT synchronisé), si trouvées sur LRCLIB
            if (s.dlEmbedLyrics) {
                update(job.id) { it.copy(status = JobStatus.EMBEDDING) }; tick()
                val durationMs = runCatching {
                    android.media.MediaMetadataRetriever().use { r ->
                        r.setDataSource(mp3.absolutePath)
                        r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    }
                }.getOrNull() ?: 0L
                runCatching { lyrics.fetch(meta.artist, meta.title, meta.album, durationMs) }.getOrNull()
                    ?.let { com.orphee.player.lyrics.EmbeddedLyrics.writeMp3(mp3, it) }
            }
            update(job.id) { it.copy(status = JobStatus.SAVING) }; tick()
            val where = saver.save(mp3, meta, s.dlLayout, s.dlFolderUri)
            job.playlist?.let { link ->
                synchronized(pending) { pending += PendingLink(link, meta.title, meta.artist, System.currentTimeMillis()) }
            }
            update(job.id) {
                it.copy(status = JobStatus.DONE, progress = 1f,
                    message = where + (job.playlist?.let { l -> " · playlist « ${l.name} »" } ?: ""))
            }
            withContext(Dispatchers.Main) { music.reload(); onTrackDone?.invoke() }
        } catch (e: YoutubeDL.CanceledException) {
            if (pausingId == job.id) {
                pausingId = null
                update(job.id) { it.copy(status = JobStatus.QUEUED, progress = 0f, message = null) }
            } else update(job.id) { it.copy(status = JobStatus.CANCELED, message = null) }
        } catch (e: Exception) {
            Log.e(TAG, "download", e)
            val msg = (e.message ?: e.javaClass.simpleName).lines().lastOrNull { it.contains("ERROR") } ?: e.message
            update(job.id) { it.copy(status = JobStatus.ERROR, message = msg?.take(200)) }
        } finally {
            out.deleteRecursively()
            tick()
        }
    }

    /** Message d'erreur lisible, cause comprise. */
    private fun describe(e: Throwable): String {
        val parts = generateSequence(e) { it.cause }.take(3)
            .map { t -> "${t.javaClass.simpleName}: ${t.message?.lines()?.firstOrNull { it.isNotBlank() } ?: "-"}" }
        return parts.joinToString(" ← ").take(300)
    }

    /** Argument ffmpeg « -metadata clé=valeur », protégé pour le découpage façon shell de yt-dlp. */
    private fun metaArg(key: String, value: String) = "-metadata " + shellQuote("$key=$value")

    private fun shellQuote(s: String) = "'" + s.replace("'", "'\"'\"'") + "'"

    private companion object { const val TAG = "OrpheeDL" }
}

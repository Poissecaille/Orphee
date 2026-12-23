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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Vidéo écartée car trop longue (album complet en un seul fichier, mix…). */
class TooLongException(val durationSec: Int) : Exception("trop long")
/** Vidéo en direct (ou à venir) : jamais téléchargée. */
class LiveException : Exception("direct")

data class SearchResult(
    val url: String,
    val title: String,
    val channel: String,
    val durationSec: Int,
) {
    /** Vidéo supprimée, privée ou sans titre dans la playlist. */
    val unavailable get() = title == UNAVAILABLE
    companion object { const val UNAVAILABLE = "Vidéo indisponible" }
}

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
    /** Nouvelles tentatives automatiques déjà faites après une erreur réseau. */
    val attempts: Int = 0,
    /** Pas de nouvel essai avant cet instant (ms). */
    val retryAt: Long = 0L,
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
        // plus de création automatique de playlist pendant un téléchargement
        val plId: String? = null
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

    /** Les téléchargements ne créent plus de playlist automatiquement. */
    @Suppress("UNUSED_PARAMETER")
    fun playlistFor(outcome: SearchOutcome): String? = null

    private val _engine = MutableStateFlow<EngineState>(EngineState.Idle)
    val engine: StateFlow<EngineState> = _engine.asStateFlow()
    private val _updating = MutableStateFlow(false)
    val updating: StateFlow<Boolean> = _updating.asStateFlow()

    private val queueFile get() = File(context.filesDir, "download-queue.json")

    private fun JSONObject.optStr(k: String) = optString(k).ifBlank { null }

    private fun writeQueue(list: List<DownloadJob>, paused: Boolean) {
        val arr = org.json.JSONArray()
        list.forEach { j ->
            arr.put(JSONObject().apply {
                put("id", j.id); put("url", j.url); put("title", j.displayTitle); put("status", j.status.name)
                put("attempts", j.attempts); put("keep", j.keepOriginalArtist)
                j.albumOverride?.let { put("albumOverride", it) }
                j.forcedArtist?.let { put("forcedArtist", it) }
                j.message?.let { put("message", it) }
                j.failedStage?.let { put("failedStage", it.name) }
                j.meta?.let { m ->
                    put("meta", JSONObject().put("title", m.title).put("artist", m.artist).put("album", m.album)
                        .put("genre", m.genre).put("year", m.year ?: 0).put("track", m.trackNumber ?: 0))
                }
                j.playlist?.let { l -> put("playlist", JSONObject().put("id", l.playlistId).put("name", l.name).put("index", l.index)) }
            })
        }
        val tmp = File(queueFile.path + ".tmp")
        tmp.writeText(JSONObject().put("paused", paused).put("jobs", arr).toString())
        tmp.renameTo(queueFile)
    }

    private fun isFilterBug(msg: String?): Boolean {
        val m = msg?.lowercase() ?: return false
        return "not supported between instances" in m || "match_filter" in m || "match-filter" in m ||
            "invalid filter" in m
    }
    private fun isFilterBug(e: Throwable): Boolean =
        generateSequence(e) { it.cause }.any { isFilterBug(it.message) }

    private fun restoreQueue() = runCatching {
        if (!queueFile.exists()) return@runCatching
        val o = JSONObject(queueFile.readText())
        val arr = o.optJSONArray("jobs") ?: return@runCatching
        val list = (0 until arr.length()).map { i ->
            val j = arr.getJSONObject(i)
            val st = runCatching { JobStatus.valueOf(j.getString("status")) }.getOrDefault(JobStatus.QUEUED)
            DownloadJob(
                id = j.getString("id"), url = j.getString("url"), displayTitle = j.optString("title"),
                meta = j.optJSONObject("meta")?.let { m ->
                    TrackMeta(m.getString("title"), m.getString("artist"), m.getString("album"), m.getString("genre"),
                        m.optInt("year").takeIf { it > 0 }, m.optInt("track").takeIf { it > 0 })
                },
                albumOverride = j.optStr("albumOverride"),
                playlist = j.optJSONObject("playlist")?.let { l -> PlaylistLink(l.getString("id"), l.getString("name"), l.getInt("index")) },
                forcedArtist = j.optStr("forcedArtist"),
                keepOriginalArtist = j.optBoolean("keep", true),
                // un titre interrompu en plein traitement repart du début
                status = when {
                    // erreurs techniques corrigées depuis : relancées automatiquement
                    st == JobStatus.ERROR && isFilterBug(j.optStr("message")) -> JobStatus.QUEUED
                    st == JobStatus.ERROR || st == JobStatus.CANCELED -> st
                    else -> JobStatus.QUEUED
                },
                message = if (st == JobStatus.ERROR && !isFilterBug(j.optStr("message"))) j.optStr("message") else null,
                failedStage = j.optStr("failedStage")?.let { n -> runCatching { JobStatus.valueOf(n) }.getOrNull() },
                attempts = if (isFilterBug(j.optStr("message"))) 0 else j.optInt("attempts"),
            )
        }
        _jobs.value = list
        _paused.value = o.optBoolean("paused", false)
    }.onFailure { Log.w(TAG, "restore queue", it) }

    /** À l'ouverture de l'app : relance la file restaurée (après une mise à jour par exemple). */
    fun resumeIfPending() {
        if (!_paused.value && _jobs.value.any { it.status == JobStatus.QUEUED }) startService()
    }

    // ---------- Réseau ----------

    private val _waitingNetwork = MutableStateFlow(false)
    /** La file attend le retour d'Internet. */
    val waitingNetwork: StateFlow<Boolean> = _waitingNetwork.asStateFlow()

    private fun isOnline(): Boolean {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private val networkError = Regex(
        "Errno (7|101|103|104|110|111|113)|No address associated|Temporary failure in name resolution|" +
            "Network is unreachable|timed? ?out|Connection (reset|refused|aborted)|TransportError|" +
            "Remote end closed|IncompleteRead|HTTP Error 5\\d\\d|SSL: ",
        RegexOption.IGNORE_CASE,
    )

    private val _jobs = MutableStateFlow<List<DownloadJob>>(emptyList())
    private val _paused = MutableStateFlow(false)
    /** File en pause : le titre en cours est interrompu et remis en attente. */
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    init {
        restoreQueue()
        // La file (hors titres réussis) est enregistrée à chaque changement d'état, pour survivre
        // à une mise à jour de l'app ou à un arrêt du processus.
        scope.launch(Dispatchers.IO) {
            combine(_jobs, _paused) { l, p -> l.filter { it.status != JobStatus.DONE } to p }
                .map { (l, p) -> Triple(l.map { Triple(it.id, it.status, it.attempts) }, p, l) }
                .distinctUntilChanged { a, b -> a.first == b.first && a.second == b.second }
                .map { it.third to it.second }
                .collect { (l, p) -> runCatching { writeQueue(l, p) }.onFailure { Log.w(TAG, "save queue", it) } }
        }
    }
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
                    val list = (0 until entries.length()).mapNotNull { i -> entries.optJSONObject(i)?.takeUnless { it.isLive() }?.toResult(null) }
                    val plTitle = if (isUrl(q)) json.optString("title").takeIf { it.isNotBlank() } else null
                    val plUrl = if (plTitle != null) json.optString("webpage_url").ifBlank { q } else null
                    val plChannel = (json.optString("channel").ifBlank { json.optString("uploader") })
                        .removeSuffix(" - Topic").trim().takeIf { it.isNotBlank() }
                    SearchOutcome(list, plTitle, plUrl, plChannel)
                }
            }
        }
    }

    private fun JSONObject.isLive() =
        optBoolean("is_live", false) || optString("live_status") in setOf("is_live", "is_upcoming")

    private fun JSONObject.toResult(fallbackUrl: String?): SearchResult {
        val id = optString("id")
        val url = optString("webpage_url").ifBlank { optString("url") }.ifBlank { fallbackUrl ?: "https://www.youtube.com/watch?v=$id" }
            .let { if (it.startsWith("http")) it else "https://www.youtube.com/watch?v=$id" }
        val dur = optDouble("duration", 0.0).toInt()
        if (dur > 0) knownDurations[url] = dur
        return SearchResult(
            url = url,
            title = optString("title").takeUnless { isNull("title") || it.isBlank() || it == "null" }
                ?.takeUnless { it == "[Deleted video]" || it == "[Private video]" } ?: SearchResult.UNAVAILABLE,
            channel = optString("channel").ifBlank { optString("uploader") },
            durationSec = dur,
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

    private fun fetchInfo(url: String, processId: String? = null): JSONObject {
        val req = YoutubeDLRequest(url).addOption("-J").addOption("--no-playlist").addOption("--no-warnings")
        val inst = YoutubeDL.getInstance()
        return JSONObject((if (processId != null) inst.execute(req, processId, null) else inst.execute(req)).out)
    }

    // ---------------- File de téléchargement ----------------

    /** Durées connues (s) des vidéos vues dans les recherches / playlists. */
    private val knownDurations = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** Limite de durée en secondes (0 = aucune). */
    private fun maxSec() = settings.settings.value.dlMaxMinutes * 60

    /** Nombre de titres traités en même temps. */
    private fun parallel() = settings.settings.value.dlParallel.coerceIn(1, 4)

    /** Vidéo trop longue pour être un seul morceau (album entier, mix…). */
    fun tooLong(durationSec: Int) = maxSec() > 0 && durationSec > maxSec()

    private val _skippedLong = MutableStateFlow(0)
    /** Nombre de vidéos écartées car trop longues (depuis le lancement). */
    val skippedLong: StateFlow<Int> = _skippedLong.asStateFlow()

    /** Ajoute un titre à la file ; ignoré (false) si la même vidéo y est déjà (en attente, en cours ou terminée). */
    fun enqueue(
        url: String, title: String, meta: TrackMeta?, albumOverride: String? = null,
        playlist: PlaylistLink? = null, forcedArtist: String? = null, keepOriginalArtist: Boolean = true,
    ): Boolean {
        // vidéo de plus de N minutes (album en un seul fichier) : écartée d'office
        knownDurations[url]?.let { if (tooLong(it)) { _skippedLong.update { n -> n + 1 }; return false } }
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
        update(id) { it.copy(status = JobStatus.QUEUED, progress = 0f, message = null, attempts = 0, retryAt = 0L) }
        if (!_paused.value) startService()
    }

    /** Titres interrompus par une pause (remis en attente, pas annulés). */
    private val pausingIds: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** Titres en cours de traitement (plusieurs en parallèle). */
    private val activeIds: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    fun pauseAll() {
        _paused.value = true
        _jobs.value.filter { !it.finished && it.status != JobStatus.QUEUED || it.id in activeIds }.forEach { cur ->
            pausingIds += cur.id
            runCatching { YoutubeDL.getInstance().destroyProcessById(cur.id) }
        }
    }

    fun resumeAll() {
        _paused.value = false
        pausingIds.clear()
        if (_jobs.value.any { it.status == JobStatus.QUEUED }) startService()
    }

    /** Arrêt définitif : tout ce qui est en attente ou en cours est annulé. */
    fun cancelAll() {
        _paused.value = false
        pausingIds.clear()
        val current = _jobs.value.filter { !it.finished && it.status != JobStatus.QUEUED || it.id in activeIds }
        _jobs.update { l -> l.map { if (it.status == JobStatus.QUEUED) it.copy(status = JobStatus.CANCELED, message = null) else it } }
        current.forEach { cur -> runCatching { YoutubeDL.getInstance().destroyProcessById(cur.id) } }
    }

    /** Retire de la liste les titres terminés avec succès (les erreurs et annulations restent). */
    /** Retire de la liste tous les titres en erreur. */
    fun clearErrors() = _jobs.update { list -> list.filterNot { it.status == JobStatus.ERROR } }

    /** Retire un titre de la liste (en l'annulant d'abord s'il est en cours). */
    fun remove(id: String) {
        val job = _jobs.value.firstOrNull { it.id == id } ?: return
        if (!job.finished && job.status != JobStatus.QUEUED) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        }
        _jobs.update { list -> list.filterNot { it.id == id } }
    }

    fun clearFinished() = _jobs.update { list -> list.filterNot { it.status == JobStatus.DONE } }

    /** Relance d'un coup tous les titres en erreur. */
    fun retryErrors() {
        var any = false
        _jobs.update { list -> list.map { if (it.status == JobStatus.ERROR) { any = true; it.copy(status = JobStatus.QUEUED, progress = 0f, message = null, attempts = 0, retryAt = 0L) } else it } }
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
            kotlinx.coroutines.coroutineScope {
                while (!_paused.value) {
                    val queued = _jobs.value.filter { it.status == JobStatus.QUEUED && it.id !in activeIds }
                    if (queued.isEmpty()) {
                        if (activeIds.isEmpty()) break
                        kotlinx.coroutines.delay(300); continue
                    }
                    if (activeIds.size >= parallel()) { kotlinx.coroutines.delay(300); continue }
                    if (!isOnline()) {
                        // pas d'Internet : on attend sans consommer d'essai
                        if (activeIds.isNotEmpty()) { kotlinx.coroutines.delay(1_000); continue }
                        _waitingNetwork.value = true
                        val first = queued.first()
                        update(first.id) { it.copy(message = "En attente du réseau…") }
                        onProgress(_jobs.value.firstOrNull { it.id == first.id }, queued.size)
                        while (!isOnline() && !_paused.value) kotlinx.coroutines.delay(3_000)
                        _waitingNetwork.value = false
                        update(first.id) { if (it.message == "En attente du réseau…") it.copy(message = null) else it }
                        continue
                    }
                    val now = System.currentTimeMillis()
                    val next = queued.firstOrNull { it.retryAt <= now }
                    if (next == null) {
                        kotlinx.coroutines.delay((queued.minOf { it.retryAt } - now).coerceIn(300L, 2_000L))
                        continue
                    }
                    activeIds += next.id
                    fun remaining() = _jobs.value.count { it.status == JobStatus.QUEUED }
                    onProgress(next, remaining())
                    launch {
                        try {
                            process(next) { onProgress(_jobs.value.firstOrNull { it.id == next.id }, remaining()) }
                        } finally { activeIds -= next.id }
                    }
                    // laisse le titre démarrer avant d'en lancer un autre
                    kotlinx.coroutines.delay(150)
                }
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
        // fiche de la vidéo lue à l'analyse, réutilisée pour le téléchargement (yt-dlp ne la relit pas)
        val infoFile = File(out, "info.json")
        var infoDurMs = 0L
        // remarque affichée en fin de traitement (artiste corrigé / à vérifier)
        var artistNote: String? = null
        try {
            val meta: TrackMeta = job.meta?.let { known ->
                // import Spotify/Deezer : métadonnées connues, on complète album et style
                var m = known
                if (m.album.isBlank()) m = m.copy(album = PlaylistImporter.albumOf(m.artist, m.title) ?: "Singles")
                withOnlineGenre(m).also { done -> if (done != known) update(job.id) { it.copy(meta = done) } }
            } ?: run {
                update(job.id) { it.copy(status = JobStatus.ANALYZING) }; tick()
                val info = fetchInfo(job.url, job.id)
                runCatching { out.mkdirs(); infoFile.writeText(info.toString()) }
                if (info.optBoolean("is_live", false) ||
                    info.optString("live_status") in setOf("is_live", "is_upcoming")) throw LiveException()
                val dur = info.optDouble("duration", 0.0).toInt()
                if (tooLong(dur)) throw TooLongException(dur)
                infoDurMs = dur * 1000L
                val guessed = MetadataGuesser.guess(info, job.albumOverride, music.library.value)
                    .let { g ->
                        val forced = job.forcedArtist ?: return@let g
                        // artiste commun imposé : on vérifie sur Deezer que le titre est bien de lui
                        val explicit = MetadataGuesser.hasExplicitArtist(info)
                        when (val v = ArtistCheck.verify(forced, g.title)) {
                            ArtistCheck.Confirmed, ArtistCheck.Skipped -> unify(g, forced, job)
                            is ArtistCheck.Other -> {
                                artistNote = "rangé chez ${v.artist} (pas un titre de $forced)"
                                g.copy(artist = v.artist, album = v.album ?: "Singles", trackNumber = null,
                                    genre = if (g.artist.equals(v.artist, true)) g.genre else MetadataGuesser.UNKNOWN_GENRE)
                            }
                            ArtistCheck.Unknown -> {
                                if (!explicit) artistNote = "artiste à vérifier (introuvable sur Deezer)"
                                unify(g, forced, job)
                            }
                        }
                    }
                    .let { withOnlineGenre(it) }
                update(job.id) { it.copy(meta = guessed) }
                guessed
            }
            update(job.id) { it.copy(status = JobStatus.DOWNLOADING, progress = 0f) }; tick()
            // paroles cherchées pendant le téléchargement
            val lyricsJob = if (s.dlEmbedLyrics) async {
                runCatching { lyrics.fetch(meta.artist, meta.title, meta.album, infoDurMs) }.getOrNull()
            } else null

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

            fun buildReq(withFilter: Boolean, useInfo: Boolean) = YoutubeDLRequest(job.url)
                .apply { if (useInfo) addOption("--load-info-json", infoFile.absolutePath) }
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
                // "<=?" : passe aussi quand la durée est inconnue (jamais de comparaison str/int)
                .apply {
                    if (withFilter) addOption("--match-filter",
                        if (maxSec() > 0) "!is_live & duration <=? ${maxSec()}" else "!is_live")
                }
                .addOption("-o", File(out, "track.%(ext)s").absolutePath)

            val onLine: (Float, Long, String) -> Unit = { progress, _, line ->
                when {
                    line.contains("[EmbedThumbnail]") ->
                        update(job.id) { it.copy(status = JobStatus.EMBEDDING, progress = 1f) }
                    line.contains("[ExtractAudio]") ->
                        update(job.id) { it.copy(status = JobStatus.CONVERTING, progress = 1f) }
                    progress > 0f -> update(job.id) { it.copy(progress = (progress / 100f).coerceIn(0f, 1f)) }
                }
                tick()
            }
            fun cleanOut() = out.listFiles()?.forEach { if (it != infoFile) it.delete() }
            fun runDl(useInfo: Boolean) = try {
                YoutubeDL.getInstance().execute(buildReq(true, useInfo), job.id, onLine)
            } catch (e: YoutubeDL.CanceledException) {
                throw e
            } catch (e: Exception) {
                // Filtre de durée refusé par yt-dlp : on retente sans filtre,
                // la durée est revérifiée sur le MP3 obtenu.
                if (!isFilterBug(e)) throw e
                Log.w(TAG, "match-filter rejected, retry without", e)
                cleanOut()
                YoutubeDL.getInstance().execute(buildReq(false, useInfo), job.id, onLine)
            }
            val useInfo = infoFile.exists()
            val ytOut = try {
                runDl(useInfo)
            } catch (e: YoutubeDL.CanceledException) {
                throw e
            } catch (e: Exception) {
                // fiche réutilisée refusée (liens expirés…) : on repart du lien d'origine
                if (!useInfo || !isOnline()) throw e
                Log.w(TAG, "load-info-json failed, retry from URL", e)
                cleanOut()
                update(job.id) { it.copy(status = JobStatus.DOWNLOADING, progress = 0f) }
                runDl(false)
            }

            val mp3 = out.listFiles()?.firstOrNull { it.extension.equals("mp3", true) }
                ?: if (ytOut.out.contains("does not pass filter") && ytOut.out.contains("is_live")) throw LiveException()
                else if (maxSec() > 0 && (ytOut.out.contains("does not pass filter") || job.url.startsWith("ytsearch"))) throw TooLongException(0)
                else error("Fichier MP3 introuvable après conversion")
            // Garde-fou : durée réelle du fichier (au cas où le filtre n'a pas pu s'appliquer)
            if (maxSec() > 0) {
                val realSec = runCatching {
                    android.media.MediaMetadataRetriever().use { r ->
                        r.setDataSource(mp3.absolutePath)
                        r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    }
                }.getOrNull()?.div(1000) ?: 0L
                if (realSec > maxSec()) { mp3.delete(); throw TooLongException(realSec.toInt()) }
            }
            // Paroles intégrées au MP3 (USLT texte + SYLT synchronisé), si trouvées sur LRCLIB
            if (lyricsJob != null) {
                update(job.id) { it.copy(status = JobStatus.EMBEDDING) }; tick()
                lyricsJob.await()?.let { com.orphee.player.lyrics.EmbeddedLyrics.writeMp3(mp3, it) }
            }
            update(job.id) { it.copy(status = JobStatus.SAVING) }; tick()
            val where = saver.save(mp3, meta, s.dlLayout, s.dlFolderUri)
            job.playlist?.let { link ->
                synchronized(pending) { pending += PendingLink(link, meta.title, meta.artist, System.currentTimeMillis()) }
            }
            update(job.id) {
                it.copy(status = JobStatus.DONE, progress = 1f,
                    message = where + (job.playlist?.let { l -> " · playlist « ${l.name} »" } ?: "") +
                        (artistNote?.let { n -> " · ⚠ $n" } ?: ""))
            }
            withContext(Dispatchers.Main) { music.reload(); onTrackDone?.invoke() }
        } catch (e: LiveException) {
            update(job.id) { it.copy(status = JobStatus.CANCELED, message = "Ignoré : vidéo en direct") }
        } catch (e: TooLongException) {
            _skippedLong.update { n -> n + 1 }
            update(job.id) {
                it.copy(status = JobStatus.CANCELED, message = "Ignoré : vidéo de plus de ${settings.settings.value.dlMaxMinutes} min" +
                    (if (e.durationSec > 0) " (${e.durationSec / 60} min)" else "") + ", sans doute un album entier en un seul fichier")
            }
        } catch (e: YoutubeDL.CanceledException) {
            if (pausingIds.remove(job.id)) {
                update(job.id) { it.copy(status = JobStatus.QUEUED, progress = 0f, message = null) }
            } else update(job.id) { it.copy(status = JobStatus.CANCELED, message = null) }
        } catch (e: Exception) {
            Log.e(TAG, "download", e)
            val msg = (e.message ?: e.javaClass.simpleName).lines().lastOrNull { it.contains("ERROR") } ?: e.message
            val attempts = _jobs.value.firstOrNull { it.id == job.id }?.attempts ?: 0
            val full = generateSequence<Throwable>(e) { it.cause }.take(4).joinToString(" ") { it.message.orEmpty() }
            val offline = !isOnline()
            when {
                // coupure réseau : le titre est remis en attente, sans compter d'essai
                offline -> update(job.id) {
                    it.copy(status = JobStatus.QUEUED, progress = 0f, retryAt = 0L, message = "Réseau coupé : reprise automatique")
                }
                // erreur réseau passagère : jusqu'à 3 nouveaux essais espacés (30 s, 60 s, 90 s)
                networkError.containsMatchIn(full) && attempts < MAX_RETRIES -> {
                    val n = attempts + 1
                    update(job.id) {
                        it.copy(status = JobStatus.QUEUED, progress = 0f, attempts = n,
                            retryAt = System.currentTimeMillis() + RETRY_STEP_MS * n,
                            message = "Erreur réseau : nouvel essai $n/$MAX_RETRIES dans ${RETRY_STEP_MS * n / 1000} s")
                    }
                }
                else -> update(job.id) {
                    it.copy(status = JobStatus.ERROR, message = (msg?.take(200) ?: "") +
                        if (attempts > 0) " (après $attempts nouvel(s) essai(s))" else "")
                }
            }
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

    private companion object {
        const val TAG = "OrpheeDL"
        const val MAX_RETRIES = 3
        const val RETRY_STEP_MS = 30_000L
    }
}

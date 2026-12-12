package com.orphee.player.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.MediaScannerConnection
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class Library(
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val genres: List<Genre> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val byId: Map<Long, Track> = emptyMap(),
    /** Nombre de copies en double (même titre, artiste, album et durée), masquées ou non. */
    val hiddenDuplicates: Int = 0,
) {
    companion object {
        fun build(tracks: List<Track>): Library {
            val sorted = tracks.sortedBy { it.title.lowercase() }
            val albums = tracks.groupBy { it.albumKey }.map { (id, t) ->
                val ordered = t.sortedWith(compareBy({ it.trackNumber }, { it.title.lowercase() }))
                Album(id, ordered.first().album, ordered.groupingBy { it.artist }.eachCount().maxBy { it.value }.key,
                    ordered.maxOf { it.year }, ordered)
            }.sortedBy { it.title.lowercase() }
            val artists = tracks.groupBy { it.artist }.map { (name, t) ->
                Artist(name, t.map { it.albumKey }.distinct().size,
                    t.sortedWith(compareBy({ it.album.lowercase() }, { it.trackNumber })))
            }.sortedBy { it.name.lowercase() }
            val genres = tracks.groupBy { it.genre }.map { (name, t) -> Genre(name, t.sortedBy { it.title.lowercase() }) }
                .sortedBy { it.name.lowercase() }
            val folders = tracks.groupBy { it.folderKey }.map { (key, t) ->
                val first = t.first()
                Folder(key, MusicFolder(first.volume, first.relativePath).label, t.sortedBy { it.title.lowercase() })
            }.sortedBy { it.label.lowercase() }
            return Library(sorted, albums, artists, genres, folders, tracks.associateBy { it.id })
        }
    }
}

/**
 * Lit les morceaux via MediaStore puis filtre selon les dossiers configurés.
 * Se met à jour automatiquement quand MediaStore change.
 */
class MusicRepository(
    private val context: Context,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
    private val genreOverrides: GenreOverrides,
) {
    private val allTracks = MutableStateFlow<List<Track>>(emptyList())
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    val library: StateFlow<Library> = combine(
        allTracks,
        settings.settings.map { Triple(it.folders, it.scanAll, it.minDurationSec) to it.hideDuplicates }.distinctUntilChanged(),
        genreOverrides.map,
    ) { tracks, (filters, hideDuplicates), overrides ->
        val (folders, scanAll, minSec) = filters
        val filtered = tracks.filter { t ->
            t.durationMs >= minSec * 1000L &&
                (scanAll || folders.any { f -> t.volume == f.volume && t.relativePath.startsWith(f.relativePath, ignoreCase = true) })
        }
        val withOverrides0 = filtered.map { t ->
            val o = overrides[t.id] ?: return@map t
            val artist = o.artist ?: t.artist
            val album = o.album ?: t.album
            t.copy(
                genre = o.genre ?: t.genre,
                artist = artist,
                album = album,
                title = o.title ?: t.title,
                // album renommé : on regroupe par (album, artiste) plutôt que par l'id MediaStore
                albumKey = if (o.album != null || o.artist != null) -("$album|$artist".lowercase().hashCode().toLong() and 0x7fffffffL) - 1 else t.albumId,
            )
        }
        // styles : « nordic » → « Nordic », variantes d'écriture regroupées
        val withOverrides = GenreNames.canonicalize(withOverrides0)
        allWithDuplicates = withOverrides
        // doublons : même titre, artiste, album et durée (à 2 s près) → on garde le plus ancien
        val unique = withOverrides
            .groupBy { t -> listOf(t.title, t.artist, t.album).joinToString("|") { it.lowercase().trim() } + "|" + (t.durationMs + 1000) / 2000 }
            .values.map { group -> group.minBy { it.dateAdded } }
        val shown = if (hideDuplicates) unique else withOverrides
        Library.build(shown).copy(hiddenDuplicates = withOverrides.size - unique.size)
    }.stateIn(scope, SharingStarted.Eagerly, Library())

    private var observerRegistered = false
    private var reloadJob: Job? = null

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            reloadJob?.cancel()
            reloadJob = scope.launch { delay(1500); reload() }
        }
    }

    /** Tous les titres retenus (corrections appliquées), doublons exacts compris, pour la recherche de doublons. */
    @Volatile var allWithDuplicates: List<Track> = emptyList()
        private set

    /** Titres bruts (tags des fichiers, sans corrections), pour la sauvegarde. */
    fun rawTracks(): List<Track> = allTracks.value

    fun hasPermission(): Boolean = ContextCompat.checkSelfPermission(
        context, Manifest.permission.READ_MEDIA_AUDIO
    ) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun reload() {
        if (!hasPermission()) {
            _loaded.value = true
            return
        }
        if (!observerRegistered) {
            context.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
            observerRegistered = true
        }
        scope.launch {
            val tracks = withContext(Dispatchers.IO) { runCatching { query() }.getOrDefault(emptyList()) }
            allTracks.value = tracks
            _loaded.value = true
        }
    }

    /** Force MediaStore à rescanner les dossiers configurés (utile pour des fichiers copiés récemment). */
    fun rescan() {
        val s = settings.settings.value
        val root = Environment.getExternalStorageDirectory().absolutePath
        val paths = if (s.scanAll) arrayOf(root)
        else s.folders.filter { it.volume == MusicFolder.PRIMARY_VOLUME }
            .map { File(root, it.relativePath).absolutePath }.toTypedArray()
        if (paths.isEmpty()) { reload(); return }
        _scanning.value = true
        var remaining = paths.size
        MediaScannerConnection.scanFile(context, paths, null) { _, _ ->
            remaining--
            if (remaining <= 0) scope.launch { _scanning.value = false; reload() }
        }
        scope.launch { delay(20_000); if (_scanning.value) { _scanning.value = false; reload() } }
    }

    suspend fun awaitLoaded(): Library {
        loaded.first { it }
        // laisse le temps au combine de produire la bibliothèque filtrée
        delay(50)
        return library.value
    }

    private fun query(): List<Track> {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.GENRE,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.VOLUME_NAME,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE,
        )
        val result = ArrayList<Track>()
        val uri = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        context.contentResolver.query(uri, projection, "${MediaStore.Audio.Media.DURATION} > 0", null, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val iAlbumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val iGenre = c.getColumnIndexOrThrow(MediaStore.Audio.Media.GENRE)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val iYear = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val iVol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.VOLUME_NAME)
            val iRel = c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
            val iDate = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            while (c.moveToNext()) {
                result += Track(
                    id = c.getLong(iId),
                    title = c.getString(iTitle).clean("Sans titre"),
                    artist = c.getString(iArtist).clean("Artiste inconnu"),
                    album = c.getString(iAlbum).clean("Album inconnu"),
                    albumId = c.getLong(iAlbumId),
                    genre = c.getString(iGenre).clean("Sans genre"),
                    durationMs = c.getLong(iDur),
                    trackNumber = c.getInt(iTrack),
                    year = c.getInt(iYear),
                    volume = c.getString(iVol) ?: MusicFolder.PRIMARY_VOLUME,
                    relativePath = c.getString(iRel) ?: "",
                    dateAdded = c.getLong(iDate),
                    displayName = c.getString(iName) ?: "",
                    sizeBytes = c.getLong(iSize),
                )
            }
        }
        return result
    }

    private fun String?.clean(fallback: String): String =
        if (this.isNullOrBlank() || this == "<unknown>") fallback else this.trim()
}

package com.orphee.player.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private val Context.dataStore by preferencesDataStore(name = "orphee_settings")

/** Un dossier surveillé : volume MediaStore + chemin relatif (ex. "external_primary" / "Music/"). */
data class MusicFolder(val volume: String, val relativePath: String) {
    fun encode() = "$volume|$relativePath"
    val label: String
        get() = (if (volume == PRIMARY_VOLUME) "Interne" else "SD") + " / " + relativePath.trimEnd('/')

    companion object {
        const val PRIMARY_VOLUME = "external_primary"
        val DEFAULT = MusicFolder(PRIMARY_VOLUME, "Music/")
        fun decode(s: String): MusicFolder? {
            val i = s.indexOf('|')
            if (i <= 0) return null
            return MusicFolder(s.substring(0, i), s.substring(i + 1))
        }
    }
}

enum class ArtStyle { PIXEL, PALETTE }

/** Classement des fichiers téléchargés dans le dossier cible. */
enum class DlLayout(val label: String) {
    ARTIST_ALBUM("Artiste / Album"),
    GENRE_ARTIST_ALBUM("Style / Artiste / Album"),
    ARTIST("Artiste"),
    FLAT("Aucun"),
}

data class AppSettings(
    val folders: List<MusicFolder> = listOf(MusicFolder.DEFAULT),
    val scanAll: Boolean = false,
    val minDurationSec: Int = 30,
    /** Masque les copies identiques d'un même titre (les fichiers restent sur le téléphone). */
    val hideDuplicates: Boolean = true,
    val skipSteps: List<Int> = listOf(5, 10, 30),
    val paletteId: String = "nothing",
    val barCount: Int = 24,
    val crtEffect: Boolean = true,
    val reflection: Boolean = true,
    /** Albums affichés en liste (pincement pour dézoomer) plutôt qu'en grille. */
    val albumsAsList: Boolean = false,
    /** Artistes affichés en grille de pochettes (pincement pour zoomer) plutôt qu'en liste. */
    val artistsAsGrid: Boolean = false,
    val genresAsGrid: Boolean = false,
    val playlistsAsGrid: Boolean = false,
    val discosLarge: Boolean = false,
    val tracksCompact: Boolean = false,
    val mascot: String = "walkman",
    /** Recherche des paroles en ligne (LRCLIB). */
    val lyricsOnline: Boolean = true,
    val artStyle: ArtStyle = ArtStyle.PIXEL,
    val visualizerLatencyMs: Int = 150,
    val glyphEnabled: Boolean = false,
    val glyphPattern: String = "bars",
    /** Luminosité max du Glyph en %. */
    val glyphBrightness: Int = 80,
    /** Gain appliqué au signal (%), 100 = neutre. */
    val glyphSensitivity: Int = 100,
    val glyphFps: Int = 25,
    /** Anneau de progression du morceau autour de la matrice. */
    val glyphRing: Boolean = true,
    /** Mode lampe : motif d'ambiance aussi quand la musique est en pause. */
    val glyphAmbient: Boolean = false,
    /** Rotation des motifs : 0 = non, -1 = à chaque titre, sinon toutes les N minutes. */
    val glyphRotate: Int = 0,
    /** Motif choisi selon le style du titre en cours. */
    val glyphByGenre: Boolean = false,
    /** Associations style → motif personnalisées (« style=motif;… »). */
    val glyphGenreMap: String = "",
    val eqEnabled: Boolean = false,
    val eqPreset: String = "Plat",
    val eqCustomLevels: List<Int> = emptyList(),
    val bassBoost: Int = 0,
    /** Dossier cible des téléchargements (arbre SAF), null = Music/Orphee. */
    val dlFolderUri: String? = null,
    val dlLayout: DlLayout = DlLayout.ARTIST_ALBUM,
    /** Cible d'égalisation en LUFS (0 = désactivé). */
    val dlLoudness: Int = -14,
    val dlParallel: Int = 2,
    /** Durée max d'une vidéo téléchargée (min) ; 0 = sans limite. Évite les albums entiers en un seul fichier. */
    val dlMaxMinutes: Int = 30,
    val dlAskMetadata: Boolean = true,
    /** Crée une playlist Orphée pour chaque playlist YouTube téléchargée. */
    val dlCreatePlaylist: Boolean = true,
    /** Recherche du style en ligne (iTunes, Deezer) quand YouTube ne le donne pas. */
    val dlOnlineGenre: Boolean = true,
    /** Intègre les paroles (LRCLIB) dans les MP3 convertis. */
    val dlEmbedLyrics: Boolean = true,
    /** Google Drive : dossier racine (id + chemin affiché), compte, synchro auto. */
    val driveRootId: String? = null,
    val driveRootPath: String? = null,
    val driveAccount: String? = null,
    val driveAutoSync: Boolean = false,
    val driveOnlyDownloads: Boolean = false,
    /** Envoie aussi un .lrc à côté de chaque musique qui a des paroles. */
    val driveSyncLyrics: Boolean = true,
    val driveLastSync: Long = 0L,
    /** Canal de mise à jour de yt-dlp : "stable" ou "nightly". */
    val dlChannel: String = "stable",
    val dlAutoUpdate: Boolean = true,
    val dlLastUpdate: Long = 0L,
)

data class ResumeState(val queueIds: List<Long>, val index: Int, val positionMs: Long)

class SettingsRepository(private val context: Context, scope: CoroutineScope) {

    private object Keys {
        val folders = stringSetPreferencesKey("folders")
        val scanAll = booleanPreferencesKey("scan_all")
        val minDuration = intPreferencesKey("min_duration")
        val hideDuplicates = booleanPreferencesKey("hide_duplicates")
        val skipSteps = stringPreferencesKey("skip_steps")
        val palette = stringPreferencesKey("palette")
        val barCount = intPreferencesKey("bar_count")
        val crt = booleanPreferencesKey("crt")
        val reflection = booleanPreferencesKey("reflection")
        val albumsList = booleanPreferencesKey("albums_list")
        val artistsGrid = booleanPreferencesKey("artists_grid")
        val genresGrid = booleanPreferencesKey("genres_grid")
        val playlistsGrid = booleanPreferencesKey("playlists_grid")
        val discosLarge = booleanPreferencesKey("discos_large")
        val tracksCompact = booleanPreferencesKey("tracks_compact")
        val mascot = stringPreferencesKey("mascot")
        val lyricsOnline = booleanPreferencesKey("lyrics_online")
        val artStyle = stringPreferencesKey("art_style")
        val latency = intPreferencesKey("viz_latency")
        val glyph = booleanPreferencesKey("glyph")
        val glyphPattern = stringPreferencesKey("glyph_pattern")
        val glyphBrightness = intPreferencesKey("glyph_brightness")
        val glyphSensitivity = intPreferencesKey("glyph_sensitivity")
        val glyphFps = intPreferencesKey("glyph_fps")
        val glyphRing = booleanPreferencesKey("glyph_ring")
        val glyphAmbient = booleanPreferencesKey("glyph_ambient")
        val glyphRotate = intPreferencesKey("glyph_rotate")
        val glyphByGenre = booleanPreferencesKey("glyph_by_genre")
        val glyphGenreMap = stringPreferencesKey("glyph_genre_map")
        val eqEnabled = booleanPreferencesKey("eq_enabled")
        val eqPreset = stringPreferencesKey("eq_preset")
        val eqLevels = stringPreferencesKey("eq_levels")
        val bassBoost = intPreferencesKey("bass_boost")
        val dlFolder = stringPreferencesKey("dl_folder")
        val dlLayout = stringPreferencesKey("dl_layout")
        val dlLoudness = intPreferencesKey("dl_loudness")
        val dlParallel = intPreferencesKey("dl_parallel")
        val dlMaxMinutes = intPreferencesKey("dl_max_minutes")
        val dlAsk = booleanPreferencesKey("dl_ask")
        val dlCreatePlaylist = booleanPreferencesKey("dl_create_playlist")
        val dlOnlineGenre = booleanPreferencesKey("dl_online_genre")
        val dlEmbedLyrics = booleanPreferencesKey("dl_embed_lyrics")
        val driveRootId = stringPreferencesKey("drive_root_id")
        val driveRootPath = stringPreferencesKey("drive_root_path")
        val driveAccount = stringPreferencesKey("drive_account")
        val driveAuto = booleanPreferencesKey("drive_auto")
        val driveOnlyDl = booleanPreferencesKey("drive_only_dl")
        val driveLyrics = booleanPreferencesKey("drive_lyrics")
        val driveLastSync = longPreferencesKey("drive_last_sync")
        val dlChannel = stringPreferencesKey("dl_channel")
        val dlAutoUpdate = booleanPreferencesKey("dl_auto_update")
        val dlLastUpdate = longPreferencesKey("dl_last_update")
        val resumeQueue = stringPreferencesKey("resume_queue")
        val resumeIndex = intPreferencesKey("resume_index")
        val resumePos = longPreferencesKey("resume_pos")
    }

    private val store = context.dataStore

    val settings: StateFlow<AppSettings> = store.data
        .map { it.toSettings() }
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            folders = this[Keys.folders]?.mapNotNull { MusicFolder.decode(it) }?.sortedBy { it.label } ?: d.folders,
            scanAll = this[Keys.scanAll] ?: d.scanAll,
            minDurationSec = this[Keys.minDuration] ?: d.minDurationSec,
            hideDuplicates = this[Keys.hideDuplicates] ?: d.hideDuplicates,
            skipSteps = this[Keys.skipSteps]?.split(',')?.mapNotNull { it.toIntOrNull() }
                ?.takeIf { it.size == 3 } ?: d.skipSteps,
            paletteId = this[Keys.palette] ?: d.paletteId,
            barCount = this[Keys.barCount] ?: d.barCount,
            crtEffect = this[Keys.crt] ?: d.crtEffect,
            reflection = this[Keys.reflection] ?: d.reflection,
            albumsAsList = this[Keys.albumsList] ?: d.albumsAsList,
            artistsAsGrid = this[Keys.artistsGrid] ?: d.artistsAsGrid,
            genresAsGrid = this[Keys.genresGrid] ?: d.genresAsGrid,
            playlistsAsGrid = this[Keys.playlistsGrid] ?: d.playlistsAsGrid,
            discosLarge = this[Keys.discosLarge] ?: d.discosLarge,
            tracksCompact = this[Keys.tracksCompact] ?: d.tracksCompact,
            mascot = this[Keys.mascot] ?: d.mascot,
            lyricsOnline = this[Keys.lyricsOnline] ?: d.lyricsOnline,
            artStyle = this[Keys.artStyle]?.let { runCatching { ArtStyle.valueOf(it) }.getOrNull() } ?: d.artStyle,
            visualizerLatencyMs = this[Keys.latency] ?: d.visualizerLatencyMs,
            glyphEnabled = this[Keys.glyph] ?: d.glyphEnabled,
            glyphPattern = this[Keys.glyphPattern] ?: d.glyphPattern,
            glyphBrightness = this[Keys.glyphBrightness] ?: d.glyphBrightness,
            glyphSensitivity = this[Keys.glyphSensitivity] ?: d.glyphSensitivity,
            glyphFps = this[Keys.glyphFps] ?: d.glyphFps,
            glyphRing = this[Keys.glyphRing] ?: d.glyphRing,
            glyphAmbient = this[Keys.glyphAmbient] ?: d.glyphAmbient,
            glyphRotate = this[Keys.glyphRotate] ?: d.glyphRotate,
            glyphByGenre = this[Keys.glyphByGenre] ?: d.glyphByGenre,
            glyphGenreMap = this[Keys.glyphGenreMap] ?: d.glyphGenreMap,
            eqEnabled = this[Keys.eqEnabled] ?: d.eqEnabled,
            eqPreset = this[Keys.eqPreset] ?: d.eqPreset,
            eqCustomLevels = this[Keys.eqLevels]?.split(',')?.mapNotNull { it.toIntOrNull() } ?: d.eqCustomLevels,
            bassBoost = this[Keys.bassBoost] ?: d.bassBoost,
            dlFolderUri = this[Keys.dlFolder] ?: d.dlFolderUri,
            dlLayout = this[Keys.dlLayout]?.let { runCatching { DlLayout.valueOf(it) }.getOrNull() } ?: d.dlLayout,
            dlLoudness = this[Keys.dlLoudness] ?: d.dlLoudness,
            dlParallel = this[Keys.dlParallel] ?: d.dlParallel,
            dlMaxMinutes = this[Keys.dlMaxMinutes] ?: d.dlMaxMinutes,
            dlAskMetadata = this[Keys.dlAsk] ?: d.dlAskMetadata,
            dlCreatePlaylist = this[Keys.dlCreatePlaylist] ?: d.dlCreatePlaylist,
            dlOnlineGenre = this[Keys.dlOnlineGenre] ?: d.dlOnlineGenre,
            dlEmbedLyrics = this[Keys.dlEmbedLyrics] ?: d.dlEmbedLyrics,
            driveRootId = this[Keys.driveRootId],
            driveRootPath = this[Keys.driveRootPath],
            driveAccount = this[Keys.driveAccount],
            driveAutoSync = this[Keys.driveAuto] ?: d.driveAutoSync,
            driveOnlyDownloads = this[Keys.driveOnlyDl] ?: d.driveOnlyDownloads,
            driveSyncLyrics = this[Keys.driveLyrics] ?: d.driveSyncLyrics,
            driveLastSync = this[Keys.driveLastSync] ?: d.driveLastSync,
            dlChannel = this[Keys.dlChannel] ?: d.dlChannel,
            dlAutoUpdate = this[Keys.dlAutoUpdate] ?: d.dlAutoUpdate,
            dlLastUpdate = this[Keys.dlLastUpdate] ?: d.dlLastUpdate,
        )
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        store.edit { block(it) }
    }

    suspend fun setFolders(folders: List<MusicFolder>) = edit { p -> p[Keys.folders] = folders.map { it.encode() }.toSet() }
    suspend fun addFolder(folder: MusicFolder) = setFolders((settings.value.folders + folder).distinct())
    suspend fun removeFolder(folder: MusicFolder) = setFolders(settings.value.folders - folder)
    suspend fun setScanAll(v: Boolean) = edit { it[Keys.scanAll] = v }
    suspend fun setMinDuration(v: Int) = edit { it[Keys.minDuration] = v }
    suspend fun setHideDuplicates(v: Boolean) = edit { it[Keys.hideDuplicates] = v }
    suspend fun setSkipSteps(v: List<Int>) = edit { it[Keys.skipSteps] = v.sorted().joinToString(",") }
    suspend fun setPalette(id: String) = edit { it[Keys.palette] = id }
    suspend fun setBarCount(v: Int) = edit { it[Keys.barCount] = v }
    suspend fun setCrt(v: Boolean) = edit { it[Keys.crt] = v }
    suspend fun setReflection(v: Boolean) = edit { it[Keys.reflection] = v }
    suspend fun setAlbumsAsList(v: Boolean) = edit { it[Keys.albumsList] = v }
    suspend fun setArtistsAsGrid(v: Boolean) = edit { it[Keys.artistsGrid] = v }
    suspend fun setGenresAsGrid(v: Boolean) = edit { it[Keys.genresGrid] = v }
    suspend fun setPlaylistsAsGrid(v: Boolean) = edit { it[Keys.playlistsGrid] = v }
    suspend fun setDiscosLarge(v: Boolean) = edit { it[Keys.discosLarge] = v }
    suspend fun setTracksCompact(v: Boolean) = edit { it[Keys.tracksCompact] = v }
    suspend fun setMascot(v: String) = edit { it[Keys.mascot] = v }
    suspend fun setLyricsOnline(v: Boolean) = edit { it[Keys.lyricsOnline] = v }
    suspend fun setArtStyle(v: ArtStyle) = edit { it[Keys.artStyle] = v.name }
    suspend fun setLatency(v: Int) = edit { it[Keys.latency] = v }
    suspend fun setGlyph(v: Boolean) = edit { it[Keys.glyph] = v }
    suspend fun setGlyphPattern(v: String) = edit { it[Keys.glyphPattern] = v }
    suspend fun setGlyphBrightness(v: Int) = edit { it[Keys.glyphBrightness] = v }
    suspend fun setGlyphSensitivity(v: Int) = edit { it[Keys.glyphSensitivity] = v }
    suspend fun setGlyphFps(v: Int) = edit { it[Keys.glyphFps] = v }
    suspend fun setGlyphRing(v: Boolean) = edit { it[Keys.glyphRing] = v }
    suspend fun setGlyphAmbient(v: Boolean) = edit { it[Keys.glyphAmbient] = v }
    suspend fun setGlyphRotate(v: Int) = edit { it[Keys.glyphRotate] = v }
    suspend fun setGlyphByGenre(v: Boolean) = edit { it[Keys.glyphByGenre] = v }
    suspend fun setGlyphGenreMap(v: String) = edit { it[Keys.glyphGenreMap] = v }
    suspend fun setEqEnabled(v: Boolean) = edit { it[Keys.eqEnabled] = v }
    suspend fun setEqPreset(name: String) = edit { it[Keys.eqPreset] = name }
    suspend fun setEqCustom(levels: List<Int>) = edit {
        it[Keys.eqPreset] = "Perso"
        it[Keys.eqLevels] = levels.joinToString(",")
    }
    suspend fun setBassBoost(v: Int) = edit { it[Keys.bassBoost] = v }

    suspend fun setDlFolder(uri: String?) = edit { if (uri == null) it.remove(Keys.dlFolder) else it[Keys.dlFolder] = uri }
    suspend fun setDlLayout(v: DlLayout) = edit { it[Keys.dlLayout] = v.name }
    suspend fun setDlLoudness(v: Int) = edit { it[Keys.dlLoudness] = v }
    suspend fun setDlParallel(v: Int) = edit { it[Keys.dlParallel] = v }
    suspend fun setDlMaxMinutes(v: Int) = edit { it[Keys.dlMaxMinutes] = v }
    suspend fun setDlAsk(v: Boolean) = edit { it[Keys.dlAsk] = v }
    suspend fun setDlCreatePlaylist(v: Boolean) = edit { it[Keys.dlCreatePlaylist] = v }
    suspend fun setDlOnlineGenre(v: Boolean) = edit { it[Keys.dlOnlineGenre] = v }
    suspend fun setDlEmbedLyrics(v: Boolean) = edit { it[Keys.dlEmbedLyrics] = v }
    suspend fun setDriveRoot(id: String?, path: String?) = edit {
        if (id == null) { it.remove(Keys.driveRootId); it.remove(Keys.driveRootPath) }
        else { it[Keys.driveRootId] = id; it[Keys.driveRootPath] = path ?: "" }
    }
    suspend fun setDriveAccount(v: String?) = edit { if (v == null) it.remove(Keys.driveAccount) else it[Keys.driveAccount] = v }
    suspend fun setDriveAutoSync(v: Boolean) = edit { it[Keys.driveAuto] = v }
    suspend fun setDriveOnlyDownloads(v: Boolean) = edit { it[Keys.driveOnlyDl] = v }
    suspend fun setDriveSyncLyrics(v: Boolean) = edit { it[Keys.driveLyrics] = v }
    suspend fun setDriveLastSync(v: Long) = edit { it[Keys.driveLastSync] = v }
    suspend fun setDlChannel(v: String) = edit { it[Keys.dlChannel] = v }
    suspend fun setDlAutoUpdate(v: Boolean) = edit { it[Keys.dlAutoUpdate] = v }
    suspend fun setDlLastUpdate(v: Long) = edit { it[Keys.dlLastUpdate] = v }

    /** Export de toutes les préférences (sauf la file de reprise, propre à l'appareil). */
    suspend fun exportPrefs(): org.json.JSONArray {
        val arr = org.json.JSONArray()
        store.data.first().asMap().forEach { (k, v) ->
            if (k.name.startsWith("resume_")) return@forEach
            val (type, value) = when (v) {
                is Boolean -> "b" to v
                is Int -> "i" to v
                is Long -> "l" to v
                is Float -> "f" to v.toDouble()
                is Double -> "d" to v
                is String -> "s" to v
                is Set<*> -> "S" to org.json.JSONArray(v.map { it.toString() })
                else -> return@forEach
            }
            arr.put(org.json.JSONObject().put("k", k.name).put("t", type).put("v", value))
        }
        return arr
    }

    /** Remplace les préférences par celles d'une sauvegarde. */
    suspend fun importPrefs(arr: org.json.JSONArray) = store.edit { prefs ->
        prefs.asMap().keys.filterNot { it.name.startsWith("resume_") }.forEach { k ->
            @Suppress("UNCHECKED_CAST") prefs.remove(k as Preferences.Key<Any>)
        }
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val name = o.getString("k")
            when (o.getString("t")) {
                "b" -> prefs[booleanPreferencesKey(name)] = o.getBoolean("v")
                "i" -> prefs[intPreferencesKey(name)] = o.getInt("v")
                "l" -> prefs[longPreferencesKey(name)] = o.getLong("v")
                "f" -> prefs[androidx.datastore.preferences.core.floatPreferencesKey(name)] = o.getDouble("v").toFloat()
                "d" -> prefs[androidx.datastore.preferences.core.doublePreferencesKey(name)] = o.getDouble("v")
                "s" -> prefs[stringPreferencesKey(name)] = o.getString("v")
                "S" -> o.getJSONArray("v").let { a -> prefs[stringSetPreferencesKey(name)] = (0 until a.length()).map { a.getString(it) }.toSet() }
            }
        }
    }

    suspend fun saveResume(state: ResumeState) = edit {
        it[Keys.resumeQueue] = state.queueIds.joinToString(",")
        it[Keys.resumeIndex] = state.index
        it[Keys.resumePos] = state.positionMs
    }

    suspend fun loadResume(): ResumeState? {
        val p = store.data.first()
        val ids = p[Keys.resumeQueue]?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty()
        if (ids.isEmpty()) return null
        return ResumeState(ids, p[Keys.resumeIndex] ?: 0, p[Keys.resumePos] ?: 0L)
    }
}

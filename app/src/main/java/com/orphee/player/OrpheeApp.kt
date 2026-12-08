package com.orphee.player

import android.app.Application
import com.orphee.player.audio.AudioAnalyzer
import com.orphee.player.audio.EqualizerController
import com.orphee.player.data.ArtLoader
import com.orphee.player.data.GenreOverrides
import com.orphee.player.data.MusicRepository
import com.orphee.player.data.PlayHistory
import com.orphee.player.data.PlaylistRepository
import com.orphee.player.data.SettingsRepository
import com.orphee.player.download.Discovery
import com.orphee.player.download.Downloader
import com.orphee.player.drive.DriveSync
import com.orphee.player.glyph.GlyphController
import com.orphee.player.playback.PlayerConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class OrpheeApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
        container = AppContainer(this)
        com.orphee.player.download.DiscoveryWorker.schedule(this)
    }
}

/** Conteneur de dépendances minimaliste (singletons de l'application). */
class AppContainer(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = SettingsRepository(app, scope)
    val genreOverrides = GenreOverrides(app, scope)
    val music = MusicRepository(app, settings, scope, genreOverrides)
    val playlists = PlaylistRepository(app, scope)
    val history = PlayHistory(app, scope)
    val newTracks = com.orphee.player.data.NewTracks(app, history, scope)
    val analyzer = AudioAnalyzer()
    val equalizer = EqualizerController(settings, scope)
    val glyph = GlyphController(app, analyzer, settings, scope)
    val player = PlayerConnection(app, scope)
    val sleepTimer = com.orphee.player.playback.SleepTimer(player, scope)
    val artLoader = ArtLoader(app)
    val lyrics = com.orphee.player.lyrics.LyricsRepository(app)
    val lyricsPreloader = com.orphee.player.lyrics.LyricsPreloader(lyrics, scope)
    val downloader = Downloader(app, settings, music, playlists, scope, lyrics)
    val drive = DriveSync(app, settings, music, scope, lyrics)
    val discovery = Discovery(app, music, history, downloader, scope)
    val genreAutoFix = com.orphee.player.data.GenreAutoFix(genreOverrides, scope)
    val preview = com.orphee.player.playback.PreviewPlayer(app, player, scope)
    val artistBrowser = com.orphee.player.download.ArtistBrowser()
    val backup = com.orphee.player.drive.BackupManager(app, settings, music, playlists, genreOverrides, history, discovery, drive)
    init {
        // indicateur « nouveau » : retiré dès qu'un titre est lancé
        scope.launch { player.state.collect { st -> st.currentId?.let { newTracks.markHeard(it) } } }
        lyricsPreloader.onFinished = { st ->
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                android.widget.Toast.makeText(app,
                    "Paroles : ${st.found} trouvée(s), ${st.skipped} déjà présente(s), " +
                        "${(st.done - st.found - st.skipped).coerceAtLeast(0)} introuvable(s)",
                    android.widget.Toast.LENGTH_LONG).show()
            }
        }
        glyph.sleepProvider = { sleepTimer.state.value }
        downloader.onTrackDone = { glyph.flashDownload() }
        drive.afterSync = { backup.backupToday() }
    }

    val versionName: String = runCatching {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName
    }.getOrNull().orEmpty()
}

/** Accès au conteneur depuis un Context (hors composition). */
object OrpheeAppHolder {
    fun container(context: android.content.Context) = (context.applicationContext as OrpheeApp).container
}

package com.orphee.player.drive

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.orphee.player.data.MusicRepository
import com.orphee.player.data.SettingsRepository
import com.orphee.player.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

data class SyncState(
    val running: Boolean = false,
    val total: Int = 0,
    val done: Int = 0,
    val uploaded: Int = 0,
    val skipped: Int = 0,
    val errors: Int = 0,
    val lyricsUploaded: Int = 0,
    val current: String? = null,
    val message: String? = null,
)

/**
 * Synchronisation (envoi seul) de la musique locale vers Google Drive :
 * chaque titre absent du dossier racine choisi est envoyé en reproduisant l'arborescence du téléphone.
 */
class DriveSync(
    private val context: Context,
    private val settings: SettingsRepository,
    private val music: MusicRepository,
    private val scope: CoroutineScope,
    private val lyrics: com.orphee.player.lyrics.LyricsRepository,
) {
    /** Étape finale (sauvegarde de l'app), branchée par le conteneur. */
    var afterSync: (suspend () -> Unit)? = null

    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()
    private val running = AtomicBoolean(false)
    @Volatile private var token: String? = null
    private var autoJob: Job? = null

    val request: AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(DRIVE_SCOPE)))
        .build()

    // ---------- Authentification ----------

    /** Jeton obtenu après consentement (écran Drive). */
    fun onAuthorized(result: AuthorizationResult) {
        token = result.accessToken
        scope.launch(Dispatchers.IO) {
            val email = runCatching { api().accountEmail() }.getOrNull()
            settings.setDriveAccount(email ?: "Compte Google connecté")
        }
    }

    fun disconnect() {
        token = null
        scope.launch { settings.setDriveAccount(null); settings.setDriveRoot(null, null) }
    }

    /** Jeton silencieux (déjà autorisé) : null si une interaction est nécessaire. */
    suspend fun silentToken(): String? = runCatching {
        val r = Identity.getAuthorizationClient(context).authorize(request).await()
        if (r.hasResolution()) null else r.accessToken
    }.onFailure { Log.w(TAG, "auth", it) }.getOrNull()?.also { token = it }

    fun api() = DriveApi { token ?: runBlocking { silentToken() } ?: throw DriveAuthException("Reconnecte Google Drive") }

    // ---------- Synchronisation ----------

    fun startSync() {
        ContextCompat.startForegroundService(context, Intent(context, DriveSyncService::class.java))
    }

    /** Après chaque série de téléchargements, si l'option auto est activée. */
    fun onDownloadsFinished() {
        if (!settings.settings.value.driveAutoSync || settings.settings.value.driveRootId == null) return
        autoJob?.cancel()
        autoJob = scope.launch { delay(15_000); startSync() }
    }

    private fun relativeSegments(t: Track): List<String> =
        t.relativePath.split('/').filter { it.isNotBlank() }.map { it.replace(Regex("[\\\\/]"), "_") }

    suspend fun run(onProgress: (SyncState) -> Unit) {
        if (!running.compareAndSet(false, true)) return
        val s = settings.settings.value
        try {
            val maybeRoot = s.driveRootId
            if (maybeRoot == null) {
                emit(SyncState(message = "Choisis d'abord un dossier racine sur le Drive"), onProgress)
                return
            }
            val rootId: String = maybeRoot
            emit(SyncState(running = true, message = "Connexion…"), onProgress)
            if (silentToken() == null) {
                emit(SyncState(message = "Reconnecte Google Drive depuis l'écran Drive"), onProgress); return
            }
            val lib = music.awaitLoaded()
            // toute la bibliothèque locale
            val tracks = lib.tracks.filter { it.displayName.isNotBlank() }
            var st = SyncState(running = true, total = tracks.size, message = "Analyse du Drive…")
            emit(st, onProgress)
            val drive = api()
            val lyricsEnabled = true
            val folderIds = HashMap<String, String>()          // chemin relatif → id Drive
            val folderChildren = HashMap<String, List<DriveFolder>>()
            val filesCache = HashMap<String, Map<String, Long>>() // id dossier → fichiers

            suspend fun folderFor(segments: List<String>): String = withContext(Dispatchers.IO) {
                var parent = rootId
                var path = ""
                for (seg in segments) {
                    path += "/$seg"
                    parent = folderIds.getOrPut(path) {
                        val children = folderChildren.getOrPut(parent) { drive.listFolders(parent) }
                        children.firstOrNull { it.name == seg }?.id ?: drive.createFolder(seg, parent).also {
                            folderChildren[parent] = children + it
                            filesCache[it.id] = emptyMap()
                        }.id
                    }
                }
                parent
            }

            for (t in tracks) {
                st = st.copy(current = t.title, message = null)
                emit(st, onProgress)
                try {
                    val folderId = folderFor(relativeSegments(t))
                    val existing = filesCache.getOrPut(folderId) { withContext(Dispatchers.IO) { drive.listFiles(folderId) } }
                    if (t.displayName in existing) {
                        st = st.copy(done = st.done + 1, skipped = st.skipped + 1)
                    } else {
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openInputStream(t.uri)?.use { input ->
                                drive.upload(t.displayName, folderId, mimeOf(t.displayName), t.sizeBytes, input)
                            } ?: error("Fichier illisible")
                        }
                        filesCache[folderId] = existing + (t.displayName to t.sizeBytes)
                        st = st.copy(done = st.done + 1, uploaded = st.uploaded + 1)
                    }
                    // paroles : fichier .lrc du même nom, à côté de la musique
                    if (lyricsEnabled) {
                        val lrcName = t.displayName.substringBeforeLast('.') + ".lrc"
                        val files = filesCache[folderId].orEmpty()
                        if (lrcName !in files) {
                            lyrics.local(t)?.let { l ->
                                withContext(Dispatchers.IO) {
                                    drive.uploadText(lrcName, folderId, com.orphee.player.lyrics.LyricsRepository.toLrc(l, t))
                                }
                                filesCache[folderId] = files + (lrcName to 0L)
                                st = st.copy(lyricsUploaded = st.lyricsUploaded + 1)
                            }
                        }
                    }
                } catch (e: DriveAuthException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "sync ${t.displayName}", e)
                    st = st.copy(done = st.done + 1, errors = st.errors + 1)
                }
                emit(st, onProgress)
            }
            // sauvegarde de l'app (un fichier par jour, mis à jour)
            emit(st.copy(current = null, message = "Sauvegarde des playlists et réglages…"), onProgress)
            val backupOk = runCatching { afterSync?.invoke() }.onFailure { Log.w(TAG, "backup", it) }.isSuccess
            settings.setDriveLastSync(System.currentTimeMillis())
            emit(st.copy(running = false, current = null,
                message = "Terminé : ${st.uploaded} envoyé(s), ${st.skipped} déjà présent(s)" +
                    (if (st.lyricsUploaded > 0) ", ${st.lyricsUploaded} fichier(s) de paroles" else "") +
                    (if (backupOk) ", sauvegarde de l'app à jour" else ", sauvegarde de l'app échouée") +
                    if (st.errors > 0) ", ${st.errors} erreur(s)" else ""), onProgress)
        } catch (e: Exception) {
            Log.e(TAG, "sync", e)
            emit(_state.value.copy(running = false, current = null, message = "Échec : ${e.message?.take(160)}"), onProgress)
        } finally {
            running.set(false)
            if (_state.value.running) _state.value = _state.value.copy(running = false)
        }
    }

    private fun emit(s: SyncState, onProgress: (SyncState) -> Unit) { _state.value = s; onProgress(s) }

    private fun mimeOf(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
        "mp3" -> "audio/mpeg"; "m4a", "aac" -> "audio/mp4"; "flac" -> "audio/flac"; "ogg", "opus" -> "audio/ogg"
        "wav" -> "audio/wav"; else -> "application/octet-stream"
    }

    companion object {
        const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive"
        private const val TAG = "OrpheeDrive"
    }
}


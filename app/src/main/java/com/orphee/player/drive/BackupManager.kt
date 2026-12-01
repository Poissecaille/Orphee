package com.orphee.player.drive

import android.content.Context
import com.orphee.player.data.GenreOverrides
import com.orphee.player.data.MusicRepository
import com.orphee.player.data.PlayEvent
import com.orphee.player.data.PlayHistory
import com.orphee.player.data.Playlist
import com.orphee.player.data.PlaylistRepository
import com.orphee.player.data.SettingsRepository
import com.orphee.player.data.Track
import com.orphee.player.data.TrackOverride
import com.orphee.player.download.Discovery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Résumé d'une restauration. */
data class RestoreReport(val playlists: Int, val corrections: Int, val history: Int, val missing: Int)

/**
 * Sauvegarde / restauration de l'app sur Google Drive (dossier « Sauvegardes Orphée »).
 * Les titres sont décrits par fichier + dossier (+ titre/artiste) pour être retrouvés sur un autre téléphone.
 */
class BackupManager(
    private val context: Context,
    private val settings: SettingsRepository,
    private val music: MusicRepository,
    private val playlists: PlaylistRepository,
    private val overrides: GenreOverrides,
    private val history: PlayHistory,
    private val discovery: Discovery,
    private val drive: DriveSync,
) {
    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").trim()

    private fun desc(t: Track) = JSONObject().put("n", t.displayName).put("p", t.relativePath)
        .put("t", t.title).put("a", t.artist).put("d", t.durationMs)

    /** Index pour retrouver un titre décrit sur ce téléphone. */
    private class Resolver(raw: List<Track>, private val norm: (String) -> String) {
        private val byPath = raw.associateBy { "${it.relativePath}|${it.displayName}" }
        private val byName = raw.groupBy { it.displayName }
        private val byMeta = raw.groupBy { norm(it.title) + "|" + norm(it.artist) }
        fun resolve(o: JSONObject): Long? {
            byPath["${o.optString("p")}|${o.optString("n")}"]?.let { return it.id }
            byName[o.optString("n")]?.singleOrNull()?.let { return it.id }
            return byMeta[norm(o.optString("t")) + "|" + norm(o.optString("a"))]?.firstOrNull()?.id
        }
    }

    private suspend fun export(): JSONObject {
        music.awaitLoaded()
        val raw = music.rawTracks().associateBy { it.id }
        fun d(id: Long) = raw[id]?.let(::desc)
        return JSONObject().apply {
            put("format", 1)
            put("createdAt", System.currentTimeMillis())
            put("settings", settings.exportPrefs())
            put("playlists", JSONArray().apply {
                playlists.playlists.value.forEach { p ->
                    put(JSONObject().put("id", p.id).put("name", p.name).put("source", p.source ?: "")
                        .put("tracks", JSONArray().apply { p.trackIds.forEach { id -> d(id)?.let(::put) } }))
                }
            })
            put("overrides", JSONArray().apply {
                overrides.map.value.forEach { (id, o) ->
                    val t = d(id) ?: return@forEach
                    put(JSONObject().put("track", t).put("g", o.genre ?: "").put("a", o.artist ?: "")
                        .put("al", o.album ?: "").put("ti", o.title ?: ""))
                }
            })
            put("history", JSONArray().apply {
                history.events.value.forEach { e ->
                    val t = d(e.trackId) ?: return@forEach
                    put(JSONObject().put("track", t).put("s", e.startedAt).put("d", e.listenedMs))
                }
            })
            discovery.exportRaw()?.let { put("discovery", it) }
        }
    }

    private fun backupFolder(api: DriveApi): String {
        val root = settings.settings.value.driveRootId ?: DriveApi.ROOT
        return api.findOrCreateFolder(FOLDER_NAME, root)
    }

    /** Envoie une sauvegarde ; renvoie le nom du fichier créé. */
    suspend fun backup(): String {
        val json = export().toString()
        val name = "orphee-sauvegarde-" + SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.FRANCE).format(Date()) + ".json"
        withContext(Dispatchers.IO) {
            drive.silentToken() ?: throw DriveAuthException("Reconnecte Google Drive")
            val api = drive.api()
            api.uploadText(name, backupFolder(api), json)
        }
        return name
    }

    /** Sauvegarde du jour (créée ou mise à jour), utilisée par « Envoyer sur le Drive ». */
    suspend fun backupToday(): String {
        val json = export().toString()
        val name = "orphee-sauvegarde-" + SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date()) + ".json"
        withContext(Dispatchers.IO) {
            val api = drive.api()
            val folder = backupFolder(api)
            val existing = api.listFileItems(folder).firstOrNull { it.name == name }
            if (existing != null) api.updateText(existing.id, json) else api.uploadText(name, folder, json)
        }
        return name
    }

    suspend fun list(): List<DriveFileItem> = withContext(Dispatchers.IO) {
        drive.silentToken() ?: throw DriveAuthException("Reconnecte Google Drive")
        val api = drive.api()
        api.listFileItems(backupFolder(api)).filter { it.name.endsWith(".json") }
    }

    /** Restaure une sauvegarde (une copie locale de l'état actuel est gardée par sécurité). */
    suspend fun restore(file: DriveFileItem): RestoreReport {
        val raw = withContext(Dispatchers.IO) {
            drive.silentToken() ?: throw DriveAuthException("Reconnecte Google Drive")
            drive.api().downloadText(file.id)
        }
        val o = JSONObject(raw)
        require(o.optInt("format") == 1) { "Fichier de sauvegarde non reconnu" }
        // filet de sécurité : état actuel enregistré dans l'app avant d'écraser
        withContext(Dispatchers.IO) { File(context.filesDir, "sauvegarde-avant-restauration.json").writeText(export().toString()) }

        music.awaitLoaded()
        val resolver = Resolver(music.rawTracks(), ::norm)
        var missing = 0
        fun ids(a: JSONArray) = (0 until a.length()).mapNotNull { i -> resolver.resolve(a.getJSONObject(i)).also { if (it == null) missing++ } }

        o.optJSONArray("settings")?.let { settings.importPrefs(it) }

        val pls = o.optJSONArray("playlists") ?: JSONArray()
        val restoredPlaylists = (0 until pls.length()).map { i ->
            val p = pls.getJSONObject(i)
            Playlist(p.getString("id"), p.getString("name"), ids(p.getJSONArray("tracks")), p.optString("source").ifBlank { null })
        }
        playlists.replaceAll(restoredPlaylists)

        val ovs = o.optJSONArray("overrides") ?: JSONArray()
        val restoredOverrides = HashMap<Long, TrackOverride>()
        for (i in 0 until ovs.length()) {
            val v = ovs.getJSONObject(i)
            val id = resolver.resolve(v.getJSONObject("track")) ?: run { missing++; null } ?: continue
            restoredOverrides[id] = TrackOverride(
                v.optString("g").ifBlank { null }, v.optString("a").ifBlank { null },
                v.optString("al").ifBlank { null }, v.optString("ti").ifBlank { null },
            )
        }
        overrides.replaceAll(restoredOverrides)

        val hs = o.optJSONArray("history") ?: JSONArray()
        val restoredHistory = (0 until hs.length()).mapNotNull { i ->
            val h = hs.getJSONObject(i)
            resolver.resolve(h.getJSONObject("track"))?.let { PlayEvent(it, h.getLong("s"), h.getLong("d")) }
        }
        history.replaceAll(restoredHistory)

        o.optString("discovery").takeIf { it.isNotBlank() }?.let { d -> withContext(Dispatchers.IO) { discovery.importRaw(d) } }

        return RestoreReport(restoredPlaylists.size, restoredOverrides.size, restoredHistory.size, missing)
    }

    companion object { const val FOLDER_NAME = "Sauvegardes Orphée" }
}

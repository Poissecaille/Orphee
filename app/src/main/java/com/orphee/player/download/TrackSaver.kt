package com.orphee.player.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.orphee.player.data.DlLayout
import java.io.File
import java.io.IOException

/** Copie le MP3 final dans le dossier cible, rangé selon le classement choisi. */
class TrackSaver(private val context: Context) {

    fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.').take(90).ifBlank { "_" }

    fun subFolders(meta: TrackMeta, layout: DlLayout): List<String> = when (layout) {
        DlLayout.ARTIST_ALBUM -> listOf(meta.artist, meta.album)
        DlLayout.GENRE_ARTIST_ALBUM -> listOf(meta.genre, meta.artist, meta.album)
        DlLayout.ARTIST -> listOf(meta.artist)
        DlLayout.FLAT -> emptyList()
    }.map(::sanitize)

    fun fileName(meta: TrackMeta): String {
        val prefix = meta.trackNumber?.let { "%02d ".format(it) }.orEmpty()
        return sanitize(prefix + meta.title) + ".mp3"
    }

    /** Renvoie une description lisible de l'emplacement final. */
    fun save(file: File, meta: TrackMeta, layout: DlLayout, treeUri: String?): String =
        if (treeUri == null) saveToMediaStore(file, meta, layout) else saveToTree(file, meta, layout, Uri.parse(treeUri))

    private fun saveToMediaStore(file: File, meta: TrackMeta, layout: DlLayout): String {
        val relative = (listOf(Environment.DIRECTORY_MUSIC, "Orphee") + subFolders(meta, layout)).joinToString("/") + "/"
        val resolver0 = context.contentResolver
        val exists = resolver0.query(
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.RELATIVE_PATH} = ? AND ${MediaStore.Audio.Media.DISPLAY_NAME} = ?",
            arrayOf(relative, fileName(meta)), null,
        )?.use { it.count > 0 } == true
        if (exists) return "déjà présent : " + relative + fileName(meta)
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, fileName(meta))
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
            put(MediaStore.Audio.Media.RELATIVE_PATH, relative)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("Création du fichier impossible")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw IOException("Écriture impossible")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return relative + fileName(meta)
    }

    private fun saveToTree(file: File, meta: TrackMeta, layout: DlLayout, tree: Uri): String {
        var dir = DocumentFile.fromTreeUri(context, tree) ?: throw IOException("Dossier cible inaccessible")
        val subs = subFolders(meta, layout)
        for (name in subs) {
            dir = dir.findFile(name)?.takeIf { it.isDirectory } ?: dir.createDirectory(name)
                ?: throw IOException("Impossible de créer « $name »")
        }
        if (dir.findFile(fileName(meta))?.isFile == true) return "déjà présent : " + (subs + fileName(meta)).joinToString("/")
        val target = dir.createFile("audio/mpeg", fileName(meta)) ?: throw IOException("Création du fichier impossible")
        context.contentResolver.openOutputStream(target.uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            ?: throw IOException("Écriture impossible")

        // Indexation immédiate par MediaStore si le chemin réel est déductible (stockage interne)
        val docId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull()
        if (docId != null && docId.startsWith("primary:")) {
            val base = File(Environment.getExternalStorageDirectory(), docId.removePrefix("primary:"))
            val real = File((listOf(base.absolutePath) + subs).joinToString("/"), target.name ?: fileName(meta))
            MediaScannerConnection.scanFile(context, arrayOf(real.absolutePath), arrayOf("audio/mpeg"), null)
            return real.absolutePath.removePrefix(Environment.getExternalStorageDirectory().absolutePath + "/")
        }
        return (subs + (target.name ?: fileName(meta))).joinToString("/")
    }
}

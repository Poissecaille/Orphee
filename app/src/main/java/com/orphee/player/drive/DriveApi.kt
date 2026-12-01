package com.orphee.player.drive

import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class DriveAuthException(msg: String) : IOException(msg)

data class DriveFolder(val id: String, val name: String)

data class DriveFileItem(val id: String, val name: String, val modified: String, val size: Long)

/** Client minimal de l'API Google Drive v3 (REST), authentifié par un jeton OAuth. */
class DriveApi(private val tokenProvider: () -> String) {

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun esc(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")

    private fun open(url: String, method: String = "GET"): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        if (method == "PATCH") {
            c.requestMethod = "POST"
            c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        } else c.requestMethod = method
        c.connectTimeout = 15_000
        c.readTimeout = 60_000
        c.setRequestProperty("Authorization", "Bearer ${tokenProvider()}")
        return c
    }

    private fun HttpURLConnection.readOk(): String {
        val code = responseCode
        if (code == 401 || code == 403) {
            val err = errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            throw DriveAuthException("Accès Google Drive refusé ($code) ${err.take(200)}")
        }
        if (code !in 200..299) throw IOException("Drive HTTP $code : " + (errorStream?.bufferedReader()?.use { it.readText() }?.take(300) ?: ""))
        return inputStream.bufferedReader().use { it.readText() }
    }

    fun accountEmail(): String? = runCatching {
        JSONObject(open("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)").readOk())
            .optJSONObject("user")?.optString("emailAddress")
    }.getOrNull()

    private fun list(q: String, fields: String): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        var page: String? = null
        do {
            val url = "https://www.googleapis.com/drive/v3/files?q=${enc(q)}&fields=${enc("nextPageToken,files($fields)")}" +
                "&pageSize=1000&spaces=drive" + (page?.let { "&pageToken=${enc(it)}" } ?: "")
            val json = JSONObject(open(url).readOk())
            val files = json.optJSONArray("files")
            if (files != null) for (i in 0 until files.length()) out += files.getJSONObject(i)
            page = json.optString("nextPageToken").takeIf { it.isNotBlank() }
        } while (page != null)
        return out
    }

    fun listFolders(parent: String): List<DriveFolder> =
        list("'${esc(parent)}' in parents and mimeType='$FOLDER' and trashed=false", "id,name")
            .map { DriveFolder(it.getString("id"), it.getString("name")) }
            .sortedBy { it.name.lowercase() }

    /** Fichiers (hors dossiers) d'un dossier : nom → taille. */
    fun listFiles(parent: String): Map<String, Long> =
        list("'${esc(parent)}' in parents and mimeType!='$FOLDER' and trashed=false", "name,size")
            .associate { it.getString("name") to it.optString("size").toLongOrNull().let { s -> s ?: 0L } }

    /** Fichiers d'un dossier avec id et date (plus récents d'abord). */
    fun listFileItems(parent: String): List<DriveFileItem> =
        list("'${esc(parent)}' in parents and mimeType!='$FOLDER' and trashed=false", "id,name,modifiedTime,size")
            .map { DriveFileItem(it.getString("id"), it.getString("name"), it.optString("modifiedTime"), it.optString("size").toLongOrNull() ?: 0L) }
            .sortedByDescending { it.modified }

    fun findOrCreateFolder(name: String, parent: String): String =
        listFolders(parent).firstOrNull { it.name == name }?.id ?: createFolder(name, parent).id

    fun uploadText(name: String, parent: String, text: String) {
        val bytes = text.toByteArray()
        val mime = if (name.endsWith(".json")) "application/json" else "text/plain"
        upload(name, parent, mime, bytes.size.toLong(), bytes.inputStream())
    }

    /** Remplace le contenu d'un fichier texte existant. */
    fun updateText(fileId: String, text: String) {
        val c = open("https://www.googleapis.com/upload/drive/v3/files/${enc(fileId)}?uploadType=media", "PATCH")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        c.outputStream.use { it.write(text.toByteArray()) }
        c.readOk()
    }

    fun downloadText(fileId: String): String = open("https://www.googleapis.com/drive/v3/files/${enc(fileId)}?alt=media").readOk()

    fun createFolder(name: String, parent: String): DriveFolder {
        val c = open("https://www.googleapis.com/drive/v3/files?fields=id,name", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        val body = JSONObject().put("name", name).put("mimeType", FOLDER).put("parents", org.json.JSONArray().put(parent))
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val json = JSONObject(c.readOk())
        return DriveFolder(json.getString("id"), json.getString("name"))
    }

    /** Envoi « resumable » en une passe (adapté aux MP3 de plusieurs Mo). */
    fun upload(name: String, parent: String, mime: String, length: Long, input: InputStream, onProgress: (Long) -> Unit = {}) {
        val init = open("https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable", "POST")
        init.doOutput = true
        init.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        init.setRequestProperty("X-Upload-Content-Type", mime)
        if (length > 0) init.setRequestProperty("X-Upload-Content-Length", length.toString())
        val meta = JSONObject().put("name", name).put("parents", org.json.JSONArray().put(parent))
        init.outputStream.use { it.write(meta.toString().toByteArray()) }
        init.readOk()
        val location = init.getHeaderField("Location") ?: throw IOException("Drive : URL d'envoi manquante")

        val put = URL(location).openConnection() as HttpURLConnection
        put.requestMethod = "PUT"
        put.doOutput = true
        put.connectTimeout = 15_000
        put.readTimeout = 120_000
        put.setRequestProperty("Content-Type", mime)
        if (length > 0) put.setFixedLengthStreamingMode(length) else put.setChunkedStreamingMode(256 * 1024)
        put.outputStream.use { out ->
            val buf = ByteArray(128 * 1024)
            var sent = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                sent += n
                onProgress(sent)
            }
        }
        put.readOk()
    }

    companion object {
        const val FOLDER = "application/vnd.google-apps.folder"
        const val ROOT = "root"
    }
}

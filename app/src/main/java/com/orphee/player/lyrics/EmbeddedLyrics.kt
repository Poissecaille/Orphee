package com.orphee.player.lyrics

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.Charset

/**
 * Paroles intégrées aux fichiers audio :
 * - MP3 : trames ID3v2 SYLT (synchronisées) et USLT (texte, éventuellement au format LRC) ;
 * - FLAC : commentaires Vorbis LYRICS / UNSYNCEDLYRICS / SYNCEDLYRICS ;
 * - M4A : atome ©lyr.
 * Écriture : ajout de USLT + SYLT dans un MP3 (ID3v2.3 ou 2.4).
 */
object EmbeddedLyrics {
    private const val TAG = "OrpheeTagLyrics"

    fun read(context: Context, uri: Uri, fileName: String): Lyrics? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val ext = fileName.substringAfterLast('.', "").lowercase()
            when (ext) {
                "flac" -> readFlac(input)
                "m4a", "mp4", "aac", "alac" -> readM4a(input)
                else -> readId3(input)
            }
        }
    }.onFailure { Log.w(TAG, "read", it) }.getOrNull()?.takeUnless { it.isEmpty }

    // ---------------- ID3v2 ----------------

    private fun syncsafe(b: ByteArray, o: Int) =
        (b[o].toInt() and 0x7f shl 21) or (b[o + 1].toInt() and 0x7f shl 14) or (b[o + 2].toInt() and 0x7f shl 7) or (b[o + 3].toInt() and 0x7f)

    private fun be32(b: ByteArray, o: Int) =
        (b[o].toInt() and 0xff shl 24) or (b[o + 1].toInt() and 0xff shl 16) or (b[o + 2].toInt() and 0xff shl 8) or (b[o + 3].toInt() and 0xff)

    private class Id3(val major: Int, val frames: List<Pair<String, ByteArray>>, val tagLength: Int)

    private fun parseId3(head: ByteArray, body: ByteArray): Id3? {
        if (head.size < 10 || head[0] != 'I'.code.toByte() || head[1] != 'D'.code.toByte() || head[2] != '3'.code.toByte()) return null
        val major = head[3].toInt()
        if (major !in 3..4) return null
        val frames = ArrayList<Pair<String, ByteArray>>()
        var o = 0
        // en-tête étendu éventuel
        if (head[5].toInt() and 0x40 != 0 && body.size >= 4) o += if (major == 4) syncsafe(body, 0) else be32(body, 0) + 4
        while (o + 10 <= body.size) {
            val id = String(body, o, 4, Charsets.ISO_8859_1)
            if (id[0] == '\u0000') break
            val size = if (major == 4) syncsafe(body, o + 4) else be32(body, o + 4)
            if (size <= 0 || o + 10 + size > body.size) break
            frames += id to body.copyOfRange(o + 10, o + 10 + size)
            o += 10 + size
        }
        return Id3(major, frames, 10 + syncsafe(head, 6))
    }

    private fun readId3(input: InputStream): Lyrics? {
        val head = ByteArray(10)
        DataInputStream(input).readFully(head)
        val size = syncsafe(head, 6)
        if (size <= 0 || size > 64 * 1024 * 1024) return null
        val body = ByteArray(size)
        DataInputStream(input).readFully(body)
        val tag = parseId3(head, body) ?: return null
        tag.frames.firstOrNull { it.first == "SYLT" }?.let { parseSylt(it.second) }?.takeIf { it.isNotEmpty() }?.let { synced ->
            val plain = tag.frames.firstOrNull { it.first == "USLT" }?.let { parseUslt(it.second) }
            return Lyrics(synced, plain?.takeUnless { LyricsRepository.parseLrc(it).isNotEmpty() })
        }
        val text = tag.frames.firstOrNull { it.first == "USLT" }?.let { parseUslt(it.second) } ?: return null
        return fromText(text)
    }

    /** Texte libre : s'il contient des horodatages LRC, on le traite comme synchronisé. */
    private fun fromText(text: String): Lyrics? {
        if (text.isBlank()) return null
        val lrc = LyricsRepository.parseLrc(text)
        return if (lrc.size >= 3) Lyrics(lrc, null) else Lyrics(null, text.trim())
    }

    private fun charset(enc: Int): Charset = when (enc) {
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.ISO_8859_1
    }

    /** Lit une chaîne terminée (0x00 ou 0x00 0x00 selon l'encodage) ; renvoie (texte, position suivante). */
    private fun readString(b: ByteArray, start: Int, enc: Int): Pair<String, Int> {
        val wide = enc == 1 || enc == 2
        var i = start
        if (wide) {
            while (i + 1 < b.size && !(b[i].toInt() == 0 && b[i + 1].toInt() == 0)) i += 2
            return String(b, start, i - start, charset(enc)) to (i + 2).coerceAtMost(b.size)
        }
        while (i < b.size && b[i].toInt() != 0) i++
        return String(b, start, i - start, charset(enc)) to (i + 1).coerceAtMost(b.size)
    }

    private fun parseUslt(b: ByteArray): String? {
        if (b.size < 5) return null
        val enc = b[0].toInt()
        val (_, next) = readString(b, 4, enc) // descripteur
        return String(b, next, b.size - next, charset(enc)).trimEnd('\u0000').ifBlank { null }
    }

    private fun parseSylt(b: ByteArray): List<Pair<Long, String>>? {
        if (b.size < 7) return null
        val enc = b[0].toInt()
        val format = b[4].toInt() // 2 = millisecondes
        if (format != 2) return null
        var (_, o) = readString(b, 6, enc)
        val out = ArrayList<Pair<Long, String>>()
        while (o < b.size) {
            val (text, next) = readString(b, o, enc)
            if (next + 4 > b.size) break
            out += be32(b, next).toLong() to text.trim().removePrefix("\n")
            o = next + 4
        }
        return out.sortedBy { it.first }
    }

    // ---------------- Écriture (MP3) ----------------

    private fun utf16z(s: String): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(s.toByteArray(Charsets.UTF_16)) // avec BOM
        out.write(0); out.write(0)
        return out.toByteArray()
    }

    private fun usltFrame(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(1); out.write("und".toByteArray()); out.write(utf16z(""))
        out.write(text.toByteArray(Charsets.UTF_16))
        return out.toByteArray()
    }

    private fun syltFrame(lines: List<Pair<Long, String>>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(1); out.write("und".toByteArray()); out.write(2); out.write(1); out.write(utf16z(""))
        lines.forEach { (t, text) ->
            out.write(utf16z(text))
            out.write((t shr 24).toInt() and 0xff); out.write((t shr 16).toInt() and 0xff)
            out.write((t shr 8).toInt() and 0xff); out.write(t.toInt() and 0xff)
        }
        return out.toByteArray()
    }

    private fun sizeBytes(size: Int, syncsafe: Boolean) = if (syncsafe)
        byteArrayOf((size shr 21 and 0x7f).toByte(), (size shr 14 and 0x7f).toByte(), (size shr 7 and 0x7f).toByte(), (size and 0x7f).toByte())
    else byteArrayOf((size shr 24).toByte(), (size shr 16).toByte(), (size shr 8).toByte(), size.toByte())

    /** Ajoute (ou remplace) les paroles d'un MP3 local. Le texte brut sert aux autres lecteurs. */
    fun writeMp3(file: File, lyrics: Lyrics): Boolean = runCatching {
        val bytes = file.readBytes()
        val head = bytes.copyOfRange(0, minOf(10, bytes.size))
        val hasTag = head.size == 10 && String(head, 0, 3, Charsets.ISO_8859_1) == "ID3" && head[3].toInt() in 3..4
        val major = if (hasTag) head[3].toInt() else 3
        val tagLen = if (hasTag) 10 + syncsafe(head, 6) else 0
        val frames = if (hasTag) parseId3(head, bytes.copyOfRange(10, tagLen))?.frames.orEmpty() else emptyList()
        val kept = frames.filterNot { it.first == "USLT" || it.first == "SYLT" }

        val plain = lyrics.plain ?: lyrics.synced?.joinToString("\n") { it.second }
        val newFrames = kept.toMutableList()
        if (!plain.isNullOrBlank()) newFrames += "USLT" to usltFrame(plain)
        if (!lyrics.synced.isNullOrEmpty()) newFrames += "SYLT" to syltFrame(lyrics.synced)

        val body = ByteArrayOutputStream()
        newFrames.forEach { (id, data) ->
            body.write(id.toByteArray(Charsets.ISO_8859_1))
            body.write(sizeBytes(data.size, major == 4))
            body.write(0); body.write(0)
            body.write(data)
        }
        repeat(1024) { body.write(0) } // remplissage
        val tagBody = body.toByteArray()
        val header = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), major.toByte(), 0, 0) +
            sizeBytes(tagBody.size, true)
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.outputStream().use { out ->
            out.write(header); out.write(tagBody)
            out.write(bytes, tagLen, bytes.size - tagLen)
        }
        tmp.renameTo(file)
    }.onFailure { Log.w(TAG, "write", it) }.getOrDefault(false)

    // ---------------- FLAC ----------------

    private fun readFlac(input: InputStream): Lyrics? {
        val d = DataInputStream(input)
        val magic = ByteArray(4); d.readFully(magic)
        if (String(magic, Charsets.ISO_8859_1) != "fLaC") return null
        while (true) {
            val h = d.readUnsignedByte()
            val last = h and 0x80 != 0
            val type = h and 0x7f
            val len = (d.readUnsignedByte() shl 16) or (d.readUnsignedByte() shl 8) or d.readUnsignedByte()
            if (type == 4) {
                val b = ByteArray(len); d.readFully(b)
                fun le32(o: Int) = (b[o].toInt() and 0xff) or (b[o + 1].toInt() and 0xff shl 8) or (b[o + 2].toInt() and 0xff shl 16) or (b[o + 3].toInt() and 0xff shl 24)
                var o = 4 + le32(0)
                val n = le32(o); o += 4
                val map = HashMap<String, String>()
                repeat(n) {
                    val l = le32(o); o += 4
                    val kv = String(b, o, l, Charsets.UTF_8); o += l
                    val i = kv.indexOf('=')
                    if (i > 0) map[kv.substring(0, i).uppercase()] = kv.substring(i + 1)
                }
                val text = map["SYNCEDLYRICS"] ?: map["LYRICS"] ?: map["UNSYNCEDLYRICS"] ?: return null
                return fromText(text)
            } else {
                d.skipBytes(len)
            }
            if (last) return null
        }
    }

    // ---------------- M4A ----------------

    private fun readM4a(input: InputStream): Lyrics? {
        val d = DataInputStream(input)
        // parcours séquentiel des atomes de premier niveau jusqu'à « moov »
        while (true) {
            val size = d.readInt().toLong() and 0xffffffffL
            val type = ByteArray(4).also { d.readFully(it) }.let { String(it, Charsets.ISO_8859_1) }
            val payload = when (size) { 1L -> d.readLong() - 16; 0L -> return null; else -> size - 8 }
            if (type == "moov") {
                if (payload > 32 * 1024 * 1024) return null
                val b = ByteArray(payload.toInt()); d.readFully(b)
                return findLyr(b, 0, b.size)?.let(::fromText)
            }
            var left = payload
            while (left > 0) left -= d.skip(left).also { if (it <= 0) return null }
        }
    }

    private fun findLyr(b: ByteArray, from: Int, to: Int): String? {
        var o = from
        while (o + 8 <= to) {
            val size = be32(b, o)
            if (size < 8 || o + size > to) return null
            val type = String(b, o + 4, 4, Charsets.ISO_8859_1)
            when {
                type == "©lyr" -> {
                    // atome « data » : 8 octets d'en-tête + 8 octets (type, locale)
                    val dataSize = be32(b, o + 8)
                    return String(b, o + 24, dataSize - 16, Charsets.UTF_8)
                }
                type == "meta" -> findLyr(b, o + 12, o + size)?.let { return it }
                type in setOf("udta", "ilst") -> findLyr(b, o + 8, o + size)?.let { return it }
            }
            o += size
        }
        return null
    }
}


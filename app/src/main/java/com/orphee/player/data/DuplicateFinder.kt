package com.orphee.player.data

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Groupe de fichiers qui semblent être le même morceau. */
data class DuplicateGroup(val tracks: List<Track>, val reason: String)

/**
 * Doublons probables : même artiste, titre très proche une fois nettoyé (« Official Video »,
 * « Remastered », « feat. »…), durée presque identique. Les versions « live », « acoustic »,
 * « remix »… ne sont jamais confondues avec l'original.
 */
object DuplicateFinder {
    private val noise = Regex(
        "\\b(official|video|clip|audio|lyrics?|lyric video|visuali[sz]er|hd|hq|4k|remaster(ed)?( \\d{4})?|\\d{4} remaster(ed)?|" +
            "explicit|clean|version originale|album version|radio edit|single version|mv|m v)\\b"
    )
    private val variants = listOf("live", "acoustic", "acoustique", "remix", "instrumental", "karaoke", "cover", "demo",
        "unplugged", "edit", "extended", "orchestral", "piano", "sped up", "slowed", "nightcore", "reprise")

    private fun base(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    /** Titre sans parenthèses de « bruit », sans « feat. », sans ponctuation. */
    fun cleanTitle(t: String): String {
        var s = base(t)
        s = s.replace(Regex("[(\\[{][^)\\]}]*[)\\]}]")) { m -> if (variants.any { v -> m.value.contains(v) }) m.value else " " }
        s = s.replace(Regex("\\b(feat|ft|featuring)\\b.*$"), " ")
        s = s.replace(noise, " ")
        return s.replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    private fun variantTags(t: String) = variants.filter { base(t).contains(it) }.toSet()

    private fun cleanArtist(a: String) = base(a).replace(Regex("\\b(feat|ft|featuring)\\b.*$"), "")
        .replace(Regex("^the "), "").replace(Regex("[^a-z0-9]+"), "")

    /** Ressemblance 0..1 (distance d'édition normalisée). */
    fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = min(min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            System.arraycopy(cur, 0, prev, 0, cur.size)
        }
        return 1.0 - prev[b.length].toDouble() / max(a.length, b.length)
    }

    fun find(tracks: List<Track>): List<DuplicateGroup> {
        val byArtist = tracks.groupBy { cleanArtist(it.artist) }
        val groups = mutableListOf<DuplicateGroup>()
        for ((_, list) in byArtist) {
            if (list.size < 2) continue
            val cleaned = list.map { cleanTitle(it.title) }
            val tags = list.map { variantTags(it.title) }
            // union-find
            val parent = IntArray(list.size) { it }
            fun root(i: Int): Int { var x = i; while (parent[x] != x) x = parent[x]; return x }
            val why = HashMap<Int, String>()
            for (i in list.indices) for (j in i + 1 until list.size) {
                if (tags[i] != tags[j]) continue
                val a = list[i]; val b = list[j]
                val dt = abs(a.durationMs - b.durationMs) / 1000
                val sim = similarity(cleaned[i], cleaned[j])
                val sameAlbum = base(a.album).trim() == base(b.album).trim()
                val dup = when {
                    sim >= 0.999 && dt <= 3 -> "titre et durée identiques"
                    sim >= 0.999 && dt <= 15 -> "même titre, durée à ${dt}s près"
                    sim >= 0.88 && dt <= 4 -> "titre très proche, même durée"
                    sim >= 0.8 && dt <= 2 && sameAlbum -> "même album, titre proche, même durée"
                    else -> null
                }
                if (dup != null) {
                    val ri = root(i); val rj = root(j)
                    if (ri != rj) parent[rj] = ri
                    why.putIfAbsent(root(i), dup)
                }
            }
            list.indices.groupBy { root(it) }.values.filter { it.size > 1 }.forEach { idx ->
                val r = root(idx.first())
                groups += DuplicateGroup(
                    // le plus gros fichier (souvent la meilleure qualité) en premier
                    idx.map { list[it] }.sortedWith(compareByDescending<Track> { it.sizeBytes }.thenBy { it.dateAdded }),
                    why[r] ?: "titres proches",
                )
            }
        }
        return groups.sortedBy { it.tracks.first().artist.lowercase() }
    }
}

package com.orphee.player.glyph

import java.text.Normalizer
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Cassette : bobines qui tournent selon l'énergie, bande qui s'illumine sur les basses. */
internal class CassettePattern : GlyphPattern("cassette", "Cassette") {
    private var angle = 0f
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        out.fill(0f)
        val sc = n / 13f
        fun r(x: Float, y: Float, v: Float) = out.put(n, (x * sc).toInt(), (y * sc).toInt(), v)
        // boîtier
        for (x in 0..12) { r(x.toFloat(), 2f, 0.6f); r(x.toFloat(), 10f, 0.6f) }
        for (y in 2..10) { r(0f, y.toFloat(), 0.6f); r(12f, y.toFloat(), 0.6f) }
        // fenêtre / bande
        for (x in 3..9) r(x.toFloat(), 8f, 0.3f + inp.bass * 0.7f)
        // bobines : cercle + rayon qui tourne
        angle += inp.dt * (1.5f + inp.energy * 14f)
        for ((cx, cy) in listOf(4f to 5f, 8f to 5f)) {
            for (k in 0 until 8) {
                val a = k * PI.toFloat() / 4
                r(cx + cos(a) * 1.6f, cy + sin(a) * 1.6f, 0.45f)
            }
            for (d in 0..1) r(cx + cos(angle) * d, cy + sin(angle) * d, 1f)
            r(cx + cos(angle + PI.toFloat()) * 1, cy + sin(angle + PI.toFloat()) * 1, 1f)
        }
        // vis en bas qui clignotent sur les temps forts
        if (inp.beat || inp.bass > 0.7f) { r(3f, 11f, 1f); r(9f, 11f, 1f) }
    }
}

/** Notes de musique qui tombent, plus nombreuses avec l'intensité, et rebondissent sur les temps forts. */
internal class NotesRain : GlyphPattern("notes", "Pluie de notes") {
    private class Note(var x: Float, var y: Float, var vy: Float, val big: Boolean)
    private val notes = ArrayList<Note>()
    private val rnd = Random(21)
    private var spawn = 0f
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        out.fill(0f)
        spawn += inp.dt * (0.6f + inp.energy * 6f)
        while (spawn >= 1f) { spawn -= 1f; notes += Note(rnd.nextInt(n - 2).toFloat(), -3f, 3f + rnd.nextFloat() * 4f, rnd.nextBoolean()) }
        val it = notes.iterator()
        while (it.hasNext()) {
            val note = it.next()
            note.y += note.vy * inp.dt
            if (inp.beat && note.y > n - 5) note.vy = -note.vy * 0.8f
            note.vy += 2f * inp.dt
            if (note.y > n + 2) { it.remove(); continue }
            val x = note.x.toInt(); val y = note.y.toInt()
            val v = 0.5f + inp.energy * 0.5f
            // tête + hampe (+ drapeau pour les croches)
            out.put(n, x, y + 2, v); out.put(n, x + 1, y + 2, v)
            out.put(n, x + 1, y + 1, v); out.put(n, x + 1, y, v)
            if (note.big) out.put(n, x + 2, y, v)
        }
        if (notes.size > 60) notes.subList(0, notes.size - 60).clear()
    }
}

/** Oscilloscope : la forme d'onde réelle, en ligne continue. */
internal class Oscilloscope : GlyphPattern("scope", "Oscilloscope") {
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        out.fill(0f)
        val c = (n - 1) / 2f
        var prev = -1
        for (x in 0 until n) {
            val w = inp.wave[(x * inp.wave.size / n).coerceIn(0, inp.wave.size - 1)]
            val y = (c - w * c).roundToInt().coerceIn(0, n - 1)
            out.put(n, x, y, 1f)
            if (prev >= 0) for (yy in min(prev, y)..max(prev, y)) out.put(n, x, yy, 0.6f)
            prev = y
        }
        for (x in 0 until n step 2) out.put(n, x, c.toInt(), 0.12f) // axe
    }
}

/** Égaliseur circulaire : barres en rayons depuis le centre, rotation lente. */
internal class RadialEq : GlyphPattern("radial", "Égaliseur rond") {
    private var rot = 0f
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        out.fill(0f)
        rot += inp.dt * 0.4f
        val c = (n - 1) / 2f
        val rays = 16
        for (i in 0 until rays) {
            val a = rot + i * 2 * PI.toFloat() / rays
            val level = inp.bands[(i * inp.bands.size / rays)]
            val len = 1.5f + level * (n / 2f - 1.5f)
            var r = 1.2f
            while (r <= len) {
                out.put(n, (c + cos(a) * r).roundToInt(), (c + sin(a) * r).roundToInt(), 0.35f + 0.65f * r / (n / 2f))
                r += 0.5f
            }
        }
    }
}

/** Cœur qui se remplit de bas en haut selon l'intensité, et déborde sur les temps forts. */
internal class HeartFill : GlyphPattern("heartfill", "Cœur rempli") {
    private var level = 0f
    private var burst = 0f
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        out.fill(0f)
        level += ((inp.energy * 1.4f).coerceAtMost(1f) - level) * min(1f, inp.dt * 6f)
        burst = if (inp.beat) 1f else max(0f, burst - inp.dt * 2.5f)
        val c = (n - 1) / 2f
        val fillRow = n - 1 - (level * n).toInt()
        for (y in 0 until n) for (x in 0 until n) {
            val px = (x - c) / (n / 2f) * 1.25f
            val py = -(y - c - 0.5f) / (n / 2f) * 1.25f
            val f = (px * px + py * py - 1).let { it * it * it } - px * px * py * py * py
            when {
                f > 0f -> if (burst > 0f && f < 0.15f * burst) out[y * n + x] = 0.3f * burst
                f > -0.03f -> out[y * n + x] = 0.7f
                y >= fillRow -> out[y * n + x] = 1f
                else -> out[y * n + x] = 0.08f
            }
        }
    }
}

/** Envahisseurs rétro : avancent d'un pas à chaque temps fort, le vaisseau tire sur les basses. */
internal class Invaders : GlyphPattern("invaders", "Envahisseurs") {
    private var offset = 0
    private var dir = 1
    private var drop = 0
    private var frame = false
    private val shots = ArrayList<Pair<Int, Float>>()
    private var shipX = 6f
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        out.fill(0f)
        if (inp.beat) {
            frame = !frame
            offset += dir
            if (offset > 2 || offset < -1) { dir = -dir; drop = (drop + 1) % 4 }
        }
        val alien = if (frame) listOf("X.X", ".X.", "X.X") else listOf(".X.", "XXX", "X.X")
        for (row in 0 until 2) for (col in 0 until 3) {
            val ox = 1 + col * 4 + offset
            val oy = 1 + row * 4 + drop
            alien.forEachIndexed { y, line -> line.forEachIndexed { x, ch -> if (ch == 'X') out.put(n, ox + x, oy + y, 0.85f) } }
        }
        shipX += (sin(inp.time * 1.3f) * 4f + 6f - shipX) * min(1f, inp.dt * 3f)
        val sx = shipX.roundToInt()
        out.put(n, sx, n - 2, 1f); out.put(n, sx - 1, n - 1, 1f); out.put(n, sx, n - 1, 1f); out.put(n, sx + 1, n - 1, 1f)
        if (inp.bass > 0.55f && shots.size < 4 && Random.nextFloat() < 0.3f) shots += sx to (n - 3f)
        val it = shots.listIterator()
        while (it.hasNext()) {
            val (x, y) = it.next()
            val ny = y - inp.dt * 18f
            if (ny < 0) it.remove() else { it.set(x to ny); out.put(n, x, ny.toInt(), 1f) }
        }
    }
}

/** Feu d'artifice : une gerbe par temps fort, d'autant plus grande que la basse est forte. */
internal class Fireworks : GlyphPattern("fireworks", "Feu d'artifice") {
    private class Spark(var x: Float, var y: Float, val vx: Float, var vy: Float, var life: Float)
    private val sparks = ArrayList<Spark>()
    private val rnd = Random(33)
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        out.fill(0f)
        if (inp.beat) {
            val cx = 2f + rnd.nextFloat() * (n - 4); val cy = 2f + rnd.nextFloat() * (n / 2f)
            val count = 10 + (inp.bass * 20).toInt()
            repeat(count) {
                val a = rnd.nextFloat() * 2 * PI.toFloat(); val sp = (2f + rnd.nextFloat() * 5f) * (0.6f + inp.bass)
                sparks += Spark(cx, cy, cos(a) * sp, sin(a) * sp, 1f)
            }
        }
        val it = sparks.iterator()
        while (it.hasNext()) {
            val s = it.next()
            s.x += s.vx * inp.dt; s.y += s.vy * inp.dt; s.vy += 4f * inp.dt; s.life -= inp.dt * 0.9f
            if (s.life <= 0f) it.remove() else out.put(n, s.x.toInt(), s.y.toInt(), s.life)
        }
        if (sparks.size > 300) sparks.subList(0, sparks.size - 300).clear()
    }
}

/** Texte qui défile : titre · artiste, police pixel 3×5. */
internal class TextScroll : GlyphPattern("text", "Texte défilant") {
    private var offset = 0f
    private var lastText = ""
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        out.fill(0f)
        val text = Normalizer.normalize(inp.text.uppercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "") + "   "
        if (text != lastText) { lastText = text; offset = -n.toFloat() }
        val scale = if (n >= 20) 2 else 1
        val width = text.length * 4 * scale
        offset += inp.dt * (5f + inp.energy * 6f) * scale
        if (offset > width) offset = -n.toFloat()
        val top = (n - 5 * scale) / 2
        text.forEachIndexed { i, ch ->
            val glyph = FONT[ch] ?: FONT['?']!!
            val baseX = i * 4 * scale - offset.toInt()
            if (baseX > n || baseX + 3 * scale < 0) return@forEachIndexed
            glyph.forEachIndexed { y, row -> row.forEachIndexed { x, c ->
                if (c == 'X') for (dy in 0 until scale) for (dx in 0 until scale)
                    out.put(n, baseX + x * scale + dx, top + y * scale + dy, 0.6f + 0.4f * inp.energy)
            } }
        }
    }

    companion object {
        private fun g(vararg rows: String) = rows.toList()
        val FONT: Map<Char, List<String>> = mapOf(
            'A' to g(".X.", "X.X", "XXX", "X.X", "X.X"), 'B' to g("XX.", "X.X", "XX.", "X.X", "XX."),
            'C' to g(".XX", "X..", "X..", "X..", ".XX"), 'D' to g("XX.", "X.X", "X.X", "X.X", "XX."),
            'E' to g("XXX", "X..", "XX.", "X..", "XXX"), 'F' to g("XXX", "X..", "XX.", "X..", "X.."),
            'G' to g(".XX", "X..", "X.X", "X.X", ".XX"), 'H' to g("X.X", "X.X", "XXX", "X.X", "X.X"),
            'I' to g("XXX", ".X.", ".X.", ".X.", "XXX"), 'J' to g("..X", "..X", "..X", "X.X", ".X."),
            'K' to g("X.X", "X.X", "XX.", "X.X", "X.X"), 'L' to g("X..", "X..", "X..", "X..", "XXX"),
            'M' to g("X.X", "XXX", "XXX", "X.X", "X.X"), 'N' to g("XX.", "X.X", "X.X", "X.X", "X.X"),
            'O' to g(".X.", "X.X", "X.X", "X.X", ".X."), 'P' to g("XX.", "X.X", "XX.", "X..", "X.."),
            'Q' to g(".X.", "X.X", "X.X", "XX.", ".XX"), 'R' to g("XX.", "X.X", "XX.", "X.X", "X.X"),
            'S' to g(".XX", "X..", ".X.", "..X", "XX."), 'T' to g("XXX", ".X.", ".X.", ".X.", ".X."),
            'U' to g("X.X", "X.X", "X.X", "X.X", "XXX"), 'V' to g("X.X", "X.X", "X.X", "X.X", ".X."),
            'W' to g("X.X", "X.X", "XXX", "XXX", "X.X"), 'X' to g("X.X", "X.X", ".X.", "X.X", "X.X"),
            'Y' to g("X.X", "X.X", ".X.", ".X.", ".X."), 'Z' to g("XXX", "..X", ".X.", "X..", "XXX"),
            '0' to g("XXX", "X.X", "X.X", "X.X", "XXX"), '1' to g(".X.", "XX.", ".X.", ".X.", "XXX"),
            '2' to g("XX.", "..X", ".X.", "X..", "XXX"), '3' to g("XX.", "..X", ".X.", "..X", "XX."),
            '4' to g("X.X", "X.X", "XXX", "..X", "..X"), '5' to g("XXX", "X..", "XX.", "..X", "XX."),
            '6' to g(".XX", "X..", "XXX", "X.X", "XXX"), '7' to g("XXX", "..X", ".X.", ".X.", ".X."),
            '8' to g("XXX", "X.X", "XXX", "X.X", "XXX"), '9' to g("XXX", "X.X", "XXX", "..X", "XX."),
            ' ' to g("...", "...", "...", "...", "..."), '.' to g("...", "...", "...", "...", ".X."),
            '-' to g("...", "...", "XXX", "...", "..."), '\'' to g(".X.", ".X.", "...", "...", "..."),
            '!' to g(".X.", ".X.", ".X.", "...", ".X."), '?' to g("XX.", "..X", ".X.", "...", ".X."),
            '&' to g(".X.", "X.X", ".X.", "X.X", ".XX"), '/' to g("..X", "..X", ".X.", "X..", "X.."),
            '(' to g(".X.", "X..", "X..", "X..", ".X."), ')' to g(".X.", "..X", "..X", "..X", ".X."),
            '·' to g("...", "...", ".X.", "...", "..."),
        )
    }
}

/** Pochette en niveaux de gris, qui pulse légèrement avec la musique. */
internal class ArtPattern : GlyphPattern("art", "Pochette") {
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        val art = inp.art
        if (art == null) { out.fill(0f); out.put(n, n / 2, n / 2, 0.5f); return }
        val gain = 0.7f + inp.bass * 0.5f
        for (y in 0 until n) for (x in 0 until n) {
            val v = art[(y * 32 / n) * 32 + (x * 32 / n)]
            out[y * n + x] = (v * gain).coerceIn(0f, 1f).let { if (it < 0.1f) 0f else it }
        }
    }
}

/** Spectrogramme : l'historique du spectre défile de droite à gauche. */
internal class Spectrogram : GlyphPattern("spectro", "Spectrogramme") {
    private var columns = ArrayDeque<FloatArray>()
    private var acc = 0f
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        acc += inp.dt
        if (acc >= 0.08f) {
            acc = 0f
            val col = FloatArray(n) { y -> inp.bands[((n - 1 - y) * inp.bands.size / n).coerceIn(0, inp.bands.size - 1)] }
            columns.addLast(col)
            while (columns.size > n) columns.removeFirst()
        }
        out.fill(0f)
        val start = n - columns.size
        columns.forEachIndexed { i, col -> for (y in 0 until n) out[y * n + start + i] = if (col[y] < 0.15f) 0f else col[y] }
    }
}

/** Ambiance : lueur lente et douce (fonctionne aussi sans musique). */
internal class Ambient : GlyphPattern("ambient", "Ambiance") {
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        val c = (n - 1) / 2f
        val t = inp.time
        for (y in 0 until n) for (x in 0 until n) {
            val d = sqrt((x - c) * (x - c) + (y - c) * (y - c)) / (n / 2f)
            val wave = 0.5f + 0.5f * sin(t * 0.8f - d * 3f) * cos(t * 0.37f + atan2(y - c, x - c))
            out[y * n + x] = if (d > 1.05f) 0f else (0.12f + 0.45f * wave * (1f - d * 0.6f) + inp.energy * 0.3f).coerceIn(0f, 1f)
        }
    }
}


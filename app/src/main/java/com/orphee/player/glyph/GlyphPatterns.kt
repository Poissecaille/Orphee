package com.orphee.player.glyph

import com.orphee.player.audio.AudioAnalyzer
import com.orphee.player.audio.SpectrumFrame
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Signal audio lissé fourni aux motifs. Valeurs 0..1. */
class GlyphInput {
    val bands = FloatArray(32)
    var energy = 0f
    var bass = 0f
    var mid = 0f
    var treble = 0f
    /** Vrai pendant la frame où un temps fort (basse) est détecté. */
    var beat = false
    /** Temps écoulé (s), pour les animations. */
    var time = 0f
    var dt = 0.033f
    /** Forme d'onde récente (-1..1). */
    val wave = FloatArray(32)
    /** Texte à faire défiler (titre · artiste). */
    var text = "ORPHEE"
    /** Pochette en niveaux de gris 32×32 (0..1), ou null. */
    var art: FloatArray? = null
    /** Avancement du morceau (0..1). */
    var progress = 0f
    var playing = true
}

/**
 * Transforme les trames du spectre en signal lissé, avec gain réglable et détection de temps forts.
 * En mode démo (aucun son), génère un signal synthétique à 120 BPM pour prévisualiser les motifs.
 */
class GlyphSignal {
    val input = GlyphInput()
    private val raw = FloatArray(input.bands.size)
    private var bassAvg = 0f
    private var sinceBeat = 1f
    private val rnd = Random(7)

    fun update(frame: SpectrumFrame?, dt: Float, sensitivity: Float, demo: Boolean): GlyphInput {
        val inp = input
        inp.dt = dt
        inp.time += dt
        sinceBeat += dt
        val n = raw.size
        if (frame != null) {
            AudioAnalyzer.resample(frame.bands, n, raw)
            for (k in inp.wave.indices) inp.wave[k] = frame.wave.getOrElse(k) { 0f }
        } else if (demo) {
            for (k in inp.wave.indices) inp.wave[k] = 0.6f * sin(inp.time * 9f + k * 0.45f) * (0.5f + 0.5f * sin(inp.time * 2f))
            val phase = (inp.time * 2f) % 1f // 120 BPM
            val kick = (1f - phase).pow(3)
            for (i in 0 until n) {
                val f = i.toFloat() / n
                val wobble = 0.5f + 0.5f * sin(inp.time * (1.3f + f * 3f) + i)
                raw[i] = (kick * (1f - f) * 0.9f + wobble * 0.45f * (0.4f + f * 0.4f) + rnd.nextFloat() * 0.08f).coerceIn(0f, 1f)
            }
        } else {
            raw.fill(0f)
            for (k in inp.wave.indices) inp.wave[k] *= 0.8f
        }
        var e = 0f; var b = 0f; var m = 0f; var t = 0f
        for (i in 0 until n) {
            val v = (raw[i] * sensitivity).coerceIn(0f, 1f)
            // montée rapide, descente douce
            inp.bands[i] = if (v > inp.bands[i]) v * 0.7f + inp.bands[i] * 0.3f else max(v, inp.bands[i] - 2.5f * dt)
            e += inp.bands[i]
            when {
                i < n / 6 -> b += inp.bands[i]
                i < n * 2 / 3 -> m += inp.bands[i]
                else -> t += inp.bands[i]
            }
        }
        inp.energy = e / n
        inp.bass = b / (n / 6)
        inp.mid = m / (n * 2 / 3 - n / 6)
        inp.treble = t / (n - n * 2 / 3)
        inp.beat = inp.bass > bassAvg * 1.3f + 0.08f && inp.bass > 0.35f && sinceBeat > 0.18f
        if (inp.beat) sinceBeat = 0f
        bassAvg = bassAvg * 0.9f + inp.bass * 0.1f
        return inp
    }
}

/** Un motif dessine une image n×n de luminosités 0..1 (index = y * n + x, y = 0 en haut). */
abstract class GlyphPattern(val id: String, val label: String) {
    /** Rendu partagé avec les motifs déclarés dans d'autres fichiers. */
    fun FloatArray.put(n: Int, x: Int, y: Int, v: Float) = plot(n, x, y, v)

    abstract fun render(inp: GlyphInput, out: FloatArray, n: Int)

    protected fun FloatArray.plot(n: Int, x: Int, y: Int, v: Float) {
        if (x in 0 until n && y in 0 until n) {
            val i = y * n + x
            if (v > this[i]) this[i] = min(1f, v)
        }
    }

    companion object {
        val ids = listOf(
            "dancer", "cassette", "notes", "bars", "mirror", "radial", "scope", "spectro", "sun", "pulse", "wave",
            "sparks", "fireworks", "vortex", "heart", "heartfill", "fire", "rings", "invaders", "text", "art", "ambient",
        )
        fun create(id: String): GlyphPattern = when (id) {
            "mirror" -> MirrorBars()
            "sun" -> Sun()
            "pulse" -> Pulse()
            "wave" -> Wave()
            "sparks" -> Sparks()
            "vortex" -> Vortex()
            "heart" -> Heart()
            "fire" -> Fire()
            "rings" -> Rings()
            "dancer" -> Dancer()
            "cassette" -> CassettePattern()
            "notes" -> NotesRain()
            "scope" -> Oscilloscope()
            "radial" -> RadialEq()
            "heartfill" -> HeartFill()
            "invaders" -> Invaders()
            "fireworks" -> Fireworks()
            "text" -> TextScroll()
            "art" -> ArtPattern()
            "spectro" -> Spectrogram()
            "ambient" -> Ambient()
            else -> Bars()
        }
        fun label(id: String) = create(id).label
    }
}

/** Égaliseur classique avec chapeaux qui retombent. */
private class Bars : GlyphPattern("bars", "Barres") {
    private var peaks = FloatArray(0)
    private val cols = FloatArray(32)
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        out.fill(0f)
        if (peaks.size != n) peaks = FloatArray(n)
        AudioAnalyzer.resample(inp.bands, n, cols)
        for (x in 0 until n) {
            val h = cols[x] * n
            peaks[x] = max(h, peaks[x] - 6f * inp.dt * n / 13f)
            val top = h.toInt()
            for (y in 0 until top) out.plot(n, x, n - 1 - y, 0.35f + 0.65f * y / n)
            out.plot(n, x, n - 1 - peaks[x].toInt().coerceAtMost(n - 1), 1f)
        }
    }
}

/** Barres symétriques depuis la ligne centrale, graves au centre. */
private class MirrorBars : GlyphPattern("mirror", "Miroir") {
    private val cols = FloatArray(32)
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        out.fill(0f)
        val half = (n + 1) / 2
        AudioAnalyzer.resample(inp.bands, half, cols)
        val c = n / 2
        for (k in 0 until half) {
            val h = (cols[k] * half).toInt()
            for (x in listOf(c - k, c + k)) for (d in 0..h) {
                val v = 1f - d.toFloat() / (half + 1) * 0.6f
                out.plot(n, x, c - d, v); out.plot(n, x, c + d, v)
            }
        }
    }
}

/** Rayons autour du centre : la longueur suit le spectre, tourne doucement. */
private class Sun : GlyphPattern("sun", "Soleil") {
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        val c = (n - 1) / 2f
        val rMax = n / 2f
        val rot = inp.time * (0.3f + inp.energy)
        val nb = inp.bands.size
        for (y in 0 until n) for (x in 0 until n) {
            val dx = x - c; val dy = y - c
            val r = sqrt(dx * dx + dy * dy)
            var a = (atan2(dy, dx) + rot) / (2 * PI.toFloat())
            a -= floor(a)
            // spectre en miroir autour du cercle
            val idx = ((if (a < 0.5f) a * 2 else (1 - a) * 2) * (nb - 1)).toInt()
            val reach = 1.2f + inp.bands[idx] * (rMax - 1.2f)
            out[y * n + x] = when {
                r < 1.3f -> 0.4f + 0.6f * inp.bass
                r <= reach -> 0.25f + 0.75f * (1f - r / (rMax + 1))
                else -> 0f
            }
        }
    }
}

/** Anneaux qui partent du centre à chaque temps fort, cœur qui respire avec les basses. */
private class Pulse : GlyphPattern("pulse", "Pulsation") {
    private val rings = ArrayList<Float>()
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        out.fill(0f)
        if (inp.beat) rings.add(0f)
        val speed = n * 0.9f
        for (i in rings.indices) rings[i] = rings[i] + speed * inp.dt
        rings.removeAll { it > n * 0.75f }
        val c = (n - 1) / 2f
        val core = 0.8f + inp.bass * n * 0.25f
        for (y in 0 until n) for (x in 0 until n) {
            val r = sqrt((x - c) * (x - c) + (y - c) * (y - c))
            var v = if (r <= core) 0.3f + 0.7f * inp.bass else 0f
            for (rr in rings) {
                val d = abs(r - rr)
                if (d < 0.9f) v = max(v, (1f - d) * (1f - rr / (n * 0.75f)))
            }
            out[y * n + x] = v
        }
    }
}

/** Onde sinusoïdale qui défile ; amplitude = médiums, vitesse = énergie. */
private class Wave : GlyphPattern("wave", "Onde") {
    private var phase = 0f
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        out.fill(0f)
        phase += inp.dt * (2f + inp.energy * 8f)
        val c = (n - 1) / 2f
        val amp = 0.5f + inp.mid * (n / 2f - 0.5f)
        for (x in 0 until n) {
            val y = c + sin(x * 0.7f + phase) * amp
            val y2 = c + sin(x * 0.7f + phase + PI.toFloat()) * amp * inp.treble
            for (yy in 0 until n) {
                val d = min(abs(yy - y), abs(yy - y2) + 0.5f)
                if (d < 1.2f) out.plot(n, x, yy, 1f - d / 1.2f * 0.8f)
            }
        }
    }
}

/** Étincelles qui jaillissent sur les temps forts et retombent. */
private class Sparks : GlyphPattern("sparks", "Étincelles") {
    private class P(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float)
    private val ps = ArrayList<P>()
    private val rnd = Random(3)
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        out.fill(0f)
        val c = (n - 1) / 2f
        val spawn = (inp.energy * 3f).toInt() + if (inp.beat) n * 2 else 0
        repeat(spawn) {
            val a = rnd.nextFloat() * 2 * PI.toFloat()
            val s = (2f + rnd.nextFloat() * 6f) * (0.5f + inp.bass)
            ps.add(P(c, c, cos(a) * s, sin(a) * s, 1f))
        }
        val it = ps.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.x += p.vx * inp.dt; p.y += p.vy * inp.dt
            p.vy += 6f * inp.dt
            p.life -= inp.dt * 1.2f
            if (p.life <= 0f || p.x < -1 || p.x > n || p.y > n) it.remove()
            else out.plot(n, p.x.toInt(), p.y.toInt(), p.life)
        }
        if (ps.size > 400) ps.subList(0, ps.size - 400).clear()
    }
}

/** Spirale à trois bras ; elle accélère avec l'énergie. */
private class Vortex : GlyphPattern("vortex", "Tourbillon") {
    private var angle = 0f
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        angle += inp.dt * (1f + inp.energy * 6f)
        val c = (n - 1) / 2f
        val width = 0.6f + inp.bass * 1.6f
        for (y in 0 until n) for (x in 0 until n) {
            val dx = x - c; val dy = y - c
            val r = sqrt(dx * dx + dy * dy)
            val a = atan2(dy, dx) * 3 + r * 0.9f - angle * 3
            var m = (a / (2 * PI.toFloat())); m -= floor(m)
            val d = min(m, 1 - m) * 2 * PI.toFloat()
            out[y * n + x] = if (d < width && r <= n / 2f) (1f - d / width) * (0.35f + 0.65f * inp.energy * 1.5f).coerceAtMost(1f) else 0f
        }
    }
}

/** Cœur qui bat au rythme des basses. */
private class Heart : GlyphPattern("heart", "Cœur") {
    private var beat = 0f
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        beat = if (inp.beat) 1f else max(0f, beat - inp.dt * 3f)
        val scale = 0.72f + 0.18f * beat + 0.1f * inp.bass
        val c = (n - 1) / 2f
        for (y in 0 until n) for (x in 0 until n) {
            val px = (x - c) / (n / 2f) / scale * 1.25f
            val py = -(y - c - 0.5f) / (n / 2f) / scale * 1.25f
            val f = (px * px + py * py - 1).pow(3) - px * px * py * py * py
            out[y * n + x] = when {
                f <= -0.02f -> 0.35f + 0.65f * (0.4f + 0.6f * beat)
                f <= 0f -> 1f
                else -> 0f
            }
        }
    }
}

/** Feu : la chaleur monte depuis le bas, nourrie par l'énergie. */
private class Fire : GlyphPattern("fire", "Feu") {
    private var heat = FloatArray(0)
    private val rnd = Random(11)
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        if (heat.size != n * n) heat = FloatArray(n * n)
        val fuel = 0.25f + inp.energy * 0.9f + if (inp.beat) 0.4f else 0f
        for (x in 0 until n) heat[(n - 1) * n + x] = (fuel * (0.6f + rnd.nextFloat() * 0.6f)).coerceIn(0f, 1f)
        for (y in 0 until n - 1) for (x in 0 until n) {
            val sx = (x + rnd.nextInt(-1, 2)).coerceIn(0, n - 1)
            val below = heat[(y + 1) * n + sx]
            heat[y * n + x] = max(0f, below - rnd.nextFloat() * (2.2f / n) - 0.02f)
        }
        for (i in out.indices) out[i] = heat[i]
    }
}

/** Anneaux concentriques : chaque anneau = une bande (graves au centre). */
private class Rings : GlyphPattern("rings", "Anneaux") {
    private val lv = FloatArray(32)
    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        val k = (n + 1) / 2
        AudioAnalyzer.resample(inp.bands, k, lv)
        val c = (n - 1) / 2f
        for (y in 0 until n) for (x in 0 until n) {
            val r = sqrt((x - c) * (x - c) + (y - c) * (y - c))
            val i = r.toInt()
            out[y * n + x] = if (i < k) (lv[i] * 1.1f).coerceIn(0f, 1f).let { if (it < 0.12f) 0f else it } else 0f
        }
    }
}

/**
 * Petit bonhomme qui danse : il change de figure sur chaque temps fort (ou au tempo estimé),
 * rebondit sur les basses et passe d'une pose à l'autre en douceur.
 * Les poses sont définies sur une grille 13×13 puis mises à l'échelle de la matrice.
 */
private class Dancer : GlyphPattern("dancer", "Danseur") {
    // Articulations : cou, bassin, coude G, main G, coude D, main D, genou G, pied G, genou D, pied D
    private val poses: List<FloatArray> = listOf(
        // repos
        floatArrayOf(6f, 4f, 6f, 8f, 4f, 6f, 4f, 8f, 8f, 6f, 8f, 8f, 5f, 10f, 4.5f, 12f, 7f, 10f, 7.5f, 12f),
        // bras en Y
        floatArrayOf(6f, 4f, 6f, 8f, 4f, 3f, 3f, 1f, 8f, 3f, 9f, 1f, 5f, 10f, 4f, 12f, 7f, 10f, 8f, 12f),
        // bras en T
        floatArrayOf(6f, 4f, 6f, 8f, 4f, 4f, 2f, 4f, 8f, 4f, 10f, 4f, 5f, 10f, 4f, 12f, 7f, 10f, 8f, 12f),
        // disco (bras droit pointé en l'air, hanche sortie)
        floatArrayOf(6f, 4f, 6.5f, 8f, 4f, 6f, 5f, 8f, 8f, 3f, 10f, 1f, 5.5f, 10f, 4f, 12f, 8f, 10f, 8.5f, 12f),
        // disco miroir
        floatArrayOf(6f, 4f, 5.5f, 8f, 4f, 3f, 2f, 1f, 8f, 6f, 7f, 8f, 4f, 10f, 3.5f, 12f, 6.5f, 10f, 8f, 12f),
        // accroupi, bras devant
        floatArrayOf(6f, 5f, 6f, 9f, 4f, 6f, 2f, 5f, 8f, 6f, 10f, 5f, 4f, 10f, 4f, 12f, 8f, 10f, 8f, 12f),
        // coup de pied droit
        floatArrayOf(6f, 4f, 6f, 8f, 4f, 5f, 2f, 3f, 8f, 5f, 10f, 6f, 5f, 10f, 5f, 12f, 8f, 9f, 10f, 8f),
        // coup de pied gauche
        floatArrayOf(6f, 4f, 6f, 8f, 4f, 5f, 2f, 6f, 8f, 5f, 10f, 3f, 4f, 9f, 2f, 8f, 7f, 10f, 7f, 12f),
        // mains sur les hanches, jambes écartées
        floatArrayOf(6f, 4f, 6f, 8f, 4f, 5f, 5f, 8f, 8f, 5f, 7f, 8f, 4.5f, 10f, 3f, 12f, 7.5f, 10f, 9f, 12f),
    )
    private val cur = poses[0].copyOf()
    private var target = 0
    private var sinceChange = 0f
    private var lastBeatGap = 0.5f
    private var bounce = 0f
    private val rnd = Random(5)

    override fun render(inp: GlyphInput, out: FloatArray, n: Int) {
        out.fill(0f)
        sinceChange += inp.dt
        val dancing = inp.energy > 0.12f
        if (inp.beat) {
            lastBeatGap = sinceChange.coerceIn(0.25f, 1.2f)
            nextPose()
        } else if (dancing && sinceChange > lastBeatGap * 1.6f) {
            nextPose() // pas de temps fort détecté : on garde le tempo estimé
        } else if (!dancing && sinceChange > 1.5f) {
            target = 0
        }
        // interpolation vers la pose cible
        val k = (inp.dt * if (dancing) 14f else 4f).coerceAtMost(1f)
        val t = poses[target]
        for (i in cur.indices) cur[i] += (t[i] - cur[i]) * k
        // rebond sur les basses (le corps descend, les pieds restent au sol)
        bounce = max(inp.bass * 1.2f, bounce - inp.dt * 4f)

        val sc = n / 13f
        fun X(i: Int) = cur[i * 2] * sc
        fun Y(i: Int, legs: Boolean = false) = (cur[i * 2 + 1] + if (legs) 0f else bounce) * sc
        val thick = n >= 20
        fun line(x0: Float, y0: Float, x1: Float, y1: Float, v: Float) {
            val steps = (max(abs(x1 - x0), abs(y1 - y0)) * 2).toInt().coerceAtLeast(1)
            for (s in 0..steps) {
                val x = x0 + (x1 - x0) * s / steps
                val y = y0 + (y1 - y0) * s / steps
                out.plot(n, x.toInt(), y.toInt(), v)
                if (thick) out.plot(n, x.toInt() + 1, y.toInt(), v)
            }
        }
        val body = 0.75f + 0.25f * inp.energy
        // tronc
        line(X(0), Y(0), X(1), Y(1), body)
        // bras (depuis le cou)
        line(X(0), Y(0), X(2), Y(2), body); line(X(2), Y(2), X(3), Y(3), body)
        line(X(0), Y(0), X(4), Y(4), body); line(X(4), Y(4), X(5), Y(5), body)
        // jambes (depuis le bassin ; genoux suivent le rebond à moitié)
        val kneeY = { i: Int -> (cur[i * 2 + 1] + bounce * 0.5f) * sc }
        line(X(1), Y(1), X(6), kneeY(6), body); line(X(6), kneeY(6), X(7), Y(7, true), body)
        line(X(1), Y(1), X(8), kneeY(8), body); line(X(8), kneeY(8), X(9), Y(9, true), body)
        // tête : petit anneau au-dessus du cou
        val hx = X(0); val hy = Y(0) - 2f * sc
        val r = max(1f, sc)
        for (dy in -r.toInt()..r.toInt()) for (dx in -r.toInt()..r.toInt()) {
            val d = sqrt((dx * dx + dy * dy).toFloat())
            if (d <= r + 0.3f) out.plot(n, (hx + dx).toInt(), (hy + dy).toInt(), if (d >= r - 0.5f) 1f else 0.5f)
        }
        // sol qui scintille avec les aigus
        for (x in 0 until n) if (rnd.nextFloat() < inp.treble * 0.5f) out.plot(n, x, n - 1, 0.25f + inp.treble * 0.5f)
    }

    private fun nextPose() {
        var next = target
        while (next == target) next = 1 + rnd.nextInt(poses.size - 1)
        target = next
        sinceChange = 0f
    }
}

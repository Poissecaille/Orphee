package com.orphee.player.ui.visualizer

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.orphee.player.audio.AudioAnalyzer
import com.orphee.player.ui.theme.PixelPalette
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** État d'animation : niveaux lissés, chapeaux de crête et flash de basse. */
private class BarsState(var count: Int) {
    var levels = FloatArray(count)
    var peaks = FloatArray(count)
    var peakHold = FloatArray(count)
    var peakVel = FloatArray(count)
    val scratch = FloatArray(64)
    var flash = 0f
    var bassAvg = 0f
    var lastNanos = 0L

    fun resize(n: Int) {
        if (n == count) return
        count = n
        levels = FloatArray(n); peaks = FloatArray(n); peakHold = FloatArray(n); peakVel = FloatArray(n)
    }
}

/**
 * Égaliseur 8-bit : colonnes de blocs, chapeaux qui retombent avec gravité, flash sur les basses,
 * reflet et scanlines CRT optionnels.
 */
@Composable
fun PixelBarsVisualizer(
    analyzer: AudioAnalyzer,
    palette: PixelPalette,
    barCount: Int,
    crt: Boolean,
    reflection: Boolean,
    modifier: Modifier = Modifier,
    rows: Int = 18,
) {
    val state = remember { BarsState(barCount) }
    state.resize(barCount)
    var tick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(analyzer) {
        while (true) {
            withFrameNanos { now ->
                val dt = if (state.lastNanos == 0L) 0.016f else ((now - state.lastNanos) / 1e9f).coerceIn(0.001f, 0.1f)
                state.lastNanos = now
                val frame = analyzer.latest()
                val n = state.count
                val target = state.scratch
                if (frame != null) {
                    AudioAnalyzer.resample(frame.bands, n, target)
                    // détection simple de « beat » : basse nettement au-dessus de sa moyenne glissante
                    if (frame.bass > state.bassAvg * 1.25f + 0.06f && frame.bass > 0.35f) state.flash = 1f
                    state.bassAvg = state.bassAvg * 0.92f + frame.bass * 0.08f
                } else {
                    for (i in 0 until n) target[i] = 0f
                }
                val fall = 2.2f * dt
                for (i in 0 until n) {
                    val t = target[i]
                    state.levels[i] = if (t > state.levels[i]) t * 0.75f + state.levels[i] * 0.25f
                    else max(t, state.levels[i] - fall)
                    if (state.levels[i] >= state.peaks[i]) {
                        state.peaks[i] = state.levels[i]
                        state.peakHold[i] = 0.35f
                        state.peakVel[i] = 0f
                    } else if (state.peakHold[i] > 0f) {
                        state.peakHold[i] -= dt
                    } else {
                        state.peakVel[i] += 3.5f * dt
                        state.peaks[i] = max(state.levels[i], state.peaks[i] - state.peakVel[i] * dt)
                    }
                }
                state.flash = max(0f, state.flash - 3f * dt)
                tick = now
            }
        }
    }

    Canvas(modifier) {
        if (tick < 0L) return@Canvas // lecture de tick : redessine à chaque frame
        val n = state.count
        val reflectRows = if (reflection) rows / 4 else 0
        val gapRatio = 0.25f
        // taille de bloc entière pour un rendu net
        val bw = floor(size.width / (n + (n - 1) * gapRatio))
        val gap = max(1f, floor(bw * gapRatio))
        val bh = floor(size.height / (rows + reflectRows + 1) * 0.8f)
        val vgap = max(1f, floor(bh * 0.25f))
        val totalW = n * bw + (n - 1) * gap
        val ox = floor((size.width - totalW) / 2f)
        val baseY = floor((rows) * (bh + vgap))

        if (state.flash > 0f) drawRect(palette.accent.copy(alpha = 0.10f * state.flash))

        val dim = palette.surfaceHigh.copy(alpha = 0.45f)
        for (i in 0 until n) {
            val x = ox + i * (bw + gap)
            val lit = (state.levels[i] * rows).toInt().coerceIn(0, rows)
            for (r in 0 until rows) {
                val y = baseY - (r + 1) * (bh + vgap)
                val color = if (r < lit) barColor(palette, r.toFloat() / (rows - 1)) else dim
                drawRect(color, Offset(x, y), Size(bw, bh))
            }
            // chapeau
            val pr = (state.peaks[i] * rows).toInt().coerceIn(0, rows - 1)
            if (state.peaks[i] > 0.02f) {
                val y = baseY - (pr + 1) * (bh + vgap)
                drawRect(palette.peak, Offset(x, y), Size(bw, max(2f, bh * 0.5f)))
            }
            // reflet
            for (r in 0 until min(lit, reflectRows)) {
                val y = baseY + vgap + r * (bh + vgap)
                val a = 0.28f * (1f - r.toFloat() / reflectRows)
                drawRect(barColor(palette, r.toFloat() / (rows - 1)).copy(alpha = a), Offset(x, y), Size(bw, bh))
            }
        }

        if (crt) {
            val line = max(2f, floor(size.height / 160f))
            var y = 0f
            val c = Color.Black.copy(alpha = 0.22f)
            while (y < size.height) {
                drawRect(c, Offset(0f, y), Size(size.width, line / 2))
                y += line * 2
            }
        }
    }
}

/** Couleur par paliers (pas de dégradé lisse : esthétique 8-bit). */
private fun barColor(p: PixelPalette, t: Float): Color {
    val stops = p.bars
    val idx = (t * stops.size).toInt().coerceIn(0, stops.size - 1)
    return stops[idx]
}


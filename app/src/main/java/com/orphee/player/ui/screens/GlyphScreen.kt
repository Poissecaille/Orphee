package com.orphee.player.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.glyph.GlyphPattern
import com.orphee.player.glyph.GlyphSignal
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.Nav
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.PixelSlider
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.components.SectionTitle
import com.orphee.player.ui.components.pixelBox
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

/** Aperçus animés : un signal partagé, une instance de motif par vignette (les motifs ont un état). */
private class PreviewState(ids: List<String>) {
    val signal = GlyphSignal()
    val patterns = ids.associateWith { GlyphPattern.create(it) }
    val frames = HashMap<String, FloatArray>()
    var last = 0L
}

@Composable
fun GlyphScreen(nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val s by c.settings.settings.collectAsStateWithLifecycle()
    val status by c.glyph.status.collectAsStateWithLifecycle()
    val detected by c.glyph.matrixSize.collectAsStateWithLifecycle()
    val playing by c.player.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val n = if (detected > 0) detected else 13

    val preview = remember { PreviewState(GlyphPattern.ids) }
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(n) {
        preview.frames.clear()
        while (true) {
            withFrameNanos { now ->
                val dt = if (preview.last == 0L) 0.016f else ((now - preview.last) / 1e9f).coerceIn(0.005f, 0.1f)
                preview.last = now
                val cfg = c.settings.settings.value
                val inp = preview.signal.update(c.analyzer.latest(), dt, cfg.glyphSensitivity / 100f, demo = !c.player.state.value.isPlaying)
                inp.text = c.glyph.nowTitle; inp.art = c.glyph.nowArt; inp.progress = c.glyph.progress
                inp.playing = c.player.state.value.isPlaying
                for ((id, pat) in preview.patterns) {
                    val f = preview.frames.getOrPut(id) { FloatArray(n * n) }
                    pat.render(inp, f, n)
                }
                tick = now
            }
        }
    }

    Column(Modifier.fillMaxSize().background(p.background)) {
        ScreenHeader("Glyph", nav::back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            ToggleRow("Glyph réactif", "Les LED suivent la musique pendant la lecture", s.glyphEnabled) { v ->
                scope.launch { c.settings.setGlyph(v) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                PixelTextButton("Tester", { c.glyph.test() }, icon = PixelIcons.Glyph)
                Spacer(Modifier.width(8.dp))
                PixelTextButton("Reconnecter", { c.glyph.reconnect() }, icon = PixelIcons.Refresh)
            }
            Text("État : $status", style = PixelType.bodySmall,
                color = if (status.contains("injoignable") || status.startsWith("Erreur") || status.contains("refusé")) p.accent else p.textDim,
                modifier = Modifier.padding(top = 6.dp))
            if (status.contains("injoignable") || status.contains("refusé")) Text(
                "Si ça persiste : le mode debug Glyph a peut-être expiré (48 h) — relance la commande adb ci-dessous, " +
                    "puis « Reconnecter ». Une autre app ou un Glyph Toy actif peut aussi occuper la matrice.",
                style = PixelType.bodySmall, color = p.textDim,
            )

            SectionTitle("Aperçu", Modifier.padding(top = 12.dp))
            Text(
                (if (playing.isPlaying) "En direct sur ta musique" else "Démo (aucune lecture)") +
                    " · matrice ${n}×$n" + if (detected == 0) " (simulée)" else "",
                style = PixelType.bodySmall, color = p.textDim,
            )
            Spacer(Modifier.height(8.dp))
            MatrixView(
                values = preview.frames[s.glyphPattern], n = n, tick = tick, brightness = s.glyphBrightness / 100f,
                modifier = Modifier.fillMaxWidth(0.7f).align(Alignment.CenterHorizontally),
            )
            Text(GlyphPattern.label(s.glyphPattern), style = PixelType.title, color = p.text,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp))

            SectionTitle("Motifs", Modifier.padding(top = 12.dp))
            GlyphPattern.ids.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { id ->
                        val selected = id == s.glyphPattern
                        Column(
                            Modifier.weight(1f)
                                .pixelBox(if (selected) p.accent else p.surfaceHigh, p.surface)
                                .clickable { scope.launch { c.settings.setGlyphPattern(id) } }
                                .padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            MatrixView(preview.frames[id], n, tick, s.glyphBrightness / 100f, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(4.dp))
                            OneLine(GlyphPattern.label(id), PixelType.label, if (selected) p.accent else p.text)
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }

            SectionTitle("Par-dessus le motif", Modifier.padding(top = 12.dp))
            ToggleRow("Anneau de progression", "Le pourtour se remplit au fil du morceau", s.glyphRing) { v ->
                scope.launch { c.settings.setGlyphRing(v) }
            }
            Text("Toujours actifs : sablier du minuteur de sommeil (la matrice se vide par le haut) et " +
                "flèche puis coche à chaque téléchargement terminé.", style = PixelType.bodySmall, color = p.textDim)

            SectionTitle("Comportement", Modifier.padding(top = 12.dp))
            ToggleRow("Mode lampe", "Motif « Ambiance » doux quand la musique est en pause", s.glyphAmbient) { v ->
                scope.launch { c.settings.setGlyphAmbient(v) }
            }
            Text("Rotation des motifs", style = PixelType.body, color = p.text, modifier = Modifier.padding(top = 6.dp))
            Choices(listOf(0, -1, 5, 10, 30), s.glyphRotate, {
                when (it) { 0 -> "Non"; -1 -> "Chaque titre"; else -> "$it min" }
            }) { v -> scope.launch { c.settings.setGlyphRotate(v) } }
            Text("Astuce : appui long sur le visualiseur de l'écran de lecture = motif suivant.",
                style = PixelType.bodySmall, color = p.textDim, modifier = Modifier.padding(top = 6.dp))

            ToggleRow("Motif selon le style", "Prioritaire sur le motif choisi et la rotation", s.glyphByGenre) { v ->
                scope.launch { c.settings.setGlyphByGenre(v) }
            }
            if (s.glyphByGenre) {
                val library by c.music.library.collectAsStateWithLifecycle()
                val custom = remember(s.glyphGenreMap) {
                    s.glyphGenreMap.split(';').mapNotNull { e -> e.split('=').takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
                }
                Text("Touche un style pour changer son motif (« — » = motif habituel).", style = PixelType.bodySmall, color = p.textDim)
                library.genres.sortedByDescending { it.tracks.size }.filter { it.name != "Sans genre" }.take(12).forEach { g ->
                    val current = c.glyph.patternForGenre(g.name, s.glyphGenreMap)
                    Row(Modifier.fillMaxWidth().clickable {
                        // cycle : motifs puis « aucun »
                        val options = GlyphPattern.ids + "none"
                        val now = custom[g.name] ?: current ?: "none"
                        val next = options[(options.indexOf(now) + 1).mod(options.size)]
                        val map = custom.toMutableMap().apply { put(g.name, next) }
                        scope.launch { c.settings.setGlyphGenreMap(map.entries.joinToString(";") { "${it.key}=${it.value}" }) }
                    }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(g.name, style = PixelType.body, color = p.text, modifier = Modifier.weight(1f))
                        Text(current?.let { GlyphPattern.label(it) } ?: "—", style = PixelType.label,
                            color = if (current != null) p.accent else p.textDim)
                    }
                }
            }

            SectionTitle("Réglages", Modifier.padding(top = 12.dp))
            var bright by remember(s.glyphBrightness) { mutableFloatStateOf(s.glyphBrightness / 100f) }
            Text("Luminosité : ${(bright * 100).roundToInt()} %", style = PixelType.body, color = p.text)
            PixelSlider(bright, { bright = it.coerceIn(0.1f, 1f) }, onChangeFinished = {
                scope.launch { c.settings.setGlyphBrightness((bright * 100).roundToInt()) }
            })
            var sens by remember(s.glyphSensitivity) { mutableFloatStateOf((s.glyphSensitivity - 50) / 150f) }
            Text("Sensibilité : ${(50 + sens * 150).roundToInt()} %", style = PixelType.body, color = p.text,
                modifier = Modifier.padding(top = 8.dp))
            PixelSlider(sens, { sens = it }, onChangeFinished = {
                scope.launch { c.settings.setGlyphSensitivity((50 + sens * 150).roundToInt()) }
            })
            Text("Plus de sensibilité = réagit aux morceaux calmes ; moins = évite la saturation.",
                style = PixelType.bodySmall, color = p.textDim)
            Text("Fluidité", style = PixelType.body, color = p.text, modifier = Modifier.padding(top = 8.dp))
            Choices(listOf(15, 25, 30), s.glyphFps, { "$it i/s" }) { v -> scope.launch { c.settings.setGlyphFps(v) } }

            Text(
                "Mode debug Glyph requis (valable 48 h) :\nadb shell settings put global nt_glyph_interface_debug_enable 1",
                style = PixelType.bodySmall, color = p.textDim,
                modifier = Modifier.padding(top = 16.dp).fillMaxWidth().pixelBox(p.surfaceHigh).padding(10.dp),
            )
            Spacer(Modifier.height(40.dp))
        }
    }
}

/** Rendu de la matrice : LED rondes sur fond noir, comme au dos du téléphone. */
@Composable
private fun MatrixView(values: FloatArray?, n: Int, tick: Long, brightness: Float, modifier: Modifier = Modifier) {
    Canvas(modifier.aspectRatio(1f).background(Color.Black)) {
        if (tick < 0L) return@Canvas
        val cell = min(size.width, size.height) / n
        val r = cell * 0.38f
        val off = lerp(Color(0xFF151515), Color.White, 0f)
        for (y in 0 until n) for (x in 0 until n) {
            val v = values?.getOrNull(y * n + x) ?: 0f
            val col = if (v <= 0.01f) Color(0xFF151515) else lerp(Color(0xFF2A2A2A), Color.White, (v * brightness).coerceIn(0f, 1f))
            drawCircle(if (v <= 0.01f) off else col, r, Offset(x * cell + cell / 2, y * cell + cell / 2))
        }
    }
}

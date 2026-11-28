package com.orphee.player.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.audio.EqPresets
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.Nav
import com.orphee.player.ui.components.PixelSlider
import com.orphee.player.ui.components.PixelTextButton
import com.orphee.player.ui.components.SectionTitle
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelPalette
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EqualizerScreen(nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val s by c.settings.settings.collectAsStateWithLifecycle()
    val info by c.equalizer.info.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    // niveaux en cours d'édition (pour un retour immédiat pendant le glisser)
    var editing by remember { mutableStateOf<List<Int>?>(null) }
    val levels = editing ?: c.equalizer.levelsFor(s, info)

    Column(Modifier.fillMaxSize().background(p.background)) {
        ScreenHeader("Égaliseur", nav::back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            ToggleRow("Activer l'égaliseur", null, s.eqEnabled) { v -> scope.launch { c.settings.setEqEnabled(v) } }
            if (!info.available) {
                EmptyState("Égaliseur indisponible.\nLance un morceau puis reviens ici.")
                return@Column
            }
            SectionTitle("Préréglages")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (EqPresets.presets.keys + EqPresets.CUSTOM).forEach { name ->
                    PixelTextButton(name, {
                        scope.launch {
                            if (name == EqPresets.CUSTOM) c.settings.setEqCustom(levels) else c.settings.setEqPreset(name)
                            if (!s.eqEnabled) c.settings.setEqEnabled(true)
                        }
                    }, selected = s.eqPreset == name)
                }
            }
            SectionTitle("Bandes", Modifier.padding(top = 12.dp))
            Row(Modifier.fillMaxWidth().height(260.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                info.centersHz.forEachIndexed { i, hz ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "%+.0f".format(levels.getOrElse(i) { 0 } / 100f), style = PixelType.small, color = p.text,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        BandSlider(
                            value = levels.getOrElse(i) { 0 },
                            min = info.minLevel, max = info.maxLevel, palette = p,
                            modifier = Modifier.weight(1f).width(36.dp),
                            onChange = { v ->
                                val next = levels.toMutableList().also { it[i] = v }
                                editing = next
                            },
                            onDone = {
                                editing?.let { lv ->
                                    scope.launch {
                                        c.settings.setEqCustom(lv)
                                        if (!s.eqEnabled) c.settings.setEqEnabled(true)
                                    }
                                }
                                editing = null
                            },
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(if (hz >= 1000) "${hz / 1000}k" else "$hz", style = PixelType.small, color = p.textDim)
                    }
                }
            }
            if (info.bassBoostSupported) {
                SectionTitle("Renfort des basses", Modifier.padding(top = 12.dp))
                var bb by remember(s.bassBoost) { mutableStateOf(s.bassBoost / 1000f) }
                PixelSlider(bb, { bb = it }, onChangeFinished = { scope.launch { c.settings.setBassBoost((bb * 1000).roundToInt()) } })
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

/** Curseur vertical en blocs (dB), avec ligne du zéro. */
@Composable
private fun BandSlider(
    value: Int, min: Int, max: Int, palette: PixelPalette,
    modifier: Modifier, onChange: (Int) -> Unit, onDone: () -> Unit,
) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    fun toLevel(y: Float, h: Float): Int {
        val f = 1f - (y / h).coerceIn(0f, 1f)
        val raw = min + f * (max - min)
        return ((raw / 100f).roundToInt() * 100).coerceIn(min, max) // pas de 1 dB
    }
    Canvas(
        modifier
            .pointerInput(min, max) {
                detectTapGestures { o -> change(toLevel(o.y, size.height.toFloat())); done() }
            }
            .pointerInput(min, max) {
                detectVerticalDragGestures(onDragEnd = { done() }, onDragCancel = { done() }) { ch, _ ->
                    change(toLevel(ch.position.y, size.height.toFloat()))
                }
            }
    ) {
        val blocks = 24
        val gap = floor(2.dp.toPx())
        val bh = (size.height - gap * (blocks - 1)) / blocks
        val zeroF = (0f - min) / (max - min)
        val valF = (value - min).toFloat() / (max - min)
        val lo = minOf(zeroF, valF)
        val hi = maxOf(zeroF, valF)
        for (b in 0 until blocks) {
            val f0 = b.toFloat() / blocks
            val f1 = (b + 1).toFloat() / blocks
            val y = size.height - (b + 1) * (bh + gap) + gap
            val lit = f1 > lo && f0 < hi
            val isZero = zeroF in f0..f1
            val color = when {
                lit -> if (value >= 0) palette.accent else palette.primary
                isZero -> palette.textDim
                else -> palette.surfaceHigh
            }
            drawRect(color, Offset(0f, y), Size(size.width, bh))
        }
    }
}

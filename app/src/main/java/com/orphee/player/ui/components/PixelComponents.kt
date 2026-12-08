package com.orphee.player.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.orphee.player.data.ArtStyle
import com.orphee.player.data.Track
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelPalette
import com.orphee.player.ui.theme.PixelType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.floor
import kotlin.math.roundToInt

/** Dessine une boîte pixel art : bordure épaisse aux coins crantés + remplissage. */
fun DrawScope.drawPixelBox(border: Color, fill: Color?, t: Float) {
    val w = size.width
    val h = size.height
    if (fill != null) drawRect(fill, Offset(t, t), Size(w - 2 * t, h - 2 * t))
    drawRect(border, Offset(2 * t, 0f), Size(w - 4 * t, t))
    drawRect(border, Offset(2 * t, h - t), Size(w - 4 * t, t))
    drawRect(border, Offset(0f, 2 * t), Size(t, h - 4 * t))
    drawRect(border, Offset(w - t, 2 * t), Size(t, h - 4 * t))
    // coins en escalier
    drawRect(border, Offset(t, t), Size(t, t))
    drawRect(border, Offset(w - 2 * t, t), Size(t, t))
    drawRect(border, Offset(t, h - 2 * t), Size(t, t))
    drawRect(border, Offset(w - 2 * t, h - 2 * t), Size(t, t))
}

fun Modifier.pixelBox(border: Color, fill: Color? = null, thickness: Dp = 2.dp) =
    this.drawBehind { drawPixelBox(border, fill, floor(thickness.toPx()).coerceAtLeast(1f)) }

@Composable
fun PixelButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    contentPadding: Dp = 10.dp,
    content: @Composable RowScope.(Color) -> Unit,
) {
    val p = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val inverted = pressed || selected
    val fg = when {
        !enabled -> p.textDim
        inverted -> p.onAccent
        else -> p.text
    }
    val fill = if (inverted) p.accent else p.surface
    Row(
        modifier
            .pixelBox(if (enabled) (if (inverted) p.accent else p.textDim) else p.surfaceHigh, fill)
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = contentPadding + 2.dp, vertical = contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) { content(fg) }
}

@Composable
fun PixelTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, icon: PixelGlyph? = null) {
    PixelButton(onClick, modifier, selected = selected) { fg ->
        if (icon != null) {
            PixelIcon(icon, size = 14.dp, tint = fg)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = PixelType.label, color = fg, maxLines = 1)
    }
}

@Composable
fun PixelIconButton(
    glyph: PixelGlyph,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = LocalPalette.current.text,
    enabled: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val p = LocalPalette.current
    Box(
        modifier
            .size(size + 20.dp)
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        PixelIcon(glyph, size = size, tint = if (!enabled) p.surfaceHigh else if (pressed) p.accent else tint)
    }
}

@Composable
fun PixelSwitch(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Canvas(
        modifier
            .size(52.dp, 28.dp)
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onChange(!checked) }
    ) {
        val t = floor(2.dp.toPx())
        drawPixelBox(if (checked) p.accent else p.textDim, if (checked) p.accent.copy(alpha = 0.25f) else p.surface, t)
        val knob = size.height - 6 * t
        val x = if (checked) size.width - 3 * t - knob else 3 * t
        drawRect(if (checked) p.accent else p.textDim, Offset(x, 3 * t), Size(knob, knob))
    }
}

/** Curseur horizontal en blocs. [value] dans 0..1. */
@Composable
fun PixelSlider(value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, blocks: Int = 20, onChangeFinished: () -> Unit = {}) {
    val p = LocalPalette.current
    val change by rememberUpdatedState(onChange)
    val finished by rememberUpdatedState(onChangeFinished)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures { o -> change((o.x / size.width).coerceIn(0f, 1f)); finished() }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(onDragEnd = { finished() }) { ch, _ ->
                    change((ch.position.x / size.width).coerceIn(0f, 1f))
                }
            }
    ) {
        val gap = floor(2.dp.toPx())
        val bw = (size.width - gap * (blocks - 1)) / blocks
        val lit = (value * blocks).roundToInt()
        for (i in 0 until blocks) {
            val c = if (i < lit) p.accent else p.surfaceHigh
            drawRect(c, Offset(i * (bw + gap), size.height * 0.2f), Size(bw, size.height * 0.6f))
        }
    }
}

/** Barre de progression en blocs, avec glisser pour chercher une position. */
@Composable
fun PixelSeekBar(
    progress: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onScrub: (Float?) -> Unit = {},
) {
    val p = LocalPalette.current
    var drag by remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val scrub by rememberUpdatedState(onScrub)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(30.dp)
            .pointerInput(Unit) {
                detectTapGestures { o -> seek((o.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f); scrub(drag) },
                    onDragEnd = { drag?.let { seek(it) }; drag = null; scrub(null) },
                    onDragCancel = { drag = null; scrub(null) },
                ) { change, _ ->
                    drag = (change.position.x / size.width).coerceIn(0f, 1f)
                    scrub(drag)
                }
            }
    ) {
        val px = floor(3.dp.toPx())
        val cols = (size.width / px).toInt()
        val shown = drag ?: progress
        val filled = (shown * cols).toInt()
        val y = (size.height - px * 2) / 2
        for (i in 0 until cols) {
            val c = if (i < filled) p.primary else p.surfaceHigh
            drawRect(c, Offset(i * px, y), Size(px - 0.5f, px * 2))
        }
        // curseur
        val cx = (filled * px).coerceAtMost(size.width - px * 3)
        drawRect(p.accent, Offset(cx, y - px * 2), Size(px * 3, px * 6))
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = PixelType.label,
        color = LocalPalette.current.accent,
        modifier = modifier.padding(vertical = 8.dp),
    )
}

@Composable
fun OneLine(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    Text(text, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

// ---------------- Pochettes pixelisées ----------------

/** Quantifie une image sur les couleurs de la palette, avec un tramage ordonné (Bayer 4×4). */
fun quantize(src: Bitmap, palette: PixelPalette): Bitmap {
    val colors = palette.swatch.map { it.toArgb() }
    val bayer = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
    val w = src.width
    val h = src.height
    val px = IntArray(w * h)
    src.getPixels(px, 0, w, 0, 0, w, h)
    for (y in 0 until h) for (x in 0 until w) {
        val c = px[y * w + x]
        val d = (bayer[(y % 4) * 4 + (x % 4)] / 16f - 0.5f) * 48f
        val r = ((c shr 16) and 0xFF) + d
        val g = ((c shr 8) and 0xFF) + d
        val b = (c and 0xFF) + d
        var best = colors[0]
        var bestD = Float.MAX_VALUE
        for (pc in colors) {
            val dr = r - ((pc shr 16) and 0xFF)
            val dg = g - ((pc shr 8) and 0xFF)
            val db = b - (pc and 0xFF)
            val dist = 0.3f * dr * dr + 0.59f * dg * dg + 0.11f * db * db
            if (dist < bestD) { bestD = dist; best = pc }
        }
        px[y * w + x] = best
    }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}

/** Motif symétrique déterministe (style « identicon ») quand l'album n'a pas de pochette. */
@Composable
fun PlaceholderArt(seed: Long, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Canvas(modifier) {
        drawRect(p.surface)
        val n = 8
        val cell = size.width / n
        var s = seed * 6364136223846793005L + 1442695040888963407L
        val colors = listOf(p.accent, p.primary, p.textDim)
        for (y in 0 until n) for (x in 0 until n / 2) {
            s = s * 6364136223846793005L + 1442695040888963407L
            val v = ((s ushr 33) and 0xFF).toInt()
            if (v % 3 != 0) continue
            val c = colors[v % colors.size]
            drawRect(c, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
            drawRect(c, Offset((n - 1 - x) * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}

@Composable
fun AlbumArt(
    track: Track?,
    modifier: Modifier = Modifier,
    pixels: Int = 32,
    style: ArtStyle? = null,
    border: Boolean = true,
) {
    val container = LocalContainer.current
    val palette = LocalPalette.current
    val settings by container.settings.settings.collectAsState()
    val artStyle = style ?: settings.artStyle
    val artVersion by container.artLoader.version.collectAsState()
    var bitmap by remember(track?.albumKey, pixels, palette.id, artStyle, artVersion) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(track?.albumKey, pixels, palette.id, artStyle, artVersion) {
        if (track == null) return@LaunchedEffect
        val raw = container.artLoader.load(track, pixels) ?: return@LaunchedEffect
        bitmap = if (artStyle == ArtStyle.PALETTE) withContext(Dispatchers.Default) { quantize(raw, palette) } else raw
    }
    val p = LocalPalette.current
    Box(
        modifier
            .aspectRatio(1f)
            .then(if (border) Modifier.pixelBox(p.textDim, p.surface, 2.dp).padding(4.dp) else Modifier.background(p.surface)),
    ) {
        val b = bitmap
        if (b != null) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.None,
            )
        } else {
            PixelImage(PixelLabArt.coverFor(track?.albumId ?: 0L), Modifier.matchParentSize(), ContentScale.Crop)
        }
    }
}

@Composable
fun BoxScope.Centered(content: @Composable () -> Unit) {
    Box(Modifier.align(Alignment.Center)) { content() }
}



/** Petit indicateur « nouveau » (carré pixel aux couleurs du thème, avec liseré). */
@Composable
fun NewBadge(modifier: Modifier = Modifier, size: Dp = 8.dp) {
    val p = LocalPalette.current
    Box(modifier.size(size + 4.dp).background(p.background).padding(2.dp).background(p.accent))
}

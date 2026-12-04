package com.orphee.player.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.orphee.player.R
import kotlinx.coroutines.delay

/** Assets générés avec PixelLab (voir docs/pixellab-assets.md). */
object PixelLabArt {
    val covers = intArrayOf(R.drawable.pl_cover_1, R.drawable.pl_cover_2, R.drawable.pl_cover_3,
        R.drawable.pl_cover_4, R.drawable.pl_cover_5, R.drawable.pl_cover_6)
    /** Mascottes « univers cassette » : id → images de l'animation. */
    val mascots: Map<String, IntArray> = linkedMapOf(
        "walkman" to intArrayOf(R.drawable.pl_mascot_walkman_1, R.drawable.pl_mascot_walkman_2, R.drawable.pl_mascot_walkman_3, R.drawable.pl_mascot_walkman_4),
        "k7" to intArrayOf(R.drawable.pl_mascot_k7v2_1, R.drawable.pl_mascot_k7v2_2, R.drawable.pl_mascot_k7v2_3, R.drawable.pl_mascot_k7v2_4),
        "boombox" to intArrayOf(R.drawable.pl_mascot_boombox_1, R.drawable.pl_mascot_boombox_2, R.drawable.pl_mascot_boombox_3, R.drawable.pl_mascot_boombox_4),
        "headphones" to intArrayOf(R.drawable.pl_mascot_headphones_1, R.drawable.pl_mascot_headphones_2, R.drawable.pl_mascot_headphones_3, R.drawable.pl_mascot_headphones_4),
        "vinyl" to intArrayOf(R.drawable.pl_mascot_vinyl_1, R.drawable.pl_mascot_vinyl_2, R.drawable.pl_mascot_vinyl_3, R.drawable.pl_mascot_vinyl_4),
        "mic" to intArrayOf(R.drawable.pl_mascot_mic_1, R.drawable.pl_mascot_mic_2, R.drawable.pl_mascot_mic_3, R.drawable.pl_mascot_mic_4),
        "note" to intArrayOf(R.drawable.pl_mascot_note_1, R.drawable.pl_mascot_note_2, R.drawable.pl_mascot_note_3, R.drawable.pl_mascot_note_4),
    )
    val mascotLabels = mapOf("walkman" to "Walkman", "k7" to "K7", "boombox" to "Boombox",
        "headphones" to "Casque", "vinyl" to "Vinyle", "mic" to "Micro", "note" to "Note")
    fun coverFor(seed: Long) = covers[Math.floorMod(seed, covers.size.toLong()).toInt()]
}

/** Image pixel art affichée sans lissage (agrandissement net). */
@Composable
fun PixelImage(@DrawableRes res: Int, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Fit, alpha: Float = 1f) {
    val bmp = ImageBitmap.imageResource(res)
    Image(
        painter = BitmapPainter(bmp, filterQuality = FilterQuality.None),
        contentDescription = null,
        modifier = modifier,
        contentScale = contentScale,
        alpha = alpha,
    )
}

/** Mascotte animée (4 images) ; [id] null = celle choisie dans les réglages. */
@Composable
fun Mascot(size: Dp = 96.dp, modifier: Modifier = Modifier, id: String? = null) {
    val chosen = id ?: com.orphee.player.ui.LocalContainer.current.settings.settings
        .collectAsState().value.mascot
    val frames = PixelLabArt.mascots[chosen] ?: PixelLabArt.mascots.values.first()
    val frame = remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) { delay(200); frame.intValue = (frame.intValue + 1) % 4 }
    }
    PixelImage(frames[frame.intValue % frames.size], modifier.size(size))
}

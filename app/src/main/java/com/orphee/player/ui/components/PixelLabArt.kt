package com.orphee.player.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
    val mascot = intArrayOf(R.drawable.pl_mascot_1, R.drawable.pl_mascot_2, R.drawable.pl_mascot_3, R.drawable.pl_mascot_4)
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

/** Mascotte Orphée jouant de la lyre (animation idle en 4 images). */
@Composable
fun Mascot(size: Dp = 96.dp, modifier: Modifier = Modifier) {
    val frame = remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) { delay(220); frame.intValue = (frame.intValue + 1) % PixelLabArt.mascot.size }
    }
    PixelImage(PixelLabArt.mascot[frame.intValue], modifier.size(size))
}

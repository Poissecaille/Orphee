package com.orphee.player.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.orphee.player.ui.theme.LocalPalette
import kotlin.math.floor
import kotlin.math.max

/** Icône pixel art décrite par une grille de caractères ('X' = pixel allumé). */
class PixelGlyph(rows: List<String>) {
    val width = rows.maxOf { it.length }
    val height = rows.size
    val pixels: List<Pair<Int, Int>> = rows.flatMapIndexed { y, r -> r.mapIndexedNotNull { x, ch -> if (ch == 'X') x to y else null } }

    fun mirrored() = PixelGlyph(List(height) { y ->
        String(CharArray(width) { x -> if ((width - 1 - x) to y in pixels) 'X' else '.' })
    })

    fun flipped() = PixelGlyph(List(height) { y ->
        String(CharArray(width) { x -> if (x to (height - 1 - y) in pixels) 'X' else '.' })
    })
}

object PixelIcons {
    private fun g(vararg rows: String) = PixelGlyph(rows.toList())

    val Play = g(
        "..X......", "..XX.....", "..XXX....", "..XXXX...", "..XXXXX..",
        "..XXXX...", "..XXX....", "..XX.....", "..X......",
    )
    val Pause = g(
        ".........", ".XXX.XXX.", ".XXX.XXX.", ".XXX.XXX.", ".XXX.XXX.",
        ".XXX.XXX.", ".XXX.XXX.", ".XXX.XXX.", ".........",
    )
    val Next = g(
        ".........", ".X....XX.", ".XX...XX.", ".XXX..XX.", ".XXXX.XX.",
        ".XXX..XX.", ".XX...XX.", ".X....XX.", ".........",
    )
    val Previous = Next.mirrored()
    val Shuffle = g(
        ".......X.", "XXX..XXXX", "...XX..X.", "...XX....", "...XX..X.", "XXX..XXXX", ".......X.",
    )
    val Repeat = g(
        "..XXXXX.X", ".X.....XX", "X.....XXX", "X........", "........X", "XXX.....X", "XX.....X.", "X.XXXXX..",
    )
    val RepeatOne = g(
        "..XXXXX.X", ".X.....XX", "X...X.XXX", "X..XX....", "....X...X", "XXX.X...X", "XX.....X.", "X.XXXXX..",
    )
    val Search = g(
        "..XXX....", ".X...X...", "X.....X..", "X.....X..", "X.....X..", ".X...X...", "..XXXXX..", "......XX.", ".......XX",
    )
    val Settings = g(
        "....X....", ".X.XXX.X.", "..XXXXX..", ".XXX.XXX.", "XXX...XXX", ".XXX.XXX.", "..XXXXX..", ".X.XXX.X.", "....X....",
    )
    val Queue = g(
        ".........", "XX.XXXXXX", ".........", "XX.XXXXXX", ".........", "XX.XXXXXX", ".........",
    )
    val Back = g(
        "...X.....", "..XX.....", ".XXXXXXXX", "XXXXXXXXX", ".XXXXXXXX", "..XX.....", "...X.....",
    )
    val Down = g(
        ".........", "XX.....XX", ".XX...XX.", "..XX.XX..", "...XXX...", "....X....",
    )
    val More = g(".XX.", ".XX.", "....", ".XX.", ".XX.", "....", ".XX.", ".XX.")
    val Folder = g(
        ".........", "XXX......", "X..XXXXXX", "X.......X", "X.......X", "X.......X", "XXXXXXXXX",
    )
    val Disc = g(
        "..XXXXX..", ".X.....X.", "X..XXX..X", "X.X...X.X", "X.X.X.X.X", "X.X...X.X", "X..XXX..X", ".X.....X.", "..XXXXX..",
    )
    val Person = g(
        "...XXX...", "..XXXXX..", "..XXXXX..", "...XXX...", ".........", ".XXXXXXX.", "XXXXXXXXX", "XXXXXXXXX",
    )
    val Note = g(
        "...XXXXXX", "...X....X", "...XXXXXX", "...X....X", "...X....X", ".XXX..XXX", "XXXX.XXXX", ".XX...XX.",
    )
    val Star = g(
        "....X....", "....X....", "...XXX...", "XXXXXXXXX", ".XXXXXXX.", "..XXXXX..", "..XX.XX..", ".XX...XX.",
    )
    /** Lune (minuteur de sommeil). */
    val Moon = g(
        "...XXX...", "..XX.....", ".XX......", ".XX......", ".XX......", ".XX.....X", "..XX...XX", "...XXXXX.",
    )
    /** Corbeille. */
    val Trash = g(
        "...XXX...", "XXXXXXXXX", ".........", ".XXXXXXX.", ".X.X.X.X.", ".X.X.X.X.", ".X.X.X.X.", ".X.X.X.X.", "..XXXXX..",
    )
    /** Bulle de texte (paroles). */
    val Lyrics = g(
        "XXXXXXXXX", "X.......X", "X.XXXXX.X", "X.......X", "X.XXX...X", "X.......X", "XXXX.XXXX", "...XX....", "...X.....",
    )
    /** Partage : flèche qui sort d'une boîte. */
    val Share = g(
        "....X....", "...XXX...", "..X.X.X..", "....X....", "....X....", "X...X...X", "X.......X", "X.......X", "XXXXXXXXX",
    )
    /** Étiquette de classement (styles). */
    val Tag = g(
        "XXXXX....", "X....X...", "X.XX..X..", "X.XX...X.", "X......X.", "X.....X..", "X....X...", "XXXXX....",
    )
    val Playlist = g(
        "XXXXXXX..", ".........", "XXXXXXX..", ".........", "XXXX..X..", "......XX.", "......X.X", "....XXX..", "....XXX..",
    )
    val Heart = g(
        ".XX...XX.", "XXXX.XXXX", "XXXXXXXXX", "XXXXXXXXX", ".XXXXXXX.", "..XXXXX..", "...XXX...", "....X....",
    )
    val HeartOutline = g(
        ".XX...XX.", "X..X.X..X", "X...X...X", "X.......X", ".X.....X.", "..X...X..", "...X.X...", "....X....",
    )
    val Equalizer = g(
        ".X..X..X.", ".X..X..X.", "XXX.X..X.", ".X.XXX.X.", ".X..X.XXX", ".X..X..X.", ".X..X..X.",
    )
    val Plus = g("...X...", "...X...", "...X...", "XXXXXXX", "...X...", "...X...", "...X...")
    val Close = g("X.....X", ".X...X.", "..X.X..", "...X...", "..X.X..", ".X...X.", "X.....X")
    val Up = g("...X...", "..XXX..", ".XXXXX.", "XXXXXXX", "..XXX..", "..XXX..")
    val DownArrow = Up.flipped()
    val Refresh = g(
        "..XXXX.X.", ".X....XX.", "X....XXX.", "X........", "X.......X", ".......X.", ".XXX..X..", "XX..XX...",
    )
    val Download = g(
        "...XXX...", "...XXX...", "...XXX...", "XXXXXXXXX", ".XXXXXXX.", "..XXXXX..", "...XXX...", "....X....", ".........", "XXXXXXXXX",
    )
    val Check = g(
        "........X", ".......XX", "......XX.", "X....XX..", "XX..XX...", ".XXXX....", "..XX.....",
    )
    val Glyph = g(
        "..X.X.X..", ".X.....X.", "X..X.X..X", "...XXX...", "X..X.X..X", ".X.....X.", "..X.X.X..",
    )
}

@Composable
fun PixelIcon(
    glyph: PixelGlyph,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = LocalPalette.current.text,
) {
    Canvas(modifier.size(size)) {
        // taille de pixel entière pour un rendu net
        val cell = max(1f, floor(minOf(this.size.width / glyph.width, this.size.height / glyph.height)))
        val ox = floor((this.size.width - cell * glyph.width) / 2f)
        val oy = floor((this.size.height - cell * glyph.height) / 2f)
        glyph.pixels.forEach { (x, y) ->
            drawRect(tint, Offset(ox + x * cell, oy + y * cell), Size(cell, cell))
        }
    }
}

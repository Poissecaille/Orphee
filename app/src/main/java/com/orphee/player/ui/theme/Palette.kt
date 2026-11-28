package com.orphee.player.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class PixelPalette(
    val id: String,
    val name: String,
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val primary: Color,
    val accent: Color,
    val text: Color,
    val textDim: Color,
    val onAccent: Color,
    /** Dégradé des barres de l'égaliseur, du bas vers le haut. */
    val bars: List<Color>,
    val peak: Color,
) {
    /** Toutes les couleurs, pour la quantification des pochettes. */
    val swatch: List<Color> get() = (listOf(background, surface, surfaceHigh, primary, accent, text, textDim) + bars).distinct()
}

object Palettes {
    val Nothing = PixelPalette(
        id = "nothing", name = "Nothing",
        background = Color(0xFF000000), surface = Color(0xFF121212), surfaceHigh = Color(0xFF262626),
        primary = Color(0xFFFFFFFF), accent = Color(0xFFD71921),
        text = Color(0xFFFFFFFF), textDim = Color(0xFF8C8C8C), onAccent = Color(0xFFFFFFFF),
        bars = listOf(Color(0xFF5A5A5A), Color(0xFFB4B4B4), Color(0xFFFFFFFF), Color(0xFFFFFFFF), Color(0xFFD71921)),
        peak = Color(0xFFD71921),
    )
    val GameBoy = PixelPalette(
        id = "gameboy", name = "Game Boy",
        background = Color(0xFF0F380F), surface = Color(0xFF1E4A1E), surfaceHigh = Color(0xFF306230),
        primary = Color(0xFF9BBC0F), accent = Color(0xFF8BAC0F),
        text = Color(0xFF9BBC0F), textDim = Color(0xFF6A8F1A), onAccent = Color(0xFF0F380F),
        bars = listOf(Color(0xFF306230), Color(0xFF8BAC0F), Color(0xFF9BBC0F)),
        peak = Color(0xFF9BBC0F),
    )
    val Nes = PixelPalette(
        id = "nes", name = "NES",
        background = Color(0xFF000000), surface = Color(0xFF0C0C2C), surfaceHigh = Color(0xFF242458),
        primary = Color(0xFF3CBCFC), accent = Color(0xFFE40058),
        text = Color(0xFFFCFCFC), textDim = Color(0xFFBCBCBC), onAccent = Color(0xFFFCFCFC),
        bars = listOf(Color(0xFF0058F8), Color(0xFF00A800), Color(0xFFB8F818), Color(0xFFF8B800), Color(0xFFE40058)),
        peak = Color(0xFFFCFCFC),
    )
    val Pico8 = PixelPalette(
        id = "pico8", name = "PICO-8",
        background = Color(0xFF000000), surface = Color(0xFF1D2B53), surfaceHigh = Color(0xFF7E2553),
        primary = Color(0xFF29ADFF), accent = Color(0xFFFF004D),
        text = Color(0xFFFFF1E8), textDim = Color(0xFF83769C), onAccent = Color(0xFFFFF1E8),
        bars = listOf(Color(0xFF29ADFF), Color(0xFF00E436), Color(0xFFFFEC27), Color(0xFFFFA300), Color(0xFFFF004D)),
        peak = Color(0xFFFFF1E8),
    )

    val all = listOf(Nothing, GameBoy, Nes, Pico8)
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: Nothing
}

val LocalPalette = staticCompositionLocalOf { Palettes.Nothing }

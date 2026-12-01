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
    /** Thème clair (fond clair, icônes système sombres). */
    val isLight: Boolean = false,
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

    val Synthwave = PixelPalette(
        id = "synthwave", name = "Synthwave",
        background = Color(0xFF12002B), surface = Color(0xFF1E0B3D), surfaceHigh = Color(0xFF3A1466),
        primary = Color(0xFF00E5FF), accent = Color(0xFFFF2BD6),
        text = Color(0xFFF8E9FF), textDim = Color(0xFF9B7CC2), onAccent = Color(0xFFFFFFFF),
        bars = listOf(Color(0xFF2B0FA8), Color(0xFF7A1FD6), Color(0xFFFF2BD6), Color(0xFFFF8C42), Color(0xFFFFE66D)),
        peak = Color(0xFF00E5FF),
    )
    val Matrix = PixelPalette(
        id = "matrix", name = "Matrix",
        background = Color(0xFF000000), surface = Color(0xFF031A06), surfaceHigh = Color(0xFF0B3A12),
        primary = Color(0xFF00FF41), accent = Color(0xFF39FF14),
        text = Color(0xFFB8FFB8), textDim = Color(0xFF3D8F48), onAccent = Color(0xFF001A05),
        bars = listOf(Color(0xFF0B5D1E), Color(0xFF00B32C), Color(0xFF00FF41)),
        peak = Color(0xFFE0FFE0),
    )
    val C64 = PixelPalette(
        id = "c64", name = "Commodore 64",
        background = Color(0xFF352879), surface = Color(0xFF40318D), surfaceHigh = Color(0xFF5A4BB0),
        primary = Color(0xFF9AD284), accent = Color(0xFFB8C76F),
        text = Color(0xFFD2CCFF), textDim = Color(0xFF8A80D8), onAccent = Color(0xFF352879),
        bars = listOf(Color(0xFF6C5EB5), Color(0xFF9AD284), Color(0xFFB8C76F), Color(0xFFB86962)),
        peak = Color(0xFFFFFFFF),
    )
    val Cassette = PixelPalette(
        id = "cassette", name = "Cassette sépia",
        background = Color(0xFF1E1712), surface = Color(0xFF2B2119), surfaceHigh = Color(0xFF4A3A2C),
        primary = Color(0xFFE8C07D), accent = Color(0xFFD9572B),
        text = Color(0xFFF2E3C9), textDim = Color(0xFFA88F72), onAccent = Color(0xFF1E1712),
        bars = listOf(Color(0xFF7A5C3E), Color(0xFFC9954C), Color(0xFFE8C07D), Color(0xFFD9572B)),
        peak = Color(0xFFF2E3C9),
    )
    val Vaporwave = PixelPalette(
        id = "vaporwave", name = "Vaporwave",
        background = Color(0xFF1A1033), surface = Color(0xFF2A1A4A), surfaceHigh = Color(0xFF45306E),
        primary = Color(0xFF01CDFE), accent = Color(0xFFFF71CE),
        text = Color(0xFFFFFBFE), textDim = Color(0xFFB967FF), onAccent = Color(0xFF1A1033),
        bars = listOf(Color(0xFF05FFA1), Color(0xFF01CDFE), Color(0xFFB967FF), Color(0xFFFF71CE), Color(0xFFFFFB96)),
        peak = Color(0xFFFFFFFF),
    )
    val Ocean = PixelPalette(
        id = "ocean", name = "Océan",
        background = Color(0xFF04111F), surface = Color(0xFF0A2238), surfaceHigh = Color(0xFF123A5C),
        primary = Color(0xFF4FC3F7), accent = Color(0xFFFFB74D),
        text = Color(0xFFE3F2FD), textDim = Color(0xFF7FA7C7), onAccent = Color(0xFF04111F),
        bars = listOf(Color(0xFF0D47A1), Color(0xFF1976D2), Color(0xFF4FC3F7), Color(0xFFB3E5FC)),
        peak = Color(0xFFFFB74D),
    )
    val Dracula = PixelPalette(
        id = "dracula", name = "Dracula",
        background = Color(0xFF282A36), surface = Color(0xFF343746), surfaceHigh = Color(0xFF44475A),
        primary = Color(0xFFBD93F9), accent = Color(0xFFFF79C6),
        text = Color(0xFFF8F8F2), textDim = Color(0xFF8A93C2), onAccent = Color(0xFF282A36),
        bars = listOf(Color(0xFF6272A4), Color(0xFF8BE9FD), Color(0xFF50FA7B), Color(0xFFF1FA8C), Color(0xFFFF5555)),
        peak = Color(0xFFFF79C6),
    )
    val Paper = PixelPalette(
        id = "paper", name = "Papier (clair)",
        background = Color(0xFFF4F1EA), surface = Color(0xFFE8E2D6), surfaceHigh = Color(0xFFCFC7B8),
        primary = Color(0xFF1C1C1C), accent = Color(0xFFD71921),
        text = Color(0xFF1C1C1C), textDim = Color(0xFF6B655B), onAccent = Color(0xFFFFFFFF),
        bars = listOf(Color(0xFF9E978A), Color(0xFF5E584F), Color(0xFF1C1C1C), Color(0xFFD71921)),
        peak = Color(0xFFD71921),
        isLight = true,
    )

    val all = listOf(Nothing, GameBoy, Nes, Pico8, Synthwave, Matrix, C64, Cassette, Vaporwave, Ocean, Dracula, Paper)
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: Nothing
}

val LocalPalette = staticCompositionLocalOf { Palettes.Nothing }

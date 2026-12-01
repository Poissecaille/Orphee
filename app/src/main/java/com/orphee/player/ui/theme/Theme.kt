package com.orphee.player.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import com.orphee.player.R

/** Silkscreen : titres et libellés. VT323 : texte courant (plus lisible en petit). */
val PixelTitle = FontFamily(Font(R.font.silkscreen))
val PixelBody = FontFamily(Font(R.font.vt323))

object PixelType {
    val display = TextStyle(fontFamily = PixelTitle, fontSize = 26.sp, lineHeight = 30.sp)
    val title = TextStyle(fontFamily = PixelTitle, fontSize = 18.sp, lineHeight = 22.sp)
    val label = TextStyle(fontFamily = PixelTitle, fontSize = 12.sp, lineHeight = 14.sp)
    val small = TextStyle(fontFamily = PixelTitle, fontSize = 10.sp, lineHeight = 12.sp)
    val body = TextStyle(fontFamily = PixelBody, fontSize = 22.sp, lineHeight = 22.sp)
    val bodySmall = TextStyle(fontFamily = PixelBody, fontSize = 18.sp, lineHeight = 18.sp)
}

@Composable
fun OrpheeTheme(palette: PixelPalette, content: @Composable () -> Unit) {
    val scheme = if (palette.isLight) androidx.compose.material3.lightColorScheme(
        primary = palette.primary, onPrimary = palette.background,
        secondary = palette.accent, onSecondary = palette.onAccent,
        background = palette.background, onBackground = palette.text,
        surface = palette.surface, onSurface = palette.text,
        surfaceVariant = palette.surfaceHigh, onSurfaceVariant = palette.textDim, outline = palette.textDim,
    ) else darkColorScheme(
        primary = palette.primary,
        onPrimary = palette.background,
        secondary = palette.accent,
        onSecondary = palette.onAccent,
        background = palette.background,
        onBackground = palette.text,
        surface = palette.surface,
        onSurface = palette.text,
        surfaceVariant = palette.surfaceHigh,
        onSurfaceVariant = palette.textDim,
        outline = palette.textDim,
    )
    val typography = Typography(
        bodyLarge = PixelType.body,
        bodyMedium = PixelType.bodySmall,
        titleLarge = PixelType.title,
        labelLarge = PixelType.label,
    )
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) androidx.compose.runtime.SideEffect {
        val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = palette.isLight
            isAppearanceLightNavigationBars = palette.isLight
        }
    }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}

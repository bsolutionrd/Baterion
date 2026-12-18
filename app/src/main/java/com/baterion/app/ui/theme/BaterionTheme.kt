package com.baterion.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

enum class ThemeMode(val label: String) {
    SISTEMA("Ajuste del teléfono"),
    BLANCO("Blanco"),
    GRIS_FRIO("Gris oscuro frío"),
    AMOLED("Negro AMOLED")
}

/** Paleta de Baterion: identidad naranja, superficies sólidas, radio único 8dp. */
data class Palette(
    val dark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val border: Color,
    val text: Color,
    val textSecondary: Color,
    val primary: Color = Color(0xFFF97316),
    val amber: Color = Color(0xFFF59E0B),
    val onPrimary: Color = Color(0xFFFFFFFF),
    val ok: Color = Color(0xFF22C55E),
    val danger: Color = Color(0xFFEF4444),
    val warning: Color = Color(0xFFF59E0B)
) {
    val primarySoft: Color get() = primary.copy(alpha = if (dark) 0.16f else 0.12f)
}

val GrisFrioPalette = Palette(
    dark = true,
    background = Color(0xFF10151C),
    surface = Color(0xFF161D27),
    surfaceAlt = Color(0xFF1C2531),
    border = Color(0xFF27313F),
    text = Color(0xFFF2F6FA),
    textSecondary = Color(0xFF9FB0C1)
)

val AmoledPalette = Palette(
    dark = true,
    background = Color(0xFF000000),
    surface = Color(0xFF0A0D11),
    surfaceAlt = Color(0xFF11161D),
    border = Color(0xFF1E2732),
    text = Color(0xFFF2F6FA),
    textSecondary = Color(0xFF9FB0C1)
)

val BlancoPalette = Palette(
    dark = false,
    background = Color(0xFFF4F7FA),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFEEF2F6),
    border = Color(0xFFDCE4EC),
    text = Color(0xFF14202C),
    textSecondary = Color(0xFF5B6B7A)
)

val LocalPalette = staticCompositionLocalOf { GrisFrioPalette }

@Composable
fun BaterionTheme(palette: Palette, content: @Composable () -> Unit) {
    val scheme = if (palette.dark) {
        darkColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            background = palette.background,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.surfaceAlt,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            error = palette.danger
        )
    } else {
        lightColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            background = palette.background,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.surfaceAlt,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            error = palette.danger
        )
    }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

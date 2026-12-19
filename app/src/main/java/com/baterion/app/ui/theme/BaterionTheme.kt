package com.baterion.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.baterion.app.R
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
    LIQUID_GLASS("Liquid Glass"),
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
    val faint: Color = textSecondary,
    val primary: Color = Color(0xFFF97316),
    val primaryStrong: Color = Color(0xFFEA580C),
    val amber: Color = Color(0xFFF59E0B),
    val track: Color = surfaceAlt,
    val navBackground: Color = surface,
    val navBorder: Color = border,
    val navActive: Color = Color(0xFFC94A08),
    val onPrimary: Color = Color(0xFFFFFFFF),
    val ok: Color = Color(0xFF2FBF71),
    val danger: Color = Color(0xFFE5484D),
    val warning: Color = Color(0xFFFF8A3D),
    /** Tema de cristal: tarjetas translúcidas y menú esmerilado con blur. */
    val glass: Boolean = false
) {
    val primarySoft: Color get() = primary.copy(alpha = if (dark) 0.16f else 0.12f)
}

val GrisFrioPalette = Palette(
    dark = true,
    background = Color(0xFF11161F),
    surface = Color(0xFF1A212C),
    surfaceAlt = Color(0xFF222B38),
    border = Color(0xFF2C3644),
    text = Color(0xFFF2F6FC),
    textSecondary = Color(0xFFA9B6C6),
    faint = Color(0xFF7E8DA0),
    track = Color(0xFF2E3947),
    navBackground = Color(0xFF242E3C),
    navBorder = Color(0x57A0BEE1)
)

/** Negro AMOLED neutro, sin tinte amarillento ni azulado. */
val AmoledPalette = Palette(
    dark = true,
    background = Color(0xFF000000),
    surface = Color(0xFF101010),
    surfaceAlt = Color(0xFF171717),
    border = Color(0xFF262626),
    text = Color(0xFFFFFFFF),
    textSecondary = Color(0xFFB5B5B5),
    faint = Color(0xFF8F8F8F),
    primary = Color(0xFFF97316),
    amber = Color(0xFFFF7A29),
    track = Color(0xFF262626),
    navBackground = Color(0xFF121212),
    navBorder = Color(0x33FFFFFF)
)

/**
 * Liquid Glass: base oscura neutra casi negra con resplandores suaves de
 * naranja profundo en las esquinas (colores del logo, sin morado y sin
 * amarillo), tarjetas de cristal translúcido y texto blanco.
 */
val LiquidGlassPalette = Palette(
    dark = true,
    background = Color(0xFF09090A),
    surface = Color(0x0FFFFFFF),
    surfaceAlt = Color(0x17FFFFFF),
    border = Color(0x24FFFFFF),
    text = Color(0xFFFFFFFF),
    textSecondary = Color(0xBDFFFFFF),
    faint = Color(0x94FFFFFF),
    primary = Color(0xFFFF6A1A),
    amber = Color(0xFFFF7A29),
    track = Color(0x24FFFFFF),
    navBackground = Color(0xFF121214),
    navBorder = Color(0x2EFFFFFF),
    ok = Color(0xFF3DD68C),
    danger = Color(0xFFFF7A72),
    glass = true
)

val BlancoPalette = Palette(
    dark = false,
    background = Color(0xFFF2F4F7),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFEDF1F6),
    border = Color(0xFFD9E0E9),
    text = Color(0xFF141A22),
    textSecondary = Color(0xFF4E5D70),
    faint = Color(0xFF5F6F83),
    primary = Color(0xFFD64F06),
    primaryStrong = Color(0xFFC2410C),
    amber = Color(0xFFB45309),
    track = Color(0xFFDCE4EE),
    navBackground = Color(0xFFFFFFFF),
    navBorder = Color(0x737895AA),
    navActive = Color(0xFFC2410C),
    ok = Color(0xFF1E9E5A)
)

val LocalPalette = staticCompositionLocalOf { GrisFrioPalette }

/**
 * Roboto Flex empaquetada (la fuente de la vista previa aprobada), variable
 * 400–800, subset latino de ~135 KB. Licencia SIL OFL 1.1 (ver
 * assets/RobotoFlex-OFL.txt). Sin descarga: va dentro del APK.
 */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun flexWeight(weight: FontWeight) = Font(
    R.font.roboto_flex, weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))
)

val BaterionFontFamily = FontFamily(
    flexWeight(FontWeight.Normal),
    flexWeight(FontWeight.Medium),
    flexWeight(FontWeight.SemiBold),
    flexWeight(FontWeight.Bold),
    flexWeight(FontWeight.ExtraBold)
)

private fun TextStyle.flex() = copy(fontFamily = BaterionFontFamily)

val BaterionTypography = Typography().let { t ->
    Typography(
        displayLarge = t.displayLarge.flex(), displayMedium = t.displayMedium.flex(),
        displaySmall = t.displaySmall.flex(), headlineLarge = t.headlineLarge.flex(),
        headlineMedium = t.headlineMedium.flex(), headlineSmall = t.headlineSmall.flex(),
        titleLarge = t.titleLarge.flex(), titleMedium = t.titleMedium.flex(),
        titleSmall = t.titleSmall.flex(), bodyLarge = t.bodyLarge.flex(),
        bodyMedium = t.bodyMedium.flex(), bodySmall = t.bodySmall.flex(),
        labelLarge = t.labelLarge.flex(), labelMedium = t.labelMedium.flex(),
        labelSmall = t.labelSmall.flex()
    )
}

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
        MaterialTheme(colorScheme = scheme, typography = BaterionTypography, content = content)
    }
}

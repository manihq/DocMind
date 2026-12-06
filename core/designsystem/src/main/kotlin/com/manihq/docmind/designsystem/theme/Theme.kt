package com.manihq.docmind.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** DocMind palette: deep indigo for intelligence, a warm amber accent for citations and highlights. */
object DocColors {
    val Indigo = Color(0xFF4338CA)
    val IndigoLight = Color(0xFFA5B4FC)
    val IndigoDeep = Color(0xFF312E81)
    val Amber = Color(0xFFF59E0B)
    val Mist = Color(0xFFF6F7FB)
    val Ink = Color(0xFF111827)
    val Night = Color(0xFF0D0F17)
    val NightSurface = Color(0xFF161925)
    val Success = Color(0xFF16A34A)
    val Warning = Color(0xFFD97706)
}

private val Light = lightColorScheme(
    primary = DocColors.Indigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = DocColors.IndigoDeep,
    secondary = DocColors.Amber,
    onSecondary = Color(0xFF3B2300),
    secondaryContainer = Color(0xFFFEF3C7),
    onSecondaryContainer = Color(0xFF78350F),
    tertiary = Color(0xFF0E7490),
    background = DocColors.Mist,
    onBackground = DocColors.Ink,
    surface = Color.White,
    onSurface = DocColors.Ink,
    surfaceVariant = Color(0xFFEEF0F6),
    onSurfaceVariant = Color(0xFF4B5563),
    surfaceContainer = Color(0xFFF1F3F9),
    surfaceContainerHigh = Color(0xFFE9ECF4),
    outline = Color(0xFF9CA3AF),
    outlineVariant = Color(0xFFE5E7EB),
    error = Color(0xFFDC2626),
)

private val Dark = darkColorScheme(
    primary = DocColors.IndigoLight,
    onPrimary = Color(0xFF1E1B4B),
    primaryContainer = Color(0xFF3730A3),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFFFCD34D),
    onSecondary = Color(0xFF3B2300),
    secondaryContainer = Color(0xFF78350F),
    onSecondaryContainer = Color(0xFFFEF3C7),
    tertiary = Color(0xFF67E8F9),
    background = DocColors.Night,
    onBackground = Color(0xFFE5E7EB),
    surface = DocColors.NightSurface,
    onSurface = Color(0xFFE5E7EB),
    surfaceVariant = Color(0xFF232738),
    onSurfaceVariant = Color(0xFFB4BACB),
    surfaceContainer = Color(0xFF1B1F2D),
    surfaceContainerHigh = Color(0xFF222636),
    outline = Color(0xFF6B7280),
    outlineVariant = Color(0xFF2D3244),
    error = Color(0xFFF87171),
)

private val DocTypography = Typography().let { base ->
    base.copy(
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.copy(lineHeight = 24.sp),
    )
}

/** Monospace style used for code in AI answers. */
val CodeTextStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp)

private val DocShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

enum class ThemePreference { SYSTEM, LIGHT, DARK }

@Composable
fun DocMindTheme(preference: ThemePreference = ThemePreference.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (preference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = DocTypography, shapes = DocShapes, content = content)
}

object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
}

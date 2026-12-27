package fr.minot.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.minot.R

/** Vert vif des actions principales, et l’encre qui se pose dessus. */
val Leaf = Color(0xFF55CE4E)
val OnLeaf = Color(0xFF06210F)
/** Les cinq bandes de Groak, du citron au sapin. */
val Bands = listOf(Color(0xFFE4F24A), Color(0xFFA5E53C), Color(0xFF55CE4E), Color(0xFF17A04C), Color(0xFF0A6B3D))
val Night = staticCompositionLocalOf { false }
val Motion = staticCompositionLocalOf { true }
/** Vrai pendant qu’un modèle se charge ou travaille sur le GPU : les dessins animés ralentissent pour garder le reste fluide. */
val Calm = compositionLocalOf { false }

private val day = lightColorScheme(
    primary = Color(0xFF0B7A3E), onPrimary = Color.White,
    primaryContainer = Color(0xFFE2F5C4), onPrimaryContainer = Color(0xFF07492C),
    background = Color(0xFFFAFBF0), onBackground = Color(0xFF0E1A12),
    surface = Color(0xFFFFFFFA), onSurface = Color(0xFF0E1A12),
    surfaceContainer = Color(0xFFFFFFFC), surfaceContainerHigh = Color(0xFFF6F8E9), surfaceContainerLow = Color(0xFFFAFBF0),
    surfaceContainerHighest = Color(0xFFECF0DB), surfaceContainerLowest = Color.White,
    surfaceVariant = Color(0xFFEEF2DE), onSurfaceVariant = Color(0xFF59665A),
    outline = Color(0xFF7B897B), outlineVariant = Color(0xFFD9E0C8),
    secondary = Color(0xFF0B7A3E), onSecondary = Color.White, secondaryContainer = Color(0xFFE2F5C4), onSecondaryContainer = Color(0xFF07492C),
    tertiary = Color(0xFF00786B), tertiaryContainer = Color(0xFFD3F3E6), onTertiaryContainer = Color(0xFF00382F), inverseSurface = Color(0xFF0E1A12), inverseOnSurface = Color(0xFFFAFBF0), inversePrimary = Color(0xFF7BE36E), surfaceTint = Color(0xFF0B7A3E), error = Color(0xFFB3271E)
)
private val night = darkColorScheme(
    primary = Color(0xFF7BE36E), onPrimary = Color(0xFF05240F),
    primaryContainer = Color(0xFF143A22), onPrimaryContainer = Color(0xFFC5F29B),
    background = Color(0xFF0B110D), onBackground = Color(0xFFF2F7E8),
    surface = Color(0xFF111914), onSurface = Color(0xFFF2F7E8),
    surfaceContainer = Color(0xFF131C16), surfaceContainerHigh = Color(0xFF18231C), surfaceContainerLow = Color(0xFF0F1611),
    surfaceContainerHighest = Color(0xFF1E2B22), surfaceContainerLowest = Color(0xFF080D09),
    surfaceVariant = Color(0xFF1A261E), onSurfaceVariant = Color(0xFFA5B3A5),
    outline = Color(0xFF809082), outlineVariant = Color(0xFF27352B),
    secondary = Color(0xFF7BE36E), onSecondary = Color(0xFF05240F), secondaryContainer = Color(0xFF143A22), onSecondaryContainer = Color(0xFFC5F29B),
    tertiary = Color(0xFF7FDDBE), tertiaryContainer = Color(0xFF123B32), onTertiaryContainer = Color(0xFFBDF3E0), inverseSurface = Color(0xFFF2F7E8), inverseOnSurface = Color(0xFF0B110D), inversePrimary = Color(0xFF0B7A3E), surfaceTint = Color(0xFF7BE36E), error = Color(0xFFFF9385)
)

/** Noir absolu : un pixel AMOLED noir est éteint. */
private val amoled = night.copy(
    background = Color.Black, surface = Color.Black, surfaceContainer = Color(0xFF080C09),
    surfaceContainerHigh = Color(0xFF0D130F), surfaceContainerLow = Color.Black, surfaceContainerLowest = Color.Black,
    surfaceContainerHighest = Color(0xFF131B15), surfaceVariant = Color(0xFF131B15), outlineVariant = Color(0xFF223026),
)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun family(file: Int) = FontFamily(listOf(400, 500, 600, 700).map { Font(file, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
val Sans = family(R.font.geist)
val Mono = family(R.font.geist_mono)

private fun font(size: Int, line: Int, weight: Int, spacing: Float = 0f) = TextStyle(
    fontFamily = Sans, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp,
)
private val type = Typography(
    displaySmall = font(40, 42, 600, -1.9f),
    headlineLarge = font(33, 36, 600, -1.4f),
    headlineMedium = font(28, 32, 600, -1.1f),
    headlineSmall = font(23, 28, 600, -.75f),
    titleLarge = font(19, 25, 600, -.45f),
    titleMedium = font(16, 21, 500, -.2f),
    titleSmall = font(14, 19, 500, -.1f),
    bodyLarge = font(16, 25, 400, -.1f),
    bodyMedium = font(14, 21, 400),
    bodySmall = font(12, 17, 400),
    labelLarge = font(15, 20, 500),
    labelMedium = font(12, 17, 500),
    labelSmall = font(11, 16, 500, .2f)
)
@Composable
fun MinotTheme(dark: Boolean = isSystemInDarkTheme(), motion: Boolean = true, black: Boolean = false, content: @Composable () -> Unit) {
    CompositionLocalProvider(Night provides dark, Motion provides motion) {
        MaterialTheme(
            colorScheme = if (dark && black) amoled else if (dark) night else day, typography = type,
            // Angles presque droits partout : les bandes et les pixels donnent le ton.
            shapes = Shapes(RoundedCornerShape(3.dp), RoundedCornerShape(5.dp), RoundedCornerShape(7.dp), RoundedCornerShape(9.dp), RoundedCornerShape(12.dp)),
            content = content
        )
    }
}

package fr.minot.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Ember = Color(0xFFFF6224)
val Night = staticCompositionLocalOf { false }
val Motion = staticCompositionLocalOf { true }

private val day = lightColorScheme(
    primary = Color(0xFFB33808), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE6D0), onPrimaryContainer = Color(0xFF8F2B01),
    background = Color(0xFFFFFAF3), onBackground = Color(0xFF211E1B),
    surface = Color(0xFFFFFDF9), onSurface = Color(0xFF211E1B),
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFFFFBF5),
    surfaceVariant = Color(0xFFF4EDE4), onSurfaceVariant = Color(0xFF706860),
    outline = Color(0xFF87786C), outlineVariant = Color(0xFFE9DFD3),
    secondary = Color(0xFF196B56), error = Color(0xFFAE281B)
)
private val night = darkColorScheme(
    primary = Color(0xFFFF995D), onPrimary = Color(0xFF361000),
    primaryContainer = Color(0xFF4F2C20), onPrimaryContainer = Color(0xFFFFBD90),
    background = Color(0xFF171719), onBackground = Color(0xFFF9F5ED),
    surface = Color(0xFF202022), onSurface = Color(0xFFF9F5ED),
    surfaceContainer = Color(0xFF232326), surfaceContainerHigh = Color(0xFF29292D),
    surfaceVariant = Color(0xFF2C2B2F), onSurfaceVariant = Color(0xFFB9B5B1),
    outline = Color(0xFF999496), outlineVariant = Color(0xFF3B3A3E),
    secondary = Color(0xFF7FDEB5), error = Color(0xFFFF9885)
)

/** Noir absolu : un pixel AMOLED noir est éteint. */
private val amoled = night.copy(
    background = Color.Black, surface = Color.Black, surfaceContainer = Color(0xFF0B0B0C),
    surfaceContainerHigh = Color(0xFF101012), surfaceContainerLow = Color.Black, surfaceContainerLowest = Color.Black,
    surfaceContainerHighest = Color(0xFF161618), surfaceVariant = Color(0xFF17171A), outlineVariant = Color(0xFF2A292D),
)

private fun font(size: Int, line: Int, weight: Int, spacing: Float = 0f) = TextStyle(
    fontFamily = FontFamily.SansSerif, fontWeight = FontWeight(weight),
    fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp,
)
private val type = Typography(
    displaySmall = font(39, 43, 700, -1.5f),
    headlineLarge = font(32, 37, 700, -1.05f),
    headlineMedium = font(27, 33, 700, -.75f),
    headlineSmall = font(23, 28, 650, -.5f),
    titleLarge = font(20, 26, 650, -.45f),
    titleMedium = font(16, 22, 600, -.23f),
    titleSmall = font(14, 20, 600, -.15f),
    bodyLarge = font(16, 24, 400, -.1f),
    bodyMedium = font(14, 21, 400),
    bodySmall = font(12, 17, 400),
    labelLarge = font(15, 20, 600),
    labelMedium = font(12, 17, 600),
    labelSmall = font(11, 16, 600, .35f)
)
@Composable
fun MinotTheme(dark: Boolean = isSystemInDarkTheme(), motion: Boolean = true, black: Boolean = false, content: @Composable () -> Unit) {
    CompositionLocalProvider(Night provides dark, Motion provides motion) {
        MaterialTheme(
            colorScheme = if (dark && black) amoled else if (dark) night else day, typography = type,
            shapes = Shapes(RoundedCornerShape(8.dp), RoundedCornerShape(12.dp),
                RoundedCornerShape(18.dp), RoundedCornerShape(24.dp), RoundedCornerShape(30.dp)),
            content = content
        )
    }
}

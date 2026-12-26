package fr.minot.ui.theme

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

object MinotPalette {
    val Yellow = Color(0xFFFFD800)
    val Apricot = Color(0xFFFFAF00)
    val Orange = Color(0xFFFF8205)
    val DeepOrange = Color(0xFFFA500F)
    val Red = Color(0xFFE10500)
    val Cream = Color(0xFFFFF8F0)
    val Ink = Color(0xFF1C1714)
    val pixelColors = listOf(Yellow, Apricot, Orange, DeepOrange, Red)
}

private val lightColors = lightColorScheme(
    primary = MinotPalette.DeepOrange,
    onPrimary = Color(0xFF2B0D00),
    primaryContainer = Color(0xFFFFE0CC),
    onPrimaryContainer = Color(0xFF5B1B00),
    secondary = Color(0xFF9A5B00),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFEFC2),
    onSecondaryContainer = Color(0xFF4B2D00),
    tertiary = MinotPalette.Red,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDAD5),
    onTertiaryContainer = Color(0xFF5C0000),
    background = MinotPalette.Cream,
    onBackground = MinotPalette.Ink,
    surface = Color(0xFFFFFCF8),
    onSurface = MinotPalette.Ink,
    surfaceVariant = Color(0xFFF1E6DA),
    onSurfaceVariant = Color(0xFF6D5D50),
    outline = Color(0xFFD5C2B2),
    outlineVariant = Color(0xFFE8D9CC),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410E0B),
)

private val darkColors = darkColorScheme(
    primary = MinotPalette.Apricot,
    onPrimary = Color(0xFF351B00),
    primaryContainer = Color(0xFF6B2D0D),
    onPrimaryContainer = Color(0xFFFFDDC8),
    secondary = MinotPalette.Yellow,
    onSecondary = Color(0xFF352A00),
    secondaryContainer = Color(0xFF5B4700),
    onSecondaryContainer = Color(0xFFFFF0B5),
    tertiary = Color(0xFFFF8A80),
    onTertiary = Color(0xFF4B0000),
    tertiaryContainer = Color(0xFF6F1510),
    onTertiaryContainer = Color(0xFFFFDAD5),
    background = Color(0xFF14110F),
    onBackground = Color(0xFFF5EBE2),
    surface = Color(0xFF1D1815),
    onSurface = Color(0xFFF5EBE2),
    surfaceVariant = Color(0xFF30261F),
    onSurfaceVariant = Color(0xFFD5C3B5),
    outline = Color(0xFF6C5749),
    outlineVariant = Color(0xFF45372E),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val minotTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 34.sp,
        lineHeight = 38.sp,
        letterSpacing = (-1.1).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 28.sp,
        lineHeight = 33.sp,
        letterSpacing = (-0.7).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.4).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 25.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.7.sp,
    ),
)

private val minotShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun MinotTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) darkColors else lightColors,
        typography = minotTypography,
        shapes = minotShapes,
        content = content,
    )
}

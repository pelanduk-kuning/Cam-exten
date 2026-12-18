package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = OpticalCyan,
    onPrimary = OnOpticalCyan,
    primaryContainer = OpticalCyanContainer,
    onPrimaryContainer = OnOpticalCyanContainer,
    secondary = PrecisionTeal,
    onSecondary = OnOpticalCyan,
    secondaryContainer = PrecisionTealContainer,
    onSecondaryContainer = Color(0xFFCCFBF1),
    tertiary = FallbackAmber,
    onTertiary = Color(0xFF271702),
    tertiaryContainer = FallbackAmberContainer,
    onTertiaryContainer = Color(0xFFFDE68A),
    error = StrippedCoral,
    onError = Color.White,
    errorContainer = StrippedCoralContainer,
    onErrorContainer = Color(0xFFFFD6DF),
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = SlateSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = SlateSurfaceElevated,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerHigh = SlateSurfaceHighest,
    outline = SlateOutline,
    outlineVariant = Color(0xFF1F2A3E),
)

private val LightColorScheme = lightColorScheme(
    primary = OpticalCyanLight,
    onPrimary = Color.White,
    primaryContainer = OpticalCyanLightContainer,
    onPrimaryContainer = Color(0xFF082F49),
    secondary = Color(0xFF0D9488),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF134E4A),
    tertiary = Color(0xFFD97706),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF78350F),
    error = Color(0xFFE11D48),
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Color(0xFF881337),
    background = LightBg,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    outline = LightOutline,
    outlineVariant = Color(0xFFE2E8F0),
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content,
    )
}

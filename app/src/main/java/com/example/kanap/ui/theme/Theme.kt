package com.example.kanap.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val KanapColors = lightColorScheme(
    primary = KanapOrange, onPrimary = Color.White,
    primaryContainer = KanapPeach, onPrimaryContainer = KanapOrange,
    secondary = KanapGreen, onSecondary = Color.White,
    secondaryContainer = KanapGreenTint, onSecondaryContainer = KanapGreen,
    tertiary = KanapBlue, onTertiary = Color.White,
    tertiaryContainer = KanapBlueTint, onTertiaryContainer = KanapBlue,
    background = KanapCream, onBackground = KanapInk,
    surface = KanapCream, onSurface = KanapInk,
    surfaceVariant = Color(0xFFF0EBE4), onSurfaceVariant = KanapMuted,
    outline = KanapMuted, outlineVariant = KanapBorder, surfaceTint = KanapOrange,
    inverseSurface = KanapInk, inverseOnSurface = KanapCream,
    inversePrimary = Color(0xFFFFBA92),
    surfaceDim = Color(0xFFE9E1D8), surfaceBright = KanapCream,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFCF9F5),
    surfaceContainer = Color(0xFFF3EDE6), surfaceContainerHigh = Color(0xFFEFE7DF),
    surfaceContainerHighest = Color(0xFFE8DED4),
)

@Composable
fun KANAPTheme(content: @Composable () -> Unit) {
    // Fixed light palette from the reference; device colors cannot introduce violet.
    MaterialTheme(colorScheme = KanapColors, typography = Typography, content = content)
}

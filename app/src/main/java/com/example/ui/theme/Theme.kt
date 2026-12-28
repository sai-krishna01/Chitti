package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val ChittiDarkColorScheme = darkColorScheme(
    primary = ChittiTeal,
    onPrimary = Color(0xFF042628),
    primaryContainer = Color(0xFF0E4145),
    onPrimaryContainer = ChittiCyanGlow,
    secondary = ChittiStarGold,
    onSecondary = Color(0xFF2B1F00),
    secondaryContainer = Color(0xFF3A300F),
    onSecondaryContainer = ChittiStarGold,
    tertiary = ChittiCyanGlow,
    onTertiary = Color(0xFF032127),
    background = ChittiBgCanvas,
    onBackground = ChittiInk,
    surface = ChittiSurface,
    onSurface = ChittiInk,
    surfaceVariant = ChittiSurfaceHigh,
    onSurfaceVariant = ChittiMuted,
    surfaceContainerLowest = ChittiBgDeep,
    surfaceContainerLow = ChittiBgCanvas,
    surfaceContainer = ChittiSurface,
    surfaceContainerHigh = ChittiSurfaceHigh,
    surfaceContainerHighest = ChittiSurfaceHighest,
    outline = ChittiOutline,
    outlineVariant = ChittiOutlineSubtle,
    error = ChittiAngryCoral,
    onError = Color(0xFF320804),
    errorContainer = Color(0xFF471B17),
    onErrorContainer = Color(0xFFFFB4AB),
)

private val ChittiLightColorScheme = lightColorScheme(
    primary = ChittiTealDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD2F5F2),
    onPrimaryContainer = Color(0xFF053335),
    secondary = Color(0xFF9C7200),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFF0BF),
    onSecondaryContainer = Color(0xFF332400),
    tertiary = Color(0xFF007B8C),
    onTertiary = Color.White,
    background = ChittiLightCanvas,
    onBackground = ChittiLightInk,
    surface = ChittiLightSurface,
    onSurface = ChittiLightInk,
    surfaceVariant = ChittiLightSurfaceHigh,
    onSurfaceVariant = ChittiLightMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF6FAFC),
    surfaceContainer = ChittiLightSurface,
    surfaceContainerHigh = ChittiLightSurfaceHigh,
    surfaceContainerHighest = Color(0xFFDCE9EE),
    outline = ChittiLightOutline,
    outlineVariant = Color(0xFFE3EDF2),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
)

val ChittiShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun ChittiTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) ChittiDarkColorScheme else ChittiLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = ChittiShapes,
        content = content
    )
}

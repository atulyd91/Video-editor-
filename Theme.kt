package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val CineCutDarkColorScheme = darkColorScheme(
    primary = CinemaAmber,
    onPrimary = InkOnAccent,
    primaryContainer = CinemaAmberDark,
    onPrimaryContainer = CinemaAmberLight,
    secondary = TrackCyan,
    onSecondary = InkOnAccent,
    secondaryContainer = TrackCyanDark,
    onSecondaryContainer = TrackCyan,
    tertiary = TrackViolet,
    onTertiary = InkOnAccent,
    tertiaryContainer = TrackVioletDark,
    onTertiaryContainer = TrackViolet,
    background = StudioObsidian,
    onBackground = InkPrimary,
    surface = StudioGraphite,
    onSurface = InkPrimary,
    surfaceVariant = StudioSurface,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = StudioObsidian,
    surfaceContainerLow = StudioGraphite,
    surfaceContainer = StudioSurface,
    surfaceContainerHigh = StudioSurfaceElevated,
    surfaceContainerHighest = Color(0xFF282D3D),
    outline = StudioBorder,
    outlineVariant = StudioBorderSubtle,
    error = StudioCrimson,
    onError = InkPrimary
)

private val CineCutShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun CineCutTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = CineCutDarkColorScheme,
        typography = CineCutTypography,
        shapes = CineCutShapes,
        content = content
    )
}

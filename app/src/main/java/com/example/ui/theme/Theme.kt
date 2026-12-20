package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ApexDarkColorScheme = darkColorScheme(
    primary = CyanPulse,
    onPrimary = InkOnAccent,
    primaryContainer = CyanPulseDim,
    onPrimaryContainer = CyanPulse,
    secondary = EmeraldBull,
    onSecondary = InkOnAccent,
    secondaryContainer = EmeraldBullDim,
    onSecondaryContainer = EmeraldBull,
    tertiary = AmberWarn,
    onTertiary = InkOnAccent,
    tertiaryContainer = AmberWarnDim,
    onTertiaryContainer = AmberWarn,
    error = CrimsonBear,
    onError = InkPrimary,
    errorContainer = CrimsonBearDim,
    onErrorContainer = CrimsonBear,
    background = ObsidianBg,
    onBackground = InkPrimary,
    surface = ObsidianSurface,
    onSurface = InkPrimary,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    surfaceContainerHighest = ObsidianOutlineStrong,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineStrong
)

val ApexShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun ApexPulseTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ApexDarkColorScheme,
        typography = ApexTypography,
        shapes = ApexShapes,
        content = content
    )
}

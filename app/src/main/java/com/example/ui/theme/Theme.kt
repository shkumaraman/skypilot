package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val SkyPilotDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = DeepInk,
    primaryContainer = CyanMuted,
    onPrimaryContainer = ElectricCyan,
    secondary = SkyCobalt,
    onSecondary = DeepInk,
    secondaryContainer = CobaltMuted,
    onSecondaryContainer = SkyCobalt,
    tertiary = MintEmerald,
    onTertiary = DeepInk,
    tertiaryContainer = EmeraldMuted,
    onTertiaryContainer = MintEmerald,
    background = ObsidianBg,
    onBackground = IceWhite,
    surface = CarbonSurface,
    onSurface = IceWhite,
    surfaceVariant = SteelSurface,
    onSurfaceVariant = CoolSlate,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = CarbonSurface,
    surfaceContainer = SteelSurface,
    surfaceContainerHigh = ElevatedSurface,
    surfaceContainerHighest = ElevatedSurface,
    outline = HairlineBorderStrong,
    outlineVariant = HairlineBorder,
    error = CoralCrimson,
    onError = IceWhite,
    errorContainer = CrimsonMuted,
    onErrorContainer = CoralCrimson
)

private val SkyPilotShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun SkyPilotTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SkyPilotDarkColorScheme,
        typography = SkyPilotTypography,
        shapes = SkyPilotShapes,
        content = content
    )
}

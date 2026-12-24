package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val SkyPilotLightColorScheme = lightColorScheme(
    primary = BrandBlue,
    onPrimary = PureWhite,
    primaryContainer = BrandBlueSoft,
    onPrimaryContainer = BrandBlue,
    secondary = BrandAmber,
    onSecondary = InkPrimary,
    secondaryContainer = BrandAmberSoft,
    onSecondaryContainer = InkPrimary,
    tertiary = MintEmerald,
    onTertiary = PureWhite,
    tertiaryContainer = EmeraldSoft,
    onTertiaryContainer = MintEmerald,
    background = LightCanvas,
    onBackground = InkPrimary,
    surface = LightSurface,
    onSurface = InkPrimary,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = PureWhite,
    surfaceContainerLow = LightCanvas,
    surfaceContainer = LightSurfaceVariant,
    surfaceContainerHigh = LightSurface,
    surfaceContainerHighest = LightSurfaceVariant,
    outline = LightBorderStrong,
    outlineVariant = LightBorder,
    error = CoralCrimson,
    onError = PureWhite,
    errorContainer = CrimsonSoft,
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
        colorScheme = SkyPilotLightColorScheme,
        typography = SkyPilotTypography,
        shapes = SkyPilotShapes,
        content = content
    )
}

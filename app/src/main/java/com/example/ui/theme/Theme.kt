package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorShiftHighestDark = androidx.compose.ui.graphics.Color(0xFF2F3A4E)

private val RjDarkColorScheme = darkColorScheme(
    primary = SaffronAmber,
    onPrimary = ObsidianBg,
    primaryContainer = SaffronContainerDark,
    onPrimaryContainer = SaffronBright,
    secondary = JadeTeal,
    onSecondary = ObsidianBg,
    secondaryContainer = JadeContainerDark,
    onSecondaryContainer = JadeTeal,
    tertiary = CoralAlert,
    onTertiary = ObsidianBg,
    tertiaryContainer = CoralContainerDark,
    onTertiaryContainer = CoralAlert,
    background = ObsidianBg,
    onBackground = SnowText,
    surface = ObsidianSurface,
    onSurface = SnowText,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = SlateMuted,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    surfaceContainerHighest = ColorShiftHighestDark,
    outline = ObsidianOutline,
    outlineVariant = ObsidianSurfaceHighest,
    error = CoralAlert,
    onError = ObsidianBg,
    errorContainer = CoralContainerDark,
    onErrorContainer = CoralAlert
)

private val RjLightColorScheme = lightColorScheme(
    primary = SaffronDeep,
    onPrimary = IvorySurface,
    primaryContainer = SaffronContainerLight,
    onPrimaryContainer = SaffronDeep,
    secondary = JadeDeep,
    onSecondary = IvorySurface,
    secondaryContainer = JadeContainerLight,
    onSecondaryContainer = JadeDeep,
    tertiary = CoralDeep,
    onTertiary = IvorySurface,
    tertiaryContainer = CoralContainerLight,
    onTertiaryContainer = CoralDeep,
    background = IvoryBg,
    onBackground = InkDark,
    surface = IvorySurface,
    onSurface = InkDark,
    surfaceVariant = IvorySurfaceHigh,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = IvorySurface,
    surfaceContainerLow = IvoryBg,
    surfaceContainer = IvorySurfaceHigh,
    surfaceContainerHigh = IvorySurfaceHighest,
    surfaceContainerHighest = IvoryOutline,
    outline = IvoryOutline,
    outlineVariant = IvorySurfaceHighest,
    error = CoralDeep,
    onError = IvorySurface,
    errorContainer = CoralContainerLight,
    onErrorContainer = CoralDeep
)

private val RjShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun RjAssistantTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) RjDarkColorScheme else RjLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = RjTypography,
        shapes = RjShapes,
        content = content
    )
}

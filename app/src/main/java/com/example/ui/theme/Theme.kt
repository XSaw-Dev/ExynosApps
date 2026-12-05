package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ExynosDarkColorScheme = darkColorScheme(
    primary = CyanPrimaryDark,
    onPrimary = OnCyanPrimaryDark,
    primaryContainer = CyanContainerDark,
    onPrimaryContainer = OnCyanContainerDark,
    secondary = MintSecondaryDark,
    onSecondary = OnMintSecondaryDark,
    secondaryContainer = MintContainerDark,
    onSecondaryContainer = OnMintContainerDark,
    tertiary = AmberTertiaryDark,
    onTertiary = OnAmberTertiaryDark,
    background = ObsidianBackground,
    onBackground = OnObsidianText,
    surface = ObsidianSurface,
    onSurface = OnObsidianText,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = OnObsidianMuted,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    outline = ObsidianOutline,
    error = ErrorRedDark
)

private val ExynosLightColorScheme = lightColorScheme(
    primary = CyanPrimaryLight,
    onPrimary = OnCyanPrimaryLight,
    primaryContainer = CyanContainerLight,
    onPrimaryContainer = OnCyanContainerLight,
    secondary = MintSecondaryLight,
    onSecondary = OnMintSecondaryLight,
    secondaryContainer = MintContainerLight,
    onSecondaryContainer = OnMintContainerLight,
    tertiary = AmberTertiaryLight,
    onTertiary = OnAmberTertiaryLight,
    background = FrostBackground,
    onBackground = OnFrostText,
    surface = FrostSurface,
    onSurface = OnFrostText,
    surfaceVariant = FrostSurfaceVariant,
    onSurfaceVariant = OnFrostMuted,
    outline = FrostOutline,
    error = ErrorRedLight
)

val ExynosShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ExynosGramTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) ExynosDarkColorScheme else ExynosLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ExynosTypography,
        shapes = ExynosShapes,
        content = content
    )
}

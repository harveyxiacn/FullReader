package com.fullreader.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.lerp

private val LightColors = lightColorScheme(
    primary = Amber,
    onPrimary = Paper,
    primaryContainer = AmberContainer,
    onPrimaryContainer = OnAmberContainer,
    secondary = Brown,
    onSecondary = Paper,
    secondaryContainer = BrownContainer,
    onSecondaryContainer = OnBrownContainer,
    tertiary = Stone,
    onTertiary = Paper,
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
    surfaceVariant = Muted,
    onSurfaceVariant = OnMuted,
    outline = OutlineColor,
    outlineVariant = DividerColor,
    error = ErrorColor,
)

private val DarkColors = darkColorScheme(
    primary = AmberDark,
    onPrimary = OnAmberContainerDark,
    primaryContainer = AmberContainerDark,
    onPrimaryContainer = OnAmberContainerDark,
    secondary = BrownDark,
    onSecondary = OnAmberContainerDark,
    tertiary = Stone,
    onTertiary = InkDark,
    background = PaperDark,
    onBackground = InkDark,
    surface = PaperDark,
    onSurface = InkDark,
    surfaceVariant = MutedDark,
    onSurfaceVariant = OnMutedDark,
    outline = OutlineDark,
    outlineVariant = DividerDark,
    error = ErrorDark,
)

/** Match the shelf, system controls and modal surfaces to the selected reading paper. */
private fun schemeFor(palette: ReaderPalette): ColorScheme {
    val base = if (palette.isDark) DarkColors else LightColors
    val ink = palette.onBackground
    val paper = palette.background
    val container = lerp(paper, palette.accent, if (palette.isDark) 0.22f else 0.14f)
    return base.copy(
        primary = palette.accent,
        onPrimary = paper,
        primaryContainer = container,
        onPrimaryContainer = ink,
        secondaryContainer = lerp(paper, palette.accent, 0.10f),
        onSecondaryContainer = ink,
        tertiaryContainer = lerp(paper, ink, 0.09f),
        onTertiaryContainer = ink,
        background = paper,
        onBackground = ink,
        surface = paper,
        onSurface = ink,
        surfaceVariant = palette.barSurface,
        onSurfaceVariant = lerp(ink, paper, 0.18f),
        surfaceContainerLowest = paper,
        surfaceContainerLow = lerp(paper, palette.barSurface, 0.5f),
        surfaceContainer = palette.barSurface,
        surfaceContainerHigh = lerp(palette.barSurface, ink, 0.035f),
        surfaceContainerHighest = lerp(palette.barSurface, ink, 0.06f),
        outline = lerp(ink, paper, 0.40f),
        outlineVariant = lerp(ink, paper, 0.78f),
    )
}

@Composable
fun FullReaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    readerPalette: ReaderPalette? = null,
    content: @Composable () -> Unit,
) {
    val palette = readerPalette ?: if (darkTheme) ReaderThemes.Night else ReaderThemes.Paper
    MaterialTheme(
        colorScheme = remember(palette) { schemeFor(palette) },
        typography = AppTypography,
    ) {
        CompositionLocalProvider(LocalReaderPalette provides palette, content = content)
    }
}

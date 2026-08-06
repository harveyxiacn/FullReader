package com.fullreader.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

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

@Composable
fun FullReaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content
    )
}

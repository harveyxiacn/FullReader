package com.fullreader.app.ui.theme

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * A reading colour scheme. Deliberately independent of the Material light/dark
 * scheme: the reader owns its own paper colour, and the rest of the app follows
 * it (via [LocalReaderPalette]) so switching to 夜间 does not leave the bookshelf
 * blazing white.
 */
data class ReaderPalette(
    val key: String,
    val label: String,
    /** Page background. */
    val background: Color,
    /** Body text. */
    val onBackground: Color,
    /** Toolbars / sheets drawn over the page. */
    val barSurface: Color,
    /** Highlight + active control tint. */
    val accent: Color,
    /** Subdued text (page numbers, chapter footer). */
    val subdued: Color,
    val isDark: Boolean,
)

object ReaderThemes {

    val Paper = ReaderPalette(
        key = "paper", label = "米黄",
        background = Color(0xFFFFFBEB), onBackground = Color(0xFF292524),
        barSurface = Color(0xFFFFF7E0), accent = Color(0xFFB45309),
        subdued = Color(0xFF8A7F70), isDark = false,
    )
    val Sepia = ReaderPalette(
        key = "sepia", label = "羊皮纸",
        background = Color(0xFFF4ECD8), onBackground = Color(0xFF3E3323),
        barSurface = Color(0xFFEFE5CC), accent = Color(0xFF8B5A2B),
        subdued = Color(0xFF8A7A5E), isDark = false,
    )
    val Green = ReaderPalette(
        key = "green", label = "护眼绿",
        background = Color(0xFFC7EDCC), onBackground = Color(0xFF1B2E1D),
        barSurface = Color(0xFFBCE5C2), accent = Color(0xFF2F6B39),
        subdued = Color(0xFF5B7A5F), isDark = false,
    )
    val Gray = ReaderPalette(
        key = "gray", label = "灰调",
        background = Color(0xFFCFCFCF), onBackground = Color(0xFF232323),
        barSurface = Color(0xFFC4C4C4), accent = Color(0xFF4A4A4A),
        subdued = Color(0xFF6A6A6A), isDark = false,
    )
    val Night = ReaderPalette(
        key = "night", label = "夜间",
        background = Color(0xFF14120E), onBackground = Color(0xFFB0A48F),
        barSurface = Color(0xFF1D1A15), accent = Color(0xFFD9A441),
        subdued = Color(0xFF7A7264), isDark = true,
    )
    val Amoled = ReaderPalette(
        key = "amoled", label = "纯黑",
        background = Color(0xFF000000), onBackground = Color(0xFF9E9384),
        barSurface = Color(0xFF0C0C0C), accent = Color(0xFFC79A3E),
        subdued = Color(0xFF6B6357), isDark = true,
    )

    /** Order shown in the theme picker. */
    val All: List<ReaderPalette> = listOf(Paper, Sepia, Green, Gray, Night, Amoled)

    fun of(key: String): ReaderPalette = All.firstOrNull { it.key == key } ?: Paper
}

/** The reading palette in force; the whole app tints itself from this. */
val LocalReaderPalette = compositionLocalOf { ReaderThemes.Paper }

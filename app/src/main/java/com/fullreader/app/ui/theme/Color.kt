package com.fullreader.app.ui.theme

import androidx.compose.ui.graphics.Color

// ---------------------------------------------------------------------------
// Design system — "Warm paper & ink" reading palette.
// Derived from ui-ux-pro-max: book brown + page amber on warm paper.
// ---------------------------------------------------------------------------

// Light mode
val Paper = Color(0xFFFFFBEB)            // background — warm paper
val Ink = Color(0xFF292524)              // foreground — soft ink
val Amber = Color(0xFFB45309)            // primary — amber-700 (AA on paper)
val AmberBright = Color(0xFFD97706)      // accent — amber-600 (large/icon use)
val AmberContainer = Color(0xFFFEF3C7)   // primary container — cream
val OnAmberContainer = Color(0xFF78350F)
val Brown = Color(0xFF92400E)            // secondary — deep book brown
val BrownContainer = Color(0xFFFED7AA)
val OnBrownContainer = Color(0xFF431407)
val Stone = Color(0xFF78716C)            // tertiary — book stone
val Muted = Color(0xFFF6F6F6)            // muted surface
val OnMuted = Color(0xFF57534E)
val OutlineColor = Color(0xFFA8A29E)
val DividerColor = Color(0xFFEEEDED)
val ErrorColor = Color(0xFFDC2626)

// Dark mode — warm midnight
val PaperDark = Color(0xFF14120E)
val InkDark = Color(0xFFE7E5E4)
val AmberDark = Color(0xFFFBBF24)
val AmberContainerDark = Color(0xFF78350F)
val OnAmberContainerDark = Color(0xFFFDE68A)
val BrownDark = Color(0xFFF59E0B)
val MutedDark = Color(0xFF211E1A)
val OnMutedDark = Color(0xFFA8A29E)
val OutlineDark = Color(0xFF57534E)
val DividerDark = Color(0xFF292524)
val ErrorDark = Color(0xFFF87171)

// Reader themes (independent of system light/dark)
val ReaderPaper = Color(0xFFFFFBEB)      // 米黄
val ReaderSepia = Color(0xFFF4ECD8)      // 羊皮纸
val ReaderGreen = Color(0xFFC7EDCC)      // 护眼绿
val ReaderBlack = Color(0xFF000000)      // 夜间黑
val ReaderDarkGray = Color(0xFF111111)
val ReaderOnPaper = Color(0xFF292524)
val ReaderOnSepia = Color(0xFF3E3323)
val ReaderOnGreen = Color(0xFF1B2E1D)
val ReaderOnBlack = Color(0xFFB0A48F)

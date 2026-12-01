package com.openlauncher.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

val Black       = Color(0xFF000000)
val White       = Color(0xFFFFFFFF)
val DimSurface  = Color(0xFF0D0D0D)
val CardSurface = Color(0xFF141414)
val DividerGray = Color(0xFF2A2A2A)
val TextMuted   = Color(0xFF888888)

// Preset accent colours
val AccentBlack = Color(0xFF000000)
val AccentWhite = Color(0xFFFFFFFF)
val AccentBlue  = Color(0xFF2979FF)
val AccentGreen = Color(0xFF00E676)
val AccentAmber = Color(0xFFFFAB00)
val AccentRed   = Color(0xFFFF1744)

val accentPresets      = listOf(AccentBlack, AccentWhite, AccentBlue, AccentGreen, AccentAmber, AccentRed)
val accentPresetLabels = listOf("Black", "White", "Blue", "Green", "Amber", "Red")

// A near-white accent vanishes on light mode's white cards (empty speed arc, invisible
// chips/switches), so day mode draws it near-black; the saved colour is unchanged
fun accentFor(argb: Int, isDayMode: Boolean): Color =
    Color(argb).let { if (isDayMode && it.luminance() > 0.8f) Color(0xFF111111) else it }

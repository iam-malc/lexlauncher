package com.openlauncher.app.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The one colour table (owner 2026-12-10: "elements should draw from the same models"). Every element
 * asks for a role, never a hex value; ColourLiteralTest fails the build on a colour literal outside
 * ui/theme. Rows: [BASE_NIGHT] / [BASE_DAY] are the Black style; the other presets override roles via
 * Style.kt's tokensFor (their hex values live there, from mockups/gen_style.py).
 *
 * Pure (not @Composable) so windows outside MainActivity's composition (CornerOverlay) use [colorsFor].
 */
data class LexColors(
    val day: Boolean,
    // screen
    val bg: Color,            // screen background (gradient start)
    val bgEnd: Color,         // gradient end; == bg means no gradient
    val radial: Boolean,      // radial instead of vertical gradient
    // surfaces
    val surface: Color,       // tiles, cards, dialogs, sheets
    val surfaceDim: Color,    // inset panels, text fields, pads, pressed rows
    val btn: Color,           // round / icon button fill
    val tile: Color,          // home tile fill; may be see-through (Black at night lets the bg glow show)
    val tileBorder: Color,    // home tile outline
    // lines
    val line: Color,          // hairlines: header/bar lines, tile inner splits
    val divider: Color,       // list dividers, slider/switch tracks off
    val border: Color,        // tile and dialog outline
    val borderWidth: Dp,
    // text and icons
    val fg: Color,            // primary text
    val sub: Color,           // secondary text, labels
    val muted: Color,         // hints, disabled, tertiary
    val icon: Color,          // idle icons
    val ctl: Color,           // idle control glyphs (sidebar, pads)
    // accent
    val accent: Color,
    val onAccent: Color,      // text/icons on accent fills
    val sel: Color,           // selected-item fill (sidebar page, lit pill)
    val selFg: Color,         // text/icons on sel
    val railSel: Color,       // sidebar: the open page's button (owner 2026-12-10: faint for Black)
    val railSelFg: Color,     // sidebar: that button's icon
    // status (same meaning in every style)
    val red: Color,           // mute, warnings, destructive, near turn
    val redDim: Color,        // red-tinted fill behind a red label
    val green: Color,         // ok / connected
    val amber: Color,         // caution
    // gauges
    val low: Color,           // gauge track / low band
    val mid: Color,           // gauge mid band
    val gauge: Color,         // gauge needle / fill
) {
    /** A fill that keeps white or black text readable (0.179 = equal-contrast luminance). */
    fun on(fill: Color): Color = if (fill.luminance() > 0.179f) Color.Black else Color.White
}

private fun c(hex: Long) = Color(0xFF000000 or hex)

/** Black style at night: today's launcher. */
val BASE_NIGHT = LexColors(
    day = false,
    bg = c(0x000000), bgEnd = c(0x000000), radial = false,
    surface = c(0x141414), surfaceDim = c(0x0C0C0C), btn = c(0x1E1E1E),
    tile = Color.White.copy(alpha = 0.08f), tileBorder = Color.White.copy(alpha = 0.11f),   // #141414 / #1C1C1C over black
    line = c(0x1E1E1E), divider = c(0x2A2A2A), border = c(0x2A2A2A), borderWidth = 1.dp,
    fg = c(0xFFFFFF), sub = c(0xAAAAAA), muted = c(0x888888), icon = c(0x666666), ctl = c(0x444444),
    accent = c(0xFFFFFF), onAccent = c(0x000000), sel = c(0xFFFFFF), selFg = c(0x111111),
    railSel = Color.White.copy(alpha = 0.06f), railSelFg = c(0xFFFFFF),
    red = c(0xFF5A52), redDim = c(0x3A1414), green = c(0x44AA44), amber = c(0xE6A23C),
    low = c(0x2A2A2A), mid = c(0x888888), gauge = c(0xFFFFFF),
)

/** Black style by day. */
val BASE_DAY = LexColors(
    day = true,
    bg = c(0xEEEEEE), bgEnd = c(0xEEEEEE), radial = false,
    surface = c(0xFFFFFF), surfaceDim = c(0xF0F0F0), btn = c(0xE6E6E6),
    tile = c(0xFFFFFF), tileBorder = c(0xCCCCCC),
    line = c(0xDDDDDD), divider = c(0xCCCCCC), border = c(0xDDE1E5), borderWidth = 1.dp,
    fg = c(0x111111), sub = c(0x666666), muted = c(0x888888), icon = c(0x777777), ctl = c(0x888888),
    accent = c(0x111111), onAccent = c(0xFFFFFF), sel = c(0x111111), selFg = c(0xFFFFFF),
    railSel = Color.Black.copy(alpha = 0.08f), railSelFg = c(0x111111),
    red = c(0xD92D20), redDim = c(0xFBE3E1), green = c(0x2E7D32), amber = c(0xB26A00),
    low = c(0xCCCCCC), mid = c(0x666666), gauge = c(0x111111),
)

/** The full row for one style, day or night. */
fun colorsFor(preset: StylePreset, day: Boolean): LexColors {
    val b = if (day) BASE_DAY else BASE_NIGHT
    val t = tokensFor(preset, day)
    val accent = t.accent or b.accent
    val bg = t.bg or b.bg
    return b.copy(
        bg = bg, bgEnd = t.bgEnd or bg, radial = t.radial,
        // presets' btn is their darkest panel tone, so insets take it too (Nav 2026-12-10: Factory blue insets stayed #0C0C0C)
        tile = t.tile or b.tile, tileBorder = t.border or b.tileBorder,
        surface = t.tile or b.surface, surfaceDim = t.btn or b.surfaceDim, btn = t.btn or b.btn,
        line = t.line or b.line, divider = t.divider or b.divider,
        border = t.border or b.border, borderWidth = if (t.border != Color.Unspecified) t.borderWidth else b.borderWidth,
        fg = t.fg or b.fg, sub = t.sub or b.sub, icon = t.icon or b.icon, ctl = t.ctl or b.ctl,
        accent = accent, onAccent = if (accent.luminance() > 0.179f) Color.Black else Color.White,
        sel = t.sel or b.sel, selFg = t.selFg or b.selFg,
        // sidebar open page: a faint wash of the style's accent, icon in the accent (owner 2026-12-10: "faint, tinted");
        // Black has no accent of its own, so it keeps the plain faint white/black
        railSel = if (t.accent != Color.Unspecified) accent.copy(alpha = if (day) 0.12f else 0.16f) else b.railSel,
        railSelFg = if (t.accent != Color.Unspecified) accent else b.railSelFg,
        // gauge follows the accent unless a style sets one (presets set no day gauge; Black: accent == gauge)
        low = t.low or b.low, mid = t.mid or b.mid, gauge = t.gauge or accent,
    )
}

val LocalColors = staticCompositionLocalOf { BASE_NIGHT }

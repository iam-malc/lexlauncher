package com.openlauncher.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One Style row in Settings (owner 2026-12-10). Colours: ~/headunit/mockups/gen_style.py, canvas board "Style". */
enum class StylePreset(val label: String) {
    BLACK("Black"), GRAPHITE("Graphite"), FACTORY_BLUE("Factory blue"), MIDNIGHT("Midnight"), WARM("Warm")
}

/**
 * Colour.Unspecified = keep today's colour at that spot (`token or today`). BLACK is all Unspecified except its
 * night background (the owner's old #262626 → black radial glow), so it stays today's look; by day only accent,
 * border, borderWidth, sel and selFg change.
 * ponytail: Unspecified-as-default keeps every call site's existing literal as the BLACK value.
 */
data class StyleTokens(
    val bg: Color = Color.Unspecified,
    val bgEnd: Color = Color.Unspecified,       // set = gradient bg → bgEnd (vertical, or radial if `radial`)
    val radial: Boolean = false,
    val tile: Color = Color.Unspecified,
    val border: Color = Color.Unspecified,
    val borderWidth: Dp = 1.dp,
    val fg: Color = Color.Unspecified,
    val sub: Color = Color.Unspecified,
    val icon: Color = Color.Unspecified,
    val ctl: Color = Color.Unspecified,
    val line: Color = Color.Unspecified,
    val divider: Color = Color.Unspecified,
    val accent: Color = Color.Unspecified,
    val sel: Color = Color.Unspecified,         // pale fill behind the open page's bar icon / lit pill
    val selFg: Color = Color.Unspecified,
    val btn: Color = Color.Unspecified,
    val low: Color = Color.Unspecified,
    val mid: Color = Color.Unspecified,
    val gauge: Color = Color.Unspecified,
)

infix fun Color.or(today: Color): Color = if (this != Color.Unspecified) this else today

/** Pure, so windows outside MainActivity's composition (CornerOverlay) can call it too. */
fun tokensFor(preset: StylePreset, day: Boolean): StyleTokens = if (day) DAY_TOKENS.getValue(preset) else NIGHT_TOKENS.getValue(preset)

private fun c(hex: Long) = Color(0xFF000000 or hex)
private val W15 = 1.5.dp

private val NIGHT_TOKENS = mapOf(
    // Owner 2026-12-10: keep their old night background (bg_color 0xff262626 → gradient_end black, RADIAL)
    StylePreset.BLACK to StyleTokens(bg = c(0x262626), bgEnd = Color.Black, radial = true),
    StylePreset.GRAPHITE to StyleTokens(
        bg = c(0x181B1F), bgEnd = c(0x23282E), tile = c(0x1F2429), border = c(0x6F8AA3), borderWidth = W15,
        fg = c(0xF0F2F4), sub = c(0xAEBBC8), icon = c(0x8FA3B6), ctl = c(0x7F93A6), line = c(0x2E353D),
        divider = c(0x46525E), accent = c(0x9FB4C7), sel = c(0xD3DCE4), selFg = c(0x181B1F), btn = c(0x191D22),
        low = c(0x3A434C), mid = c(0xAEBBC8), gauge = c(0x9FB4C7)),
    StylePreset.FACTORY_BLUE to StyleTokens(
        bg = c(0x0A1A3A), bgEnd = c(0x0E2A5C), tile = c(0x0D2350), border = c(0x4A8FE0), borderWidth = W15,
        fg = c(0xFFFFFF), sub = c(0xA9BEDF), icon = c(0x7FA6DA), ctl = c(0x6E95CC), line = c(0x1E3F7A),
        divider = c(0x2F5A9E), accent = c(0x5AA8FF), sel = c(0xC8D3E0), selFg = c(0x10203F), btn = c(0x0A1C42),
        low = c(0x24467F), mid = c(0xA9BEDF), gauge = c(0x5AA8FF)),
    StylePreset.MIDNIGHT to StyleTokens(
        bg = c(0x04070D), bgEnd = c(0x09111F), tile = c(0x0A1220), border = c(0x3567BF), borderWidth = W15,
        fg = c(0xE8EEF7), sub = c(0x93A8C9), icon = c(0x7591C0), ctl = c(0x6582B2), line = c(0x132139),
        divider = c(0x213A66), accent = c(0x4C8DFF), sel = c(0xBFD3F2), selFg = c(0x0A1220), btn = c(0x070D18),
        low = c(0x1E2B44), mid = c(0x93A8C9), gauge = c(0x4C8DFF)),
    StylePreset.WARM to StyleTokens(
        bg = c(0x0D0A08), bgEnd = c(0x19130E), tile = c(0x1A1410), border = c(0xA2703D), borderWidth = W15,
        fg = c(0xF4EBE2), sub = c(0xC9AE93), icon = c(0xAC8E70), ctl = c(0x987C61), line = c(0x2A2018),
        divider = c(0x4A3826), accent = c(0xE39B4B), sel = c(0xEBD5BC), selFg = c(0x1A1410), btn = c(0x130F0B),
        low = c(0x3A2F26), mid = c(0xC9AE93), gauge = c(0xE39B4B)),
)

private val DAY_TOKENS = mapOf(
    StylePreset.BLACK to StyleTokens(),
    StylePreset.GRAPHITE to StyleTokens(accent = c(0x46627C), border = c(0xB3C2D0), borderWidth = W15, sel = c(0xE1E7ED), selFg = c(0x181B1F)),
    // owner 2026-12-10: by day Factory blue and Midnight looked the same. Factory keeps its blue on a pale blue page
    // (echoes its blue night background); Midnight goes deep navy on the grey page.
    StylePreset.FACTORY_BLUE to StyleTokens(bg = c(0xE7EEF8), accent = c(0x1F5FBF), border = c(0x9DBDE6), borderWidth = W15, sel = c(0xDCE5F0), selFg = c(0x10203F)),
    StylePreset.MIDNIGHT to StyleTokens(accent = c(0x1C3F86), border = c(0xA3B4D6), borderWidth = W15, sel = c(0xDDE3EF), selFg = c(0x10203F)),
    StylePreset.WARM to StyleTokens(accent = c(0x9A5210), border = c(0xDCC0A0), borderWidth = W15, sel = c(0xF1E4D4), selFg = c(0x1A1410)),
)


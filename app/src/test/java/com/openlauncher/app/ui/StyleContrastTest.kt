package com.openlauncher.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.openlauncher.app.ui.theme.StylePreset
import com.openlauncher.app.ui.theme.tokensFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Same rules as ~/headunit/mockups/gen_style.py. BLACK is today's look (only its night glow is set), so it's skipped. */
class StyleContrastTest {
    private fun lum(c: Color) = listOf(c.red, c.green, c.blue)
        .map { if (it <= 0.03928f) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        .let { (r, g, b) -> 0.2126 * r + 0.7152 * g + 0.0722 * b }
    private fun cr(a: Color, b: Color) = lum(a).let { la -> lum(b).let { lb -> (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05) } }
    private fun check(name: String, a: Color, b: Color, min: Double) =
        assertTrue("$name ${"%.2f".format(cr(a, b))} < $min", cr(a, b) >= min)

    @Test fun blackKeepsTodaysLook() {
        assertEquals(tokensFor(StylePreset.BLACK, false),
            com.openlauncher.app.ui.theme.StyleTokens(bg = Color(0xFF262626), bgEnd = Color.Black, radial = true))
        assertEquals(tokensFor(StylePreset.BLACK, true), com.openlauncher.app.ui.theme.StyleTokens())
    }

    @Test fun everyPresetIsReadable() {
        StylePreset.entries.filter { it != StylePreset.BLACK }.forEach { p ->
            val n = tokensFor(p, day = false); val d = tokensFor(p, day = true)
            check("$p fg", n.fg, n.tile, 4.5)
            check("$p sub", n.sub, n.tile, 4.5)
            check("$p accent on bg", n.accent, n.bg, 4.5)
            check("$p accent on bg end", n.accent, n.bgEnd, 4.5)
            check("$p sel", n.selFg, n.sel, 4.5)
            if (n.borderWidth > 1.dp) check("$p outline", n.border, n.tile, 3.0)
            check("$p day accent on white", d.accent, Color.White, 4.5)
            check("$p day accent on #EEEEEE", d.accent, Color(0xFFEEEEEE), 4.5)
            check("$p day sel", d.selFg, d.sel, 4.5)
        }
    }
}

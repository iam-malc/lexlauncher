package com.openlauncher.app.nav

import androidx.compose.ui.graphics.Color
import com.openlauncher.app.ui.theme.StylePreset
import com.openlauncher.app.ui.theme.colorsFor
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Board L's pairs on the real corner colours, and the Nav tiles' role pairs, for every style day and night. */
class NavStyleContrastTest {
    private fun lum(c: Color) = listOf(c.red, c.green, c.blue)
        .map { if (it <= 0.03928f) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        .let { (r, g, b) -> 0.2126 * r + 0.7152 * g + 0.0722 * b }
    private fun cr(a: Color, b: Color) = lum(a).let { la -> lum(b).let { lb -> (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05) } }
    private fun check(name: String, a: Color, b: Color, min: Double) =
        assertTrue("$name ${"%.2f".format(cr(a, b))} < $min", cr(a, b) >= min)
    private val solid = { c: Color -> c.copy(alpha = 1f) }
    private val worstCover = (1 - ART_DIM).let { Color(it, it, it) }   // a pure-white cover after dimming
    private val looks = StylePreset.entries.flatMap { p -> listOf(p to false, p to true) }

    @Test fun cornerSquareInEveryStyle() = looks.forEach { (p, day) ->
        val n = "$p ${if (day) "day" else "night"}"
        val t = cornerTokens(p, day, art = false)
        check("$n song", t.fg, solid(t.col), 4.5)
        check("$n labels", t.lab, solid(t.col), 4.5)
        check("$n lit half", t.selFg, t.sel, 4.5)
        check("$n play icon", t.icon, t.btn, 3.0)
        check("$n mute icon", t.icon, solid(t.col), 3.0)
        check("$n pill outline", t.pill, solid(t.col), 3.0)
        check("$n mute fill", Color.White, t.red, 3.0)
        val a = cornerTokens(p, day, art = true)
        check("$n A text", a.fg, worstCover, 4.5)
        check("$n A lit half", a.selFg, a.sel, 4.5)
        check("$n A pill outline", a.pill, worstCover, 3.0)
    }

    @Test fun navTilesInEveryStyle() = looks.forEach { (p, day) ->
        val n = "$p ${if (day) "day" else "night"}"
        val c = colorsFor(p, day)
        check("$n text on a button", c.fg, c.btn, 4.5)
        check("$n Search/Map icon", c.accent, c.btn, 3.0)
        check("$n route box label", c.sub, c.btn, 4.5)
        check("$n + Add", c.sub, c.surface, 4.5)
        check("$n red arrow box on tile", c.red, c.surface, 3.0)
    }
}

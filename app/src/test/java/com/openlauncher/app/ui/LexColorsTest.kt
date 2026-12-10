package com.openlauncher.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.openlauncher.app.ui.theme.StylePreset
import com.openlauncher.app.ui.theme.colorsFor
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Every role pair that carries text or a control stays readable in every style, day and night, Black included. */
class LexColorsTest {
    private fun lum(c: Color) = listOf(c.red, c.green, c.blue)
        .map { if (it <= 0.03928f) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
        .let { (r, g, b) -> 0.2126 * r + 0.7152 * g + 0.0722 * b }
    private fun cr(a: Color, b: Color) = lum(a).let { la -> lum(b).let { lb -> (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05) } }

    @Test fun everyStyleIsReadable() {
        val bad = mutableListOf<String>()
        fun check(name: String, a: Color, b: Color, min: Double) { if (cr(a, b) < min) bad += "$name ${"%.2f".format(cr(a, b))} < $min" }
        for (p in StylePreset.entries) for (day in listOf(false, true)) {
            val c = colorsFor(p, day); val n = "$p ${if (day) "day" else "night"}"
            for ((sn, s) in listOf("surface" to c.surface, "bg" to c.bg, "surfaceDim" to c.surfaceDim,
                    "tile over bg" to c.tile.compositeOver(c.bg), "tile over bgEnd" to c.tile.compositeOver(c.bgEnd))) {
                check("$n fg on $sn", c.fg, s, 4.5)
                check("$n sub on $sn", c.sub, s, 4.5)
                check("$n muted on $sn", c.muted, s, 3.0)
            }
            check("$n accent on surface", c.accent, c.surface, 3.0)
            check("$n onAccent on accent", c.onAccent, c.accent, 4.5)
            check("$n selFg on sel", c.selFg, c.sel, 4.5)
            check("$n red on surface", c.red, c.surface, 3.0)
            check("$n icon on surface", c.icon, c.surface, 3.0)
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }
}

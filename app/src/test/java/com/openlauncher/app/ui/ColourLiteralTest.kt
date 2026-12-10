package com.openlauncher.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Owner 2026-12-10: every element draws from the one colour table (ui/theme/LexColors.kt). A colour
 * literal anywhere else fails the build. A colour that means the same in every style (album-art dimming,
 * cold-engine blue, redline) stays only with a `// fixed:` comment on its line saying why.
 */
class ColourLiteralTest {
    private val literal = Regex("""Color\(0x[0-9A-Fa-f]{6,8}\)|Color\((?:red|[0-9])|\bColor\.(White|Black|Red|Gray|Grey|Green|Blue|Yellow|Cyan|Magenta|DarkGray|LightGray)\b|android\.graphics\.Color\.(WHITE|BLACK|RED|GRAY|GREEN|BLUE|parseColor|rgb|argb)""")

    @Test fun noColourLiteralsOutsideTheTable() {
        val src = File("src/main/java").takeIf { it.isDirectory } ?: File("app/src/main/java")
        val hits = src.walk().filter { it.extension == "kt" && "/ui/theme/" !in it.path.replace('\\', '/') }
            .flatMap { f -> f.readLines().mapIndexedNotNull { i, line ->
                if (literal.containsMatchIn(line) && "// fixed:" !in line) "${f.relativeTo(src)}:${i + 1}: ${line.trim()}" else null
            } }.toList()
        assertTrue("${hits.size} colour literal(s) outside ui/theme; use LocalColors / colorsFor roles:\n" + hits.joinToString("\n"), hits.isEmpty())
    }
}

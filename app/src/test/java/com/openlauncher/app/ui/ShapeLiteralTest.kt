package com.openlauncher.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Owner 2026-12-10: one corner table (ui/theme/Shapes.kt LexShape) and one outline width (LexColors.borderWidth).
 * A corner size or outline width written anywhere else fails the build, unless its line says `// fixed: <reason>`.
 */
class ShapeLiteralTest {
    private val literal = Regex("""RoundedCornerShape\(|\.border\(\s*[0-9]|BorderStroke\(\s*[0-9]|\bborder\s*=\s*BorderStroke\(\s*[0-9]""")

    @Test fun noCornerOrOutlineLiteralsOutsideTheTable() {
        val src = File("src/main/java").takeIf { it.isDirectory } ?: File("app/src/main/java")
        val hits = src.walk().filter { it.extension == "kt" && "/ui/theme/" !in it.path.replace('\\', '/') }
            .flatMap { f -> f.readLines().mapIndexedNotNull { i, line ->
                if (literal.containsMatchIn(line) && "// fixed:" !in line && !line.trimStart().startsWith("import ")) "${f.relativeTo(src)}:${i + 1}: ${line.trim()}" else null
            } }.toList()
        assertTrue("${hits.size} corner/outline literal(s) outside ui/theme; use LexShape / LexColors.borderWidth:\n" + hits.joinToString("\n"), hits.isEmpty())
    }
}

package com.openlauncher.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Owner 2026-12-10: one text-size table (ui/theme/Type.kt LexText). A literal text size anywhere else fails the
 * build, unless its line says `// fixed: <reason>`. Letter spacing and line height may stay literal.
 */
class TextSizeLiteralTest {
    private val literal = Regex("""(fontSize|\bsize)\s*[:=]\s*[0-9.]+\.sp|TextUnit\s*=\s*[0-9.]+\.sp|fontSize\s*=\s*[^,)\n]*\b[0-9.]+\.sp""")

    @Test fun noTextSizeLiteralsOutsideTheTable() {
        val src = File("src/main/java").takeIf { it.isDirectory } ?: File("app/src/main/java")
        val hits = src.walk().filter { it.extension == "kt" && "/ui/theme/" !in it.path.replace('\\', '/') }
            .flatMap { f -> f.readLines().mapIndexedNotNull { i, line ->
                if (literal.containsMatchIn(line) && "// fixed:" !in line) "${f.relativeTo(src)}:${i + 1}: ${line.trim()}" else null
            } }.toList()
        assertTrue("${hits.size} text-size literal(s) outside ui/theme; use LexText:\n" + hits.joinToString("\n"), hits.isEmpty())
    }
}

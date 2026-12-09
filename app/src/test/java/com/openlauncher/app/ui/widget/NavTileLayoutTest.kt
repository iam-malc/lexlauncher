package com.openlauncher.app.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Test

class NavTileLayoutTest {
    // every size places all its buttons and fills its grid with no overlap (board F-TileIdle)
    @Test fun everySizeFillsItsGrid() {
        for (w in 1..3) for (h in 1..3) {
            val l = navTileLayout(w, h)
            val cells = l.cells.flatMap { c -> (0 until c.w).flatMap { dx -> (0 until c.h).map { dy -> c.x + dx to c.y + dy } } }
            assertEquals("$w×$h", l.cols * l.rows, cells.toSet().size)
            assertEquals("$w×$h", cells.size, cells.toSet().size)
            assertEquals("$w×$h", "SM", l.cells.take(2).joinToString("") { it.kind.toString() })
        }
        // favourite slots per size, rows 1..3 of widths 1..3: none at 1×1, from 2×1 up
        assertEquals(listOf(0, 2, 3, 1, 2, 4, 2, 2, 3), (1..3).flatMap { h -> (1..3).map { w -> navTileLayout(w, h).cells.count { it.kind == 'A' } } })
        // 3×3: Search and Map side by side, 3 wide and 2 tall; three favourites below
        assertEquals(NavButtonCell('M', 3, 0, 3, 2), navTileLayout(3, 3).cells[1])
        assertEquals(NavButtonCell('A', 4, 2, 2, 1), navTileLayout(3, 3).cells[4])
    }
}

package com.openlauncher.app.ui

import com.openlauncher.app.data.SoundPadConfig
import com.openlauncher.app.ui.widget.SoundPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Owner 2026-12-11: soundboard pages, bigger tiles = more pads, move to page, remove. */
class SoundPagesTest {
    private fun s(n: String) = SoundPadConfig(n, synthType = n)
    private val e = SoundPages.EMPTY
    private val labels = { l: List<SoundPadConfig> -> l.map { if (SoundPages.isEmpty(it)) "+" else it.label } }

    @Test fun perPageGrowsWithTile() {
        assertEquals(6, SoundPages.perPage(1, 1)); assertEquals(24, SoundPages.perPage(2, 2)); assertEquals(54, SoundPages.perPage(3, 3))
    }

    @Test fun alwaysOneEmptyPageUpToFive() {
        assertEquals(1, SoundPages.pageCount(emptyList(), 6))
        assertEquals(2, SoundPages.pageCount(List(6) { s("a$it") }, 6))       // full page 1 + empty page 2
        assertEquals(4, SoundPages.pageCount(List(13) { s("a$it") }, 6))      // 3 used + 1 empty
        assertEquals(2, SoundPages.pageCount(List(13) { s("a$it") }, 54))     // 3×3: room on page 1, still an empty page to move to
        assertEquals(5, SoundPages.pageCount(List(30) { s("a$it") }, 6))      // capped
        assertEquals(6, SoundPages.pageCount(List(31) { s("a$it") }, 6))      // shrunk tile: never hides a sound
        assertEquals(1, SoundPages.pageCount(listOf(e, e, e), 6))             // old default "+" pads count as empty
    }

    @Test fun setPadsOutAndTrims() {
        assertEquals(listOf("+", "+", "x"), labels(SoundPages.set(emptyList(), 2, s("x"))))
        assertEquals(listOf("a"), labels(SoundPages.set(listOf(s("a"), s("b")), 1, e)))   // remove the last: trimmed
        assertEquals(listOf("+", "b"), labels(SoundPages.set(listOf(s("a"), s("b")), 0, e)))  // remove first: no shift
    }

    @Test fun moveToFirstFreePadOnPage() {
        val pads = List(6) { s("p$it") } + listOf(s("q0"))                    // page 1 full, page 2 has q0
        val moved = SoundPages.move(pads, 2, page = 1, per = 6)!!
        assertEquals(listOf("p0", "p1", "+", "p3", "p4", "p5", "q0", "p2"), labels(moved))
        assertNull(SoundPages.move(moved + List(4) { s("r$it") }, 0, page = 1, per = 6))  // page 2 full
        assertEquals(listOf("+", "+", "+", "+", "+", "+", "a"), labels(SoundPages.move(listOf(s("a")), 0, page = 1, per = 6)!!))
    }
}

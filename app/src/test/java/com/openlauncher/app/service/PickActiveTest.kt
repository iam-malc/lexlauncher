package com.openlauncher.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PickActiveTest {
    private val now = 10_000_000L

    // 2026-12-04 16:27-17:21 and 2026-12-10 11:25:07: Music paused at the front, a com.tw.bt session
    // stuck at PLAYING (position ticking) behind it: the tile stays on Music
    @Test fun pausedFrontAppStays() = assertEquals(0, pickActive(listOf(true, true)))

    // vendor sessions with no title are skipped
    @Test fun untitledSkipped() {
        assertEquals(1, pickActive(listOf(false, true)))
        assertNull(pickActive(listOf(false)))
    }

    // 2026-12-06 17:12:11: leaked bt session (never moved) jumps to the front over the
    // real one, which moved and is now paused; music behind
    @Test fun perAppPrefersTheSessionThatMoved() {
        val pkgs = listOf("bt", "bt", "music")
        assertEquals(listOf(1, 2), perApp(pkgs, listOf(0L, now - 15_000, 0L)))
        // nothing moved yet: first listed per app
        assertEquals(listOf(0, 2), perApp(pkgs, listOf(0L, 0L, 0L)))
    }

    @Test fun realPausedBtShownOverLeakedPlaying() {
        val live = perApp(listOf("bt", "bt", "music"), listOf(0L, now - 15_000, 0L))
        // live = [real bt (paused, titled, moved), music (paused, titled)]
        assertEquals(0, pickActive(listOf(true, true)))
        assertEquals(1, live[0])
    }
}


package com.openlauncher.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PickActiveTest {
    private val now = 10_000_000L

    // 2026-12-04 16:27-17:21: Music paused at the front, com.tw.bt stuck at PLAYING behind it
    @Test fun pausedFrontAppBeatsStuckBluetooth() =
        assertEquals(0, pickActive(listOf(Cand(false, true, now - 60_000), Cand(true, true, 0L)), now))

    @Test fun playingFrontWins() =
        assertEquals(0, pickActive(listOf(Cand(true, true, 0L), Cand(true, true, now - 1_000)), now))

    // Bluetooth really playing (position moving) while the front app is paused
    @Test fun movingPlayerBehindPausedFrontWins() =
        assertEquals(1, pickActive(listOf(Cand(false, true, 0L), Cand(true, true, now - 5_000)), now))

    @Test fun moveOlderThanWindowDoesNotCount() =
        assertEquals(0, pickActive(listOf(Cand(false, true, 0L), Cand(true, true, now - MOVING_MS - 1)), now))

    // vendor sessions with no title are skipped
    @Test fun untitledSkipped() {
        assertEquals(1, pickActive(listOf(Cand(true, false, now), Cand(false, true, 0L)), now))
        assertNull(pickActive(listOf(Cand(true, false, now)), now))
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
        assertEquals(0, pickActive(listOf(Cand(false, true, now - 15_000), Cand(false, true, 0L)), now))
        assertEquals(1, live[0])
    }
}


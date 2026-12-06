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
}

package com.openlauncher.app.nav

import org.junit.Assert.assertEquals
import org.junit.Test

class TwVolumeTest {
    @Test fun parsesLevelMuteAndMax() {
        assertEquals(TwVolume(7, 30, false, popup = true), parseTwVolume(7, 30))                          // captured 12-04 11:29
        assertEquals(TwVolume(3, 30, false), parseTwVolume(3, -2147483618))                 // captured: arg2 bit 31 = no popup
        assertEquals(TwVolume(7, 30, true, popup = true), parseTwVolume(7 or Int.MIN_VALUE, 30))          // muted keeps the level
        assertEquals(TwVolume(0, 30, true, popup = true), parseTwVolume(Int.MIN_VALUE, 30))
    }
}

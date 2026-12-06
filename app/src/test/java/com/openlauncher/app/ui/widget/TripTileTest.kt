package com.openlauncher.app.ui.widget

import com.openlauncher.app.ui.components.fitScale
import org.junit.Assert.assertEquals
import org.junit.Test

class TripTileTest {
    @Test fun shortDurations() {
        assertEquals("40 S", dur(40.9))
        assertEquals("38 MIN", dur(38 * 60 + 12.0))
        assertEquals("1 H 05", dur(3600 + 5 * 60 + 59.0))
        assertEquals("123 H 00", dur(123 * 3600.0))
    }

    @Test fun fitNeverGrowsAndShrinksToTheTighterSide() {
        assertEquals(1f, fitScale(400f, 200f, 100f, 50f, 1f), 1e-6f)          // room to spare
        assertEquals(0.8f, fitScale(96f, 200f, 100f, 50f, 1.2f), 1e-6f)       // width: 96 / 120
        assertEquals(0.5f, fitScale(400f, 30f, 100f, 50f, 1.2f), 1e-6f)       // height: 30 / 60
    }
}

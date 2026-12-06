package com.openlauncher.app.ui.widget

import com.openlauncher.app.ui.components.fitScale
import org.junit.Assert.assertEquals
import org.junit.Test

class TripTileTest {
    @Test fun durations() {
        assertEquals("00:40", dur(40.9))
        assertEquals("09:03", dur(9 * 60 + 3.0))
        assertEquals("59:59", dur(3599.0))
        assertEquals("1:05:59", dur(3600 + 5 * 60 + 59.0))
        assertEquals("123:00:00", dur(123 * 3600.0))
    }

    @Test fun distanceHasNoLeadingZeros() {
        assertEquals("5.2", distText(5.24))
        assertEquals("23.4", distText(23.4))
        assertEquals("123.4", distText(123.4))
        assertEquals("1234", distText(1234.4))
    }

    @Test fun fitNeverGrowsAndShrinksToTheTighterSide() {
        assertEquals(1f, fitScale(400f, 200f, 100f, 50f, 1f), 1e-6f)          // room to spare
        assertEquals(0.8f, fitScale(96f, 200f, 100f, 50f, 1.2f), 1e-6f)       // width: 96 / 120
        assertEquals(0.5f, fitScale(400f, 30f, 100f, 50f, 1.2f), 1e-6f)       // height: 30 / 60
    }
}

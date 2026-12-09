package com.openlauncher.app.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class NavTextTest {
    // hemisphere letters, not signs; a dot whatever the locale (board J)
    @Test fun latLon() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("26.1076° S, 28.0567° E", latLonText(-26.10757, 28.05670))
            assertEquals("51.5000° N, 0.1275° W", latLonText(51.5, -0.1275))
        } finally { Locale.setDefault(saved) }
    }
}

class NavDistanceTest {
    // metres under 1 km (10 m steps from 100), "1.2 km" under 10 km, whole km above (board G)
    @Test fun distances() {
        assertEquals("45" to "m", distanceText(45))
        assertEquals("450" to "m", distanceText(447))
        assertEquals("1.0" to "km", distanceText(996))
        assertEquals("1.2" to "km", distanceText(1234))
        assertEquals("10" to "km", distanceText(9960))
        assertEquals("12" to "km", distanceText(12400))
        assertEquals("18 min", minutesText(1080))
        assertEquals("1 h 5 min", minutesText(3900))
        assertEquals("· 18 min", timeLeftText(1080))
    }
}

class NavRouteFitTest {
    // board G v2 ("450 m") fits each tile (minus padding, header and gap), so ShrinkToFit leaves it at
    // board size at Text Scale 120%; side by side only at 2×1, 3×1, 3×2. "12.4 km" overflows 1×3 only.
    @Test fun boardFits() {
        for ((wh, _) in NAV) {
            val (w, h) = wh
            val (needW, needH) = navRouteNeed(w, h, "450" to "m")
            assertTrue("$w×$h width $needW", needW <= BOARD_W.getValue(w) - 28)
            assertTrue("$w×$h height $needH", needH <= BOARD_H.getValue(h) - 54)
        }
        assertEquals(listOf(1 to 3), NAV.keys.filter { (w, h) -> navRouteNeed(w, h, "12.4" to "km").first > BOARD_W.getValue(w) - 28 })
        assertEquals(setOf(2 to 1, 3 to 1, 3 to 2), NAV.keys.filter { (w, h) -> sideBySide(w, h) }.toSet())
    }
}

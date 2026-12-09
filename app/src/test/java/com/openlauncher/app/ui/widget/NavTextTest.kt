package com.openlauncher.app.ui.widget

import org.junit.Assert.assertEquals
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
    }
}

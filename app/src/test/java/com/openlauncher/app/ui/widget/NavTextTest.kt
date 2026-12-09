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

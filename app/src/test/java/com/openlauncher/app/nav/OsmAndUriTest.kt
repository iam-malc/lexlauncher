package com.openlauncher.app.nav

import com.openlauncher.app.data.NavFavourite
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class OsmAndUriTest {
    @Test fun navigateUri() {
        val home = NavFavourite("Mom & Dad's place", -26.1075671, 28.0567)
        assertEquals(
            "osmand.api://navigate?dest_lat=-26.107567&dest_lon=28.056700&dest_name=Mom%20%26%20Dad%27s%20place&profile=car",
            navigateUri(home)
        )
        assertEquals("google.navigation:q=-26.107567,28.056700", googleNavigationUri(home))
    }

    // a comma-decimal locale, or a tiny value Kotlin would print as 1.0E-5, would break OsmAnd's parsing
    @Test fun dotDecimalsWhateverTheLocale() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("google.navigation:q=0.000010,-0.000010", googleNavigationUri(NavFavourite("x", 0.00001, -0.00001)))
        } finally { Locale.setDefault(saved) }
    }
}

package com.openlauncher.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class NavFavouritesTest {
    @Test fun roundTrip() {
        val list = listOf(NavFavourite("Home", -26.107567, 28.056702), NavFavourite("Café \"Ü\" & Co", 51.5, -0.1275))
        assertEquals(list, decodeNavFavourites(encodeNavFavourites(list)))
        assertEquals(emptyList<NavFavourite>(), decodeNavFavourites(encodeNavFavourites(emptyList())))
    }

    // a hand-edited backup must not put a null name or an impossible point on the tile
    @Test fun badEntriesAreDropped() {
        val json = """[{"name":"Home","lat":-26.1,"lon":28.0},{"lat":1,"lon":2},{"name":"Far","lat":95,"lon":0},"x",{"name":"Work","lat":"-26.2","lon":"28.1"}]"""
        assertEquals(listOf(NavFavourite("Home", -26.1, 28.0), NavFavourite("Work", -26.2, 28.1)), decodeNavFavourites(json))
        assertEquals(emptyList<NavFavourite>(), decodeNavFavourites("not json"))
        assertEquals(emptyList<NavFavourite>(), decodeNavFavourites("{}"))
    }
}

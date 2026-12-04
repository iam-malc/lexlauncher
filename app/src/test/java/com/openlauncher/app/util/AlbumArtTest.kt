package com.openlauncher.app.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Real titles from the 2026-12-04 drive (com.tw.bt) against iTunes-style results
class AlbumArtTest {
    @Test fun matchesSameSong() {
        assertTrue(AlbumArt.matches("J. Cole, Future & Tems", "Bunce Road Blues", "J. Cole, Future & Tems", "Bunce Road Blues"))
        assertTrue(AlbumArt.matches("J. Cole", "Drum n Bass", "J. Cole", "Drum n Bass"))
        assertTrue(AlbumArt.matches("MFR Souls", "Sthandwa Sami (feat. Bassie & Khobzn Kiavalla)", "MFR Souls", "Sthandwa Sami (feat. Bassie & Kiavalla)"))
        assertTrue(AlbumArt.matches("Aymos", "Lyf Styl (feat. Mas Musiq)", "Aymos & Mas Musiq", "Lyf Styl"))
        assertTrue(AlbumArt.matches("Sam Deep & Boohle", "Eh Joh", "Sam Deep", "Eh Joh - Radio Edit"))
    }

    @Test fun rejectsOtherSongsAndArtists() {
        assertFalse(AlbumArt.matches("J. Cole", "Drum n Bass", "Someone Else", "Drum n Bass"))
        assertFalse(AlbumArt.matches("J. Cole", "Drum n Bass", "J. Cole", "No Role Modelz"))
        assertFalse(AlbumArt.matches("", "Drum n Bass", "J. Cole", "Drum n Bass"))
        assertFalse(AlbumArt.matches("J. Cole", "(Intro)", "J. Cole", "(Outro)"))
    }

    @Test fun firstArtist() {
        assertTrue(AlbumArt.firstArtist("J. Cole, Future & Tems") == "J. Cole")
        assertTrue(AlbumArt.firstArtist("Aymos feat. Mas Musiq") == "Aymos")
    }
}

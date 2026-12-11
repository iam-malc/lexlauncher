package com.openlauncher.app.ui

import com.openlauncher.app.ui.components.AUDIO_EXTENSIONS
import com.openlauncher.app.ui.components.findFiles
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Owner 2026-12-11: the sound picker must find files in folders, not only at the top of the stick. */
class FindFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun touch(path: String) = File(tmp.root, path).apply { parentFile!!.mkdirs(); writeText("x") }

    @Test fun findsNestedSkipsHiddenAndAndroid() {
        touch("Top.mp3")
        touch("Soundboard/Laugh.mp3")
        touch("Soundboard/._Laugh.mp3")          // macOS metadata
        touch("Music/Artist/Album/Song.MP3")      // depth 3, upper-case extension
        touch("a/b/c/d/e/TooDeep.mp3")            // depth 5 > 4
        touch(".Trashes/501/Old.mp3")
        touch("Android/media/Ping.mp3")
        touch("Soundboard/notes.txt")
        val names = findFiles(listOf(tmp.root, File(tmp.root, "Soundboard")), AUDIO_EXTENSIONS).map { it.name }
        assertEquals(listOf("Laugh.mp3", "Song.MP3", "Top.mp3"), names)   // Soundboard root given twice: no duplicate
    }
}

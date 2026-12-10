package com.openlauncher.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// lexus.64, 12-10 09:26:35-45: four corner presses on 'Quik Stop'. com.tw.bt's titled session
// pushed state=3 (PLAYING) after every one; the music really paused and resumed.
class PlayHoldTest {
    private val bt = "com.tw.bt"
    private val titled = "tok-quik"        // the shown session
    private val leaked = "tok-new"         // an untitled one com.tw.bt made at a press
    private val track = "Quik Stop|J. Cole"
    private val hold = PlayHold()
    private var shownNow = true
    private fun push(state: Int?, session: Any = titled, t: String? = track) = hold.shown(bt, session, t, state).also { shownNow = it }
    private fun press() = hold.press(bt, titled, track, 3, shownNow)

    @Test fun fourPressesFromTheLogFollowThePresses() {
        assertTrue(push(3))
        press(); assertFalse(push(3))      // 09:26:35.8 pause; titled re-pushes 3
        press(); assertTrue(push(3))       // 40.1 play
        press(); assertFalse(push(3))      // 43.4 pause
        press(); assertTrue(push(3))       // 45.5 play
    }

    @Test fun anotherSessionAlreadyPlayingDoesNotUndoAPause() {
        push(3); press()
        assertFalse(push(3, session = leaked))   // 09:26:35.89: a new untitled session, already state=3
        assertFalse(push(3))
    }

    @Test fun aRealPauseFromThePhoneEndsTheHold() {
        push(3); press(); push(3); press()       // held playing
        assertFalse(push(2))                     // 09:26:03-style: the titled session itself reports paused
        assertTrue(push(3))                      // released: the raw state again
    }

    @Test fun trackChangeEndsTheHold() {
        push(3); press(); assertFalse(push(3))
        assertTrue(push(3, t = "Next|J. Cole"))
    }

    @Test fun withoutAPressItIsTheRawState() {
        assertTrue(push(3)); assertFalse(push(2)); assertFalse(push(null))
    }
}

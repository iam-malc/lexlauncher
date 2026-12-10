package com.openlauncher.app.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeDuckTest {
    private var clock = 0L
    private val levels = mutableListOf<Int>()
    private val mutes = mutableListOf<Boolean>()
    private val logs = mutableListOf<String>()
    private val duck = VolumeDuck({ levels += it }, { mutes += it }, { clock }, { logs += it })

    private fun report(level: Int, muted: Boolean = false) = duck.onReport(TwVolume(level, 30, muted))
    private fun wheel(level: Int) = duck.onReport(parseTwVolume(level, 0x0000001e))      // raw2 as logged 10 Dec
    private fun echo(level: Int) = duck.onReport(parseTwVolume(level, 0x8000001e.toInt()))
    private val pill get() = duck.state.value.duck

    @Test fun nothingIsSentBeforeAFresh0x203() {
        assertFalse(duck.state.value.fresh)
        duck.tap(50); duck.tap(25); duck.toggleMute()
        assertEquals(emptyList<Int>(), levels)
        assertEquals(emptyList<Boolean>(), mutes)
        assertEquals(0, pill)
        assertTrue(logs.all { it.startsWith("ignored") })
    }

    @Test fun duckLevelRoundsUpAndNeverBelowOneOrAboveBase() {
        assertEquals(6, VolumeDuck.duckLevel(12, 50))
        assertEquals(3, VolumeDuck.duckLevel(12, 25))
        assertEquals(3, VolumeDuck.duckLevel(6, 50))
        assertEquals(2, VolumeDuck.duckLevel(6, 25))
        assertEquals(4, VolumeDuck.duckLevel(7, 50))
        assertEquals(1, VolumeDuck.duckLevel(3, 25))
        assertEquals(1, VolumeDuck.duckLevel(1, 50))
        for (b in 1..30) for (p in listOf(25, 50)) {
            val t = VolumeDuck.duckLevel(b, p)
            assertTrue("$b $p -> $t", t in 1..b && t >= b * p / 100.0)
        }
    }

    @Test fun tapLowersFromTheFreshLevelAndTapAgainRestores() {
        report(12)
        duck.tap(50)
        assertEquals(listOf(6), levels); assertEquals(50, pill)
        assertTrue("duck 50%: base=12 -> 6" in logs)
        clock += 300; report(6)                       // echo
        assertTrue(logs.any { it.startsWith("ignored echo 6") })
        assertEquals(listOf(6), levels)
        duck.tap(50)
        assertEquals(listOf(6, 12), levels); assertEquals(0, pill)
    }

    @Test fun otherSegmentSwitchesFromTheSameBase() {
        report(12)
        duck.tap(50); report(6)
        duck.tap(25); report(3)
        duck.tap(50); report(6)                       // back up to 6, still from base 12, never above it
        assertEquals(listOf(6, 3, 6), levels); assertEquals(50, pill)
        duck.tap(50)
        assertEquals(listOf(6, 3, 6, 12), levels); assertEquals(0, pill)
    }

    @Test fun ownerChangeWhileDuckedRestoresBase() {
        report(12)
        duck.tap(50); clock += 200; report(6)
        clock += 5_000; report(7)                     // steering wheel up
        assertEquals(listOf(6, 12), levels); assertEquals(0, pill)
        assertTrue("owner up 6->7 while ducked: restore 12" in logs)
        clock += 200; report(12)                      // echo of the restore: not ducked any more, nothing sent
        report(13)
        assertEquals(listOf(6, 12), levels)
    }

    @Test fun ownerDownWhileDuckedStaysLoweredAndUpThenRestores() {
        report(12)
        duck.tap(25); report(3)
        clock += 4_000; report(2)                     // steering wheel down: keep going down
        clock += 400; report(1)
        assertEquals(listOf(3), levels); assertEquals(25, pill)
        clock += 400; report(2)                       // steering wheel up: back to the original
        assertEquals(listOf(3, 12), levels); assertEquals(0, pill)
    }

    @Test fun reTapAfterOwnerDownStillRestoresTheOriginal() {
        report(12)
        duck.tap(50); report(6)
        clock += 4_000; report(5)
        duck.tap(50)
        assertEquals(listOf(6, 12), levels); assertEquals(0, pill)
    }

    @Test fun unchangedReSendAndLateEchoAreIgnored() {
        report(12)
        duck.tap(50)
        clock += 10_000; report(12)                   // e.g. com.tw.bt to the front before the set landed
        clock += 10_000; report(6)                    // late echo
        clock += 10_000; report(6)                    // re-send
        report(6, muted = true)                       // mute keeps the level: not a change
        assertEquals(listOf(6), levels); assertEquals(50, pill)
    }

    @Test fun neverAboveTheFreshLevelOutsideADuck() {
        report(12)
        duck.tap(50); report(6)
        clock += 5_000; report(5)                     // restore 12
        report(12); report(4)                         // owner turns it down to 4, not ducked
        duck.tap(50)
        assertEquals(listOf(6, 12, 2), levels)
        assertTrue(levels.last() <= 4)
    }

    @Test fun levelZeroCannotDuck() {
        report(0)
        duck.tap(50)
        assertEquals(emptyList<Int>(), levels); assertEquals(0, pill)
    }

    @Test fun muteFollowsTheReportedBit() {
        report(9)
        duck.toggleMute(); assertEquals(listOf(true), mutes)
        report(9, muted = true)
        duck.toggleMute(); assertEquals(listOf(true, false), mutes)
        assertEquals(emptyList<Int>(), levels)
    }

    @Test fun aFirmwareRampAfterOurSetIsNotAnOwnerChange() {
        report(12)
        duck.tap(50)                                   // asks for 6
        for (l in listOf(11, 10, 9, 8, 7, 6)) { clock += 40; report(l) }
        assertEquals(listOf(6), levels)                // no restore fired mid-ramp
        assertEquals(50, pill)
        clock += 5_000; report(7)                      // a real press later still restores
        assertEquals(listOf(6, 12), levels)
        assertEquals(0, pill)
    }

    // lexus.64, 10 Dec 09:27:31: 25% from 6 -> echo 2 (bit31 set), wheel UP to 3 after 1.1 s (bit31 clear)
    @Test fun wheelUpInsideTheEchoWindowStillRestores() {
        echo(6); duck.tap(25); echo(2)
        clock += 1_100; wheel(3)
        assertEquals(listOf(2, 6), levels); assertEquals(0, pill)
        assertTrue(logs.any { it.startsWith("owner up 2->3") })
    }

    @Test fun wheelDownInsideTheEchoWindowStaysLowered() {
        echo(6); duck.tap(50); echo(3)
        clock += 300; wheel(2)
        assertEquals(listOf(3), levels); assertEquals(50, pill)
        clock += 300; wheel(3)
        assertEquals(listOf(3, 6), levels); assertEquals(0, pill)
    }
}

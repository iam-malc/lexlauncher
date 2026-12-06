package com.openlauncher.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripMeterTest {
    @Test fun tripAddsDistanceAndTime() {
        val t = TripMeter.Trip().add(36.0, 10.0).add(0.0, 5.0).add(72.0, 10.0)
        assertEquals(300.0, t.meters, 1e-9)        // 10 m/s × 10 s + 20 m/s × 10 s
        assertEquals(20.0, t.movingS, 1e-9)
        assertEquals(5.0, t.idlingS, 1e-9)            // standing defaults to idling
        assertEquals(54.0, t.avgKmh, 1e-9)          // 300 m in 20 s moving
    }

    @Test fun parkedTimeCountsOnlyWhenStandingAndSameJourney() {
        val off = 1_000_000L
        assertEquals(420.0, parkedS(off, off + 420_000, 0.0), 1e-9)   // 7 min parked
        assertEquals(0.0, parkedS(off, off + 3_000, 0.0), 1e-9)       // normal tick
        assertEquals(0.0, parkedS(off, off + 420_000, 50.0), 1e-9)    // went quiet while moving
        assertEquals(0.0, parkedS(off, off + TripMeter.NEW_JOURNEY_AFTER_MS + 1, 0.0), 1e-9) // new journey
        assertEquals(0.0, parkedS(0L, off, 0.0), 1e-9)                // first ever data
        assertEquals(0.0, parkedS(off, off - 60_000, 0.0), 1e-9)      // clock went back
    }

    @Test fun sprintTimesZeroToHundred() {
        val s = TripMeter.Sprint()
        assertNull(s.onSpeed(0.0, 10_000))          // standing
        assertNull(s.onSpeed(10.0, 20_000))         // pulled away: start ≤ 1 s before → 19 000
        assertEquals(TripMeter.Sprint.State.RUNNING, s.state)
        assertNull(s.onSpeed(80.0, 25_000))
        val t = s.onSpeed(120.0, 26_000)!!          // crosses 100 halfway → 25 500
        assertEquals(6.5, t, 1e-9)
        assertEquals(TripMeter.Sprint.State.DONE, s.state)
    }

    @Test fun sprintGivesUpWhenTheCarStops() {
        val s = TripMeter.Sprint()
        s.onSpeed(0.0, 1_000); s.onSpeed(20.0, 2_000); s.onSpeed(0.0, 5_000)
        assertEquals(TripMeter.Sprint.State.READY, s.state)
        assertNull(s.onSpeed(30.0, 6_000))          // a new run starts from here
        assertEquals(TripMeter.Sprint.State.RUNNING, s.state)
    }

    // CAR-8: overnight warm-up not counted; lights = idling; door opened = parked;
    // restart after a short car-off = parked until moving
    @Test fun standingSplitsIdlingAndParked() {
        val st = Standing()
        var t = TripMeter.Trip()
        fun step(kmh: Double, dt: Double) {
            val m = if (kmh > 0) { st.moved(); Standing.Mode.IDLE } else st.stand(dt)
            t = t.add(kmh, dt, m)
        }
        st.newJourney()
        step(0.0, 120.0)                       // warm-up after the overnight break
        assertEquals(0.0, t.idlingS + t.parkedS, 1e-9)
        step(36.0, 60.0)
        step(0.0, 90.0)                        // traffic light
        assertEquals(90.0, t.idlingS, 1e-9)
        step(36.0, 60.0)
        step(0.0, 30.0)                        // pull over…
        val moved = st.doorOpened()            // …and someone gets out
        t = t.idleToParked(moved)
        step(0.0, 45.0)
        assertEquals(30.0, moved, 1e-9)
        assertEquals(90.0, t.idlingS, 1e-9)
        assertEquals(75.0, t.parkedS, 1e-9)
        assertEquals(-1.0, st.doorOpened(), 1e-9)   // already parked: nothing more to move
        step(36.0, 60.0)
        t = t.add(0.0, 600.0, Standing.Mode.PARKED); st.carWasOff()   // shops, car off 10 min
        step(0.0, 40.0)                        // restart, idle before pulling out
        assertEquals(715.0, t.parkedS, 1e-9)
        assertEquals(90.0, t.idlingS, 1e-9)
        assertEquals(180.0, t.movingS, 1e-9)
        assertEquals(-1.0, st.doorOpened(), 1e-9)
        step(36.0, 1.0)
        step(0.0, 10.0)
        assertEquals(100.0, t.idlingS, 1e-9)   // after moving, standing is idling again
    }
}

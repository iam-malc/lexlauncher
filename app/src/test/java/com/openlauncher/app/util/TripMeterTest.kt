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
        assertNull(s.onSpeed(60.0, 40_000))         // still under 100 after 30 s: not a run
        assertEquals(TripMeter.Sprint.State.READY, s.state)
        assertNull(s.onSpeed(110.0, 50_000))        // reaching 100 later doesn't count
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

    // lexus.51 trip tile stats: a stop runs from halting to moving again; warm-up isn't one
    @Test fun tripCountsStopsTopSpeedAndLongestStop() {
        var t = TripMeter.Trip().add(0.0, 300.0, Standing.Mode.WARMUP)   // overnight warm-up
        assertEquals(0, t.stops)
        t = t.add(40.0, 60.0).add(85.0, 30.0).add(0.0, 1.0).add(0.0, 89.0)   // light: 90 s
        t = t.add(30.0, 20.0).add(0.0, 30.0).add(0.0, 600.0, Standing.Mode.PARKED)  // shops: 630 s
        t = t.add(20.0, 15.0).add(0.0, 4.0).add(25.0, 10.0)              // 4-way stop: 4 s, not a stop
        assertEquals(2, t.stops)
        t = t.add(50.0, 10.0).add(0.0, 5.0)                               // last stop, 5 s so far
        assertEquals(2, t.stops)
        t = t.add(0.0, 5.0)                                               // reaches 10 s: now it counts
        assertEquals(3, t.stops)
        assertEquals(85.0, t.topKmh, 1e-9)
        assertEquals(630.0, t.longestStopS, 1e-9)
        assertEquals(10.0, t.stopS, 1e-9)
        assertEquals(4800, t.withRpm(4800).withRpm(900).peakRpm)
    }

    @Test fun gaugesTrustTheCarThenGps() {
        // moving, car reporting: the car, even with GPS saying otherwise
        assertEquals(Gauges(62.0, false, 1500), pickGauges(62.0, 800, 1500, 900, 64.0))
        // stopped: the car's 0 beats GPS drift, and it holds while the car stays quiet
        assertEquals(Gauges(0.0, false, 650), pickGauges(0.0, 400, 650, 400, 6.0))
        assertEquals(Gauges(0.0, false, null), pickGauges(0.0, 120_000, null, Long.MAX_VALUE, 3.0))
        // car feed died while moving: GPS, tagged; revs gone too
        assertEquals(Gauges(58.0, true, null), pickGauges(60.0, 5_000, 1400, 5_000, 58.0))
        // car last said 0 but GPS is clearly moving: its feed died while stopped
        assertEquals(Gauges(40.0, true, null), pickGauges(0.0, 60_000, null, 60_000, 40.0))
        // nothing fresh at all
        assertEquals(Gauges(null, false, null), pickGauges(null, Long.MAX_VALUE, null, Long.MAX_VALUE, null))
    }

    @Test fun speedCheckLearnsFromTheMeasuredStart() {
        var c = TripMeter.SpeedCheck()
        assertEquals(0.984, c.ratio, 1e-9)                  // no samples: the measured figure
        repeat(300) { c = c.add(0.970) }
        assertEquals(0.977, c.ratio, 1e-9)                  // halfway after 300 samples
        repeat(100_000) { c = c.add(0.970) }
        assertEquals(0.970, c.ratio, 0.001)                 // the samples take over
        repeat(15_000) { c = c.add(1.000) }
        assertEquals(1.000, c.ratio, 0.001)                 // and follow a change (new tyres)
        assertEquals(1.1, TripMeter.SpeedCheck(1000, 2000.0).ratio, 1e-9)   // nonsense is capped
    }

    // Warm-up from the idle, as on 2026-12-04 11:13 (cold) and 12:10 (warm restart)
    @Test fun warmUpFollowsTheIdleAndNeverGoesBack() {
        val w = WarmUp()
        var t = 0L
        fun idle(rpm: Int, secs: Int, kmh: Double = 0.0) = repeat(secs) { w.onRpm(rpm, kmh, t); t += 1_000 }
        idle(1020, 90)                              // cold start: ~1,000 for a minute and a half
        assertEquals(0.0, w.warmth, 1e-9)
        idle(820, 30)                               // coming down
        assertEquals(0.6, w.warmth, 0.01)
        idle(640, 30)                               // warm
        assertEquals(1.0, w.warmth, 1e-9)
        idle(840, 60)                               // aircon raises the idle: stays warm
        assertEquals(1.0, w.warmth, 1e-9)
        t += 30 * 60_000L; idle(1380, 3); idle(700, 20)   // back after 30 min: still warm
        assertEquals(1.0, w.warmth, 1e-9)
        t += 90 * 60_000L; idle(1380, 3)            // off 1½ h: starts cold, a flare doesn't count
        assertEquals(0.0, w.warmth, 0.01)
        idle(690, 10)                               // …but a warm idle says so within seconds
        assertEquals(1.0, w.warmth, 1e-9)
        t += 120 * 60_000L; idle(1020, 5)           // cold again, then drive off without idling
        idle(2200, 15 * 60, kmh = 60.0)             // 15 min on the road counts as warm
        assertEquals(1.0, w.warmth, 1e-9)
    }

    @Test fun warmUpCarriesOverALauncherRestart() {
        val start = 1_000_000L
        val w = WarmUp(); w.restore(0.8, start, start + 10 * 60_000L)   // saved 10 min into a run
        w.onRpm(900, 0.0, start + 10 * 60_000L + 30_000L)               // back 30 s later, idle still up
        assertEquals(0.8, w.warmth, 1e-9)                               // not cold again
        w.onRpm(900, 0.0, start + 15 * 60_000L)                         // the run's 15 min still count
        assertEquals(1.0, w.warmth, 1e-9)
    }
}

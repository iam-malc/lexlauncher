package com.openlauncher.app.util

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Seconds the car stood switched off between two samples, else 0. With ACC off the unit
 * sleeps and the car sends nothing (2026-12-04: the launcher kept its pid through ACC off and
 * the 13:56 ACC on), so a parked stop under [TripMeter.NEW_JOURNEY_AFTER_MS] is counted from the wall clock.
 * Only if the car was standing when it went quiet. ponytail: after a launcher restart the
 * last speed is unknown (0), so a mid-drive restart's gap also counts as stopped.
 */
internal fun parkedS(lastWall: Long, wall: Long, lastKmh: Double): Double {
    val gap = wall - lastWall
    return if (lastWall != 0L && lastKmh == 0.0 && gap > 5_000 && gap <= TripMeter.NEW_JOURNEY_AFTER_MS) gap / 1000.0 else 0.0
}

/**
 * Where standing-still time goes (CAR-8, agreed with the owner 2026-12-06): idling while the
 * car is on and stopped, however long; parked from a door opening during the stop, or from
 * restarting after a short car-off until the first move; nowhere for the warm-up after a new
 * journey (overnight) until the first move. No time cutoff: lights and police-controlled
 * crossings can run long, a roadside chat can be short.
 */
class Standing {
    enum class Mode { WARMUP, IDLE, PARKED }

    var mode = Mode.IDLE; private set
    private var stopIdleS = 0.0

    fun newJourney() { mode = Mode.WARMUP; stopIdleS = 0.0 }
    fun carWasOff() { mode = Mode.PARKED; stopIdleS = 0.0 }
    fun moved() { mode = Mode.IDLE; stopIdleS = 0.0 }

    /** [dt] seconds standing still: returns where they go. */
    fun stand(dt: Double): Mode { if (mode == Mode.IDLE) stopIdleS += dt; return mode }

    /** A door opened while standing: this stop is parked. Idling seconds to move, or -1 if none apply. */
    fun doorOpened(): Double {
        if (mode != Mode.IDLE) return -1.0
        mode = Mode.PARKED
        return stopIdleS.also { stopIdleS = 0.0 }
    }
}

/**
 * Read-only trip meter from the car's own speed, running whether or not the launcher is on
 * screen (the old tile counted GPS only while it was showing). Same subscription as TopWay's
 * car app: TWUtil(0) → open([0x501], 0) → start, then a Handler; only those calls and their
 * undo. Never write(). Channel 0 hands every listener a full copy (2026-12-04: the reader and
 * TopWay's apps got identical 0x501s), unlike the BT module's channel 8.
 *
 * 0x501 arg1=36: door bits in byte0 (see the handler).
 * 0x501 payload [lo hi …]: arg1=22 speed ×16 km/h (sent ~1/s while moving, only on change
 * when stopped); arg1=80 engine rpm (~1/s while running, used as the clock while stopped).
 *
 * Journey: starts again when no car data has arrived for [NEW_JOURNEY_AFTER_MS] (car off).
 * Total: adds up until reset. Both saved every 10 s, so TopWay's ignition-off kill and
 * launcher updates don't lose them.
 */
object TripMeter {
    private const val TAG = "LexTrip"

    // ponytail: fixed 2 h; make it a setting if journeys split or merge wrongly
    const val NEW_JOURNEY_AFTER_MS = 2 * 60 * 60 * 1000L

    // Calibration: car speed × this. ponytail: 1.0 until a drive is compared with the
    // dashboard trip meter; set it to dash km / tile km if they differ.
    private const val SPEED_FACTOR = 1.0

    data class Trip(
        val meters: Double = 0.0, val movingS: Double = 0.0, val idlingS: Double = 0.0,
        val parkedS: Double = 0.0, val since: Long = 0L
    ) {
        /** [kmh] held for [dt] seconds; standing time goes where [stand] says (warm-up: nowhere). */
        fun add(kmh: Double, dt: Double, stand: Standing.Mode = Standing.Mode.IDLE): Trip = when {
            kmh > 0 -> copy(meters = meters + kmh / 3.6 * dt, movingS = movingS + dt)
            stand == Standing.Mode.IDLE -> copy(idlingS = idlingS + dt)
            stand == Standing.Mode.PARKED -> copy(parkedS = parkedS + dt)
            else -> this
        }

        fun idleToParked(s: Double): Trip = copy(idlingS = (idlingS - s).coerceAtLeast(0.0), parkedS = parkedS + s)

        val avgKmh: Double get() = if (movingS > 0) meters / movingS * 3.6 else 0.0
    }

    /**
     * 0–100 km/h from the car's speed. Arms at a standstill, starts on the first moving
     * sample, finishes where the line between two samples crosses 100, and gives up if the
     * car stops first. ponytail: speed comes ~1/s and only on change while stopped, so the
     * start is placed at most 1 s before the first moving sample (error ≤ 1 s); fine for fun,
     * not a drag strip.
     */
    class Sprint {
        enum class State { READY, RUNNING, DONE }
        var state = State.READY; private set
        private var startMs = 0L
        private var lastKmh = 0.0
        private var lastMs = 0L

        /** Feeds one sample; returns the time in seconds when a run finishes, else null. */
        fun onSpeed(kmh: Double, ms: Long): Double? {
            var result: Double? = null
            when (state) {
                State.READY, State.DONE -> if (kmh > 0 && lastKmh == 0.0 && lastMs > 0) {
                    startMs = maxOf(lastMs, ms - 1000)
                    state = State.RUNNING
                }
                State.RUNNING -> when {
                    kmh == 0.0 -> state = State.READY
                    kmh >= 100 -> {
                        val cross = lastMs + (ms - lastMs) * ((100 - lastKmh) / (kmh - lastKmh)).coerceIn(0.0, 1.0)
                        result = (cross - startMs) / 1000.0
                        state = State.DONE
                    }
                }
            }
            lastKmh = kmh
            lastMs = ms
            return result
        }
    }

    /** Car vs GPS speed test (LauncherViewModel.runSpeedCheck), shown on the Compass tile. */
    data class SpeedCheck(val n: Int = 0, val ratioSum: Double = 0.0) {
        /** Car minus GPS, in % of GPS; null until a sample counts. */
        val diffPct: Double? get() = if (n > 0) (ratioSum / n - 1) * 100 else null
    }
    val speedCheck = MutableStateFlow(SpeedCheck())

    val journey = MutableStateFlow(Trip())
    val total = MutableStateFlow(Trip())
    /** Car speed in km/h; null until the first report. */
    val speedKmh = MutableStateFlow<Double?>(null)
    val sprintState = MutableStateFlow(Sprint.State.READY)
    val lastSprintS = MutableStateFlow<Double?>(null)
    val bestSprintS = MutableStateFlow<Double?>(null)

    private var tw: Any? = null
    private var prefs: android.content.SharedPreferences? = null
    private val sprint = Sprint()
    private var kmh = 0.0
    private var lastTickMs = 0L
    private var lastSaveMs = 0L
    private var lastDataWall = 0L
    private var tickKmh = 0.0
    private val standing = Standing()
    private var doorOpen = false

    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) {
            if (m.what != 0x501 || (m.arg1 != 22 && m.arg1 != 80 && m.arg1 != 36)) return
            val b = m.obj as? ByteArray ?: return
            if (b.isEmpty() || (m.arg1 != 36 && b.size < 2)) return
            val now = SystemClock.elapsedRealtime()
            if (m.arg1 == 36) {
                // byte0: 0x80 front passenger, 0x40 driver, 0x20/0x10 rear doors, 0x08 boot
                val open = (b[0].toInt() and 0xF8) != 0
                if (open && !doorOpen && kmh == 0.0) {
                    val s = standing.doorOpened()
                    if (s >= 0) {
                        journey.value = journey.value.idleToParked(s)
                        total.value = total.value.idleToParked(s)
                        Log.i(TAG, "door opened while standing: this stop is parked (%.0f s moved from idling)".format(s))
                    }
                }
                doorOpen = open
            }
            if (m.arg1 == 22) {
                kmh = ((b[0].toInt() and 0xff) or ((b[1].toInt() and 0xff) shl 8)) / 16.0 * SPEED_FACTOR
                speedKmh.value = kmh
                sprint.onSpeed(kmh, now)?.let { s ->
                    lastSprintS.value = s
                    if (bestSprintS.value.let { it == null || s < it }) bestSprintS.value = s
                    Log.i(TAG, "0-100 in %.2f s".format(s))
                }
                sprintState.value = sprint.state
            }
            tick(now, System.currentTimeMillis())
        }
    }

    private fun tick(now: Long, wall: Long) {
        val parked = parkedS(lastDataWall, wall, tickKmh)
        if (lastDataWall == 0L || wall - lastDataWall > NEW_JOURNEY_AFTER_MS) {
            Log.i(TAG, "new journey (last car data ${if (lastDataWall == 0L) "never" else "${(wall - lastDataWall) / 60_000} min ago"})")
            journey.value = Trip(since = wall)
            if (total.value.since == 0L) total.value = Trip(since = wall)
            standing.newJourney()
        }
        // a gap over 5 s while moving is the launcher not running: nothing is counted for it
        val dt = if (lastTickMs == 0L || parked > 0) 0.0 else ((now - lastTickMs) / 1000.0).coerceIn(0.0, 5.0)
        lastTickMs = now
        lastDataWall = wall
        tickKmh = kmh
        if (parked > 0) {
            Log.i(TAG, "parked %.0f s (car off)".format(parked))
            journey.value = journey.value.add(0.0, parked, Standing.Mode.PARKED)
            total.value = total.value.add(0.0, parked, Standing.Mode.PARKED)
            standing.carWasOff()
        }
        if (dt > 0) {
            val stand = if (kmh > 0) { standing.moved(); Standing.Mode.IDLE } else standing.stand(dt)
            journey.value = journey.value.add(kmh, dt, stand)
            total.value = total.value.add(kmh, dt, stand)
        }
        if (now - lastSaveMs > 10_000) save()
    }

    fun reset(journeyToo: Boolean, totalToo: Boolean) {
        val wall = System.currentTimeMillis()
        if (journeyToo) journey.value = Trip(since = wall)
        if (totalToo) total.value = Trip(since = wall)
        Log.i(TAG, "reset journey=$journeyToo total=$totalToo")
        save()
    }

    private fun save() {
        lastSaveMs = SystemClock.elapsedRealtime()
        val p = prefs ?: return
        fun put(e: android.content.SharedPreferences.Editor, k: String, t: Trip) = e
            .putString("${k}_m", t.meters.toString()).putString("${k}_mov", t.movingS.toString())
            .putString("${k}_idle", t.idlingS.toString()).putString("${k}_park", t.parkedS.toString())
            .putLong("${k}_since", t.since)
        val e = p.edit().putLong("last_data_wall", lastDataWall)
        put(e, "j", journey.value); put(e, "t", total.value)
        bestSprintS.value?.let { e.putString("best_sprint", it.toString()) }
        e.apply()
    }

    private fun load(p: android.content.SharedPreferences) {
        fun get(k: String) = Trip(
            p.getString("${k}_m", null)?.toDoubleOrNull() ?: 0.0,
            p.getString("${k}_mov", null)?.toDoubleOrNull() ?: 0.0,
            // before lexus.46 all standing time was one "stopped" figure: it becomes idling
            (p.getString("${k}_idle", null) ?: p.getString("${k}_stop", null))?.toDoubleOrNull() ?: 0.0,
            p.getString("${k}_park", null)?.toDoubleOrNull() ?: 0.0,
            p.getLong("${k}_since", 0L)
        )
        journey.value = get("j")
        total.value = get("t")
        lastDataWall = p.getLong("last_data_wall", 0L)
        bestSprintS.value = p.getString("best_sprint", null)?.toDoubleOrNull()
    }

    /** Loads the saved trips and subscribes; false if the firmware refused. Never throws. */
    fun open(context: Context): Boolean = try {
        prefs = context.getSharedPreferences("trip_meter", Context.MODE_PRIVATE).also { load(it) }
        val c = Class.forName("android.tw.john.TWUtil")
        val t = c.getConstructor(Int::class.javaPrimitiveType).newInstance(0)
        val rc = c.getMethod("open", ShortArray::class.java, Int::class.javaPrimitiveType)
            .invoke(t, shortArrayOf(0x501), 0) as Int
        Log.i(TAG, "open rc=$rc")
        if (rc == 0) {
            c.getMethod("addHandler", String::class.java, Handler::class.java).invoke(t, TAG, handler)
            c.getMethod("start").invoke(t)
            tw = t
        }
        rc == 0
    } catch (e: Throwable) {
        Log.w(TAG, "TWUtil unavailable", e)
        false
    }

    fun close() {
        handler.removeCallbacksAndMessages(null)
        save()
        lastTickMs = 0L
        val t = tw ?: return
        tw = null
        Log.i(TAG, "close")
        runCatching {
            t.javaClass.getMethod("removeHandler", String::class.java).invoke(t, TAG)
            t.javaClass.getMethod("stop").invoke(t)
            t.javaClass.getMethod("close").invoke(t)
        }.onFailure { Log.w(TAG, "close failed", it) }
    }
}

package com.openlauncher.app.util

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.util.Log
import kotlin.math.abs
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

/** What the speed tile shows (lexus.51): speed and where it came from, revs. */
/** [engineS]: seconds since the engine was last started, null while it's off. */
data class Gauges(val kmh: Double?, val fromGps: Boolean, val rpm: Int?, val engineS: Long? = null)

/**
 * The car's speed while it keeps reporting (~1/s while moving, so 3 s of silence means the
 * feed stopped, e.g. the launcher was paused). After it last said 0 it is still believed,
 * because it only reports changes while stopped (2026-12-04 logs), unless fresh GPS says
 * 15 km/h or more: a moving car would have reported, so its feed has died. Otherwise fresh
 * GPS ([gpsKmh] null when the fix is over 2 s old), tagged so the tile can say so; else
 * nothing. Revs only while they keep coming. Ages: ms since the last report, Long.MAX_VALUE
 * for never.
 */
internal fun pickGauges(carKmh: Double?, carAgeMs: Long, rpm: Int?, rpmAgeMs: Long, gpsKmh: Double?): Gauges {
    val rpmShown = rpm?.takeIf { rpmAgeMs <= 3_000 }
    val carFresh = carKmh != null && carAgeMs <= 3_000
    val carStill = carKmh == 0.0 && carAgeMs <= TripMeter.NEW_JOURNEY_AFTER_MS && (gpsKmh == null || gpsKmh < 15)
    return when {
        carFresh || carStill -> Gauges(carKmh, false, rpmShown)
        gpsKmh != null -> Gauges(gpsKmh, true, rpmShown)
        else -> Gauges(null, false, rpmShown)
    }
}

/**
 * Engine warm-up, 0 cold … 1 warm, read from the idle: the car's feed has no engine
 * temperature. Logs 2026-12-04: ~1,000 rpm idle for the first ~2 min from cold, 600–650 warm;
 * warm idle rises to ~840 with load (aircon) and a restart flares to ~1,380 for a few
 * seconds. So idle samples (stopped, 400–1,300 rpm) are smoothed over ~5 s and mapped
 * 1,000 → 0 … 700 → 1; the value only rises during a run; 15 min of running counts as warm
 * whatever the idle (driving off without idling); after the engine has been off an hour it
 * starts cold again until the idle says otherwise. Times: elapsedRealtime ms (runs in sleep).
 */
class WarmUp {
    var warmth = 0.0; private set
    private var idle = 0.0          // smoothed idle this stop; 0 = none yet
    var runStartMs = 0L; private set
    var lastRunMs = 0L; private set

    /** Carries a run over a launcher restart (an install): the same boot's saved state. */
    fun restore(warmth: Double, runStartMs: Long, lastRunMs: Long) {
        this.warmth = warmth; this.runStartMs = runStartMs; this.lastRunMs = lastRunMs
    }

    fun onRpm(rpm: Int, kmh: Double, nowMs: Long) {
        if (rpm <= 0) return
        if (lastRunMs == 0L || nowMs - lastRunMs > OFF_RESET_MS) { warmth = 0.0; idle = 0.0; runStartMs = nowMs }
        lastRunMs = nowMs
        if (kmh == 0.0 && rpm in 400..1300) {
            idle = if (idle == 0.0) rpm.toDouble() else idle + 0.2 * (rpm - idle)
            warmth = maxOf(warmth, ((COLD_IDLE - idle) / (COLD_IDLE - WARM_IDLE)).coerceIn(0.0, 1.0))
        } else idle = 0.0
        if (nowMs - runStartMs >= RUN_WARM_MS) warmth = 1.0   // a switch, not a fade: the idle is the real signal
    }

    companion object {
        const val COLD_IDLE = 1000.0
        const val WARM_IDLE = 700.0
        const val RUN_WARM_MS = 15 * 60_000L
        const val OFF_RESET_MS = 60 * 60_000L
    }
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
    /** Logs 4–8 Dec: half of 140 stops lasted 10 s or less (stop streets, crawling); lights and queues run longer. */
    const val MIN_STOP_S = 10.0

    data class Trip(
        val meters: Double = 0.0, val movingS: Double = 0.0, val idlingS: Double = 0.0,
        val parkedS: Double = 0.0, val since: Long = 0L,
        // Trip tile stats (lexus.51): top speed, stops, peak rpm, longest stop. A stop runs
        // from coming to a halt until moving again, car-off time included.
        val topKmh: Double = 0.0, val stops: Int = 0, val peakRpm: Int = 0,
        val stopS: Double = 0.0, val longestStopS: Double = 0.0, val wasMoving: Boolean = false
    ) {
        /** [kmh] held for [dt] seconds; standing time goes where [stand] says (warm-up: nowhere). */
        fun add(kmh: Double, dt: Double, stand: Standing.Mode = Standing.Mode.IDLE): Trip {
            if (kmh > 0) return copy(
                meters = meters + kmh / 3.6 * dt, movingS = movingS + dt,
                topKmh = maxOf(topKmh, kmh), stopS = 0.0, wasMoving = true
            )
            val t = when (stand) {
                Standing.Mode.IDLE -> copy(idlingS = idlingS + dt)
                Standing.Mode.PARKED -> copy(parkedS = parkedS + dt)
                else -> this
            }
            if (movingS == 0.0) return t   // not moved yet this trip (warm-up): no stop to count
            val s = stopS + dt
            // A stop counts once it lasts [MIN_STOP_S]: a 4-way stop or crawling traffic isn't one (owner, 2026-12-08)
            val count = wasMoving && s >= MIN_STOP_S
            return t.copy(stops = stops + (if (count) 1 else 0), wasMoving = wasMoving && !count, stopS = s, longestStopS = maxOf(longestStopS, s))
        }

        fun withRpm(rpm: Int): Trip = if (rpm > peakRpm) copy(peakRpm = rpm) else this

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
                    ms - startMs > MAX_MS -> state = State.READY   // a gentle pull-away, not a run: wait for the next stop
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

        companion object { const val MAX_MS = 30_000L }   // IS250 does ~8.5 s; a "736 s" best was a never-stopped drive
    }

    /**
     * Car speed ÷ GPS speed, learned from steady driving (LauncherViewModel.runSpeedCheck) and
     * used to correct the car's speed everywhere (speed tile, trip distance, 0–100). Until
     * there are enough samples the measured 0.984 (7,167 samples, 4–7 Dec 2026: the car reads
     * 1.6 % low) stands in, fading out over the first [PRIOR_N] samples. Halves its weight at
     * [MAX_N] (~3 days of steady driving at ~1,800 samples a day) so a change such as new
     * tyres takes over within about a week. Saved with the trips.
     */
    data class SpeedCheck(val n: Int = 0, val ratioSum: Double = 0.0) {
        val ratio: Double get() {
            val w = (PRIOR_N - n).coerceAtLeast(0)
            return ((ratioSum + w * PRIOR_RATIO) / (n + w)).coerceIn(0.9, 1.1)
        }
        /** The car's own figure minus GPS, in % of GPS: what the correction takes out. */
        val diffPct: Double get() = (ratio - 1) * 100
        fun add(r: Double): SpeedCheck = if (n >= MAX_N) SpeedCheck(n / 2 + 1, ratioSum / 2 + r) else SpeedCheck(n + 1, ratioSum + r)

        companion object {
            const val PRIOR_RATIO = 0.984
            const val PRIOR_N = 600        // ~10 min of steady driving before the learned value leads
            const val MAX_N = 6_000
        }
    }
    val speedCheck = MutableStateFlow(SpeedCheck())

    val journey = MutableStateFlow(Trip())
    val total = MutableStateFlow(Trip())
    /** Car speed in km/h, corrected by [speedCheck]; null until the first report. */
    val speedKmh = MutableStateFlow<Double?>(null)
    /** The car's own figure, uncorrected (the speed check compares this with GPS). */
    val rawKmh = MutableStateFlow<Double?>(null)
    /** Engine rpm; null until the first report. */
    val rpm = MutableStateFlow<Int?>(null)
    /** Engine warm-up from the idle, 0 cold … 1 warm ([WarmUp]); the speed tile's revs fade blue → normal. */
    val warmth = MutableStateFlow(0.0)
    private val warmUp = WarmUp()
    /** elapsedRealtime of the last speed or rpm report, and of the last rpm report; 0 = never. */
    @Volatile var lastCarMs = 0L; private set
    @Volatile var lastRpmMs = 0L; private set
    /** When the engine last started: revs back after 5 s without (owner, 2026-12-08). Saved, so a launcher restart (an install) doesn't restart the count. */
    @Volatile var engineStartMs = 0L; private set
    private var lastRunningMs = 0L
    private var resumed = false   // engine state restored from this boot: allow the restart's gap once
    // ponytail: an engine stopped and restarted within this, while the launcher was down, counts as one run
    private const val RESUME_GAP_MS = 120_000L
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
    private val lastRaw = HashMap<Int, String>()

    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) {
            // Hunting the bonnet warning: log every other 0x501 report raw, whenever it changes.
            // ponytail: unbounded if some report ticks constantly; drop that arg1 here if the log fills.
            if (m.what == 0x501 && m.arg1 != 22 && m.arg1 != 80) (m.obj as? ByteArray)?.let { raw ->
                val hex = raw.joinToString(" ") { "%02x".format(it) }
                if (lastRaw.put(m.arg1, hex) != hex) Log.i(TAG, "car 0x501/${m.arg1}: $hex")
            }
            if (m.what != 0x501 || (m.arg1 != 22 && m.arg1 != 80 && m.arg1 != 36)) return
            val b = m.obj as? ByteArray ?: return
            if (b.isEmpty() || (m.arg1 != 36 && b.size < 2)) return
            val now = SystemClock.elapsedRealtime()
            if (m.arg1 == 36) {
                // byte0 (RHD): 0x80 front left (passenger), 0x40 front right (driver), 0x20 rear right, 0x10 rear left,
                // 0x08 boot (owner, 2026-12-08 tests). Bonnet: not identified yet (0x04 never seen). byte1: 01 = ignition on.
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
            if (m.arg1 != 36) lastCarMs = now
            if (m.arg1 == 80) {
                val r = (b[0].toInt() and 0xff) or ((b[1].toInt() and 0xff) shl 8)
                lastRpmMs = now
                // the launcher is dead for ~10–30 s while an update installs (owner, 2026-12-09)
                if (r > 0) { if (now - lastRunningMs > (if (resumed) RESUME_GAP_MS else 5_000L)) engineStartMs = now; lastRunningMs = now; resumed = false }
                rpm.value = r
                warmUp.onRpm(r, kmh, now)
                warmth.value = warmUp.warmth
                journey.value = journey.value.withRpm(r)
                total.value = total.value.withRpm(r)
            }
            if (m.arg1 == 22) {
                val raw = ((b[0].toInt() and 0xff) or ((b[1].toInt() and 0xff) shl 8)) / 16.0
                rawKmh.value = raw
                kmh = raw / speedCheck.value.ratio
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
            // first car data after a real switch-off: arms the one-time Music → Home bounce
            if (parked >= 60) com.openlauncher.app.service.BackKeyService.carOnAt = SystemClock.elapsedRealtime()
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
            .putString("${k}_top", t.topKmh.toString()).putInt("${k}_stops", t.stops).putInt("${k}_peak", t.peakRpm)
            .putString("${k}_stop_s", t.stopS.toString()).putString("${k}_longest", t.longestStopS.toString())
            .putBoolean("${k}_was_moving", t.wasMoving)
        val e = p.edit().putLong("last_data_wall", lastDataWall)
        put(e, "j", journey.value); put(e, "t", total.value)
        speedCheck.value.let { e.putInt("check_n", it.n).putString("check_sum", it.ratioSum.toString()) }
        bestSprintS.value?.let { e.putString("best_sprint", it.toString()) }
        e.putLong("boot_wall", bootWall()).putLong("engine_start", engineStartMs).putLong("last_running", lastRunningMs)
            .putString("warmth", warmUp.warmth.toString()).putLong("warm_start", warmUp.runStartMs).putLong("warm_last", warmUp.lastRunMs)
        e.apply()
    }

    private fun load(p: android.content.SharedPreferences) {
        fun get(k: String) = Trip(
            p.getString("${k}_m", null)?.toDoubleOrNull() ?: 0.0,
            p.getString("${k}_mov", null)?.toDoubleOrNull() ?: 0.0,
            // before lexus.46 all standing time was one "stopped" figure: it becomes idling
            (p.getString("${k}_idle", null) ?: p.getString("${k}_stop", null))?.toDoubleOrNull() ?: 0.0,
            p.getString("${k}_park", null)?.toDoubleOrNull() ?: 0.0,
            p.getLong("${k}_since", 0L),
            p.getString("${k}_top", null)?.toDoubleOrNull() ?: 0.0,
            p.getInt("${k}_stops", 0),
            p.getInt("${k}_peak", 0),
            p.getString("${k}_stop_s", null)?.toDoubleOrNull() ?: 0.0,
            p.getString("${k}_longest", null)?.toDoubleOrNull() ?: 0.0,
            p.getBoolean("${k}_was_moving", false)
        )
        speedCheck.value = SpeedCheck(p.getInt("check_n", 0), p.getString("check_sum", null)?.toDoubleOrNull() ?: 0.0)
        journey.value = get("j")
        total.value = get("t")
        lastDataWall = p.getLong("last_data_wall", 0L)
        bestSprintS.value = p.getString("best_sprint", null)?.toDoubleOrNull()?.takeIf { it <= Sprint.MAX_MS / 1000.0 }
        // Engine run and warm-up are elapsedRealtime: only valid in the boot that saved them
        if (abs(p.getLong("boot_wall", 0L) - bootWall()) < 60_000L) {
            engineStartMs = p.getLong("engine_start", 0L); lastRunningMs = p.getLong("last_running", 0L); resumed = true
            warmUp.restore(p.getString("warmth", null)?.toDoubleOrNull() ?: 0.0, p.getLong("warm_start", 0L), p.getLong("warm_last", 0L))
            warmth.value = warmUp.warmth
        }
    }

    /** Wall-clock time of this boot; differs (beyond clock corrections) after a reboot. */
    private fun bootWall() = System.currentTimeMillis() - SystemClock.elapsedRealtime()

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
            // The car only reports speed on change when stopped, so after a restart it may stay silent.
            // Assume standing until it speaks; a moving car reports within ~1 s, and pickGauges still
            // prefers GPS when GPS reads 15 km/h or more.
            if (speedKmh.value == null) { speedKmh.value = 0.0; lastCarMs = SystemClock.elapsedRealtime() }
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

package com.openlauncher.app.nav

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.util.Log

/** TopWay's volume as the MCU reports it in TWUtil 0x203 (plans/volume-notes.md, section 2). */
data class TwVolume(val level: Int, val max: Int, val muted: Boolean, val popup: Boolean = false)

/** arg1 bits 0-30 = level, bit 31 = muted; arg2 bits 0-30 = max (bit 31 = "don't pop the panel"). */
// popup = arg2 bit31 clear: TopWay shows its volume panel. In the 10 Dec logs that's every
// steering-wheel step and never an echo of our volumeValue / getVolume / mute (those all have it set).
fun parseTwVolume(arg1: Int, arg2: Int) = TwVolume(arg1 and 0x7fffffff, arg2 and 0x7fffffff, arg1 < 0, arg2 >= 0)

/**
 * Diagnostic, read-only: logs every TopWay volume change (0x203) under tag "LexVol" so
 * Record logs shows which controls move it. Only TWUtil(ch) → open([0x203], 0) →
 * addHandler → start, and removeHandler → stop → close on teardown. Never write():
 * even the volume query is an MCU write.
 *
 * Channels: 16 is com.tw.service's own (com.tw.service.na = TWUtil(16)), and the Termux reader
 * got identical 0x203 copies on 16 and 1 (exports/reader, 3-4 Dec). Not 0: TopWay's xt gets it
 * there, but no non-TopWay listener has. Never 8 (the BT module's serial stream).
 */
object TwVolumeWatch {
    private const val TAG = "LexVol"
    // ponytail: ch16 only. Termux (an ordinary app) got every 0x203 there, and ch1 is already
    // opened in this process by TopwayRadio; a second ch1 TWUtil here has no precedent. Add 1 if 16 stays silent.
    private val CHANNELS = intArrayOf(16)
    private const val SAME_VALUES_GAP_MS = 200L   // same values at most ~5×/s per channel

    private val open = mutableMapOf<Int, Any>()
    private var started = false
    private val last = mutableMapOf<Int, Triple<Int, Int, Long>>()   // ch → arg1, arg2, logged at
    /** Gets every logged 0x203, on the main thread (NAV-9: nav/VolumeDuck). Read-only here too. */
    @Volatile var onVolume: ((TwVolume) -> Unit)? = null
    /** True while at least one channel is subscribed, so a 0x203 answer would reach [onVolume]. */
    val watching: Boolean @Synchronized get() = open.isNotEmpty()

    private fun handler(ch: Int) = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) {
            if (m.what != 0x203) return
            val now = SystemClock.elapsedRealtime()
            val prev = last[ch]
            if (prev != null && prev.first == m.arg1 && prev.second == m.arg2 && now - prev.third < SAME_VALUES_GAP_MS) return
            last[ch] = Triple(m.arg1, m.arg2, now)
            val v = parseTwVolume(m.arg1, m.arg2)
            Log.i(TAG, "ch=$ch level=${v.level} max=${v.max} muted=${v.muted} raw1=0x%08x raw2=0x%08x".format(m.arg1, m.arg2))
            runCatching { onVolume?.invoke(v) }.onFailure { Log.w(TAG, "listener failed", it) }
        }
    }
    private val handlers = CHANNELS.associateWith { handler(it) }

    /**
     * Subscribes once per process. Never throws. A native crash can't be caught, so a marker
     * holds our PID during the subscribe (as LauncherViewModel.guardedSubscribe does): finding
     * one from a dead process means it crashed here, and the watch stays off for this build.
     */
    @Synchronized fun open(context: Context) {
        if (started) return
        started = true
        val guard = context.getSharedPreferences("lexvol", Context.MODE_PRIVATE)
        // ponytail: keyed on versionCode so the next build retries; a kill inside the ~1 s
        // subscribe window (ignition off) also trips it — acceptable for a diagnostic
        val key = "subscribing_pid_" + runCatching {
            @Suppress("DEPRECATION") context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        }.getOrDefault(0)
        val pid = android.os.Process.myPid()
        val marker = guard.getInt(key, 0)
        if (marker != 0 && marker != pid) { Log.w(TAG, "off: pid $marker died while subscribing"); return }
        guard.edit().putInt(key, pid).commit()
        try {
            val c = Class.forName("android.tw.john.TWUtil")
            for (ch in CHANNELS) try {
                val t = c.getConstructor(Int::class.javaPrimitiveType).newInstance(ch)
                val rc = c.getMethod("open", ShortArray::class.java, Int::class.javaPrimitiveType)
                    .invoke(t, shortArrayOf(0x203), 0) as Int
                if (rc != 0) { Log.w(TAG, "ch$ch open rc=$rc (refused)"); continue }
                c.getMethod("addHandler", String::class.java, Handler::class.java).invoke(t, TAG, handlers.getValue(ch))
                c.getMethod("start").invoke(t)
                open[ch] = t
            } catch (e: Throwable) { Log.w(TAG, "ch$ch failed: ${e.cause ?: e}") }
            Log.i(TAG, "watching 0x203 on ch ${open.keys.joinToString(", ").ifEmpty { "none" }}")
        } catch (e: Throwable) {
            Log.w(TAG, "TWUtil unavailable, not watching: $e")
        } finally {
            guard.edit().putInt(key, 0).commit()
        }
    }

    @Synchronized fun close() {
        handlers.values.forEach { it.removeCallbacksAndMessages(null) }
        for ((ch, t) in open) runCatching {
            t.javaClass.getMethod("removeHandler", String::class.java).invoke(t, TAG)
            t.javaClass.getMethod("stop").invoke(t)
            t.javaClass.getMethod("close").invoke(t)
        }.onFailure { Log.w(TAG, "ch$ch close failed", it) }
        if (open.isNotEmpty()) Log.i(TAG, "close")
        open.clear(); last.clear()
        started = false
    }
}

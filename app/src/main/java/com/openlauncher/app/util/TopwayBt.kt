package com.openlauncher.app.util

import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Read-only: Bluetooth music position and length straight from the BT module, on the
 * firmware channel TopWay's own BT app listens to. Copied from com.tw.bt's TWAT.open:
 * TWUtil(8), these 9 ids, 115200. Channel 8 is shared by design (TopWay Music, Radio, Video
 * and BT all open it at once).
 *
 * Message 0x47 (com.tw.bt logs it as "BTModel: RETURN_MS:totalTime… currentTime…"):
 * arg1 & 0x7fffffff = position ms, arg2 = length ms, about once a second while playing
 * (seen 2026-12-02 05:14). It's what the BT app's own progress bar shows.
 *
 * Only open/addHandler/start and their undo (removeHandler/stop/close) are called.
 * Never write(): that sends commands to the BT module.
 * Tag LexBt: the first message of each id is logged, then 0x47 every 30 s.
 */
object TopwayBt {
    data class Progress(val posMs: Long, val durMs: Long, val at: Long)

    /** Latest 0x47 from the BT module; null until one arrives. */
    val progress = MutableStateFlow<Progress?>(null)

    private const val TAG = "LexBt"
    private val IDS = shortArrayOf(0x106, 0x10b, 0x112, 0x201, 0x203, 0x301, 0x510, 0x9e08.toShort(), 0x9e1d.toShort())
    private const val SPEED = 115200

    private var tw: Any? = null
    private val seen = mutableSetOf<Int>()
    private var lastLogMs = 0L

    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) {
            val now = SystemClock.elapsedRealtime()
            val isProgress = m.what == 0x47
            if (seen.add(m.what) || (isProgress && now - lastLogMs > 30_000)) {
                if (isProgress) lastLogMs = now
                Log.i(TAG, "0x%x arg1=%d arg2=%d obj=%s".format(m.what, m.arg1, m.arg2, m.obj))
            }
            if (isProgress && m.arg2 > 0) {
                progress.value = Progress((m.arg1 and 0x7fffffff).toLong(), m.arg2.toLong(), now)
            }
        }
    }

    /** Subscribes; false if the firmware refused. Never throws. */
    fun open(): Boolean = try {
        val c = Class.forName("android.tw.john.TWUtil")
        val t = c.getConstructor(Int::class.javaPrimitiveType).newInstance(8)
        val rc = c.getMethod("open", ShortArray::class.java, Int::class.javaPrimitiveType)
            .invoke(t, IDS, SPEED) as Int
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
        progress.value = null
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

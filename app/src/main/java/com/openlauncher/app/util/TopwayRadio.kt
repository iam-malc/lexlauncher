package com.openlauncher.app.util

import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Log
import com.openlauncher.app.viewmodel.LauncherViewModel.HardwareRadioState
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale

/**
 * Experimental, read-only: listens for the TopWay radio's station updates through the
 * firmware's android.tw.john.TWUtil — the same subscription the TopWay radio app makes
 * (TWUtil(1) → open(ids) → start, then a Handler). Only those calls and their undo
 * (removeHandler/stop/close) are ever made. Never write(): that sends commands to the MCU.
 *
 * 0x401 (as the radio app decodes it): arg1=1 → band index in arg2;
 * arg1=2 → frequency in arg2, station name (String) in obj.
 * Every raw message is logged under tag "LexRadio" so a collect.sh run shows what arrived.
 */
class TopwayRadio(private val onState: (HardwareRadioState) -> Unit) {

    companion object {
        private const val TAG = "LexRadio"
        /** null = off; otherwise a line for the radio panel while no station is known */
        val status = MutableStateFlow<String?>(null)
    }

    private var tw: Any? = null
    private var band = 0
    private var freq = 0
    private var station: String? = null

    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) {
            Log.i(TAG, "0x%x arg1=%d arg2=%d obj=%s".format(m.what, m.arg1, m.arg2, m.obj))
            if (m.what != 0x401) return
            when (m.arg1) {
                1 -> band = m.arg2
                2 -> { freq = m.arg2; station = (m.obj as? String)?.trim()?.ifEmpty { null } }
                else -> return
            }
            if (freq > 0) onState(state())
        }
    }

    private fun state(): HardwareRadioState {
        // AM arrives in kHz (522–1710), FM in 10 kHz steps (8750–10800) — the range
        // says which, so a band numbering we haven't seen can't mislabel the unit
        val am = freq < 2000
        return HardwareRadioState(
            band = if (am) "AM" else "FM${band + 1}",
            freq = if (am) "$freq" else "%.2f".format(Locale.US, freq / 100f).removeSuffix("0"),
            stationName = station,
            canSeek = false
        )
    }

    /** Subscribes; false if the firmware refused. Never throws. */
    fun open(): Boolean = try {
        val c = Class.forName("android.tw.john.TWUtil")
        val t = c.getConstructor(Int::class.javaPrimitiveType).newInstance(1)
        val rc = c.getMethod("open", ShortArray::class.java)
            .invoke(t, shortArrayOf(0x401, 0x402)) as Int
        Log.i(TAG, "open rc=$rc")
        if (rc == 0) {
            c.getMethod("addHandler", String::class.java, Handler::class.java).invoke(t, TAG, handler)
            c.getMethod("start").invoke(t)
            tw = t
        }
        status.value = if (rc == 0) "Listening. Change station on the TopWay radio once to show it here."
                       else "Not available on this unit."
        rc == 0
    } catch (e: Throwable) {
        Log.w(TAG, "TWUtil unavailable", e)
        status.value = "Not available on this unit."
        false
    }

    fun close() {
        status.value = null
        handler.removeCallbacksAndMessages(null)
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

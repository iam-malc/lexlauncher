package com.openlauncher.app.util

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import java.util.Locale

/**
 * Diagnostics (tag "LexSensors"): lists every sensor the unit reports, and — while the
 * "Record Motion Sensors" setting is on — logs every sensor's readings at ~10 Hz on a
 * background thread, so a drive log (log-start.sh) can be compared with GPS heading.
 * Read-only: it only listens.
 */
class SensorRecorder(context: Context) {

    companion object {
        private const val TAG = "LexSensors"
        private const val PERIOD_US = 100_000           // ask for 10 Hz
        private const val MIN_GAP_NS = 95_000_000L      // and log no faster than that

        fun logSensorList(context: Context) {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
            val all = sm.getSensorList(Sensor.TYPE_ALL)
            Log.i(TAG, "sensors: ${all.size}")
            all.forEach { s ->
                Log.i(TAG, "sensor type=${s.type} ${s.stringType} name='${s.name}' vendor='${s.vendor}' " +
                    "range=${s.maximumRange} res=${s.resolution} minDelay=${s.minDelay}us " +
                    "mode=${s.reportingMode} wakeup=${s.isWakeUpSensor} power=${s.power}mA")
            }
        }
    }

    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private var thread: HandlerThread? = null
    private val lastNs = HashMap<Sensor, Long>()   // touched only on the recorder thread

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            if (e.timestamp - (lastNs[e.sensor] ?: 0L) < MIN_GAP_NS) return
            lastNs[e.sensor] = e.timestamp
            Log.i(TAG, "${e.sensor.type} acc=${e.accuracy} " +
                e.values.joinToString(" ") { "%.4f".format(Locale.US, it) })
        }
        override fun onAccuracyChanged(s: Sensor, accuracy: Int) {
            Log.i(TAG, "${s.type} accuracy=$accuracy")
        }
    }

    fun start() {
        if (thread != null) return
        val t = HandlerThread("LexSensors").apply { start() }
        thread = t
        val handler = Handler(t.looper)
        // Every sensor except one-shot ones (they can't be listened to continuously)
        val sensors = sm.getSensorList(Sensor.TYPE_ALL)
            .filter { it.reportingMode != Sensor.REPORTING_MODE_ONE_SHOT }
        val ok = sensors.filter { sm.registerListener(listener, it, PERIOD_US, handler) }
        Log.i(TAG, "recording ${ok.size}/${sensors.size}: " + ok.joinToString { "${it.type}:${it.name}" })
    }

    fun stop() {
        val t = thread ?: return
        thread = null
        sm.unregisterListener(listener)
        t.quitSafely()
        Log.i(TAG, "recording stopped")
    }
}

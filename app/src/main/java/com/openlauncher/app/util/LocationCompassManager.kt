package com.openlauncher.app.util

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

data class LocationData(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double,
    val accuracy: Float,
    val speedMps: Float = 0f,
    // GPS (not cell/Wi-Fi) fix, and when it was taken (elapsedRealtime ms): the Compass
    // tile's speed check only compares fresh GPS speed with the car's
    val gps: Boolean = false,
    val atMs: Long = 0L
)

class LocationCompassManager(context: Context) {

    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val sensorManager   = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val _location  = MutableStateFlow<LocationData?>(null)
    private val _bearing   = MutableStateFlow(0f)
    val location: StateFlow<LocationData?> = _location
    val bearing: StateFlow<Float> = _bearing

    private val gravity      = FloatArray(3)
    private val geomagnetic  = FloatArray(3)
    // Circular low-pass filter for smooth bearing (avoids 0°/360° wrap artifacts)
    private var bearingSin   = 0f
    private var bearingCos   = 1f   // initial: pointing north
    private var lastLocationForBearing: Location? = null
    // In a car, direction of travel from GPS is the real heading. A dash-mounted unit's
    // magnetometer (screen near-upright, surrounded by steel/speakers) is unreliable, so
    // it may only drive the compass when no GPS heading has arrived recently (parked).
    private var lastGpsHeadingMs = 0L
    private var lastGpsFixMs = 0L
    private val gpsHeadingWins get() = System.currentTimeMillis() - lastGpsHeadingMs < 5_000L

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> {
                    System.arraycopy(event.values, 0, gravity, 0, 3)
                }
                Sensor.TYPE_MAGNETIC_FIELD -> {
                    System.arraycopy(event.values, 0, geomagnetic, 0, 3)
                }
            }
            if (gpsHeadingWins) return
            val r = FloatArray(9)
            val i = FloatArray(9)
            if (SensorManager.getRotationMatrix(r, i, gravity, geomagnetic)) {
                val orientation = FloatArray(3)
                SensorManager.getOrientation(r, orientation)
                val azimuthRad = orientation[0].toDouble()
                // Circular low-pass filter — correctly handles 0°/360° wrap-around
                val alpha = 0.10f
                bearingSin = alpha * sin(azimuthRad).toFloat() + (1f - alpha) * bearingSin
                bearingCos = alpha * cos(azimuthRad).toFloat() + (1f - alpha) * bearingCos
                _bearing.value = ((Math.toDegrees(atan2(bearingSin.toDouble(), bearingCos.toDouble())) + 360) % 360).toFloat()
            }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(loc: Location) {
            // Network (cell/Wi-Fi) fixes carry no speed and are far less accurate: while GPS
            // is live they'd zero the speedometer every few seconds. Use them only without GPS.
            val now = System.currentTimeMillis()
            // Fix age from its own clock, so the cached last-known GPS fix at startup doesn't count as live
            val fixAgeMs = (android.os.SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000
            if (loc.provider == LocationManager.GPS_PROVIDER) { if (fixAgeMs < 10_000L) lastGpsFixMs = now }
            else if (now - lastGpsFixMs < 10_000L) return

            _location.value = LocationData(
                latitude  = loc.latitude,
                longitude = loc.longitude,
                altitude  = loc.altitude,
                accuracy  = loc.accuracy,
                speedMps  = if (loc.hasSpeed()) loc.speed else 0f,
                gps       = loc.provider == LocationManager.GPS_PROVIDER,
                atMs      = loc.elapsedRealtimeNanos / 1_000_000
            )

            // Heading comes from GPS fixes only: network (cell/Wi-Fi) fixes can be tens of
            // metres off, so a bearing derived from them points anywhere. Below walking pace
            // GPS course is noise, so the last heading is held.
            if (loc.provider != LocationManager.GPS_PROVIDER) return
            val moving = !loc.hasSpeed() || loc.speed >= MIN_HEADING_SPEED_MPS
            if (!moving) return

            if (loc.hasBearing()) {
                // 1. GNSS course over ground (0° = north is valid, not "missing")
                _bearing.value = loc.bearing
                lastGpsHeadingMs = System.currentTimeMillis()
            } else {
                // 2. Fallback: bearing between consecutive GPS fixes
                val lastLoc = lastLocationForBearing
                if (lastLoc != null && lastLoc.distanceTo(loc) > 3f) {   // beat GPS jitter
                    _bearing.value = (lastLoc.bearingTo(loc) + 360f) % 360f
                    lastGpsHeadingMs = System.currentTimeMillis()
                }
                if (lastLoc == null || lastLoc.distanceTo(loc) > 3f) lastLocationForBearing = loc
            }
        }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

        // Must be overridden explicitly: the interface only gained default
        // implementations in API 30, so omitting them throws AbstractMethodError
        // on older head units when the GPS provider is toggled.
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    fun start() {
        // Sensors
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensorManager.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI)
        }
        sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)?.let {
            sensorManager.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI)
        }

        // Location — Robust offline-first registration
        // GPS Provider (Works 100% offline, sat-based)
        try {
            if (locationManager.allProviders.contains(LocationManager.GPS_PROVIDER)) {
                // 1 s / 0 m: the compass and speedometer need every fix while driving
                // (3 s / 5 m left the compass frozen between jumps and the speedo stuck when stopped)
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER, 1000L, 0f, locationListener
                )
                locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let {
                    locationListener.onLocationChanged(it)
                }
            }
        } catch (_: Exception) {}

        // Network Provider (Works online, cell/wifi-based)
        try {
            if (locationManager.allProviders.contains(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER, 5000L, 10f, locationListener
                )
                locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)?.let {
                    locationListener.onLocationChanged(it)
                }
            }
        } catch (_: Exception) {}
    }

    fun stop() {
        sensorManager.unregisterListener(sensorListener)
        locationManager.removeUpdates(locationListener)
        lastLocationForBearing = null
    }

    private companion object {
        // ~5 km/h: below this GPS course is noise (car stopped or crawling)
        const val MIN_HEADING_SPEED_MPS = 1.4f
    }
}

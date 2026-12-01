package com.openlauncher.app.util

import android.os.Environment
import android.util.Log
import com.openlauncher.app.model.WeatherState
import org.json.JSONObject
import java.io.File

/**
 * Reads the TopWay unit's own weather app (DoFun Weather). After every successful fetch
 * (every ~5 min while online) it rewrites a plain JSON file in shared storage and sends
 * the implicit broadcast [ACTION] with the file path in "weatherInfoPath".
 * Read-only: we only read the file and listen. Keys come from the app's WeatherDataBean
 * (decompiled); every read is logged under "LexWeather" so a collect.sh run can confirm them.
 */
object DofunWeather {
    const val PACKAGE = "com.dofun.dofunweather.main"
    const val ACTION  = "dofun.intent.receive.weather"
    private const val TAG = "LexWeather"
    private const val MAX_AGE_MS = 3 * 60 * 60_000L

    @Suppress("DEPRECATION")
    val defaultFile: File get() = File(Environment.getExternalStorageDirectory(), ".weather/cache")

    private var lastLog = ""
    private fun log(msg: String) { if (msg != lastLog) { lastLog = msg; Log.i(TAG, msg) } }

    /** The app's current reading, or null if missing, older than 3 h, or unreadable. */
    fun read(file: File, isDay: Boolean): WeatherState? {
        return try {
            if (!file.isFile) { log("dofun: no cache at $file"); return null }
            val ageMin = (System.currentTimeMillis() - file.lastModified()) / 60_000
            val j = JSONObject(file.readText())
            val text = j.optString("weather").trim()
            val temp = j.optDouble("temp")   // °C (the app converts to °F itself for display)
            log("dofun: age=${ageMin}min temp=${j.opt("temp")} weather='$text' city='${j.optString("city")}' " +
                "img=${j.opt("img")} keys=${j.keys().asSequence().joinToString(",")}")
            if (temp.isNaN() || ageMin * 60_000 > MAX_AGE_MS) return null
            WeatherState(
                temperatureCelsius = temp,
                weatherCode        = textToWmo(text),
                windspeedKmh       = j.optDouble("windSpeed").takeUnless { it.isNaN() } ?: 0.0,
                isDay              = isDay,
                label              = text.ifEmpty { null }
            )
        } catch (e: Throwable) {
            log("dofun: unreadable ${file.path}: $e")
            null
        }
    }

    // ponytail: keyword match on the app's English condition text, just to pick the icon
    // (the label itself is shown as given); extend if a collect shows other wording
    private fun textToWmo(t: String): Int {
        val s = t.lowercase()
        return when {
            "thunder" in s                                   -> 95
            "snow" in s || "sleet" in s                      -> 71
            "rain" in s || "shower" in s || "drizzle" in s   -> 61
            "fog" in s || "mist" in s || "haze" in s         -> 45
            "overcast" in s                                  -> 3
            "cloud" in s                                     -> 2
            "sun" in s || "clear" in s || "fair" in s        -> 0
            else                                             -> -1
        }
    }
}

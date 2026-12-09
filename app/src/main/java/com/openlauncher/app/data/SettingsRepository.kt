package com.openlauncher.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "launcher_settings")

class SettingsRepository(private val context: Context) {

    private val gson = Gson()

    private object Keys {
        val VEHICLE_NAME       = stringPreferencesKey("vehicle_name")
        val ACCENT_COLOR       = intPreferencesKey("accent_color")
        val BG_COLOR           = intPreferencesKey("bg_color")
        val FONT_COLOR         = intPreferencesKey("font_color")
        val WALLPAPER_URI      = stringPreferencesKey("wallpaper_uri")
        val FONT_BOLD          = booleanPreferencesKey("font_bold")
        val TEXT_SCALE         = floatPreferencesKey("text_scale")
        val UI_SCALE           = floatPreferencesKey("ui_scale")
        val CLOCK_STYLE        = stringPreferencesKey("clock_style")
        val UNIT_SYSTEM        = stringPreferencesKey("unit_system")
        val APP_FONT           = stringPreferencesKey("app_font")
        val SHOW_WEATHER       = booleanPreferencesKey("show_weather")
        val SHOW_CLOCK         = booleanPreferencesKey("show_clock")
        val SHOW_TELEMETRY     = booleanPreferencesKey("show_telemetry")
        val SHOW_NOW_PLAYING   = booleanPreferencesKey("show_now_playing")
        val SHOW_ALTIMETER     = booleanPreferencesKey("show_altimeter")
        val SHOW_SPEEDOMETER   = booleanPreferencesKey("show_speedometer")
        val SHORTCUTS_JSON     = stringPreferencesKey("shortcuts_json")
        val WIDGET_LAYOUT_JSON = stringPreferencesKey("widget_layout_json")
        val HOME_GRID          = stringPreferencesKey("home_grid")
        val CAR_PLAY_PACKAGE      = stringPreferencesKey("car_play_package")
        val ANDROID_AUTO_PACKAGE  = stringPreferencesKey("android_auto_package")
        val USE_GRADIENT          = booleanPreferencesKey("use_gradient")
        val GRADIENT_END_COLOR    = intPreferencesKey("gradient_end_color")
        val WALLPAPER_DIM         = floatPreferencesKey("wallpaper_dim")
        val RIGHT_HAND_DRIVE      = booleanPreferencesKey("right_hand_drive") // kept for migration
        val SIDEBAR_POSITION           = stringPreferencesKey("sidebar_position")
        val BOTTOM_BAR_SHORTCUTS_RIGHT = booleanPreferencesKey("bottom_bar_shortcuts_right")
        val DAY_NIGHT_MODE        = stringPreferencesKey("day_night_mode")
        val SHOW_PIP              = booleanPreferencesKey("show_pip")
        val PIP_APP_PACKAGE       = stringPreferencesKey("pip_app_package")
        val RADIO_PACKAGE         = stringPreferencesKey("radio_package")
        val READ_TOPWAY_RADIO     = booleanPreferencesKey("read_topway_radio")
        val LOOKUP_ALBUM_ART      = booleanPreferencesKey("lookup_album_art")
        val CORNER_OVER_OSMAND    = booleanPreferencesKey("corner_over_osmand")
        val HEADER_LOGO_PATH      = stringPreferencesKey("header_logo_path")
        val RECORD_LOGS           = booleanPreferencesKey("record_logs")
        val SYSTEM_LOGS           = booleanPreferencesKey("system_logs")
        val ONBOARDING_COMPLETED  = booleanPreferencesKey("onboarding_completed")
        val SHOW_VITALS           = booleanPreferencesKey("show_vitals")
        val SHOW_TRIP_TRACKER     = booleanPreferencesKey("show_trip_tracker")
        val COMPASS_OFFSET        = floatPreferencesKey("compass_offset")
        val SHOW_SOUNDBOARD       = booleanPreferencesKey("show_soundboard")
        val SOUNDBOARD_PADS_JSON  = stringPreferencesKey("soundboard_pads_json")
        val VITALS_AS_BARS        = booleanPreferencesKey("vitals_as_bars")
        val SPEEDOMETER_DIGITAL_ONLY = booleanPreferencesKey("speedometer_digital_only")
        val GRADIENT_DIRECTION    = stringPreferencesKey("gradient_direction")
        val USE_CUSTOM_BG_COLOR   = booleanPreferencesKey("use_custom_bg_color")
        val SHOW_SYSTEM_BARS      = booleanPreferencesKey("show_system_bars")
        val DAY_BRIGHTNESS        = intPreferencesKey("day_brightness")
        val NIGHT_BRIGHTNESS      = intPreferencesKey("night_brightness")
        val USE_24_HOUR_CLOCK     = booleanPreferencesKey("use_24_hour_clock")
        val SHOW_SCREEN_OFF_BUTTON = booleanPreferencesKey("show_screen_off_button")
        val COMPASS_APP_PACKAGE   = stringPreferencesKey("compass_app_package")
        val BACK_AS_HOME_APPS     = stringSetPreferencesKey("back_as_home_apps")
        val NAV_FAVOURITES_JSON   = stringPreferencesKey("nav_favourites_json")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> readSettings(prefs) }

    private fun readSettings(prefs: Preferences): AppSettings {
            val defaults = AppSettings()
            val shortcutsJson = prefs[Keys.SHORTCUTS_JSON]
            val shortcuts = if (shortcutsJson != null) {
                runCatching {
                    gson.fromJson<List<ShortcutConfig>>(
                        shortcutsJson,
                        object : TypeToken<List<ShortcutConfig>>() {}.type
                    )
                }.getOrNull() ?: defaults.shortcuts
            } else defaults.shortcuts

            val widgetJson = prefs[Keys.WIDGET_LAYOUT_JSON]
            val widgets = if (widgetJson != null) {
                val loaded = runCatching {
                    gson.fromJson<List<WidgetConfig>>(
                        widgetJson,
                        object : TypeToken<List<WidgetConfig>>() {}.type
                    )
                }.getOrNull() ?: defaults.widgetLayout
                // Migrate: old 2×2 layout has no widget with gridX≥2 — replace with new 3×2 default.
                // Only before the grid became a setting: a user-picked 2×2 grid has no gridX≥2 either.
                if (prefs[Keys.HOME_GRID] == null && loaded.none { it.gridX >= 2 }) defaults.widgetLayout else loaded
            } else defaults.widgetLayout

            return AppSettings(
                vehicleName    = prefs[Keys.VEHICLE_NAME]     ?: defaults.vehicleName,
                accentColor    = prefs[Keys.ACCENT_COLOR]     ?: defaults.accentColor,
                backgroundColor = prefs[Keys.BG_COLOR]        ?: defaults.backgroundColor,
                fontColor      = prefs[Keys.FONT_COLOR]       ?: defaults.fontColor,
                wallpaperUri   = prefs[Keys.WALLPAPER_URI]    ?: defaults.wallpaperUri,
                fontBold       = prefs[Keys.FONT_BOLD]        ?: defaults.fontBold,
                textScale      = prefs[Keys.TEXT_SCALE]       ?: defaults.textScale,
                uiScale        = prefs[Keys.UI_SCALE]         ?: defaults.uiScale,
                clockStyle     = prefs[Keys.CLOCK_STYLE]?.let { runCatching { ClockStyle.valueOf(it) }.getOrNull() } ?: defaults.clockStyle,
                unitSystem     = prefs[Keys.UNIT_SYSTEM]?.let { runCatching { UnitSystem.valueOf(it) }.getOrNull() } ?: defaults.unitSystem,
                appFont        = prefs[Keys.APP_FONT]?.let { runCatching { AppFont.valueOf(it) }.getOrNull() } ?: defaults.appFont,
                showWeather    = prefs[Keys.SHOW_WEATHER]     ?: defaults.showWeather,
                showClock      = prefs[Keys.SHOW_CLOCK]       ?: defaults.showClock,
                showTelemetry  = prefs[Keys.SHOW_TELEMETRY]   ?: defaults.showTelemetry,
                showNowPlaying = prefs[Keys.SHOW_NOW_PLAYING] ?: defaults.showNowPlaying,
                showAltimeter   = prefs[Keys.SHOW_ALTIMETER]   ?: defaults.showAltimeter,
                showSpeedometer = prefs[Keys.SHOW_SPEEDOMETER] ?: defaults.showSpeedometer,
                shortcuts      = shortcuts,
                widgetLayout   = widgets,
                homeGrid       = prefs[Keys.HOME_GRID]?.takeIf { it in HOME_GRID_OPTIONS } ?: defaults.homeGrid,
                carPlayPackage      = prefs[Keys.CAR_PLAY_PACKAGE]      ?: defaults.carPlayPackage,
                androidAutoPackage  = prefs[Keys.ANDROID_AUTO_PACKAGE]  ?: defaults.androidAutoPackage,
                useGradient      = prefs[Keys.USE_GRADIENT]        ?: defaults.useGradient,
                gradientEndColor = prefs[Keys.GRADIENT_END_COLOR]  ?: defaults.gradientEndColor,
                wallpaperDim     = prefs[Keys.WALLPAPER_DIM]       ?: defaults.wallpaperDim,
                sidebarPosition  = prefs[Keys.SIDEBAR_POSITION]?.let { runCatching { SidebarPosition.valueOf(it) }.getOrNull() }
                                   ?: if (prefs[Keys.RIGHT_HAND_DRIVE] == true) SidebarPosition.RIGHT else defaults.sidebarPosition,
                bottomBarShortcutsRight = prefs[Keys.BOTTOM_BAR_SHORTCUTS_RIGHT] ?: defaults.bottomBarShortcutsRight,
                dayNightMode     = prefs[Keys.DAY_NIGHT_MODE]?.let { runCatching { DayNightMode.valueOf(it) }.getOrNull() } ?: defaults.dayNightMode,
                showPip          = prefs[Keys.SHOW_PIP]         ?: defaults.showPip,
                pipAppPackage    = prefs[Keys.PIP_APP_PACKAGE]  ?: defaults.pipAppPackage,
                radioPackage     = prefs[Keys.RADIO_PACKAGE]    ?: defaults.radioPackage,
                onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: defaults.onboardingCompleted,
                showVitals       = prefs[Keys.SHOW_VITALS]      ?: defaults.showVitals,
                showTripTracker  = prefs[Keys.SHOW_TRIP_TRACKER] ?: defaults.showTripTracker,
                compassOffset    = prefs[Keys.COMPASS_OFFSET]    ?: defaults.compassOffset,
                showSoundboard   = prefs[Keys.SHOW_SOUNDBOARD]   ?: defaults.showSoundboard,
                soundboardPads   = prefs[Keys.SOUNDBOARD_PADS_JSON]?.let {
                    runCatching {
                        gson.fromJson<List<SoundPadConfig>>(it, object : com.google.gson.reflect.TypeToken<List<SoundPadConfig>>() {}.type)
                    }.getOrNull()
                } ?: defaults.soundboardPads,
                vitalsAsBars     = prefs[Keys.VITALS_AS_BARS] ?: defaults.vitalsAsBars,
                speedometerDigitalOnly = prefs[Keys.SPEEDOMETER_DIGITAL_ONLY] ?: defaults.speedometerDigitalOnly,
                gradientDirection = prefs[Keys.GRADIENT_DIRECTION]?.let { runCatching { GradientDirection.valueOf(it) }.getOrNull() } ?: defaults.gradientDirection,
                useCustomBackgroundColor = prefs[Keys.USE_CUSTOM_BG_COLOR] ?: defaults.useCustomBackgroundColor,
                showSystemBars   = prefs[Keys.SHOW_SYSTEM_BARS] ?: defaults.showSystemBars,
                dayBrightness    = (prefs[Keys.DAY_BRIGHTNESS] ?: defaults.dayBrightness).coerceIn(-1, 100),
                nightBrightness  = (prefs[Keys.NIGHT_BRIGHTNESS] ?: defaults.nightBrightness).coerceIn(-1, 100),
                use24HourClock   = prefs[Keys.USE_24_HOUR_CLOCK] ?: defaults.use24HourClock,
                showScreenOffButton = prefs[Keys.SHOW_SCREEN_OFF_BUTTON] ?: defaults.showScreenOffButton,
                compassAppPackage = prefs[Keys.COMPASS_APP_PACKAGE] ?: defaults.compassAppPackage,
                readTopwayRadio  = prefs[Keys.READ_TOPWAY_RADIO] ?: defaults.readTopwayRadio,
                lookupAlbumArt   = prefs[Keys.LOOKUP_ALBUM_ART] ?: defaults.lookupAlbumArt,
                headerLogoPath   = prefs[Keys.HEADER_LOGO_PATH] ?: defaults.headerLogoPath,
                recordLogs       = prefs[Keys.RECORD_LOGS] ?: defaults.recordLogs,
                systemLogs       = prefs[Keys.SYSTEM_LOGS] ?: defaults.systemLogs,
                backAsHomeApps   = prefs[Keys.BACK_AS_HOME_APPS] ?: defaults.backAsHomeApps,
                navFavourites    = prefs[Keys.NAV_FAVOURITES_JSON]?.let(::decodeNavFavourites) ?: defaults.navFavourites,
                cornerOverOsmand = prefs[Keys.CORNER_OVER_OSMAND] ?: defaults.cornerOverOsmand
            )
    }

    suspend fun saveSettings(s: AppSettings) {
        context.dataStore.edit { prefs -> writeSettings(prefs, s) }
    }

    /**
     * Atomic read-modify-write. DataStore serializes edit blocks, so concurrent
     * updates can't overwrite each other (unlike transforming a stale snapshot).
     */
    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs -> writeSettings(prefs, transform(readSettings(prefs))) }
    }

    private fun writeSettings(prefs: MutablePreferences, s: AppSettings) {
            prefs[Keys.VEHICLE_NAME]       = s.vehicleName
            prefs[Keys.ACCENT_COLOR]       = s.accentColor
            prefs[Keys.BG_COLOR]           = s.backgroundColor
            prefs[Keys.FONT_COLOR]         = s.fontColor
            prefs[Keys.WALLPAPER_URI]      = s.wallpaperUri
            prefs[Keys.FONT_BOLD]          = s.fontBold
            prefs[Keys.TEXT_SCALE]         = s.textScale
            prefs[Keys.UI_SCALE]           = s.uiScale
            prefs[Keys.CLOCK_STYLE]        = s.clockStyle.name
            prefs[Keys.UNIT_SYSTEM]        = s.unitSystem.name
            prefs[Keys.APP_FONT]           = s.appFont.name
            prefs[Keys.SHOW_WEATHER]       = s.showWeather
            prefs[Keys.SHOW_CLOCK]         = s.showClock
            prefs[Keys.SHOW_TELEMETRY]     = s.showTelemetry
            prefs[Keys.SHOW_NOW_PLAYING]   = s.showNowPlaying
            prefs[Keys.SHOW_ALTIMETER]     = s.showAltimeter
            prefs[Keys.SHOW_SPEEDOMETER]   = s.showSpeedometer
            prefs[Keys.SHORTCUTS_JSON]     = gson.toJson(s.shortcuts)
            prefs[Keys.WIDGET_LAYOUT_JSON] = gson.toJson(s.widgetLayout)
            prefs[Keys.HOME_GRID]          = s.homeGrid
            prefs[Keys.CAR_PLAY_PACKAGE]      = s.carPlayPackage
            prefs[Keys.ANDROID_AUTO_PACKAGE]  = s.androidAutoPackage
            prefs[Keys.USE_GRADIENT]       = s.useGradient
            prefs[Keys.GRADIENT_END_COLOR] = s.gradientEndColor
            prefs[Keys.WALLPAPER_DIM]      = s.wallpaperDim
            prefs[Keys.SIDEBAR_POSITION]           = s.sidebarPosition.name
            prefs[Keys.BOTTOM_BAR_SHORTCUTS_RIGHT] = s.bottomBarShortcutsRight
            prefs[Keys.DAY_NIGHT_MODE]     = s.dayNightMode.name
            prefs[Keys.SHOW_PIP]           = s.showPip
            prefs[Keys.PIP_APP_PACKAGE]    = s.pipAppPackage
            prefs[Keys.RADIO_PACKAGE]      = s.radioPackage
            prefs[Keys.ONBOARDING_COMPLETED] = s.onboardingCompleted
            prefs[Keys.SHOW_VITALS]        = s.showVitals
            prefs[Keys.SHOW_TRIP_TRACKER]  = s.showTripTracker
            prefs[Keys.COMPASS_OFFSET]     = s.compassOffset
            prefs[Keys.SHOW_SOUNDBOARD]    = s.showSoundboard
            prefs[Keys.SOUNDBOARD_PADS_JSON] = gson.toJson(s.soundboardPads)
            prefs[Keys.VITALS_AS_BARS]     = s.vitalsAsBars
            prefs[Keys.SPEEDOMETER_DIGITAL_ONLY] = s.speedometerDigitalOnly
            prefs[Keys.GRADIENT_DIRECTION] = s.gradientDirection.name
            prefs[Keys.USE_CUSTOM_BG_COLOR] = s.useCustomBackgroundColor
            prefs[Keys.SHOW_SYSTEM_BARS]   = s.showSystemBars
            prefs[Keys.DAY_BRIGHTNESS]     = s.dayBrightness
            prefs[Keys.NIGHT_BRIGHTNESS]   = s.nightBrightness
            prefs[Keys.USE_24_HOUR_CLOCK]  = s.use24HourClock
            prefs[Keys.SHOW_SCREEN_OFF_BUTTON] = s.showScreenOffButton
            prefs[Keys.COMPASS_APP_PACKAGE] = s.compassAppPackage
            prefs[Keys.READ_TOPWAY_RADIO]  = s.readTopwayRadio
            prefs[Keys.LOOKUP_ALBUM_ART]   = s.lookupAlbumArt
            prefs[Keys.HEADER_LOGO_PATH]   = s.headerLogoPath
            prefs[Keys.RECORD_LOGS]        = s.recordLogs
            prefs[Keys.SYSTEM_LOGS]        = s.systemLogs
            prefs[Keys.BACK_AS_HOME_APPS]  = s.backAsHomeApps
            prefs[Keys.NAV_FAVOURITES_JSON] = encodeNavFavourites(s.navFavourites)
            prefs[Keys.CORNER_OVER_OSMAND] = s.cornerOverOsmand
    }

    suspend fun resetToDefaults() {
        context.dataStore.edit { it.clear() }
    }

    // ── Backups (owner, 2026-12-06: kids can press Reset) ──────────────────────
    // One JSON file per backup in the launcher's own storage, plus a copy in Download/lexlauncher-backups
    // (needs the storage permission) so Termux can pull it over Wi-Fi and it survives an uninstall.
    // The newest KEEP_BACKUPS stay in each.
    private val backupDir get() = java.io.File(context.filesDir, "settings-backups")
    @Suppress("DEPRECATION")
    private val sharedBackupDir get() =
        java.io.File(android.os.Environment.getExternalStorageDirectory(), "Download/lexlauncher-backups")

    /** Both folders, one entry per file name (the launcher's own copy first). */
    suspend fun backups(): List<SettingsBackup> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        listOf(backupDir, sharedBackupDir)
            .flatMap { d -> runCatching { d.listFiles().orEmpty().toList() }.getOrDefault(emptyList()) }
            .distinctBy { it.name }
            .mapNotNull { f ->
                BACKUP_NAME.matchEntire(f.name)?.let { SettingsBackup(f, it.groupValues[1].toLong(), it.groupValues[2] == "auto") }
            }.sortedByDescending { it.atMs }
    }

    /**
     * Saves the current settings. An [auto] backup (before a reset) is skipped, returning null,
     * when the settings are already the defaults: a second reset would otherwise push the
     * good backup out with a copy of the defaults. A backup identical to the newest one returns
     * that one instead of saving a duplicate (its [SettingsBackup.atMs] is older than the call).
     */
    suspend fun backup(auto: Boolean): SettingsBackup? {
        val prefs = context.dataStore.data.first()
        if (auto && readSettings(prefs) == AppSettings()) return null
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val json = encodePrefs(prefs)
            // same as the newest backup (a double tap, or nothing changed): that one stands
            backups().firstOrNull()?.takeIf { runCatching { it.file.readText() == json }.getOrDefault(false) }
                ?.let { return@withContext it }
            backupDir.mkdirs()
            val now = System.currentTimeMillis()
            val f = java.io.File(backupDir, "backup-$now-${if (auto) "auto" else "manual"}.json")
            val tmp = java.io.File(backupDir, "${f.name}.tmp")
            tmp.writeText(json)
            if (!tmp.renameTo(f)) throw IOException("rename failed: ${f.name}")
            // ponytail: best effort; without the storage permission the backup stays on the unit only
            runCatching { f.copyTo(java.io.File(sharedBackupDir.apply { mkdirs() }, f.name), overwrite = true) }
                .onFailure { android.util.Log.w("LexBackup", "no shared copy: $it") }
            backups().drop(KEEP_BACKUPS).forEach { old ->
                java.io.File(backupDir, old.file.name).delete()
                runCatching { java.io.File(sharedBackupDir, old.file.name).delete() }
            }
            SettingsBackup(f, now, auto)
        }
    }

    /** Replaces every setting with the backup's. A file that won't parse throws before anything is cleared. */
    suspend fun restore(b: SettingsBackup) {
        val pairs = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { decodePrefs(b.file.readText()) }
        context.dataStore.edit { p -> p.clear(); pairs.forEach { p += it } }
    }
}

data class SettingsBackup(val file: java.io.File, val atMs: Long, val auto: Boolean)

private const val KEEP_BACKUPS = 3
private val BACKUP_NAME = Regex("""backup-(\d+)-(auto|manual)\.json""")

/** The DataStore map as JSON: [{"k":name,"t":type,"v":value}]. Gson's tree API: no reflection, longs stay exact. */
internal fun encodePrefs(p: Preferences): String {
    val arr = com.google.gson.JsonArray()
    // sorted, so the same settings always give the same text (backup() compares it)
    p.asMap().entries.sortedBy { it.key.name }.forEach { (key, v) ->
        val o = com.google.gson.JsonObject()
        o.addProperty("k", key.name)
        when (v) {
            is Boolean -> { o.addProperty("t", "b"); o.addProperty("v", v) }
            is Int     -> { o.addProperty("t", "i"); o.addProperty("v", v) }
            is Long    -> { o.addProperty("t", "l"); o.addProperty("v", v) }
            is Float   -> { o.addProperty("t", "f"); o.addProperty("v", v) }
            is Double  -> { o.addProperty("t", "d"); o.addProperty("v", v) }
            is String  -> { o.addProperty("t", "s"); o.addProperty("v", v) }
            is Set<*>  -> { o.addProperty("t", "ss"); o.add("v", com.google.gson.JsonArray().apply { v.map { it as String }.sorted().forEach { add(it) } }) }
            else       -> throw IllegalArgumentException("${key.name}: unsupported ${v::class.java}")
        }
        arr.add(o)
    }
    return arr.toString()
}

internal fun decodePrefs(json: String): List<Preferences.Pair<*>> =
    com.google.gson.JsonParser.parseString(json).asJsonArray.map { e ->
        val o = e.asJsonObject
        val k = o["k"].asString
        val v = o["v"]
        when (val t = o["t"].asString) {
            "b"  -> booleanPreferencesKey(k) to v.asBoolean
            "i"  -> intPreferencesKey(k) to v.asInt
            "l"  -> longPreferencesKey(k) to v.asLong
            "f"  -> floatPreferencesKey(k) to v.asFloat
            "d"  -> doublePreferencesKey(k) to v.asDouble
            "s"  -> stringPreferencesKey(k) to v.asString
            "ss" -> stringSetPreferencesKey(k) to v.asJsonArray.map { it.asString }.toSet()
            else -> throw IllegalArgumentException("$k: unknown type $t")
        }
    }

/** Navigate tile favourites as JSON: [{"name":..,"lat":..,"lon":..}]. */
internal fun encodeNavFavourites(list: List<NavFavourite>): String = com.google.gson.Gson().toJson(list)

/** Tree API, so a hand-edited or damaged entry is dropped (not a null name); an unreadable list is empty. */
internal fun decodeNavFavourites(json: String): List<NavFavourite> = runCatching {
    com.google.gson.JsonParser.parseString(json).asJsonArray.mapNotNull { e ->
        runCatching {
            val o = e.asJsonObject
            NavFavourite(o["name"].asString, o["lat"].asDouble, o["lon"].asDouble)
        }.getOrNull()?.takeIf { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }
    }
}.getOrDefault(emptyList())

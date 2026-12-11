package com.openlauncher.app.data


enum class ClockStyle { DIGITAL, ANALOG }
enum class UnitSystem { METRIC, IMPERIAL }
enum class AppFont { SYSTEM, JETBRAINS_MONO, SOURCE_CODE_PRO }
enum class DayNightMode { DARK, LIGHT, AUTO, SYSTEM }
/** DAYTIME follows the launcher's day/night theme state (isDayMode). */
enum class SidebarPosition { LEFT, RIGHT, BOTTOM }
enum class DefaultShortcutIcon {
    NONE,
    // Navigation & vehicle
    RADIO, CAMERA, PHONE, MAP, NAVIGATION, CAR, GAS_STATION, DASHBOARD,
    // Audio & media
    MUSIC, SPEAKER, HEADSET, EQUALIZER, VOLUME_UP,
    // Connectivity
    BLUETOOTH, WIFI,
    // Lighting & climate
    LIGHTBULB, BRIGHTNESS, AC, THERMOSTAT,
    // General utility
    TV, VIDEOCAM, STAR, MESSAGE, TIMER, LOCK, SETTINGS, FAVORITE,
    // Web / location
    GLOBE
}

data class SoundPadConfig(
    val label: String,
    val audioUri: String = "",
    val synthType: String = "BEEP"
)

fun defaultSoundboardPads() = listOf(
    SoundPadConfig("mario_jump",   synthType = "mario_jump"),
    SoundPadConfig("mario_coin",   synthType = "mario_coin"),
    SoundPadConfig("boom",         synthType = "boom"),
    SoundPadConfig("loud_fart",    synthType = "loud_fart"),
    SoundPadConfig("+",            synthType = ""),
    SoundPadConfig("+",            synthType = "")
)

/** A Navigate-tile favourite ("+ Add" slot): a tap starts a route there in OsmAnd+. */
data class NavFavourite(val name: String, val lat: Double, val lon: Double)

data class ShortcutConfig(
    val packageName: String = "",
    val label: String = "",
    val isDefault: Boolean = false,
    val defaultIcon: DefaultShortcutIcon = DefaultShortcutIcon.NONE,
    // null = native app icon; non-null = override with this vector icon
    val customIconOverride: DefaultShortcutIcon? = null
)

/** Home grid sizes the user can pick, "<cols>x<rows>". */
val HOME_GRID_OPTIONS = listOf("2x2", "3x2", "4x2", "3x3", "4x3")
const val DEFAULT_HOME_GRID = "3x2"

val AppSettings.gridCols: Int get() = homeGrid.substringBefore('x').toInt()
val AppSettings.gridRows: Int get() = homeGrid.substringAfter('x').toInt()

data class WidgetConfig(
    val id: String,          // "CLOCK" | "WEATHER" | "TELEMETRY" | "NOW_PLAYING"
    val gridX: Int,          // column 0..(gridCols-1)
    val gridY: Int,          // row    0..(gridRows-1)
    val spanX: Int = 1,
    val spanY: Int = 1,
    val enabled: Boolean = true
)

/** The style showing now: by day the day style if one is set, otherwise the one style. */
fun AppSettings.styleFor(day: Boolean) = if (day) dayStylePreset ?: stylePreset else stylePreset

data class AppSettings(
    val vehicleName: String = "MY CAR",
    // Owner 2026-12-10: one Style preset replaces accent / background / gradient / font colour
    val stylePreset: com.openlauncher.app.ui.theme.StylePreset = com.openlauncher.app.ui.theme.StylePreset.BLACK,
    // Owner 2026-12-11: optional own style by day; null = same as stylePreset (day and night)
    val dayStylePreset: com.openlauncher.app.ui.theme.StylePreset? = null,
    val wallpaperUri: String = "",
    val fontBold: Boolean = false,
    val textScale: Float = 1.0f,
    val uiScale: Float = 1.0f,
    val clockStyle: ClockStyle = ClockStyle.DIGITAL,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val appFont: AppFont = AppFont.JETBRAINS_MONO,
    val showWeather: Boolean = true,
    val showClock: Boolean = true,
    val showTelemetry: Boolean = true,
    val showNowPlaying: Boolean = true,
    val shortcuts: List<ShortcutConfig> = defaultShortcuts(),
    val widgetLayout: List<WidgetConfig> = defaultWidgetLayout(),
    // One of HOME_GRID_OPTIONS (SettingsRepository drops anything else)
    val homeGrid: String = DEFAULT_HOME_GRID,
    val carPlayPackage: String = "",
    val androidAutoPackage: String = "",
    val wallpaperDim: Float = 0.55f,
    val sidebarPosition: SidebarPosition = SidebarPosition.LEFT,
    val bottomBarShortcutsRight: Boolean = false,
    val showAltimeter: Boolean = false,
    val showSpeedometer: Boolean = false,
    val dayNightMode: DayNightMode = DayNightMode.DARK,
    val showPip: Boolean = false,
    val pipAppPackage: String = "",
    // Head unit's radio app — mirrored & controlled via its MediaSession
    val radioPackage: String = "",
    val onboardingCompleted: Boolean = false,
    val showVitals: Boolean = false,
    val showTripTracker: Boolean = false,
    val compassOffset: Float = 0f,
    val showSoundboard: Boolean = false,
    val soundboardPads: List<SoundPadConfig> = defaultSoundboardPads(),
    val vitalsAsBars: Boolean = false,
    val speedometerDigitalOnly: Boolean = false,
    val showSystemBars: Boolean = false,
    // Dim layer over the launcher per day/night theme, 0..70 % (owner 2026-12-10: the old window brightness
    // drove TopWay's backlight to 0 and back; this never touches the backlight)
    val dayDim: Int = 0,
    val nightDim: Int = 0,
    val use24HourClock: Boolean = true,
    // Power icon on Home: TopWay's own screen-off (util/TwCommand). Replaced Keep Screen On.
    val showScreenOffButton: Boolean = true,
    // App opened by tapping the compass widget; empty = first installed known GPS app
    val compassAppPackage: String = "",
    // Experimental: read band/frequency/station from TopWay firmware (TWUtil), read-only
    val readTopwayRadio: Boolean = false,
    // Now Playing: cover art looked up online (util/AlbumArt) when the player sends none
    val lookupAlbumArt: Boolean = true,
    // Header logo before the vehicle name: a copy in the launcher's own storage; "" = none
    val headerLogoPath: String = "",
    // Diagnostics: logcat to <filesDir>/logs (util/Diagnostics)
    val recordLogs: Boolean = false,
    // Diagnostics: Termux records every app's log to the stick (log-start.sh via RUN_COMMAND)
    val systemLogs: Boolean = false,
    // Back acts as Home in these apps (BackKeyService), so players aren't closed
    val backAsHomeApps: Set<String> = setOf("com.tw.music", "com.tw.radio", "com.tw.bt"),
    // Navigate tile favourites, in slot order (nav/OsmAnd.navigate)
    val navFavourites: List<NavFavourite> = emptyList(),
    // NAV-9: corner square over OsmAnd+ (nav/CornerOverlay); needs Display over other apps
    val cornerOverOsmand: Boolean = false
)

/** The Navigate tile has no show flag: it is on the grid exactly while its layout entry is enabled (withWidgetShown). */
val AppSettings.showNavigate: Boolean get() = widgetLayout.any { it.id == "NAVIGATE" && it.enabled }

fun defaultShortcuts() = listOf(
    ShortcutConfig(label = "Radio", isDefault = true, defaultIcon = DefaultShortcutIcon.RADIO),
    ShortcutConfig(label = "Camera", isDefault = true, defaultIcon = DefaultShortcutIcon.CAMERA),
    ShortcutConfig(label = "Music", isDefault = true, defaultIcon = DefaultShortcutIcon.MUSIC),
    ShortcutConfig(label = "Phone", isDefault = true, defaultIcon = DefaultShortcutIcon.PHONE)
)

fun defaultWidgetLayout() = listOf(
    WidgetConfig("CLOCK",       gridX = 0, gridY = 0, spanX = 1, spanY = 1),
    WidgetConfig("WEATHER",     gridX = 1, gridY = 0, spanX = 1, spanY = 1),
    WidgetConfig("TELEMETRY",   gridX = 2, gridY = 0, spanX = 1, spanY = 2),
    WidgetConfig("NOW_PLAYING", gridX = 0, gridY = 1, spanX = 2, spanY = 1)
)

fun AppSettings.activeWidgetIds(): Set<String> = buildSet {
    if (showClock) add("CLOCK")
    if (showWeather) add("WEATHER")
    if (showNowPlaying) add("NOW_PLAYING")
    if (showTelemetry) add("TELEMETRY")
    if (showAltimeter) add("ALTIMETER")
    if (showSpeedometer) add("SPEEDOMETER")
    if (showVitals) add("VITALS")
    if (showTripTracker) add("TRIP_TRACKER")
    if (showSoundboard) add("SOUNDBOARD")
    if (showNavigate) add("NAVIGATE")
}

/**
 * Moves [movingId] to ([targetX], [targetY]) and pushes any displaced widgets to the
 * first available free cell, cascading until all conflicts are resolved.
 * Returns null if a displaced widget cannot fit.
 * Operates only on the supplied [layout] list — callers should pass only active/enabled widgets.
 */
fun computeWidgetMove(
    layout: List<WidgetConfig>,
    movingId: String,
    targetX: Int,
    targetY: Int,
    cols: Int,
    rows: Int
): List<WidgetConfig>? {
    val moving = layout.find { it.id == movingId } ?: return null
    val placed = moving.copy(
        gridX = targetX.coerceIn(0, cols - moving.spanX),
        gridY = targetY.coerceIn(0, rows - moving.spanY)
    )

    val others  = layout.filter { it.id != movingId }
    val result  = mutableListOf(placed)
    val occupied = buildOccupied(result).toMutableSet()

    // Stable widgets that don't conflict go first; displaced ones are pushed afterwards
    val (stable, displaced) = others.partition { w -> result.none { widgetsOverlap(it, w) } }

    for (w in stable) {
        result.add(w)
        for (dx in 0 until w.spanX) for (dy in 0 until w.spanY) occupied.add(w.gridX + dx to w.gridY + dy)
    }

    for (w in displaced) {
        // Swap first: the displaced widget takes the mover's old spot if it fits there,
        // so dropping A on B swaps them instead of B jumping to the first free cell.
        val swap = (moving.gridX to moving.gridY).takeIf { (x, y) ->
            x + w.spanX <= cols && y + w.spanY <= rows &&
                (0 until w.spanX).all { dx -> (0 until w.spanY).all { dy -> (x + dx to y + dy) !in occupied } }
        }
        val pos = swap ?: firstFreeGridPos(w.spanX, w.spanY, occupied, cols, rows) ?: return null
        val resolved = w.copy(gridX = pos.first, gridY = pos.second)
        result.add(resolved)
        for (dx in 0 until resolved.spanX) for (dy in 0 until resolved.spanY) occupied.add(resolved.gridX + dx to resolved.gridY + dy)
    }

    return result
}

private fun buildOccupied(widgets: List<WidgetConfig>) = buildSet<Pair<Int, Int>> {
    widgets.forEach { w -> for (dx in 0 until w.spanX) for (dy in 0 until w.spanY) add(w.gridX + dx to w.gridY + dy) }
}

private fun widgetsOverlap(a: WidgetConfig, b: WidgetConfig): Boolean =
    a.gridX < b.gridX + b.spanX && a.gridX + a.spanX > b.gridX &&
    a.gridY < b.gridY + b.spanY && a.gridY + a.spanY > b.gridY

fun firstFreeGridPos(spanX: Int, spanY: Int, occupied: Set<Pair<Int, Int>>, cols: Int, rows: Int): Pair<Int, Int>? {
    for (row in 0 until rows) for (col in 0 until cols) {
        if (col + spanX > cols || row + spanY > rows) continue
        if ((0 until spanX).all { dx -> (0 until spanY).all { dy -> (col + dx to row + dy) !in occupied } })
            return col to row
    }
    return null
}

/**
 * Re-flows [layout] into a [cols]×[rows] grid. Active widgets (enabled and in [activeIds]),
 * row-major by old position: clamp span and position to the grid; keep that spot if free,
 * else first free spot at the clamped size, else first free 1×1, else drop it.
 * Inactive entries are only clamped. Returns the new layout and the ids that didn't fit.
 */
fun reflowLayout(
    layout: List<WidgetConfig>,
    activeIds: Set<String>,
    cols: Int,
    rows: Int
): Pair<List<WidgetConfig>, List<String>> {
    fun clamp(w: WidgetConfig): WidgetConfig {
        val sx = w.spanX.coerceIn(1, cols)
        val sy = w.spanY.coerceIn(1, rows)
        return w.copy(spanX = sx, spanY = sy, gridX = w.gridX.coerceIn(0, cols - sx), gridY = w.gridY.coerceIn(0, rows - sy))
    }
    val (active, inactive) = layout.partition { it.enabled && it.id in activeIds }
    val placed = mutableListOf<WidgetConfig>()
    val removed = mutableListOf<String>()
    val occupied = mutableSetOf<Pair<Int, Int>>()
    for (orig in active.sortedWith(compareBy({ it.gridY }, { it.gridX }))) {
        val w = clamp(orig)
        val keep = (0 until w.spanX).all { dx -> (0 until w.spanY).all { dy -> (w.gridX + dx to w.gridY + dy) !in occupied } }
        val resolved = when {
            keep -> w
            else -> firstFreeGridPos(w.spanX, w.spanY, occupied, cols, rows)?.let { w.copy(gridX = it.first, gridY = it.second) }
                ?: firstFreeGridPos(1, 1, occupied, cols, rows)?.let { w.copy(gridX = it.first, gridY = it.second, spanX = 1, spanY = 1) }
        }
        if (resolved == null) { removed += w.id; placed += w; continue }
        placed += resolved
        occupied += buildOccupied(listOf(resolved))
    }
    return (placed + inactive.map(::clamp)) to removed
}

/** Darkest the launcher's dim layer goes: the screen always stays readable. */
const val MAX_DIM = 70

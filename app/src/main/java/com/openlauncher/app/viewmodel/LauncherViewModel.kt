package com.openlauncher.app.viewmodel

import android.app.Application
import android.content.Context
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openlauncher.app.data.AppSettings
import com.openlauncher.app.data.DayNightMode
import com.openlauncher.app.data.DefaultShortcutIcon
import com.openlauncher.app.data.SettingsRepository
import com.openlauncher.app.data.ShortcutConfig
import com.openlauncher.app.data.SoundPadConfig
import com.openlauncher.app.data.WeatherApi
import com.openlauncher.app.data.activeWidgetIds
import com.openlauncher.app.data.computeWidgetMove
import com.openlauncher.app.data.firstFreeGridPos
import com.openlauncher.app.data.gridCols
import com.openlauncher.app.data.gridRows
import com.openlauncher.app.data.reflowLayout
import com.openlauncher.app.data.defaultShortcuts
import com.openlauncher.app.util.SunriseSunset
import com.openlauncher.app.model.AppInfo
import com.openlauncher.app.model.NavDestination
import com.openlauncher.app.model.NowPlayingState
import com.openlauncher.app.model.WeatherState
import com.openlauncher.app.service.MediaListenerService
import com.openlauncher.app.util.LocationCompassManager
import com.openlauncher.app.util.LocationData
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.withLock

class LauncherViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepo = SettingsRepository(application)
    private val locationMgr  = LocationCompassManager(application)

    // ── Settings ──────────────────────────────────────────────────────────────
    private val _settingsLoaded = MutableStateFlow(false)
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .onEach { _settingsLoaded.value = true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    fun updateSettings(block: AppSettings.() -> AppSettings) {
        viewModelScope.launch { settingsRepo.updateSettings { it.block() } }
    }

    // ── Settings backups (Settings › Backup) ──────────────────────────────────
    private val _backups = MutableStateFlow<List<com.openlauncher.app.data.SettingsBackup>>(emptyList())
    val backups: StateFlow<List<com.openlauncher.app.data.SettingsBackup>> = _backups
    init { viewModelScope.launch { _backups.value = settingsRepo.backups() } }

    fun backupSettings() {
        viewModelScope.launch {
            val t0 = System.currentTimeMillis()
            runCatching { settingsRepo.backup(auto = false) }
                .onSuccess { b -> toast(if (b != null && b.atMs < t0) "Already backed up" else "Settings backed up") }
                .onFailure { android.util.Log.w("LexBackup", "backup failed: $it"); toast("Backup failed") }
            _backups.value = settingsRepo.backups()
        }
    }

    /** Backs up first; if that fails nothing is reset (the backup is the point). */
    fun resetSettings() {
        viewModelScope.launch {
            val saved = runCatching { settingsRepo.backup(auto = true) }.getOrElse {
                android.util.Log.w("LexBackup", "backup before reset failed: $it")
                toast("Backup failed, settings not reset")
                return@launch
            }
            settingsRepo.resetToDefaults()
            _backups.value = settingsRepo.backups()
            toast(if (saved != null) "Settings reset · backup saved" else "Settings reset")
        }
    }

    fun restoreSettings(b: com.openlauncher.app.data.SettingsBackup) {
        viewModelScope.launch {
            runCatching { settingsRepo.restore(b) }
                .onSuccess { toast("Settings restored") }
                .onFailure { android.util.Log.w("LexBackup", "restore ${b.file.name} failed: $it"); toast("Couldn't read that backup") }
        }
    }

    // ── Navigation ────────────────────────────────────────────────────────────
    private val _nav = MutableStateFlow(NavDestination.HOME)
    val nav: StateFlow<NavDestination> = _nav

    fun navigate(dest: NavDestination) { _nav.value = dest }

    // ── Shortcut picker ───────────────────────────────────────────────────────
    // Home-screen quick toggle: pauses keep-screen-on for this session only (not persisted)

    private val _shortcutPickerSlot = MutableStateFlow<Int?>(null)
    val shortcutPickerSlot: StateFlow<Int?> = _shortcutPickerSlot

    fun startShortcutPicker(slot: Int) {
        _shortcutPickerSlot.value = slot
        _nav.value = NavDestination.APP_LIBRARY
    }

    fun assignShortcut(slot: Int, app: AppInfo) {
        updateSettings {
            copy(shortcuts = shortcuts.toMutableList().also { list ->
                while (list.size <= slot) list.add(ShortcutConfig())
                list[slot] = ShortcutConfig(packageName = app.packageName, label = app.appName)
            })
        }
        _shortcutPickerSlot.value = null
        _nav.value = NavDestination.HOME
    }

    fun removeShortcut(slot: Int) {
        updateSettings {
            copy(shortcuts = shortcuts.toMutableList().also { list ->
                if (slot in list.indices) {
                    list[slot] = defaultShortcuts().getOrNull(slot) ?: ShortcutConfig()
                }
            })
        }
    }

    fun reorderShortcut(from: Int, to: Int) {
        updateSettings {
            copy(shortcuts = shortcuts.toMutableList().also { list ->
                val item = list.removeAt(from)
                list.add(to.coerceIn(0, list.size), item)
            })
        }
    }

    fun setShortcutIcon(slot: Int, icon: DefaultShortcutIcon?) {
        updateSettings {
            copy(shortcuts = shortcuts.toMutableList().also { list ->
                if (slot in list.indices) list[slot] = list[slot].copy(customIconOverride = icon)
            })
        }
    }

    fun cancelShortcutPicker() {
        _shortcutPickerSlot.value = null
    }

    // ── CarPlay / Android Auto picker ─────────────────────────────────────────
    // Apps for the unassigned default sidebar slots and the compass tap, first installed wins.
    // ponytail: fixed lists for the TopWay IS250 unit (+ szchoiceway radio upstream supports);
    // a slot the user assigns always overrides these.
    private val defaultSlotApps = mapOf(
        DefaultShortcutIcon.RADIO to listOf("com.tw.radio", "com.szchoiceway.radio"),
        DefaultShortcutIcon.MUSIC to listOf("com.tw.music"),
        DefaultShortcutIcon.PHONE to listOf("com.tw.bt")
    )
    private val knownGpsApps = listOf(
        "com.android.gpstest.osmdroid", "com.android.gpstest",   // GPSTest (F-Droid, Play)
        "com.androits.gps.test.pro", "com.androits.gps.test.free",
        "com.chartcross.gpstest", "com.eclipsim.gpsstatus2"
    )

    fun defaultAppFor(icon: DefaultShortcutIcon): String {
        if (icon == DefaultShortcutIcon.RADIO && settings.value.radioPackage.isNotEmpty()) return settings.value.radioPackage
        return defaultSlotApps[icon].orEmpty().firstOrNull { packageInstalled(it) }.orEmpty()
    }

    /** Compass tap: the assigned app, else a known GPS app, else ask which app to use. */
    fun openCompassApp() {
        val pkg = settings.value.compassAppPackage.ifEmpty { knownGpsApps.firstOrNull { packageInstalled(it) }.orEmpty() }
        if (pkg.isNotEmpty()) launchApp(pkg) else startCompassPicker()
    }

    /** Weather tap: the unit's weather app (DoFun Weather on the TopWay unit). */
    fun openWeatherApp() {
        listOf(com.openlauncher.app.util.DofunWeather.PACKAGE).firstOrNull { packageInstalled(it) }?.let { launchApp(it) }
    }

    fun clearCompassApp() = updateSettings { copy(compassAppPackage = "") }

    enum class AppPickerTarget { CARPLAY, ANDROID_AUTO, PIP, RADIO, COMPASS }

    private val _appPickerTarget = MutableStateFlow<AppPickerTarget?>(null)
    val carPlayPickerActive: StateFlow<Boolean> = MutableStateFlow(false) // kept for compat
    val appPickerTarget: StateFlow<AppPickerTarget?> = _appPickerTarget

    fun startCarPlayPicker() {
        _appPickerTarget.value = AppPickerTarget.CARPLAY
        _nav.value = NavDestination.APP_LIBRARY
    }

    fun startAndroidAutoPicker() {
        _appPickerTarget.value = AppPickerTarget.ANDROID_AUTO
        _nav.value = NavDestination.APP_LIBRARY
    }

    fun startPipPicker() {
        _appPickerTarget.value = AppPickerTarget.PIP
        _nav.value = NavDestination.APP_LIBRARY
    }

    fun startRadioPicker() {
        _appPickerTarget.value = AppPickerTarget.RADIO
        _nav.value = NavDestination.APP_LIBRARY
    }

    fun startCompassPicker() {
        _appPickerTarget.value = AppPickerTarget.COMPASS
        _nav.value = NavDestination.APP_LIBRARY
    }

    fun assignPickerApp(app: AppInfo) {
        when (_appPickerTarget.value) {
            AppPickerTarget.CARPLAY      -> updateSettings { copy(carPlayPackage = app.packageName) }
            AppPickerTarget.ANDROID_AUTO -> updateSettings { copy(androidAutoPackage = app.packageName) }
            AppPickerTarget.PIP          -> updateSettings { copy(pipAppPackage = app.packageName) }
            AppPickerTarget.RADIO        -> updateSettings { copy(radioPackage = app.packageName) }
            AppPickerTarget.COMPASS      -> updateSettings { copy(compassAppPackage = app.packageName) }
            null -> {}
        }
        _appPickerTarget.value = null
        _nav.value = NavDestination.HOME
    }

    fun clearCarPlayApp()      { updateSettings { copy(carPlayPackage = "") } }
    fun clearAndroidAutoApp()  { updateSettings { copy(androidAutoPackage = "") } }
    fun clearPipApp()          { updateSettings { copy(pipAppPackage = "") } }
    fun clearRadioApp()        { updateSettings { copy(radioPackage = "") } }

    /** New layout with [id] resized, or null if it doesn't fit (neighbours can't be pushed aside). */
    private fun AppSettings.resizedLayout(id: String, spanX: Int, spanY: Int): List<com.openlauncher.app.data.WidgetConfig>? {
        val resized = widgetLayout.map { w ->
            if (w.id == id) w.copy(
                spanX = spanX.coerceIn(1, gridCols - w.gridX),
                spanY = spanY.coerceIn(1, gridRows - w.gridY)
            ) else w
        }
        // Re-run collision resolution so enlarging a widget pushes neighbors
        // aside instead of stacking on top of them
        val activeIds = activeWidgetIds()
        val active    = resized.filter { it.enabled && it.id in activeIds }
        val inactive  = resized.filter { !it.enabled || it.id !in activeIds }
        val target    = active.find { it.id == id } ?: return resized
        return computeWidgetMove(active, id, target.gridX, target.gridY, gridCols, gridRows)?.plus(inactive)
    }

    /** New layout with [id] moved to (gridX, gridY), or null if it doesn't fit there. */
    private fun AppSettings.movedLayout(id: String, gridX: Int, gridY: Int): List<com.openlauncher.app.data.WidgetConfig>? {
        val activeIds = activeWidgetIds()
        val active   = widgetLayout.filter { it.enabled && it.id in activeIds }
        val inactive = widgetLayout.filter { !it.enabled || it.id !in activeIds }
        return computeWidgetMove(active, id, gridX, gridY, gridCols, gridRows)?.plus(inactive)
    }

    // Layout changes that can't fit used to be dropped silently; say why instead.
    private fun toast(msg: String) = Toast.makeText(getApplication(), msg, Toast.LENGTH_LONG).show()

    fun updateWidgetConfig(id: String, spanX: Int, spanY: Int) {
        if (settings.value.resizedLayout(id, spanX, spanY) == null) {
            toast("No room for that size — shrink or remove another widget first")
            return
        }
        updateSettings { resizedLayout(id, spanX, spanY)?.let { copy(widgetLayout = it) } ?: this }
    }

    fun moveWidgetConfig(id: String, gridX: Int, gridY: Int) {
        if (settings.value.movedLayout(id, gridX, gridY) == null) {
            toast("Doesn't fit there — the tiles it would push can't be placed anywhere")
            return
        }
        updateSettings { movedLayout(id, gridX, gridY)?.let { copy(widgetLayout = it) } ?: this }
    }

    fun addWidget(id: String) {
        // A full grid no longer auto-shrinks the biggest widget (it silently shrank
        // Now Playing and never grew it back): the user chooses what to shrink or remove.
        if (settings.value.let { s -> freeCellIn(s.widgetLayout, s.activeWidgetIds(), s.gridCols, s.gridRows) } == null) {
            toast("All cells are full — shrink or remove a widget first")
            return
        }
        updateSettings {
            val activeIds = activeWidgetIds()
            val layout    = widgetLayout
            val cell_     = freeCellIn(layout, activeIds, gridCols, gridRows) ?: return@updateSettings this

            val withShow = withWidgetShown(id, true)
            val idx       = layout.indexOfFirst { it.id == id }
            val newLayout = if (idx >= 0) layout.toMutableList().also { list ->
                val w = list[idx]
                // Try to keep the widget's previous span; if no free area fits it,
                // fall back to 1×1 at the free cell so it can't overlap neighbors
                val area = if (w.spanX > 1 || w.spanY > 1) freeAreaIn(layout, activeIds, w.spanX, w.spanY, gridCols, gridRows) else null
                list[idx] = if (area != null)
                    w.copy(enabled = true, gridX = area.first, gridY = area.second)
                else
                    w.copy(enabled = true, gridX = cell_.first, gridY = cell_.second, spanX = 1, spanY = 1)
            } else {
                layout + com.openlauncher.app.data.WidgetConfig(id, cell_.first, cell_.second)
            }
            withShow.copy(widgetLayout = newLayout)
        }
    }

    fun removeWidget(id: String) = updateSettings { withWidgetShown(id, false) }

    private fun AppSettings.withWidgetShown(id: String, on: Boolean): AppSettings = when (id) {
        "CLOCK"       -> copy(showClock = on)
        "WEATHER"     -> copy(showWeather = on)
        "NOW_PLAYING" -> copy(showNowPlaying = on)
        "TELEMETRY"   -> copy(showTelemetry = on)
        "ALTIMETER"   -> copy(showAltimeter = on)
        "SPEEDOMETER" -> copy(showSpeedometer = on)
        "VITALS"      -> copy(showVitals = on)
        "TRIP_TRACKER" -> copy(showTripTracker = on)
        "SOUNDBOARD"  -> copy(showSoundboard = on)
        "NAVIGATE"    -> copy(widgetLayout = widgetLayout.map { if (it.id == id) it.copy(enabled = on) else it })  // no show flag: AppSettings.showNavigate
        else          -> this
    }

    /** Switch the Home grid ("<cols>x<rows>") and re-flow widgets into it in the same write. */
    fun setHomeGrid(grid: String) {
        if (grid == settings.value.homeGrid) return
        viewModelScope.launch {
            var removed = emptyList<String>()
            settingsRepo.updateSettings { s ->
                val next = s.copy(homeGrid = grid)
                val (layout, gone) = reflowLayout(s.widgetLayout, s.activeWidgetIds(), next.gridCols, next.gridRows)
                removed = gone
                gone.fold(next.copy(widgetLayout = layout)) { acc, id -> acc.withWidgetShown(id, false) }
            }
            if (removed.isNotEmpty()) {
                val names = removed.joinToString(", ") { it.replace('_', ' ') }
                toast("Removed $names — no room in ${grid.replace('x', '×')}")
            }
        }
    }

    fun updateSoundboardPad(index: Int, pad: SoundPadConfig) {
        updateSettings {
            // Persisted lists from older versions may be shorter than the 6 pads
            // the widget displays — pad before assigning to avoid IndexOutOfBounds
            val padded = soundboardPads.toMutableList()
            while (padded.size <= index) padded.add(SoundPadConfig("+", synthType = ""))
            padded[index] = pad
            copy(soundboardPads = padded)
        }
    }

    private fun freeCellIn(
        layout: List<com.openlauncher.app.data.WidgetConfig>,
        activeIds: Set<String>,
        cols: Int,
        rows: Int
    ): Pair<Int, Int>? = freeAreaIn(layout, activeIds, 1, 1, cols, rows)

    private fun freeAreaIn(
        layout: List<com.openlauncher.app.data.WidgetConfig>,
        activeIds: Set<String>,
        spanX: Int,
        spanY: Int,
        cols: Int,
        rows: Int
    ): Pair<Int, Int>? {
        val occupied = buildSet<Pair<Int, Int>> {
            layout.filter { it.enabled && it.id in activeIds }.forEach { w ->
                for (dx in 0 until w.spanX) for (dy in 0 until w.spanY) add(w.gridX + dx to w.gridY + dy)
            }
        }
        return firstFreeGridPos(spanX, spanY, occupied, cols, rows)
    }

    fun cancelCarPlayPicker() {
        _appPickerTarget.value = null
    }

    // ── Rearrange mode ────────────────────────────────────────────────────────
    private val _rearrangeMode = MutableStateFlow(false)
    val rearrangeMode: StateFlow<Boolean> = _rearrangeMode

    fun toggleRearrangeMode() { _rearrangeMode.value = !_rearrangeMode.value }
    fun exitRearrangeMode()   { _rearrangeMode.value = false }

    // ── Installed apps ────────────────────────────────────────────────────────
    private val _apps = MutableStateFlow<List<AppInfo>>(emptyList())
    val apps: StateFlow<List<AppInfo>> = _apps

    private val _appsLoading = MutableStateFlow(false)
    val appsLoading: StateFlow<Boolean> = _appsLoading

    fun loadInstalledApps() {
        if (_appsLoading.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _appsLoading.value = true
            val pm = getApplication<Application>().packageManager

            // Packages with a home-screen icon — the set a normal app drawer shows. Vendor
            // services can expose a hidden ACTION_MAIN screen (e.g. TopWay's TWCore), which
            // launchApp() can open but which shouldn't clutter the library.
            val withIcon = pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
            ).map { it.activityInfo.packageName }.toSet()

            // Use getInstalledApplications — same source Android Settings uses,
            // catches apps with no launcher/ACTION_MAIN activity (e.g. CarPlay companions)
            _apps.value = pm.getInstalledApplications(0)
                .mapNotNull { appInfo ->
                    try {
                        val label = pm.getApplicationLabel(appInfo).toString()
                        if (label.isBlank()) return@mapNotNull null
                        val inFirmware = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                        // Head units install their car apps silently (TopWay's carchoose runs
                        // `pm install -r` as the system user), which records no installer. Apps
                        // installed through the install prompt or a store record one.
                        @Suppress("DEPRECATION")
                        val installer = runCatching { pm.getInstallerPackageName(appInfo.packageName) }.getOrNull()
                        AppInfo(
                            packageName = appInfo.packageName,
                            appName     = label,
                            icon        = pm.getApplicationIcon(appInfo),
                            isSystemApp     = inFirmware || installer == null,
                            hasLauncherIcon = appInfo.packageName in withIcon
                        )
                    } catch (_: Exception) { null }
                }
                .distinctBy { it.packageName }
                .sortedBy { it.appName }
            _appsLoading.value = false
        }
    }

    /** Try standard launch intent first; fall back to first startable ACTION_MAIN activity in package. */
    private fun resolveLaunchIntent(pm: PackageManager, packageName: String): Intent? {
        val self = getApplication<Application>().packageName
        return pm.getLaunchIntentForPackage(packageName)
            ?: pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).setPackage(packageName), 0
            ).firstOrNull {
                // Skip activities we can't start (vendor/system-only ones on head units)
                val ai = it.activityInfo
                ai.exported && ai.enabled &&
                    (ai.permission == null ||
                        pm.checkPermission(ai.permission, self) == PackageManager.PERMISSION_GRANTED)
            }?.activityInfo?.let { ai ->
                Intent(Intent.ACTION_MAIN).apply {
                    setClassName(ai.packageName, ai.name)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
    }

    fun launchApp(packageName: String) {
        val app = getApplication<Application>()
        val intent = resolveLaunchIntent(app.packageManager, packageName)
        if (intent != null) {
            try {
                app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
                // Package can disappear after the app list was loaded
            } catch (_: SecurityException) {
                // Some vendor activities are restricted to system apps
            }
        }
        Toast.makeText(app, "This app cannot be opened", Toast.LENGTH_SHORT).show()
    }

    // ── Now Playing ───────────────────────────────────────────────────────────
    // Cover art looked up online (util/AlbumArt) for a song whose player sent none, e.g.
    // com.tw.bt, which only passes title/artist/album/length. Keyed so it never sticks to the next song.
    private val lookedUpArt = MutableStateFlow<Pair<String, android.graphics.Bitmap>?>(null)
    private fun artKey(np: NowPlayingState?): String? =
        np?.takeIf { it.albumArt == null && it.artUri == null && it.artist.isNotBlank() && it.title != "Unknown" }
            ?.let { "${it.artist}\n${it.title}" }

    val nowPlaying: StateFlow<NowPlayingState?> = combine(MediaListenerService.nowPlaying, lookedUpArt) { np, art ->
        if (np != null && art != null && artKey(np) == art.first) np.copy(albumArt = art.second) else np
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // TopWay Music's media session ignores transport controls (it only sets a callback
    // when a vendor property is on, which it isn't on the IS250 unit). Its MusicService
    // takes these broadcasts instead: com.tw.music.action.{pp,next,prev}.
    private fun topwayMusicCommand(cmd: String): Boolean {
        if (nowPlaying.value?.controller?.packageName != "com.tw.music") return false
        getApplication<Application>().sendBroadcast(
            Intent("com.tw.music.action.$cmd").setPackage("com.tw.music")
        )
        return true
    }

    // com.tw.bt ignores media keys/sessions; TopWay's command service relays to its own buttons
    private fun topwayBtCommand(code: Int): Boolean {
        if (nowPlaying.value?.controller?.packageName != "com.tw.bt") return false
        com.openlauncher.app.util.TwCommand.send(getApplication(), code) {}
        return true
    }

    fun playPause() {
        if (topwayMusicCommand("pp") || topwayBtCommand(com.openlauncher.app.util.TwCommand.BT_PLAY_PAUSE)) return
        nowPlaying.value?.controller?.also { ctrl ->
            val state = ctrl.playbackState?.state
            if (state == android.media.session.PlaybackState.STATE_PLAYING)
                ctrl.transportControls?.pause()
            else
                ctrl.transportControls?.play()
        }
    }

    fun skipNext() { if (!topwayMusicCommand("next") && !topwayBtCommand(com.openlauncher.app.util.TwCommand.BT_NEXT)) nowPlaying.value?.controller?.transportControls?.skipToNext() }
    fun skipPrev() { if (!topwayMusicCommand("prev") && !topwayBtCommand(com.openlauncher.app.util.TwCommand.BT_PREV)) nowPlaying.value?.controller?.transportControls?.skipToPrevious() }

    // ── Weather ───────────────────────────────────────────────────────────────
    private val _weather = MutableStateFlow<WeatherState?>(null)
    val weather: StateFlow<WeatherState?> = _weather

    private val _weatherError = MutableStateFlow<String?>(null)
    val weatherError: StateFlow<String?> = _weatherError

    private var weatherJob: Job? = null
    @Volatile private var weatherOkMs = 0L

    fun fetchWeather(lat: Double, lon: Double, metric: Boolean) {
        weatherJob?.cancel()
        weatherJob = viewModelScope.launch {
            try {
                // Always request celsius — the state stores celsius and the widget
                // converts for display, so requesting fahrenheit just round-tripped
                // the value through two lossy conversions
                val resp = WeatherApi.service.getForecast(lat, lon, temperatureUnit = "celsius")
                resp.currentWeather?.let { cw ->
                    _weather.value = WeatherState(
                        temperatureCelsius = cw.temperature,
                        weatherCode       = cw.weathercode,
                        windspeedKmh      = cw.windspeed,
                        isDay             = cw.isDay == 1
                    )
                    weatherOkMs = System.currentTimeMillis()
                    android.util.Log.i("LexWeather", "ok ${cw.temperature}C code=${cw.weathercode}")
                }
                _weatherError.value = null
            } catch (e: Exception) {
                _weatherError.value = e.message
                if (e !is CancellationException) android.util.Log.w("LexWeather", "fetch failed: $e")
            }
        }
    }

    // ── Location & Compass ────────────────────────────────────────────────────
    val location: StateFlow<LocationData?> = locationMgr.location
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val compassBearing: StateFlow<Float> = locationMgr.bearing
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0f)

    // Re-evaluated every minute: a parked car produces no location updates
    // (minDistance filters), so AUTO mode must also flip on time alone.
    private val minuteTicker = flow { while (true) { emit(Unit); delay(60_000L) } }

    val isDayMode: StateFlow<Boolean> = combine(settings, locationMgr.location, minuteTicker) { s, loc, _ ->
        when (s.dayNightMode) {
            DayNightMode.DARK   -> false
            DayNightMode.LIGHT  -> true
            DayNightMode.AUTO   -> if (loc != null) SunriseSunset.isDay(loc.latitude, loc.longitude) else false
            DayNightMode.SYSTEM -> false // placeholder — overridden in MainActivity via isSystemInDarkTheme()
        }
    }.distinctUntilChanged().onEach { android.util.Log.i("LexTheme", "day=$it mode=${settings.value.dayNightMode}") }
    // Eagerly, not WhileSubscribed: the UI only subscribes after its first composition, so that frame read the
    // stale `false`. After an install the Back-key service has already loaded the settings, so that first
    // composition is the full home screen, drawn dark, and on freshly installed code it took seconds to redo.
    .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun startLocationUpdates() = locationMgr.start()
    fun stopLocationUpdates()  = locationMgr.stop()

    // ── Connectivity ──────────────────────────────────────────────────────────
    private val _isWifi = MutableStateFlow(false)
    private val _isData = MutableStateFlow(false)
    val isWifi: StateFlow<Boolean> = _isWifi
    val isData: StateFlow<Boolean> = _isData

    fun refreshMedia() {
        MediaListenerService.requestRefresh()
    }

    // ── Radio ─────────────────────────────────────────────────────────────────
    // Android has no public FM tuner API (the Broadcast Radio HAL is @SystemApi),
    // so the radio widget mirrors the unit's real tuner through two backends:
    //   1. szchoiceway MCU units — Settings.Global JSON + canbus broadcasts.
    //      Full control: seek, band switching, direct frequency tuning.
    //   2. Any other unit — the vendor radio app's MediaSession. Frequency and
    //      station are parsed from session metadata; seek maps to skip next/prev
    //      (how steering-wheel keys drive these apps). No direct tuning.
    data class HardwareRadioState(
        val band: String,
        val freq: String,
        val stationName: String? = null,
        // Direct tuning + FM1/FM2/FM3/AM switching — vendor MCU backend only
        val canTune: Boolean = false,
        // Seek/power work (MCU or session); false for the read-only TopWay listener
        val canSeek: Boolean = true
    ) {
        val display get() = "$band  $freq"
        val isAm    get() = band.equals("AM", ignoreCase = true)
    }

    private val _mcuRadio = MutableStateFlow<HardwareRadioState?>(null)

    // TopWay firmware radio (experimental setting, read-only — see TopwayRadio)
    private val _twRadio = MutableStateFlow<HardwareRadioState?>(null)
    private var twRadio: com.openlauncher.app.util.TopwayRadio? = null

    // Called from one collector, so runs never overlap. The firmware calls take ~1 s
    // (seen as a 1 s UI freeze in the 2026-12-01 log), so they run off the main thread.
    private suspend fun setTopwayRadio(on: Boolean) {
        twRadio?.let { withContext(Dispatchers.IO) { it.close() } }
        twRadio = null
        _twRadio.value = null
        android.util.Log.i("LexRadio", "setting ${if (on) "on" else "off"}")
        if (!on) return
        // Always on since lexus.63 (owner, 2026-12-09: no instability seen). A crash while subscribing
        // turns it off for this build only, so the next build tries again (as nav/TwVolumeWatch).
        val prefs = getApplication<Application>().getSharedPreferences("topway_radio", Context.MODE_PRIVATE)
        val build = com.openlauncher.app.BuildConfig.VERSION_CODE
        if (prefs.getInt("off_for_build", 0) == build) {
            com.openlauncher.app.util.TopwayRadio.status.value = "Off for this build: subscribing closed the launcher."
            return
        }
        val r = com.openlauncher.app.util.TopwayRadio { _twRadio.value = it }
        val ok = guardedSubscribe("opening_pid", "LexRadio") {
            prefs.edit().putInt("off_for_build", build).commit()
            com.openlauncher.app.util.TopwayRadio.status.value =
                "Off for this build: subscribing closed the launcher last time."
        } ?: return
        if (subscribeLock.withLock { withContext(Dispatchers.IO) { ok(r::open) } }) twRadio = r
    }


    /**
     * Test: car speed vs GPS speed, for the Compass tile's second page. Every second with a
     * fresh GPS fix (< 2 s old) and some movement, both go to the log (tag LexSpeed) for Save
     * to stick. The running figure only counts steady speeds of 30 km/h and up (car speed
     * changed ≤ 1 km/h since the last second): GPS lags ~1 s when speeding up or slowing down,
     * and the car reports whole km/h, which is ±3 % at lower speeds.
     * ponytail: GPS stops while the launcher is off screen (MainActivity.onStop), so this only
     * collects with Home showing; this session only (the log keeps the rest).
     */
    private suspend fun runSpeedCheck() {
        var prevCar: Double? = null
        while (true) {
            delay(1_000)
            val car = com.openlauncher.app.util.TripMeter.rawKmh.value   // uncorrected: this is what gets learned
            val fix = location.value
            val fresh = fix != null && fix.gps && android.os.SystemClock.elapsedRealtime() - fix.atMs < 2_000
            if (car == null || !fresh) { prevCar = null; continue }
            val gps = fix!!.speedMps * 3.6
            if (car > 0 || gps > 2) android.util.Log.i("LexSpeed", "car=%.0f gps=%.1f acc=%.0f".format(car, gps, fix.accuracy))
            val steady = prevCar?.let { kotlin.math.abs(car - it) <= 1.0 } ?: false
            if (steady && car >= 30 && gps >= 30) com.openlauncher.app.util.TripMeter.speedCheck.update { it.add(car / gps) }
            prevCar = car
        }
    }

    /**
     * The speed tile's figures twice a second (util/TripMeter.pickGauges): the car's speed,
     * GPS when the car's feed stops (tunnels are fine: the car keeps reporting), and revs.
     * GPS speed only counts while the fix is under 2 s old.
     */
    val gauges: StateFlow<com.openlauncher.app.util.Gauges> = kotlinx.coroutines.flow.flow {
        val tm = com.openlauncher.app.util.TripMeter
        while (true) {
            val now = android.os.SystemClock.elapsedRealtime()
            fun age(ms: Long) = if (ms == 0L) Long.MAX_VALUE else now - ms
            val fix = location.value?.takeIf { it.gps && now - it.atMs < 2_000 }
            val g = com.openlauncher.app.util.pickGauges(tm.speedKmh.value, age(tm.lastCarMs), tm.rpm.value, age(tm.lastRpmMs), fix?.let { it.speedMps * 3.6 })
            emit(if ((g.rpm ?: 0) > 0 && tm.engineStartMs > 0) g.copy(engineS = (now - tm.engineStartMs) / 1000) else g)
            delay(500)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), com.openlauncher.app.util.Gauges(null, false, null))

    // Car speed for the Trip, Speed and Compass tiles (util/TripMeter), read-only. Same guard as the radio reader.
    private suspend fun setTripMeter(on: Boolean) {
        withContext(Dispatchers.IO) { com.openlauncher.app.util.TripMeter.close() }
        android.util.Log.i("LexTrip", "setting ${if (on) "on" else "off"}")
        if (!on) return
        val ok = guardedSubscribe("opening_pid_trip", "LexTrip") {
            updateSettings { copy(showTripTracker = false, showTelemetry = false, showSpeedometer = false) }
        } ?: return
        subscribeLock.withLock {
            withContext(Dispatchers.IO) { ok { com.openlauncher.app.util.TripMeter.open(getApplication()) } }
        }
    }

    /**
     * A crash inside the firmware's native code can't be caught. The marker holds the PID
     * that was subscribing and covers only the subscribe call itself (~1 s), the one risky
     * moment; finding one from an EARLIER process on startup means that process died
     * mid-subscribe, so [onTrip] switches the setting off instead of crash-looping.
     * (Keyed on PID: a marker from this same process is never a crash. Kept short: a 30 s
     * window was tripped by ordinary kills — swipe-away, TopWay's ignition-off
     * killPackages — which Android 10 can't tell apart from a crash.)
     * Returns null when tripped, else a wrapper that runs the subscribe under the marker.
     */
    // One subscribe at a time, so a crash leaves exactly one marker and switches off only
    // the reader that caused it.
    private val subscribeLock = kotlinx.coroutines.sync.Mutex()

    private fun guardedSubscribe(key: String, tag: String, onTrip: () -> Unit): ((() -> Boolean) -> Boolean)? {
        val guard = getApplication<Application>().getSharedPreferences("topway_radio", Context.MODE_PRIVATE)
        val pid = android.os.Process.myPid()
        val markerPid = guard.getInt(key, 0)
        if (markerPid != 0 && markerPid != pid) {
            android.util.Log.w(tag, "guard tripped: pid $markerPid died while subscribing")
            guard.edit().putInt(key, 0).commit()
            onTrip()
            return null
        }
        return { subscribe ->
            guard.edit().putInt(key, pid).commit()
            subscribe().also { guard.edit().putInt(key, 0).commit() }
        }
    }

    private fun packageInstalled(pkg: String) = runCatching {
        getApplication<Application>().packageManager.getPackageInfo(pkg, 0)
    }.isSuccess

    private val hasSzchoicewayMcu: Boolean by lazy {
        packageInstalled("com.szchoiceway.radio") ||
        packageInstalled("com.szchoiceway.eventcenter") ||
        runCatching {
            AndroidSettings.Global.getString(
                getApplication<Application>().contentResolver, "SYS_MEDIA_INFO_JSON"
            ) != null
        }.getOrDefault(false)
    }

    private fun parseRadioJson(): HardwareRadioState? {
        return try {
            val json = AndroidSettings.Global.getString(
                getApplication<Application>().contentResolver, "SYS_MEDIA_INFO_JSON"
            ) ?: return null
            val title = org.json.JSONObject(json).optString("mediaTitle", "") // e.g. "FM1 90.10"
            if (title.isEmpty()) return null
            val parts = title.trim().split("\\s+".toRegex())
            if (parts.size < 2) return null
            HardwareRadioState(band = parts[0], freq = parts[1], canTune = true)
        } catch (e: Exception) {
            android.util.Log.e("RadioMcu", "parseRadioJson error", e)
            null
        }
    }

    private var radioObserver: ContentObserver? = null

    private fun startHardwareRadioObserver() {
        if (radioObserver != null) return
        _mcuRadio.value = parseRadioJson()
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                _mcuRadio.value = parseRadioJson()
            }
        }
        getApplication<Application>().contentResolver.registerContentObserver(
            AndroidSettings.Global.getUriFor("SYS_MEDIA_INFO_JSON"),
            false, observer
        )
        radioObserver = observer
    }

    // ── MediaSession radio backend (universal fallback) ───────────────────────

    private fun looksLikeRadioPackage(pkg: String): Boolean {
        val p = pkg.lowercase()
        return "radio" in p || "fmradio" in p || "tuner" in p || p.endsWith(".fm") || ".fm." in p
    }

    private fun isRadioSessionPackage(pkg: String): Boolean {
        val assigned = settings.value.radioPackage
        return if (assigned.isNotEmpty()) pkg == assigned else looksLikeRadioPackage(pkg)
    }

    // Matches "FM1 90.10", "99.9 MHz", "FM 99.9 WXYZ", "1040 kHz", "99,9" …
    private val sessionFreqPattern =
        Regex("""(?:\b(FM\s?\d?|AM)\b)?\s*(\d{2,4}(?:[.,]\d{1,2})?)\s*(MHz|kHz)?""", RegexOption.IGNORE_CASE)

    private fun parseSessionRadio(np: NowPlayingState): HardwareRadioState? {
        val pkg = np.controller?.packageName ?: return null
        if (!isRadioSessionPackage(pkg)) return null

        val text = listOf(np.title, np.artist)
            .filter { it.isNotBlank() && it != "Unknown" }
            .joinToString("  ")
        val match   = sessionFreqPattern.find(text)
        val rawFreq = match?.groupValues?.get(2)?.replace(',', '.')?.takeIf { it.isNotEmpty() }
        val freqVal = rawFreq?.toFloatOrNull()
        val explicitBand = match?.groupValues?.get(1)?.replace(" ", "")?.uppercase().orEmpty()
        val band = when {
            explicitBand.isNotEmpty()                 -> explicitBand
            freqVal != null && freqVal in 520f..1710f -> "AM"
            else                                      -> "FM"
        }
        // Whatever isn't the frequency is the station / RDS text
        val station = (if (match != null) text.replace(match.value, "") else text)
            .trim(' ', '-', '|', '/', '•')
            .takeIf { it.isNotBlank() }
        return HardwareRadioState(band = band, freq = rawFreq ?: "—", stationName = station, canTune = false)
    }

    // TopWay's radio has no MediaSession, and com.tw.bt keeps reporting PLAYING while the
    // radio has the speakers (2026-12-03 09:28:14: radio in front, BT position still
    // counting). Opening the radio app is what switches the car's source, so: radio from
    // when it comes to the front until a player app does, or another session starts playing.
    // ponytail: front-app heuristic (needs the Back Button accessibility service on); a
    // source switch that opens no app is missed. Saved, because TopWay kills the launcher at
    // every ignition off and the car comes back on the same source.
    private val sourcePrefs get() = getApplication<Application>().getSharedPreferences("topway_radio", Context.MODE_PRIVATE)
    private val radioSource = MutableStateFlow(sourcePrefs.getBoolean("radio_source", false))
    private fun setRadioSource(on: Boolean, why: String) {
        if (radioSource.value == on) return
        radioSource.value = on
        sourcePrefs.edit().putBoolean("radio_source", on).apply()
        android.util.Log.i("LexRadio", "source: ${if (on) "radio" else "player"} ($why)")
    }
    private val RADIO_ON = HardwareRadioState(band = "RADIO", freq = "—", stationName = "On", canSeek = false)

    // MCU backend wins when present; then the TopWay listener; otherwise mirror the
    // radio app's session. The TopWay station shows only while the radio is the source: its
    // station is always loaded in the background, so "unless something else is playing"
    // took the tile the moment a song was paused (owner, 2026-12-06). With no station known,
    // a plain "radio on".
    val hardwareRadio: StateFlow<HardwareRadioState?> =
        combine(_mcuRadio, _twRadio, nowPlaying, settings, radioSource) { mcu, tw, np, _, radio ->
            mcu ?: tw?.takeIf { radio }
                ?: (if (radio) RADIO_ON else null)
                ?: np?.let { parseSessionRadio(it) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun radioSessionController() = nowPlaying.value?.controller?.takeIf { c ->
        c.packageName?.let { isRadioSessionPackage(it) } == true
    }

    // Send a radio keyCode to the MCU via the EventService broadcast channel.
    // Permission com.szchoiceway.permission.broadcast (prot=normal) is required and declared.
    // keyCodes: 15=seek_up, 14=seek_down, 30=fm_cycle, 31=am
    private fun sendMcuByteArray(bytes: ByteArray) {
        runCatching {
            val intent = Intent("com.szchoiceway.eventcenter.EventUtils.ACTION_MCU_CMD_EVENT").apply {
                putExtra("EventUtils.MCU_CMD_DATA", bytes)
            }
            getApplication<Application>().sendBroadcast(intent)
        }
    }

    private fun sendMcuBytes(vararg bytes: Byte) = sendMcuByteArray(bytes)

    // Tune to a specific frequency.
    // Canbus frame: 0x5a 0xa5 0x0d [0x91 bandByte bank(2) zeros... freqAscii] checksum
    // Checksum = low byte of sum of all preceding bytes.
    // Wrapped with 0x0d 0x08 sub-command prefix for MCU_CMD_DATA.
    fun radioTune(band: String, freqMhz: Float) {
        if (!hasSzchoicewayMcu) return // direct tuning is MCU-only
        val bandByte  = when (band) { "FM3" -> 0x03.toByte(); "AM" -> 0x04.toByte(); else -> 0x01.toByte() }
        val bankStr   = if (band == "FM2") "02" else "01"
        val freqStr   = if (band == "AM") String.format(java.util.Locale.US, "%.0f", freqMhz) else String.format(java.util.Locale.US, "%.1f", freqMhz)
        val padding   = 9 - freqStr.length
        val header    = byteArrayOf(0x5a.toByte(), 0xa5.toByte(), 0x0d.toByte())
        val data      = byteArrayOf(0x91.toByte(), bandByte,
                            bankStr[0].code.toByte(), bankStr[1].code.toByte()) +
                        ByteArray(padding) +
                        freqStr.map { it.code.toByte() }.toByteArray()
        val frame     = header + data
        val checksum  = (frame.sumOf { it.toInt() and 0xFF } and 0xFF).toByte()
        val finalPayload = byteArrayOf(0x0d.toByte(), 0x08.toByte()) + frame + byteArrayOf(checksum)
        sendMcuByteArray(finalPayload)
    }

    private val mcuActive get() = _mcuRadio.value != null

    // Seek routes to the MCU when that backend is live, otherwise to the radio
    // app's MediaSession — skip next/prev is how these apps expose seek.
    fun radioSeekUp()   { if (mcuActive) sendMcuBytes(0x02, 0x0f) else radioSessionController()?.transportControls?.skipToNext() }
    fun radioSeekDown() { if (mcuActive) sendMcuBytes(0x02, 0x0e) else radioSessionController()?.transportControls?.skipToPrevious() }
    // Band switching and direct tuning only exist on the MCU backend
    fun radioCycleFm()  { if (mcuActive) sendMcuBytes(0x02, 0x1e) }
    fun radioSwitchAm() { if (mcuActive) sendMcuBytes(0x02, 0x1f) }
    fun radioStart()    { sendMcuBytes(0x01, 0x01) }
    fun radioStop()     { sendMcuBytes(0x01, 0x63) }

    fun stopHardwareRadioApp() {
        if (mcuActive) radioStop()
        else radioSessionController()?.transportControls?.pause()
    }

    fun launchHardwareRadioApp() {
        if (hasSzchoicewayMcu) radioStart()
        val pkg = settings.value.radioPackage.ifEmpty {
            when {
                hasSzchoicewayMcu -> "com.szchoiceway.radio"
                else              -> radioSessionController()?.packageName ?: defaultAppFor(DefaultShortcutIcon.RADIO)
            }
        }
        if (pkg.isNotEmpty()) {
            runCatching {
                val intent = getApplication<Application>().packageManager
                    .getLaunchIntentForPackage(pkg)
                    ?: Intent(Intent.ACTION_MAIN).apply {
                        `package` = pkg
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                getApplication<Application>().startActivity(intent)
            }
        }
        // Resume playback if the session is just paused
        radioSessionController()?.transportControls?.play()
    }

    fun refreshConnectivity() {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            _isWifi.value = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            _isData.value = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        } else {
            // activeNetwork requires API 23 — legacy path for Android 5.x head units
            @Suppress("DEPRECATION")
            val info = cm.activeNetworkInfo
            @Suppress("DEPRECATION")
            val connected = info?.isConnected == true
            @Suppress("DEPRECATION")
            val type = info?.type
            _isWifi.value = connected && type == ConnectivityManager.TYPE_WIFI
            _isData.value = connected && type == ConnectivityManager.TYPE_MOBILE
        }
    }

    private val dofunReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: android.content.Intent) {
            android.util.Log.i("LexWeather", "dofun broadcast unit=${i.getIntExtra("temperature_unit_key", -1)}")
            val path = i.getStringExtra("weatherInfoPath")
            viewModelScope.launch { loadDofunWeather(path?.let { java.io.File(it) }) }
        }
    }

    /** Shows DoFun Weather's reading if it has a recent one; true if it did. */
    private suspend fun loadDofunWeather(file: java.io.File? = null): Boolean {
        val loc = locationMgr.location.value
        val isDay = if (loc != null) SunriseSunset.isDay(loc.latitude, loc.longitude)
                    else java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) in 6..18
        val w = withContext(Dispatchers.IO) {
            com.openlauncher.app.util.DofunWeather.read(file ?: com.openlauncher.app.util.DofunWeather.defaultFile, isDay)
        } ?: return false
        _weather.value = w
        weatherOkMs = System.currentTimeMillis()
        return true
    }

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) = refreshConnectivity()
        override fun onLost(network: android.net.Network) = refreshConnectivity()
        override fun onCapabilitiesChanged(network: android.net.Network, caps: NetworkCapabilities) = refreshConnectivity()
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { getApplication<Application>().unregisterReceiver(dofunReceiver) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) runCatching {
            (getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager)
                .unregisterNetworkCallback(netCallback)
        }
        locationMgr.stop()
        radioObserver?.let { getApplication<Application>().contentResolver.unregisterContentObserver(it) }
        radioObserver = null
        twRadio?.close()
    }

    init {
        loadInstalledApps()
        refreshConnectivity()
        if (hasSzchoicewayMcu) startHardwareRadioObserver()
        viewModelScope.launch {
            setTopwayRadio(true)   // settings.readTopwayRadio is no longer read (switch removed in lexus.63)
        }
        // Car speed (util/TripMeter) runs while the Trip, Speed or Compass tile is on, in the background.
        // Raw repo flow (like recordLogs): the AppSettings() placeholder must not open it
        viewModelScope.launch {
            settingsRepo.settingsFlow.map { it.showTripTracker || it.showTelemetry || it.showSpeedometer }.distinctUntilChanged().collect { setTripMeter(it) }
        }
        viewModelScope.launch { runSpeedCheck() }
        // Raw repo flow: the AppSettings() placeholder (on) must not start a lookup the owner switched off
        viewModelScope.launch {
            combine(MediaListenerService.nowPlaying.map { artKey(it) }, settingsRepo.settingsFlow.map { it.lookupAlbumArt }) { k, on -> k.takeIf { on } }
                .distinctUntilChanged()
                .collectLatest { k ->
                    if (k == null || lookedUpArt.value?.first == k) return@collectLatest
                    val (artist, title) = k.split("\n", limit = 2)
                    // Network errors (2026-12-04 drive: no DNS on and off) retry every 30 s while
                    // the song plays; collectLatest drops the retries when it changes.
                    repeat(10) {
                        val art = try {
                            withContext(Dispatchers.IO) { com.openlauncher.app.util.AlbumArt.find(getApplication(), artist, title) }
                        } catch (e: java.io.IOException) { delay(30_000); return@repeat }
                        art?.let { lookedUpArt.value = k to it }
                        return@collectLatest
                    }
                }
        }
        viewModelScope.launch {
            com.openlauncher.app.service.BackKeyService.foreground.collect { pkg ->
                when {
                    pkg.isEmpty() -> {}
                    isRadioSessionPackage(pkg) -> setRadioSource(true, pkg)
                    pkg in settings.value.backAsHomeApps -> setRadioSource(false, pkg)
                }
            }
        }
        viewModelScope.launch {
            var lastPlaying: String? = null
            nowPlaying.collect { np ->
                val pkg = np?.controller?.packageName?.takeIf { np.isPlaying }
                if (pkg != null && pkg != lastPlaying && !isRadioSessionPackage(pkg)) setRadioSource(false, "$pkg started playing")
                lastPlaying = pkg
            }
        }
        // Raw repo flow, not `settings`: its AppSettings() placeholder would stop a running
        // recorder before the saved value loads. Covers process start and the toggle.
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            settingsRepo.settingsFlow.map { it.recordLogs }.distinctUntilChanged().collect {
                com.openlauncher.app.util.Diagnostics.setLogging(getApplication(), it)
            }
        }
        // Termux's system log recorder: (re)started with the launcher while the switch is on
        // (log-start.sh does nothing if it already records); stopped only on a switch-off.
        // ponytail: not restarted if Termux dies mid-drive or the stick goes in later; the
        // next launcher start or Save picks it up.
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            var first = true
            settingsRepo.settingsFlow.map { it.systemLogs }.distinctUntilChanged().collect { on ->
                if (on || !first) com.openlauncher.app.util.Diagnostics.setSystemLogs(getApplication(), on)
                    .onFailure { android.util.Log.w("LexDiag", "system logs ${if (on) "start" else "stop"} failed: $it") }
                first = false
            }
        }
        // SSH for the Mac (ssh-setup.sh): Android or TopWay's sleep closes Termux, which stops sshd.
        // ponytail: checked every 2 min (and at start) instead of on Wi-Fi/wake events; a no-op
        // without Termux, our RUN_COMMAND permission, or openssh (ssh-setup.sh undo).
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            while (true) {
                com.openlauncher.app.util.Diagnostics.ensureSsh(getApplication())
                delay(120_000)
            }
        }
        // Weather: refresh 30 min after the last SUCCESS. The old gate counted attempts, so
        // a fetch made before mobile data was up (common after ignition on) failed and
        // nothing was tried again for 30 min. Retries every 2 min while failing, and at
        // once when a network comes up. The minute ticker covers a parked car.
        viewModelScope.launch {
            var lastTryMs = 0L
            merge(
                locationMgr.location.filterNotNull().map { false },
                minuteTicker.map { false },
                combine(_isWifi, _isData) { w, d -> w || d }.filter { it }.map { true }
            ).collect { networkUp ->
                val now = System.currentTimeMillis()
                if (now - weatherOkMs < 30 * 60_000L) return@collect
                if (loadDofunWeather()) return@collect          // the unit's weather app first
                val loc = locationMgr.location.value ?: return@collect
                // ponytail: fixed 2-min retry; an offline unit fails fast at DNS, so it's cheap
                if (networkUp || now - lastTryMs >= 2 * 60_000L) {
                    lastTryMs = now
                    fetchWeather(loc.latitude, loc.longitude, settings.value.unitSystem.name == "METRIC")
                }
            }
        }
        // DoFun Weather announces each fresh reading; take it straight away
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                getApplication(), dofunReceiver,
                android.content.IntentFilter(com.openlauncher.app.util.DofunWeather.ACTION),
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED
            )
        }
        // Keep the Wi-Fi/data icons live (they were only read on resume)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) runCatching {
            (getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager)
                .registerDefaultNetworkCallback(netCallback)
        }
    }
}

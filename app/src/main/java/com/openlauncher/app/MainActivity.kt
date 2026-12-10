package com.openlauncher.app

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.openlauncher.app.data.DayNightMode
import com.openlauncher.app.data.SidebarPosition
import com.openlauncher.app.data.GradientDirection
import com.openlauncher.app.model.NavDestination
import com.openlauncher.app.ui.components.Sidebar
import com.openlauncher.app.ui.screen.*
import com.openlauncher.app.ui.theme.OpenLauncherTheme
import com.openlauncher.app.ui.theme.accentFor
import com.openlauncher.app.viewmodel.LauncherViewModel
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private companion object { var latest: java.lang.ref.WeakReference<MainActivity>? = null }

    private val vm: LauncherViewModel by viewModels()
    // NAV-9 corner square over OsmAnd+: onResume/onPause say "the launcher is in front, not OsmAnd+"
    private val launcherResumed = kotlinx.coroutines.flow.MutableStateFlow(false)
    private var corner: com.openlauncher.app.nav.CornerOverlay? = null

    private val locationPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            granted[Manifest.permission.ACCESS_COARSE_LOCATION] == true) {
            vm.startLocationUpdates()
        }
    }

    private fun applySystemBars(visible: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            if (visible) {
                show(WindowInsetsCompat.Type.systemBars())
            } else {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBars(vm.settings.value.showSystemBars)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // singleTask isn't enough on Android 10: once the launcher was opened as a normal
        // app (e.g. from the app list), a Home press starts a SECOND home task (seen
        // 2026-12-01 11:36:01, t463 + t465), each with its own ViewModel — two radio
        // subscriptions, two sensor recorders. Keep only the newest screen.
        latest?.get()?.takeIf { it !== this && !it.isFinishing && !it.isDestroyed }?.let {
            android.util.Log.i("LexLauncher", "closing older launcher screen (task ${it.taskId}) for task $taskId")
            it.finish()
        }
        latest = java.lang.ref.WeakReference(this)
        if (savedInstanceState == null) com.openlauncher.app.nav.OsmAnd.logVersion(this)
        // Read-only volume log (nav/TwVolumeWatch). ponytail: 15 s later, so it doesn't subscribe while
        // the ViewModel's radio/trip readers do (their crash markers assume one subscribe at a time)
        lifecycleScope.launch {
            kotlinx.coroutines.delay(15_000)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.openlauncher.app.nav.TwVolumeWatch.open(applicationContext) }
            // NAV-9: ask TopWay for the level now so the corner's 50%/25% work before the first volume change
            if (com.openlauncher.app.nav.TwVolumeWatch.watching && vm.settings.value.cornerOverOsmand)
                com.openlauncher.app.util.TwCommand.send(applicationContext, com.openlauncher.app.util.TwCommand.GET_VOLUME) { ok ->
                    android.util.Log.i("LexCorner", "getVolume query ${if (ok) "sent" else "failed"}")
                }
        }
        // Same day/night as the screen below (MainActivity's isDayMode), but live while the launcher is stopped
        val cornerDay = kotlinx.coroutines.flow.combine(vm.settings, vm.isDayMode) { s, d ->
            if (s.dayNightMode == DayNightMode.SYSTEM)
                (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) != android.content.res.Configuration.UI_MODE_NIGHT_YES
            else d
        }.stateIn(lifecycleScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, vm.isDayMode.value)
        corner = com.openlauncher.app.nav.CornerOverlay(this, vm.nowPlaying, cornerDay, vm::playPause).also {
            it.follow(lifecycleScope, vm.settings.map { s -> s.cornerOverOsmand }, launcherResumed)
        }
        // Manifest theme is *.Fullscreen; clear its flag so the bars can be shown on demand
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        applySystemBars(vm.settings.value.showSystemBars)

        setContent {
            val settingsLoaded by vm.settingsLoaded.collectAsStateWithLifecycle()
            val settings       by vm.settings.collectAsStateWithLifecycle()
            LaunchedEffect(settingsLoaded, settings.showSystemBars) {
                if (settingsLoaded) applySystemBars(settings.showSystemBars)
            }
            val nav            by vm.nav.collectAsStateWithLifecycle()
            // A launcher must never close on Back: with no handler Android 10 finishes the
            // activity and drops to the vendor home app underneath. Back = go Home instead.
            androidx.activity.compose.BackHandler {
                vm.cancelShortcutPicker()
                vm.cancelCarPlayPicker()
                vm.exitRearrangeMode()
                vm.navigate(NavDestination.HOME)
            }
            val apps        by vm.apps.collectAsStateWithLifecycle()
            val appsLoading by vm.appsLoading.collectAsStateWithLifecycle()
            val nowPlaying  by vm.nowPlaying.collectAsStateWithLifecycle()
            val weather     by vm.weather.collectAsStateWithLifecycle()
            val location    by vm.location.collectAsStateWithLifecycle()
            val gauges      by vm.gauges.collectAsStateWithLifecycle()
            val bearing     by vm.compassBearing.collectAsStateWithLifecycle()
            val isWifi      by vm.isWifi.collectAsStateWithLifecycle()
            val isData      by vm.isData.collectAsStateWithLifecycle()
            val isDayModeVM by vm.isDayMode.collectAsStateWithLifecycle()
            val hardwareRadio by vm.hardwareRadio.collectAsStateWithLifecycle()
            val systemIsDark = isSystemInDarkTheme()
            val isDayMode = if (settings.dayNightMode == DayNightMode.SYSTEM) !systemIsDark else isDayModeVM
            val pickerSlot      by vm.shortcutPickerSlot.collectAsStateWithLifecycle()
            val backups         by vm.backups.collectAsStateWithLifecycle()
            val navRoute        by com.openlauncher.app.nav.OsmAndLink.route.collectAsStateWithLifecycle()

            // Launcher-only brightness: applies to this window, not the system setting
            val brightness = if (isDayMode) settings.dayBrightness else settings.nightBrightness
            LaunchedEffect(settingsLoaded, brightness) {
                if (settingsLoaded) {
                    window.attributes = window.attributes.apply {
                        screenBrightness = if (brightness < 0) -1f else brightness / 100f
                    }
                }
            }
            // ponytail: Keep Screen On setting removed. TopWay switches the screen with the
            // ignition and no timeout screen-off was ever logged, so the launcher just always
            // holds it on while visible (the old "Always").
            LaunchedEffect(Unit) { window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            // Screen off via TopWay; a black layer catches the wake tap. Any stop (sleep,
            // reverse camera, another app) drops the layer.
            var screenOff by remember { mutableStateOf(false) }
            androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { screenOff = false }
            val appPickerTarget by vm.appPickerTarget.collectAsStateWithLifecycle()

            val accent         = accentFor(settings.accentColor, isDayMode)
            // Custom background/gradient are night-only, like Font Color: day-mode text is
            // hard-coded dark, so a dark custom bg made the header and card gaps black
            val customBg       = settings.useCustomBackgroundColor && !isDayMode
            val bg             = if (customBg) Color(settings.backgroundColor)
                                 else if (isDayMode) Color(0xFFEEEEEE) else Color.Black
            val textColor      = if (isDayMode) Color(0xFF111111) else Color(settings.fontColor)
            val bgGradientEnd  = Color(settings.gradientEndColor)
            val bgBrush        = if (customBg && settings.useGradient) {
                val colors = listOf(bg, bgGradientEnd)
                when (settings.gradientDirection) {
                    GradientDirection.TOP_TO_BOTTOM -> androidx.compose.ui.graphics.Brush.verticalGradient(colors)
                    GradientDirection.LEFT_TO_RIGHT -> androidx.compose.ui.graphics.Brush.horizontalGradient(colors)
                    GradientDirection.DIAGONAL -> androidx.compose.ui.graphics.Brush.linearGradient(colors)
                    GradientDirection.RADIAL -> androidx.compose.ui.graphics.Brush.radialGradient(colors)
                }
            } else null

            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density   = baseDensity.density * settings.uiScale,
                    // Text Scale applies to every sp (hard-coded widget sizes too), not just typography
                    fontScale = baseDensity.fontScale * settings.textScale
                )
            ) {
                Box(
                    Modifier.fillMaxSize().then(
                        if (settings.showSystemBars) Modifier.windowInsetsPadding(WindowInsets.systemBars)
                        else Modifier
                    )
                ) {
                if (!settingsLoaded) {
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black))
                } else OpenLauncherTheme(
                    accent     = accent,
                    background = bg,
                    textColor  = textColor,
                    fontBold   = settings.fontBold,
                    textScale  = 1f,
                    appFont    = settings.appFont,
                    isDayMode  = isDayMode,
                    useCustomBg = customBg
                ) {
                if (!settings.onboardingCompleted) {
                    OnboardingScreen(
                        accent = accent,
                        onComplete = {
                            vm.updateSettings { copy(onboardingCompleted = true) }
                            // Start location updates immediately upon completion
                            vm.startLocationUpdates()
                        }
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize().let { m ->
                        if (bgBrush != null) m.background(bgBrush) else m.background(bg)
                    }) {
                        // Optional wallpaper layer
                        if (settings.wallpaperUri.isNotEmpty()) {
                            AsyncImage(
                                model              = android.net.Uri.parse(settings.wallpaperUri),
                                contentDescription = null,
                                contentScale       = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier           = Modifier.fillMaxSize()
                            )
                            Box(modifier = Modifier.fillMaxSize()
                                .background(Color.Black.copy(alpha = settings.wallpaperDim)))
                        }

                        val isBottomBar    = settings.sidebarPosition == SidebarPosition.BOTTOM
                        val layoutDivColor = if (isDayMode) Color(0xFFCCCCCC) else Color(0xFF1A1A1A)

                        val navigateTo: (NavDestination) -> Unit = { dest ->
                            vm.cancelShortcutPicker()
                            vm.cancelCarPlayPicker()
                            vm.exitRearrangeMode()
                            if (dest == NavDestination.SETTINGS) com.openlauncher.app.ui.screen.settingsTapMs = android.os.SystemClock.elapsedRealtime()
                            vm.navigate(dest)
                        }
                        // ponytail: sidebar follows UI Scale fully (upstream damped it to 35%, which left
                        // the most-pressed buttons tiny on a 160 dpi head unit). Its shortcut list scrolls,
                        // so a larger sidebar can't overflow.
                        val sidebarContent: @Composable () -> Unit = {
                                Sidebar(
                                    currentDest   = nav,
                                    settings      = settings,
                                    isHorizontal  = isBottomBar,
                                    isWifi        = isWifi,
                                    isData        = isData,
                                    // Weather tile off the grid: the bar shows it (mockup 2026-12-06)
                                    barWeather    = weather.takeIf { !settings.showWeather },
                                    onTapWeather  = { vm.openWeatherApp() },
                                    onOpenNav     = { com.openlauncher.app.nav.OsmAnd.open(this@MainActivity) },
                                    routeActive   = navRoute != null,
                                    installedIconFor = { pkg ->
                                        apps.find { it.packageName == pkg }?.icon
                                    },
                                    onNavigate    = navigateTo,
                                    onShortcutClick = { slot ->
                                        val shortcut = settings.shortcuts[slot]
                                        // Unassigned default slots used to do nothing on tap. Use the
                                        // unit's matching app, or open the picker so a tap is never dead.
                                        val pkg = shortcut.packageName.ifEmpty { vm.defaultAppFor(shortcut.defaultIcon) }
                                        if (pkg.isNotEmpty()) vm.launchApp(pkg) else vm.startShortcutPicker(slot)
                                    },
                                    onShortcutLongPress  = { slot -> vm.startShortcutPicker(slot) },
                                    onShortcutRemove     = { slot -> vm.removeShortcut(slot) },
                                    onShortcutSetIcon    = { slot, icon -> vm.setShortcutIcon(slot, icon) },
                                    onReorder            = { from, to -> vm.reorderShortcut(from, to) }
                                )
                        }

                        // AnimatedContent disposes the page you leave; this keeps each page's
                        // saveable state (scroll positions) so switching back lands where you were.
                        val pageState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                        // A page left for over PAGE_STATE_KEEP_MS opens at the top again (owner,
                        // 2026-12-06). Runs during composition, before the page is composed again.
                        val leftAt = remember { mutableMapOf<NavDestination, Long>() }
                        val shownRef = remember { arrayOf(nav) }   // not state: no extra recomposition
                        val shown = shownRef[0]
                        if (shown != nav) {
                            val now = android.os.SystemClock.elapsedRealtime()
                            leftAt[shown] = now
                            leftAt[nav]?.let { if (now - it > PAGE_STATE_KEEP_MS) pageState.removeState(nav) }
                            shownRef[0] = nav
                        }
                        val mainPane: @Composable (Modifier) -> Unit = { paneModifier ->
                            // ── Main content pane ─────────────────────────────
                            AnimatedContent(
                                targetState   = nav,
                                transitionSpec = {
                                    fadeIn() + slideInHorizontally { it / 10 } togetherWith
                                    fadeOut() + slideOutHorizontally { -it / 10 }
                                },
                                modifier = paneModifier,
                                label    = "pane_transition"
                            ) { destination ->
                              pageState.SaveableStateProvider(destination) {
                                when (destination) {
                                    NavDestination.HOME -> HomeScreen(
                                        settings            = settings,
                                        weather             = weather,
                                        nowPlaying          = nowPlaying,
                                        location            = location,
                                        gauges              = gauges,
                                        bearing             = bearing,
                                        isWifi              = isWifi,
                                        isData              = isData,
                                        isDayMode           = isDayMode,
                                        onScreenOff         = {
                                            com.openlauncher.app.util.TwCommand.send(this@MainActivity, com.openlauncher.app.util.TwCommand.CLOSE_SCREEN) { ok ->
                                                if (ok) screenOff = true
                                                else android.widget.Toast.makeText(this@MainActivity, "Screen off isn't available on this unit", android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        onOpenSettings      = { navigateTo(NavDestination.SETTINGS) },
                                        onSetNavFavourites  = { favs -> vm.updateSettings { copy(navFavourites = favs) } },
                                        navRoute            = navRoute,
                                        onPlayPause         = vm::playPause,
                                        onNext              = vm::skipNext,
                                        onPrev              = vm::skipPrev,
                                        onLaunchCarPlay     = { vm.launchApp(settings.carPlayPackage) },
                                        onLaunchAndroidAuto = { vm.launchApp(settings.androidAutoPackage) },
                                        onAssignCarPlay     = { vm.startCarPlayPicker() },
                                        onAssignAndroidAuto = { vm.startAndroidAutoPicker() },
                                        onClearCarPlay      = { vm.clearCarPlayApp() },
                                        onClearAndroidAuto  = { vm.clearAndroidAutoApp() },
                                        onAssignPip         = { vm.startPipPicker() },
                                        onClearPip          = { vm.clearPipApp() },
                                        onLaunchPip         = { vm.launchApp(settings.pipAppPackage) },
                                        onTapNowPlaying     = {
                                            val pkg = nowPlaying?.controller?.packageName
                                            if (!pkg.isNullOrEmpty()) vm.launchApp(pkg)
                                        },
                                        onUpdateWidget      = { id, sx, sy -> vm.updateWidgetConfig(id, sx, sy) },
                                        onMoveWidget        = { id, gx, gy -> vm.moveWidgetConfig(id, gx, gy) },
                                        onAddWidget         = { id -> vm.addWidget(id) },
                                        onRemoveWidget      = { id -> vm.removeWidget(id) },
                                        onSetClockStyle     = { style -> vm.updateSettings { copy(clockStyle = style) } },
                                        onSetVitalsAsBars   = { asBars -> vm.updateSettings { copy(vitalsAsBars = asBars) } },
                                        onSetSpeedometerDigitalOnly = { digital -> vm.updateSettings { copy(speedometerDigitalOnly = digital) } },
                                        onUpdateSoundPad    = { idx, pad -> vm.updateSoundboardPad(idx, pad) },
                                        hardwareRadio         = hardwareRadio,
                                        onLaunchHardwareRadio = { vm.launchHardwareRadioApp() },
                                        onStopHardwareRadio   = { vm.stopHardwareRadioApp() },
                                        onRadioSeekUp         = { vm.radioSeekUp() },
                                        onRadioSeekDown       = { vm.radioSeekDown() },
                                        onRadioCycleFm        = { vm.radioCycleFm() },
                                        onRadioSwitchAm       = { vm.radioSwitchAm() },
                                        onRadioTune           = { band, freq -> vm.radioTune(band, freq) },
                                        onAssignRadio         = { vm.startRadioPicker() },
                                        onTapCompass          = { vm.openCompassApp() },
                                        onTapWeather          = { vm.openWeatherApp() },
                                        onAssignCompass       = { vm.startCompassPicker() },
                                        onClearCompass        = { vm.clearCompassApp() }
                                    )

                                    NavDestination.APP_LIBRARY -> AppLibraryScreen(
                                        apps                = apps,
                                        isLoading           = appsLoading,
                                        isPickerMode        = pickerSlot != null,
                                        pickerSlot          = pickerSlot,
                                        isCarPlayPickerMode = appPickerTarget != null,
                                        carPlayPickerLabel  = when (appPickerTarget) {
                                            com.openlauncher.app.viewmodel.LauncherViewModel.AppPickerTarget.ANDROID_AUTO -> "CHOOSE ANDROID AUTO APP"
                                            com.openlauncher.app.viewmodel.LauncherViewModel.AppPickerTarget.PIP          -> "CHOOSE PIP APP"
                                            com.openlauncher.app.viewmodel.LauncherViewModel.AppPickerTarget.RADIO        -> "CHOOSE RADIO APP"
                                            com.openlauncher.app.viewmodel.LauncherViewModel.AppPickerTarget.COMPASS      -> "CHOOSE COMPASS APP"
                                            else -> "CHOOSE CARPLAY APP"
                                        },
                                        accent              = accent,
                                        onAppClick          = { app -> vm.launchApp(app.packageName) },
                                        onPickerSelect      = { slot, app -> vm.assignShortcut(slot, app) },
                                        onCarPlaySelect     = { app -> vm.assignPickerApp(app) }
                                    )

                                    NavDestination.SETTINGS -> SettingsScreen(
                                        settings = settings,
                                        accent   = accent,
                                        onUpdate = { block -> vm.updateSettings(block) },
                                        onSetHomeGrid = { grid -> vm.setHomeGrid(grid) },
                                        onReset  = { vm.resetSettings() },
                                        backups  = backups,
                                        onBackup = { vm.backupSettings() },
                                        onRestore = { b -> vm.restoreSettings(b) },
                                        apps      = apps
                                    )
                                }
                              }
                            }
                        }

                        if (isBottomBar) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                mainPane(Modifier.weight(1f).fillMaxWidth())
                                androidx.compose.material3.HorizontalDivider(color = layoutDivColor)
                                sidebarContent()
                            }
                        } else {
                            Row(modifier = Modifier.fillMaxSize()) {
                                val vDivider: @Composable () -> Unit = {
                                    androidx.compose.material3.VerticalDivider(
                                        modifier = Modifier.fillMaxHeight(),
                                        color    = layoutDivColor
                                    )
                                }
                                if (settings.sidebarPosition == SidebarPosition.LEFT) {
                                    sidebarContent()
                                    vDivider()
                                }
                                mainPane(Modifier.weight(1f).fillMaxHeight())
                                if (settings.sidebarPosition == SidebarPosition.RIGHT) {
                                    vDivider()
                                    sidebarContent()
                                }
                            }
                        }
                    }
                }
            }
                if (screenOff) Box(
                    Modifier.fillMaxSize().background(Color.Black).clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) { com.openlauncher.app.util.TwCommand.send(this@MainActivity, com.openlauncher.app.util.TwCommand.OPEN_SCREEN) { screenOff = false } }
                )
                } // System bar insets
            } // CompositionLocalProvider
        }
    }

    override fun onResume() {
        super.onResume()
        launcherResumed.value = true
        vm.refreshConnectivity()
        vm.refreshMedia()
    }

    override fun onPause() {
        super.onPause()
        launcherResumed.value = false
    }

    override fun onStop() {
        super.onStop()
        vm.stopLocationUpdates()
    }

    override fun onDestroy() {
        super.onDestroy()
        corner?.destroy()
        // an older screen closed for a newer one leaves the watch to the newer one
        if (latest?.get() === this) com.openlauncher.app.nav.TwVolumeWatch.close()
    }

    override fun onStart() {
        super.onStart()
        vm.startLocationUpdates()
        com.openlauncher.app.service.MediaListenerService.ensureConnected(this, lifecycleScope)
        com.openlauncher.app.nav.OsmAndLink.connect(this)   // binds once; renews a binding that died
    }
}

// ponytail: fixed 5 min; make it a setting if it's ever too short or long
private const val PAGE_STATE_KEEP_MS = 5 * 60 * 1000L

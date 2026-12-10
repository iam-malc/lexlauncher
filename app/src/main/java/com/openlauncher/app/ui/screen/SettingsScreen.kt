package com.openlauncher.app.ui.screen

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.*
import kotlin.math.roundToInt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.data.AppFont
import com.openlauncher.app.data.AppSettings
import com.openlauncher.app.data.DayNightMode
import com.openlauncher.app.data.HOME_GRID_OPTIONS
import com.openlauncher.app.data.gridCols
import com.openlauncher.app.data.gridRows
import com.openlauncher.app.data.SidebarPosition
import com.openlauncher.app.data.ShortcutConfig
import com.openlauncher.app.data.GradientDirection
import com.openlauncher.app.ui.theme.LocalDayMode
import com.openlauncher.app.util.SunriseSunset
import kotlinx.coroutines.launch
import com.openlauncher.app.ui.components.isImageFile
import kotlinx.coroutines.delay
import com.openlauncher.app.ui.components.ColorPickerDialog
import com.openlauncher.app.ui.components.ConfirmDialog

// Resolved at call site via LocalDayMode — see SettingsDivider / SettingsSection

/** elapsedRealtime of the Settings tap (MainActivity.navigateTo), for the LexSettings "opened in" line; 0 = logged. */
internal var settingsTapMs = 0L

/** The sections, in screen order: one LazyColumn item each (keyed by title), and the index on the left. */
private val SECTIONS = listOf("Permissions", "Vehicle", "Sidebar", "Back Button", "Appearance", "Typography", "Nav", "Diagnostics", "Maintenance")

@Composable
fun SettingsScreen(
    settings: AppSettings,
    accent: Color,
    onUpdate: (AppSettings.() -> AppSettings) -> Unit,
    onSetHomeGrid: (String) -> Unit,
    onReset: () -> Unit,
    backups: List<com.openlauncher.app.data.SettingsBackup> = emptyList(),
    onBackup: () -> Unit = {},
    onRestore: (com.openlauncher.app.data.SettingsBackup) -> Unit = {},
    apps: List<com.openlauncher.app.model.AppInfo> = emptyList(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        if (settingsTapMs > 0) android.util.Log.i("LexSettings", "opened in ${android.os.SystemClock.elapsedRealtime() - settingsTapMs} ms")
        settingsTapMs = 0
    }
    // 0 closed, 1 "Reset all settings?", 2 "Are you sure?" (buttons swapped: a double tap lands on Cancel)
    var resetStep             by remember { mutableIntStateOf(0) }
    var restorePick           by remember { mutableStateOf<com.openlauncher.app.data.SettingsBackup?>(null) }
    val backupDay: (com.openlauncher.app.data.SettingsBackup) -> String = { b ->
        java.text.SimpleDateFormat(if (settings.use24HourClock) "d MMM HH:mm" else "d MMM h:mm a", java.util.Locale.getDefault())
            .format(java.util.Date(b.atMs))
    }
    val backupWhen: (com.openlauncher.app.data.SettingsBackup) -> String = { b ->
        backupDay(b) + if (b.auto) ", before reset" else ""
    }
    var showAccentPicker      by remember { mutableStateOf(false) }
    var showBgPicker          by remember { mutableStateOf(false) }
    var showGradientEndPicker by remember { mutableStateOf(false) }
    var showFontColorPicker   by remember { mutableStateOf(false) }

    // Wallpaper and header logo are copied into the launcher's own storage, so they
    // stay after the USB stick is removed (this unit has no system file picker)
    val wallpaperPicker = com.openlauncher.app.ui.components.rememberFileImporter(
        dirName = "wallpaper", mimeType = "image/*",
        extensions = com.openlauncher.app.ui.components.IMAGE_EXTENSIONS, replaceOld = true,
        isValid = ::isImageFile
    ) { f -> onUpdate { copy(wallpaperUri = Uri.fromFile(f).toString()) } }
    val logoPicker = com.openlauncher.app.ui.components.rememberFileImporter(
        dirName = "header_logo", mimeType = "image/*",
        extensions = com.openlauncher.app.ui.components.IMAGE_EXTENSIONS, replaceOld = true,
        isValid = ::isImageFile
    ) { f -> onUpdate { copy(headerLogoPath = f.path) } }

    val isDayMode = LocalDayMode.current
    val screenBg  = MaterialTheme.colorScheme.background

    // Lazy (lexus.63): opening Settings composed every row at once, seconds on the unit (owner, 2026-12-09)
    val list    = androidx.compose.foundation.lazy.rememberLazyListState()
    val tracker = remember { SectionTracker(list) }
    // Hoisted out of their sections: a lazy item leaves composition when scrolled away
    var calibrationStatus    by remember { mutableStateOf<String?>(null) }
    val coroutineScope       = rememberCoroutineScope()
    var isCalibratingCompass by remember { mutableStateOf(false) }
    var compassCountdown     by remember { mutableIntStateOf(0) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(screenBg)
    ) {
    // Section list on the left (tap to jump, follows the scroll); settings on the right
    Row(Modifier.fillMaxSize()) {
    SectionIndex(tracker, accent, isDayMode)
    androidx.compose.foundation.lazy.LazyColumn(
        state               = list,
        modifier            = Modifier.weight(1f).fillMaxHeight(),
        contentPadding      = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        fun section(title: String, content: @Composable ColumnScope.() -> Unit) =
            item(key = title) { SettingsSection(title, content) }

        // ── Permissions ──────────────────────────────────────────────────────
        section("Permissions") {
            val isMediaConnected by com.openlauncher.app.service.MediaListenerService.isConnected.collectAsState()

            // Bumped on ON_RESUME so statuses refresh when the user returns from
            // system settings (recomposition alone doesn't re-run these checks)
            var permissionRefresh by remember { mutableIntStateOf(0) }
            val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) permissionRefresh++
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            val hasLocation = remember(permissionRefresh) {
                androidx.core.content.ContextCompat.checkSelfPermission(
                    context, android.Manifest.permission.ACCESS_FINE_LOCATION
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            }
            val isDefaultLauncher = remember(permissionRefresh) {
                val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                context.packageManager.resolveActivity(
                    home, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY
                )?.activityInfo?.packageName == context.packageName
            }

            val homeRoleLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { permissionRefresh++ }

            val locationPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { permissionRefresh++ }

            val backServiceOn = remember(permissionRefresh) {
                com.openlauncher.app.service.BackKeyService.isEnabled(context)
            }
            // Owner 2026-12-09: one line while all four are granted; the rows show when one is missing or on tap
            var expanded by remember { mutableStateOf(false) }
            if (isDefaultLauncher && isMediaConnected && backServiceOn && hasLocation && !expanded) SettingsButton(
                label    = "All permissions granted",
                sublabel = "Default launcher, notification access, Back Button service, location · tap to see them",
                icon     = Icons.Default.CheckCircle,
                accent   = accent,
                onClick  = { expanded = true }
            ) else {
            SettingsButton(
                label    = "Set as Default Launcher",
                sublabel = if (isDefaultLauncher) "Active — Open Launcher is the home app"
                           else "Required so the head unit boots into Open Launcher",
                icon     = Icons.Default.Home,
                accent   = if (isDefaultLauncher) accent else Color(0xFF993333),
                onClick  = {
                    // Preferred: the system home-role dialog (API 29+). Vendor ROMs
                    // sometimes ship without it, so fall through to the home-settings
                    // screen, then the default-apps screen.
                    var launched = false
                    if (android.os.Build.VERSION.SDK_INT >= 29) {
                        val rm = context.getSystemService(android.app.role.RoleManager::class.java)
                        if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME) &&
                            !rm.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)
                        ) {
                            launched = runCatching {
                                homeRoleLauncher.launch(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME))
                            }.isSuccess
                        }
                    }
                    if (!launched) {
                        launched = runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }.isSuccess
                    }
                    if (!launched) {
                        runCatching {
                            context.startActivity(
                                Intent("android.settings.MANAGE_DEFAULT_APPS_SETTINGS")
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                }
            )
            SettingsDivider()
            SettingsButton(
                label    = "Notification Access",
                sublabel = if (isMediaConnected) "Granted — media controls active" else "Required for Now Playing widget",
                icon     = if (isMediaConnected) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                accent   = if (isMediaConnected) accent else Color(0xFF993333),
                onClick  = {
                    context.startActivity(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            )
            SettingsDivider()
            SettingsButton(
                label    = "Back Button Service",
                sublabel = if (backServiceOn) "On — Back acts as Home in the apps under Back Button"
                           else "Off — turn on \"Open Launcher Back Button\" in Accessibility",
                icon     = Icons.Default.ArrowBack,
                accent   = if (backServiceOn) accent else Color(0xFF993333),
                onClick  = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            )
            // ponytail: no "Draw Over Other Apps" row here; the only user, Nav → Corner controls,
            // asks for it when it's switched on (PiP, the old user, was deleted upstream in v0.0.4).
            SettingsDivider()
            SettingsButton(
                label    = "Location Access",
                sublabel = if (hasLocation) "Granted — GPS, compass & weather active" else "Required for compass, speed & weather",
                icon     = if (hasLocation) Icons.Default.LocationOn else Icons.Default.LocationOff,
                accent   = if (hasLocation) accent else Color(0xFF993333),
                onClick  = {
                    if (!hasLocation) {
                        // Ask in-app first — previously the only grant path was the
                        // onboarding flow; skipping it left GPS features dead forever
                        locationPermissionLauncher.launch(arrayOf(
                            android.Manifest.permission.ACCESS_FINE_LOCATION,
                            android.Manifest.permission.ACCESS_COARSE_LOCATION
                        ))
                    } else {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${context.packageName}")
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                }
            )
            // Owner 2026-12-10: no way back to one line once opened
            if (isDefaultLauncher && isMediaConnected && backServiceOn && hasLocation) {
                SettingsDivider()
                SettingsButton(
                    label    = "Hide permissions",
                    sublabel = "Back to one line",
                    icon     = Icons.Default.ExpandLess,
                    accent   = accent,
                    onClick  = { expanded = false }
                )
            }
            }   // end of the four permission rows
        }

        // ── Vehicle Name ─────────────────────────────────────────────────────
        section("Vehicle") {
            var nameInput by remember(settings.vehicleName) { mutableStateOf(settings.vehicleName) }
            SettingsRow(
                label    = "Vehicle Name",
                sublabel = "",
                icon     = Icons.Default.DirectionsCar
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value         = nameInput,
                        onValueChange = { nameInput = it },
                        placeholder   = { Text("MY CAR", color = if (isDayMode) Color(0xFF999999) else Color(0xFF444444), fontSize = 12.sp) },
                        singleLine    = true,
                        textStyle     = LocalTextStyle.current.copy(fontSize = 12.sp, color = if (isDayMode) Color(0xFF111111) else Color.White),
                        colors        = outlinedFieldColors(accent),
                        modifier      = Modifier.width(140.dp)
                    )
                    if (nameInput != settings.vehicleName) {
                        IconButton(onClick = { onUpdate { copy(vehicleName = nameInput) } }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Check, "Save", tint = accent, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            SettingsDivider()

            // Owner 2026-12-09: rarely changed, so one line until tapped
            var sidebarOpen by remember { mutableStateOf(false) }
            val sidebarSide = when (settings.sidebarPosition) {
                SidebarPosition.LEFT   -> "Left"
                SidebarPosition.RIGHT  -> "Right"
                SidebarPosition.BOTTOM -> "Bottom"
            }
            if (!sidebarOpen) SettingsButton(
                label    = "Sidebar position: $sidebarSide",
                sublabel = "Tap to change",
                icon     = Icons.Default.SwapHoriz,
                accent   = accent,
                onClick  = { sidebarOpen = true }
            ) else {
            SettingsRow(
                label    = "Sidebar Position",
                sublabel = when (settings.sidebarPosition) {
                    SidebarPosition.LEFT   -> "Left side"
                    SidebarPosition.RIGHT  -> "Right side"
                    SidebarPosition.BOTTOM -> "Bottom"
                },
                icon     = Icons.Default.SwapHoriz
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SidebarPosition.entries.forEach { pos ->
                        FilterChip(
                            selected = settings.sidebarPosition == pos,
                            onClick  = { onUpdate { copy(sidebarPosition = pos) } },
                            label    = {
                                Text(
                                    when (pos) {
                                        SidebarPosition.LEFT   -> "Left"
                                        SidebarPosition.RIGHT  -> "Right"
                                        SidebarPosition.BOTTOM -> "Bottom"
                                    },
                                    fontSize = 9.sp,
                                    letterSpacing = 0.5.sp
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accent,
                                selectedLabelColor     = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                    }
                }
            }

            if (settings.sidebarPosition == SidebarPosition.BOTTOM) {
                SettingsDivider()
                SettingsRow(
                    label    = "Shortcuts Side",
                    sublabel = if (settings.bottomBarShortcutsRight) "Right — nav buttons on left" else "Left — nav buttons on right",
                    icon     = Icons.Default.FormatAlignRight
                ) {
                    Switch(
                        checked         = settings.bottomBarShortcutsRight,
                        onCheckedChange = { onUpdate { copy(bottomBarShortcutsRight = it) } },
                        colors          = switchColors(accent)
                    )
                }
            }
            SettingsDivider()
            SettingsButton(
                label    = "Done",
                sublabel = "Back to one line",
                icon     = Icons.Default.ExpandLess,
                accent   = accent,
                onClick  = { sidebarOpen = false }
            )
            }

            SettingsDivider()

            SettingsRow(
                label    = "Show Android System Bars",
                sublabel = "Keep the head unit's status and navigation bars visible",
                icon     = Icons.Default.Settings
            ) {
                Switch(
                    checked         = settings.showSystemBars,
                    onCheckedChange = { onUpdate { copy(showSystemBars = it) } },
                    colors          = switchColors(accent)
                )
            }

            SettingsDivider()

            SettingsRow(
                label    = "Look Up Album Art Online",
                sublabel = "For songs that arrive without art, e.g. Bluetooth · sends artist and title to Apple's iTunes search",
                icon     = Icons.Default.Album
            ) {
                Switch(
                    checked         = settings.lookupAlbumArt,
                    onCheckedChange = { onUpdate { copy(lookupAlbumArt = it) } },
                    colors          = switchColors(accent)
                )
            }

        }

        // ── Sidebar Shortcuts ─────────────────────────────────────────────────
        section("Sidebar") {
            settings.shortcuts.forEachIndexed { index, shortcut ->
                if (index > 0) SettingsDivider()
                SettingsRow(
                    label    = "Slot ${index + 1}",
                    sublabel = when {
                        shortcut.label.isNotEmpty()       -> shortcut.label
                        shortcut.packageName.isNotEmpty() -> shortcut.packageName
                        else                              -> "Empty"
                    },
                    icon     = Icons.Default.Apps
                ) {
                    if (settings.shortcuts.size > 1) {
                        IconButton(
                            onClick  = {
                                onUpdate {
                                    copy(shortcuts = shortcuts.toMutableList().also { it.removeAt(index) })
                                }
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Close, null, tint = Color(0xFF993333), modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }

            SettingsDivider()

            SettingsButton(
                label    = "Add Slot",
                sublabel = "Append an empty shortcut to the sidebar",
                icon     = Icons.Default.Add,
                accent   = accent,
                onClick  = { onUpdate { copy(shortcuts = shortcuts + ShortcutConfig()) } }
            )
        }

        // ── Back Button ──────────────────────────────────────────────────────
        section("Back Button") {
            var showAll by remember { mutableStateOf(false) }
            // The App Library's list (LauncherViewModel.apps, loaded once off the main thread), not a
            // PackageManager query on every open: that ran in composition and slowed opening Settings
            val apps = remember(apps) {
                apps.filter { it.hasLauncherIcon && it.packageName != context.packageName }
                    .map { it.packageName to it.appName }
                    .sortedBy { it.second.lowercase() }
            }
            SettingsButton(
                label    = if (showAll) "Hide app list" else "Choose apps",
                sublabel = "In these apps Back goes Home and leaves them running. Other apps keep normal Back.",
                icon     = Icons.Default.Apps,
                accent   = accent,
                onClick  = { showAll = !showAll }
            )
            apps.filter { showAll || it.first in settings.backAsHomeApps }.forEach { (pkg, label) ->
                SettingsDivider()
                SettingsRow(label = label, sublabel = pkg, icon = Icons.Default.ArrowBack) {
                    Switch(
                        checked = pkg in settings.backAsHomeApps,
                        onCheckedChange = { on -> onUpdate {
                            copy(backAsHomeApps = if (on) backAsHomeApps + pkg else backAsHomeApps - pkg)
                        } },
                        colors = switchColors(accent)
                    )
                }
            }
        }

        // ── Appearance ───────────────────────────────────────────────────────
        section("Appearance") {
            // Display Mode
            SettingsRow(
                label    = "Display Mode",
                sublabel = when (settings.dayNightMode) {
                    DayNightMode.DARK   -> "Always dark"
                    DayNightMode.LIGHT  -> "Always light"
                    DayNightMode.AUTO   -> "Sunrise / sunset"
                    DayNightMode.SYSTEM -> "Follows system theme"
                },
                icon = when (settings.dayNightMode) {
                    DayNightMode.DARK   -> Icons.Default.NightlightRound
                    DayNightMode.LIGHT  -> Icons.Default.LightMode
                    DayNightMode.AUTO   -> Icons.Default.Brightness4
                    DayNightMode.SYSTEM -> Icons.Default.PhoneAndroid
                }
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DayNightMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.dayNightMode == mode,
                            onClick  = { onUpdate { copy(dayNightMode = mode) } },
                            label    = {
                                Text(
                                    text      = when (mode) {
                                        DayNightMode.DARK   -> "Dark"
                                        DayNightMode.LIGHT  -> "Light"
                                        DayNightMode.AUTO   -> "Sunset"
                                        DayNightMode.SYSTEM -> "System"
                                    },
                                    fontSize  = 9.sp,
                                    letterSpacing = 0.5.sp
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accent,
                                selectedLabelColor     = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                    }
                }
            }

            SettingsDivider()

            // Home Grid Size — picking a size re-flows widgets (LauncherViewModel.setHomeGrid)
            SettingsRow(
                label    = "Home Grid Size",
                sublabel = "${settings.gridCols} columns × ${settings.gridRows} rows · " +
                    "${settings.gridCols * settings.gridRows} cells · widgets re-flow to fit",
                icon     = Icons.Default.GridView
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    HOME_GRID_OPTIONS.forEach { grid ->
                        FilterChip(
                            selected = settings.homeGrid == grid,
                            onClick  = { onSetHomeGrid(grid) },
                            label    = {
                                Text(
                                    text          = grid.replace('x', '×'),
                                    fontSize      = 9.sp,
                                    letterSpacing = 0.5.sp
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accent,
                                selectedLabelColor     = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                    }
                }
            }

            SettingsDivider()

            BrightnessSetting("Day Brightness", settings.dayBrightness, accent) { onUpdate { copy(dayBrightness = it) } }

            SettingsDivider()

            BrightnessSetting("Night Brightness", settings.nightBrightness, accent) { onUpdate { copy(nightBrightness = it) } }

            SettingsDivider()

            SettingsRow(
                label    = "24-Hour Clock",
                sublabel = if (settings.use24HourClock) "14:30" else "2:30 PM",
                icon     = Icons.Default.Schedule
            ) {
                Switch(
                    checked         = settings.use24HourClock,
                    onCheckedChange = { onUpdate { copy(use24HourClock = it) } },
                    colors          = switchColors(accent)
                )
            }

            SettingsDivider()

            SettingsRow(
                label    = "Screen Off Button",
                sublabel = "Power icon on Home turns the display off, like TopWay's button · tap anywhere to wake",
                icon     = Icons.Default.PowerSettingsNew
            ) {
                Switch(
                    checked         = settings.showScreenOffButton,
                    onCheckedChange = { onUpdate { copy(showScreenOffButton = it) } },
                    colors          = switchColors(accent)
                )
            }

            SettingsDivider()

            // Accent color
            SettingsRow(
                label    = "Accent Color",
                sublabel = "UI highlight color · white shows as near-black in light mode",
                icon     = Icons.Default.Palette
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(settings.accentColor))
                        .clickable { showAccentPicker = true }
                )
            }

            SettingsDivider()

            // Background color + gradient
            SettingsRow(
                label    = "Background",
                sublabel = (if (settings.useGradient) "Start → End colour" else "Solid colour") + " · Home screen · dark mode only",
                icon     = Icons.Default.FormatColorFill
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment     = Alignment.CenterVertically
                ) {
                    // Start color swatch
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(settings.backgroundColor))
                            .clickable { showBgPicker = true }
                    )
                    if (settings.useGradient) {
                        androidx.compose.material3.Icon(
                            Icons.Default.ArrowForward, null,
                            tint = if (isDayMode) Color(0xFF999999) else Color(0xFF555555), modifier = Modifier.size(14.dp)
                        )
                        // End color swatch
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(settings.gradientEndColor))
                                .clickable { showGradientEndPicker = true }
                        )
                    }
                    if (settings.useCustomBackgroundColor) {
                        TextButton(
                            onClick = {
                                onUpdate {
                                    copy(
                                        useCustomBackgroundColor = false,
                                        backgroundColor = Color.Black.toArgb(),
                                        useGradient = false
                                    )
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("DEFAULT", color = accent, fontSize = 9.sp, letterSpacing = 1.sp)
                        }
                    }
                }
            }

            SettingsDivider()

            // Font Color row
            SettingsRow(
                label    = "Font Color",
                sublabel = "Custom text color in dark mode",
                icon     = Icons.Default.FormatSize
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(settings.fontColor))
                        .clickable { showFontColorPicker = true }
                )
            }

            SettingsDivider()

            SettingsRow(
                label    = "Use Gradient",
                sublabel = if (settings.wallpaperUri.isNotEmpty()) "Hidden while a wallpaper is set"
                           else "Blend two colors behind the Home widgets · dark mode only",
                icon     = Icons.Default.Gradient
            ) {
                // The background only draws when useCustomBackgroundColor is on, and both
                // colours default to black — so the switch alone used to change nothing
                Switch(checked = settings.useGradient,
                    onCheckedChange = { on -> onUpdate { copy(
                        useGradient = on,
                        useCustomBackgroundColor = useCustomBackgroundColor || on,
                        gradientEndColor = if (on && gradientEndColor == backgroundColor) 0xFF2B2F36.toInt() else gradientEndColor
                    ) } },
                    colors = switchColors(accent))
            }

            if (settings.useGradient) {
                SettingsDivider()
                SettingsRow(
                    label    = "Gradient Direction",
                    sublabel = when (settings.gradientDirection) {
                        GradientDirection.TOP_TO_BOTTOM -> "Top to Bottom"
                        GradientDirection.LEFT_TO_RIGHT -> "Left to Right"
                        GradientDirection.DIAGONAL      -> "Diagonal (Linear)"
                        GradientDirection.RADIAL        -> "Radial (Circular)"
                    },
                    icon     = Icons.Default.TrendingFlat
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        GradientDirection.entries.forEach { dir ->
                            FilterChip(
                                selected = settings.gradientDirection == dir,
                                onClick  = { onUpdate { copy(gradientDirection = dir) } },
                                label    = {
                                    Text(
                                        text      = when (dir) {
                                            GradientDirection.TOP_TO_BOTTOM -> "Vertical"
                                            GradientDirection.LEFT_TO_RIGHT -> "Horizontal"
                                            GradientDirection.DIAGONAL      -> "Diagonal"
                                            GradientDirection.RADIAL        -> "Radial"
                                        },
                                        fontSize  = 9.sp,
                                        letterSpacing = 0.5.sp
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = accent,
                                    selectedLabelColor     = MaterialTheme.colorScheme.onPrimary
                                )
                            )
                        }
                    }
                }
            }

            SettingsDivider()

            // Header logo
            SettingsButton(
                label    = "Header Logo",
                sublabel = if (settings.headerLogoPath.isNotEmpty()) "Shown before the vehicle name — tap to change"
                           else "Choose an image to show before the vehicle name",
                icon     = Icons.Default.Image,
                accent   = accent,
                onClick  = logoPicker
            )
            if (settings.headerLogoPath.isNotEmpty()) {
                TextButton(
                    onClick  = {
                        java.io.File(context.filesDir, "header_logo").listFiles()?.forEach { it.delete() }
                        onUpdate { copy(headerLogoPath = "") }
                    },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text("REMOVE LOGO", color = Color(0xFF993333), fontSize = 9.sp, letterSpacing = 1.sp)
                }
            }

            SettingsDivider()

            // Wallpaper
            SettingsButton(
                label    = "Set Wallpaper",
                sublabel = if (settings.wallpaperUri.isNotEmpty()) "Custom wallpaper active" else "Choose an image from the USB stick or gallery",
                icon     = Icons.Default.Wallpaper,
                accent   = accent,
                onClick  = wallpaperPicker
            )
            if (settings.wallpaperUri.isNotEmpty()) {
                Column {
                    SettingsRow(
                        label    = "Wallpaper Dim",
                        sublabel = "${"%.0f".format(settings.wallpaperDim * 100)}%",
                        icon     = Icons.Default.BrightnessLow
                    ) {}
                    Slider(
                        value         = settings.wallpaperDim,
                        onValueChange = { onUpdate { copy(wallpaperDim = it) } },
                        valueRange    = 0f..0.95f,
                        steps         = 18,
                        colors        = sliderColors(accent),
                        modifier      = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        onClick  = {
                            java.io.File(context.filesDir, "wallpaper").listFiles()?.forEach { it.delete() }
                            onUpdate { copy(wallpaperUri = "") }
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("REMOVE WALLPAPER", color = Color(0xFF993333), fontSize = 9.sp, letterSpacing = 1.sp)
                    }
                }
            }
        }

        // ── Typography ───────────────────────────────────────────────────────
        section("Typography") {
            SettingsRow(label = "Font", sublabel = fontDisplayName(settings.appFont), icon = Icons.Default.FontDownload) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    com.openlauncher.app.data.AppFont.entries.forEach { font ->
                        FilterChip(
                            selected = settings.appFont == font,
                            onClick  = { onUpdate { copy(appFont = font) } },
                            label    = { Text(fontDisplayName(font), fontSize = 9.sp, letterSpacing = 0.5.sp) },
                            colors   = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accent,
                                selectedLabelColor     = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                    }
                }
            }

            SettingsDivider()

            SettingsRow(label = "Bold Font", sublabel = "Heavier weight across all text", icon = Icons.Default.FormatBold) {
                Switch(
                    checked         = settings.fontBold,
                    onCheckedChange = { onUpdate { copy(fontBold = it) } },
                    colors          = switchColors(accent)
                )
            }

            SettingsDivider()

            Column {
                SettingsRow(
                    label    = "Text Scale",
                    sublabel = "${"%.0f".format(settings.textScale * 100)}%",
                    icon     = Icons.Default.TextFields
                ) {}
                Slider(
                    value         = settings.textScale,
                    onValueChange = { onUpdate { copy(textScale = it) } },
                    valueRange    = 0.8f..1.4f,
                    steps         = 5,
                    colors        = sliderColors(accent),
                    modifier      = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                )
            }

            SettingsDivider()

            Column {
                SettingsRow(
                    label    = "UI Scale",
                    sublabel = "${"%.0f".format(settings.uiScale * 100)}%  — scales all elements",
                    icon     = Icons.Default.ZoomIn
                ) {}
                Slider(
                    value         = settings.uiScale,
                    onValueChange = { onUpdate { copy(uiScale = it) } },
                    valueRange    = 0.7f..1.5f,
                    steps         = 7,
                    colors        = sliderColors(accent),
                    modifier      = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                )
            }
        }

        // ── Nav ──────────────────────────────────────────────────────────────
        section("Nav") {
            // Re-checked on every resume: the owner comes back from the permission screens
            var resumes by remember { mutableIntStateOf(0) }
            androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { resumes++ }
            val canDraw = remember(resumes) { com.openlauncher.app.nav.CornerOverlay.canDraw(context) }
            val a11yOn  = remember(resumes) { com.openlauncher.app.service.BackKeyService.isEnabled(context) }
            val missing = listOfNotNull(
                "Display over other apps".takeIf { !canDraw },
                "the \"Open Launcher Back Button\" accessibility service".takeIf { !a11yOn },
            )
            SettingsRow(
                label    = "Corner controls over OsmAnd+",
                sublabel = if (settings.cornerOverOsmand && missing.isNotEmpty()) "Needs ${missing.joinToString(" and ")}"
                           else "Song, play/pause, mute and 50% / 25% volume in the top-right corner while OsmAnd+ is in front",
                icon     = Icons.Default.Navigation
            ) {
                Switch(
                    checked         = settings.cornerOverOsmand,
                    onCheckedChange = { on ->
                        onUpdate { copy(cornerOverOsmand = on) }
                        if (on && !canDraw) runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    colors          = switchColors(accent)
                )
            }
        }

        // ── Diagnostics ──────────────────────────────────────────────────────
        section("Diagnostics") {
            val diag  = com.openlauncher.app.util.Diagnostics
            val scope = rememberCoroutineScope()
            val pkg   = context.packageName
            fun hasStorage() = androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED

            // Read once when this section shows, then every 2 s only while the Logs dialog is open
            // (stick in/out, log growth). ponytail: a FileObserver / USB mount broadcast if it ever needs to be instant
            var logsOpen   by remember { mutableStateOf(false) }
            var keptAlive  by remember { mutableStateOf(false) }
            var osmKept    by remember { mutableStateOf(false) }
            var keepError  by remember { mutableStateOf<String?>(null) }
            var stickOk    by remember { mutableStateOf(false) }
            var logBytes   by remember { mutableLongStateOf(0L) }
            val save       by diag.saveState.collectAsState()
            var sysRec     by remember { mutableStateOf(false) }
            var termuxErr  by remember { mutableStateOf<String?>(null) }
            var storageOk  by remember { mutableStateOf(hasStorage()) }
            LaunchedEffect(logsOpen) {
                while (true) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        storageOk = hasStorage()
                        keptAlive = diag.isKeptAlive(pkg)
                        osmKept   = diag.isKeptAlive(com.openlauncher.app.nav.OsmAnd.PACKAGE)
                        stickOk   = diag.stickWritable()
                        logBytes  = diag.logsBytes(context)
                        sysRec    = diag.systemLogsRecording()
                    }
                    if (!logsOpen) break
                    delay(2_000)
                }
            }

            fun applyKeep(on: Boolean, p: String = pkg) = scope.launch {
                val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    diag.setKeptAlive(p, on).also {
                        keptAlive = diag.isKeptAlive(pkg)
                        osmKept   = diag.isKeptAlive(com.openlauncher.app.nav.OsmAnd.PACKAGE)
                    }
                }
                keepError = r.exceptionOrNull()?.let { "Couldn't change the file: ${it.message}" }
            }
            // Android asks the user once whether LexLauncher may run commands in Termux
            val termuxPermission = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) onUpdate { copy(systemLogs = true) }
                else termuxErr = "Not allowed (or Termux isn't installed)"
            }
            var afterGrant by remember { mutableStateOf<(() -> Unit)?>(null) }
            val storagePermission = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                storageOk = granted
                if (granted) afterGrant?.invoke() else keepError = "Needs storage permission"
                afterGrant = null
            }

            fun keep(on: Boolean, p: String = pkg) {
                keepError = null
                if (hasStorage()) applyKeep(on, p)
                else {
                    afterGrant = { applyKeep(on, p) }
                    storagePermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }
            SettingsRow(
                label    = "Stay running when the car sleeps",
                sublabel = keepError
                    ?: if (!storageOk) "Needs storage permission"
                    else if (keptAlive) "On · listed in ${diag.KEEP_FILE.path}"
                    else "Off · TopWay closes LexLauncher when the car sleeps",
                icon     = Icons.Default.Bedtime
            ) {
                Switch(
                    checked         = keptAlive,
                    onCheckedChange = { keep(it) },
                    colors          = switchColors(accent)
                )
            }
            SettingsDivider()
            // TWService force-stops net.osmand.plus at ignition-off; listed, it's left running (NAV-8)
            SettingsRow(
                label    = "Keep OsmAnd+ running when the car sleeps",
                sublabel = keepError   // same file as the switch above
                    ?: if (!storageOk) "Needs storage permission"
                    else if (osmKept) "On · listed in ${diag.KEEP_FILE.path}"
                    else "Off · TopWay closes OsmAnd+ when the car sleeps",
                icon     = Icons.Default.Bedtime
            ) {
                Switch(
                    checked         = osmKept,
                    onCheckedChange = { keep(it, com.openlauncher.app.nav.OsmAnd.PACKAGE) },
                    colors          = switchColors(accent)
                )
            }
            SettingsDivider()
            // Owner 2026-12-09: the log switches live in one dialog
            SettingsButton(
                label    = "Logs",
                sublabel = (if (settings.recordLogs) "Recording · ${logBytes / 1_000_000} MB" else "Not recording") +
                           " · system logs " + (if (settings.systemLogs) "on" else "off"),
                icon     = Icons.Default.Description,
                accent   = accent,
                onClick  = { logsOpen = true }
            )
            if (logsOpen) LexDialog(
                isDayMode = isDayMode,
                title     = "LOGS",
                body      = "System logs (via Termux) are only needed while chasing a problem; launcher logs are enough day to day.",
                onDismiss = { logsOpen = false },
                content   = { _ -> Column {
                    SettingsRow(
                        label    = "Record logs",
                        sublabel = if (settings.recordLogs) "Saving to unit memory · ${logBytes / 1_000_000} MB" else "Off",
                        icon     = Icons.Default.Description
                    ) {
                        Switch(
                            checked         = settings.recordLogs,
                            onCheckedChange = { onUpdate { copy(recordLogs = it) } },
                            colors          = switchColors(accent)
                        )
                    }

                    SettingsDivider()
                    SettingsRow(
                        label    = "System logs (via Termux)",
                        sublabel = termuxErr ?: when {
                            !settings.systemLogs -> "Off · turn on when a test asks for it"
                            !stickOk && !storageOk -> "On · needs storage permission or the stick"
                            sysRec               -> "On · Termux records every app's log to the stick, or the unit's Download"
                            else                 -> "On · not recording yet. If this stays, run termux-link-setup.sh in Termux once"
                        },
                        icon     = Icons.Default.Terminal
                    ) {
                        Switch(
                            checked         = settings.systemLogs,
                            onCheckedChange = { on ->
                                termuxErr = null
                                val allowed = androidx.core.content.ContextCompat.checkSelfPermission(context, diag.TERMUX_PERMISSION) ==
                                    android.content.pm.PackageManager.PERMISSION_GRANTED
                                if (!on || allowed) onUpdate { copy(systemLogs = on) }
                                else termuxPermission.launch(diag.TERMUX_PERMISSION)
                            },
                            colors          = switchColors(accent)
                        )
                    }

                    SettingsDivider()

                    val saving = save == com.openlauncher.app.util.Diagnostics.SaveState.SAVING
                    SettingsButton(
                        label    = if (stickOk) "Save to stick" else "Save logs",
                        sublabel = when {
                            saving                  -> if (settings.systemLogs) "Saving… (Termux too, up to a minute)" else "Saving…"
                            save == com.openlauncher.app.util.Diagnostics.SaveState.SAVED ||
                                save == com.openlauncher.app.util.Diagnostics.SaveState.FAILED -> diag.saveMessage
                            stickOk                 -> if (settings.systemLogs) "Launcher + system logs · same as the top-bar button"
                                                       else "Launcher logs · same as the top-bar button"
                            !storageOk              -> "Needs storage permission"
                            else                    -> "No stick · saves to the unit's Download folder for a Wi-Fi pull"
                        },
                        icon     = Icons.Default.Usb,
                        accent   = accent,
                        onClick  = {
                            if (saving) return@SettingsButton
                            if (!storageOk) {
                                afterGrant = { diag.save(context, settings.systemLogs) }
                                storagePermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                return@SettingsButton
                            }
                            diag.save(context, settings.systemLogs)
                        }
                    )
                } }
            ) { c ->
                Spacer(Modifier.weight(1f))
                DialogSolid("DONE", c) { logsOpen = false }
            }

            SettingsDivider()
            // GPS & Calibration, moved here (owner 2026-12-09): rarely needed
            // 1. Reset A-GPS Button
            SettingsButton(
                label    = "Reset A-GPS Assistance Data",
                sublabel = calibrationStatus ?: "Forces cold start to download fresh satellite orbits entirely offline",
                icon     = Icons.Default.MyLocation,
                accent   = accent,
                onClick  = {
                    calibrationStatus = "Clearing A-GPS cache..."
                    val lm = context.getSystemService(android.content.Context.LOCATION_SERVICE) as android.location.LocationManager
                    var success = false
                    try {
                        // "delete_aiding_data" is the command AOSP's GPS provider
                        // actually recognizes (requires ACCESS_LOCATION_EXTRA_COMMANDS)
                        success = lm.sendExtraCommand(android.location.LocationManager.GPS_PROVIDER, "delete_aiding_data", android.os.Bundle())
                        lm.sendExtraCommand(android.location.LocationManager.GPS_PROVIDER, "force_xtra_injection", null)
                        lm.sendExtraCommand(android.location.LocationManager.GPS_PROVIDER, "force_time_injection", null)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }

                    calibrationStatus = if (success) {
                        "Cold start forced — go outdoors for a fresh satellite lock (2–3 min)"
                    } else {
                        "Not supported by this device's GPS driver — no data was cleared"
                    }
                }
            )
            
            SettingsDivider()
            
            // 2. Drive-in-circles magnetometer sweep. Android's sensor stack
            // self-calibrates the magnetometer continuously — the circles feed it
            // diverse readings. The timer guides the sweep; it does not (and
            // cannot) apply offsets itself, so the message must not claim it did.
            SettingsButton(
                label    = "Magnetometer Sweep (Parking Lot)",
                sublabel = if (isCalibratingCompass) {
                    "Sweep active: Drive slowly in two 360° circles... (${compassCountdown}s remaining)"
                } else {
                    "Guided sweep — Android self-calibrates the compass while you circle"
                },
                icon     = Icons.Default.Navigation,
                accent   = if (isCalibratingCompass) Color.Green else accent,
                onClick  = {
                    if (!isCalibratingCompass) {
                        isCalibratingCompass = true
                        compassCountdown = 30
                        coroutineScope.launch {
                            while (compassCountdown > 0) {
                                delay(1000)
                                compassCountdown--
                            }
                            isCalibratingCompass = false
                            calibrationStatus = "Sweep complete — check the compass widget; if heading is still off, use the manual offset below"
                        }
                    }
                }
            )

            SettingsDivider()

            // 4. Manual Compass Heading Offset Slider
            Column(modifier = Modifier.padding(bottom = 8.dp)) {
                SettingsRow(
                    label    = "Compass Heading Offset",
                    sublabel = "Manual Alignment: ${if (settings.compassOffset >= 0) "+" else ""}${settings.compassOffset.toInt()}°  — aligns compass with vehicle front",
                    icon     = Icons.Default.Explore
                ) {}
                Slider(
                    value         = settings.compassOffset,
                    onValueChange = { onUpdate { copy(compassOffset = it) } },
                    valueRange    = -180f..180f,
                    steps         = 71, // 5 degree steps: 360 / 5 - 1 = 71 steps
                    colors        = sliderColors(accent),
                    modifier      = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                )
            }
        }

        // ── Maintenance ──────────────────────────────────────────────────────
        section("Maintenance") {
            SettingsButton(
                label    = "Back up settings",
                sublabel = backups.firstOrNull()?.let { "Last: ${backupWhen(it)}" } ?: "No backups yet",
                icon     = Icons.Default.Save,
                accent   = accent,
                onClick  = onBackup
            )
            if (backups.isNotEmpty()) {
                SettingsDivider()
                SettingsButton(
                    label    = "Restore settings",
                    sublabel = "From ${backupWhen(backups.first())}" + if (backups.size > 1) " · ${backups.size} backups" else "",
                    icon     = Icons.Default.Restore,
                    accent   = accent,
                    onClick  = { restorePick = backups.first() }
                )
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick  = { resetStep = 1 },
                shape    = RoundedCornerShape(4.dp),
                colors   = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A0000)),
                modifier = Modifier.fillMaxWidth().height(44.dp)
            ) {
                Icon(Icons.Default.RestartAlt, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("Reset to Defaults", color = MaterialTheme.colorScheme.error, fontSize = 13.sp, letterSpacing = 1.sp)
            }
            Spacer(Modifier.height(8.dp))
        }

        item(key = "footer") {
            Text(
                text          = "v${com.openlauncher.app.BuildConfig.VERSION_NAME}  ·  Made by David Lam  ·  2026",
                color         = if (isDayMode) Color(0xFFAAAAAA) else Color(0xFF666666),   // #2A2A2A was unreadable on black
                fontSize      = 10.sp,
                letterSpacing = 1.sp,
                textAlign     = androidx.compose.ui.text.style.TextAlign.Center,
                modifier      = Modifier
                    .fillMaxWidth()
                    .padding(top = 32.dp, bottom = 16.dp)
            )
        }
    }
    } // end Row
    } // end Box

    // ── Dialogs ──────────────────────────────────────────────────────────────
    // Reset and Restore, mocked up 2026-12-06 and restyled 2026-12-07 ("Dialogs in launcher style"):
    // follow day/night like the rest of Settings. The main button is solid, never accent text: in
    // day mode a white accent turns #111111, which vanished on the old fixed dark card.
    if (resetStep != 0) {
        LexDialog(
            isDayMode = isDayMode,
            title     = if (resetStep == 1) "RESET ALL SETTINGS?" else "ARE YOU SURE?",
            body      = if (resetStep == 1) "Home grid, tiles, shortcuts and display settings go back to how they were at install. Your current settings are backed up first."
                        else "Settings are backed up, then reset. Restore them any time from Settings › Maintenance.",
            onDismiss = { resetStep = 0 }
        ) { c ->
            if (resetStep == 1) {
                DialogText("CANCEL", c.muted) { resetStep = 0 }
                Spacer(Modifier.weight(1f))
                DialogText("BACK UP ONLY", c.fg) { resetStep = 0; onBackup() }
                DialogText("RESET…", c.red) { resetStep = 2 }
            } else {
                // swapped sides: a second tap in the same spot lands on CANCEL
                DialogText("YES, RESET", c.red) { resetStep = 0; onReset() }
                Spacer(Modifier.weight(1f))
                DialogSolid("CANCEL", c) { resetStep = 0 }
            }
        }
    }

    restorePick?.let { picked ->
        LexDialog(
            isDayMode = isDayMode,
            title     = "RESTORE SETTINGS",
            body      = "Pick a backup. What you've changed since then is replaced.",
            onDismiss = { restorePick = null },
            content   = { c ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    backups.forEach { b ->
                        val on = b == picked
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (on) c.selected else Color.Transparent)
                                .clickable { restorePick = b }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment     = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                Modifier.size(12.dp).border(1.5.dp, if (on) c.fg else c.muted, CircleShape),
                                contentAlignment = Alignment.Center
                            ) { if (on) Box(Modifier.size(6.dp).clip(CircleShape).background(c.fg)) }
                            Text(backupDay(b), color = c.fg, fontSize = 11.sp)
                            Text(if (b.auto) "BEFORE RESET" else "MANUAL", color = c.muted, fontSize = 9.sp, letterSpacing = 1.sp)
                        }
                    }
                }
            }
        ) { c ->
            DialogText("CANCEL", c.muted) { restorePick = null }
            Spacer(Modifier.weight(1f))
            DialogSolid("RESTORE", c) { restorePick = null; onRestore(picked) }
        }
    }

    if (showAccentPicker) {
        ColorPickerDialog(
            title           = "Accent Color",
            initialColor    = Color(settings.accentColor),
            onColorSelected = { c -> onUpdate { copy(accentColor = c.toArgb()) } },
            onDismiss       = { showAccentPicker = false }
        )
    }

    if (showBgPicker) {
        ColorPickerDialog(
            title           = "Background Color",
            initialColor    = Color(settings.backgroundColor),
            onColorSelected = { c -> 
                onUpdate { 
                    copy(
                        backgroundColor = c.toArgb(),
                        useCustomBackgroundColor = true
                    ) 
                } 
            },
            onDismiss       = { showBgPicker = false }
        )
    }

    if (showGradientEndPicker) {
        ColorPickerDialog(
            title           = "Gradient End Color",
            initialColor    = Color(settings.gradientEndColor),
            onColorSelected = { c -> 
                onUpdate { 
                    copy(
                        gradientEndColor = c.toArgb(),
                        useCustomBackgroundColor = true
                    ) 
                } 
            },
            onDismiss       = { showGradientEndPicker = false }
        )
    }

    if (showFontColorPicker) {
        ColorPickerDialog(
            title           = "Font Color",
            initialColor    = Color(settings.fontColor),
            onColorSelected = { c -> onUpdate { copy(fontColor = c.toArgb()) } },
            onDismiss       = { showFontColorPicker = false }
        )
    }
}

// ── Section index ───────────────────────────────────────────────────────────

/** The settings list and the section last tapped in the index on the left. */
private class SectionTracker(val list: androidx.compose.foundation.lazy.LazyListState) {
    var tapped by mutableStateOf<String?>(null)
}

@Composable
private fun SectionIndex(tracker: SectionTracker, accent: Color, isDayMode: Boolean) {
    val scope   = rememberCoroutineScope()
    val linePx  = with(LocalDensity.current) { 24.dp.toPx() }
    val sections = SECTIONS
    val current by remember { derivedStateOf {
        val l      = tracker.list
        val tapped = tracker.tapped
        // the section whose top has passed a line 24 dp below the top of the list
        val top = l.layoutInfo.visibleItemsInfo.lastOrNull { it.key in SECTIONS && it.offset <= linePx }?.key as? String
            ?: SECTIONS.getOrNull(l.firstVisibleItemIndex)
        // Short sections at the bottom can never scroll up to the top line: once at the
        // end, keep the one that was tapped highlighted
        if (tapped != null && !l.canScrollForward && SECTIONS.indexOf(tapped) > SECTIONS.indexOf(top)) tapped else top
    } }
    val divider  = if (isDayMode) Color(0xFFCCCCCC) else Color(0xFF1E1E1E)
    val onColor  = if (isDayMode) Color(0xFF111111) else Color.White
    val offColor = if (isDayMode) Color(0xFF888888) else Color(0xFF666666)
    val onBg     = if (isDayMode) Color.Black.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.05f)

    Column(
        Modifier
            // grows with Text Scale so "SETTINGS" and the section names stay on their lines
            .width(150.dp * LocalDensity.current.fontScale)
            .fillMaxHeight()
            .drawBehind { drawLine(divider, Offset(size.width, 0f), Offset(size.width, size.height), 1.dp.toPx()) }
            .padding(vertical = 16.dp)
    ) {
        Text(
            text          = "SETTINGS",
            style         = MaterialTheme.typography.titleLarge,
            color         = if (isDayMode) Color(0xFF111111) else accent,
            letterSpacing = 3.sp,
            fontSize      = 14.sp,
            modifier      = Modifier.padding(start = 20.dp, bottom = 12.dp)
        )
        Column(Modifier.verticalScroll(rememberScrollState())) {
            sections.forEach { title ->
                val on = title == current
                Text(
                    text          = title.uppercase(),
                    color         = if (on) onColor else offColor,
                    fontSize      = 10.sp,
                    letterSpacing = 2.sp,
                    maxLines      = 2,   // "GPS & CALIBRATION" was cut to "GPS &"
                    modifier      = Modifier
                        .fillMaxWidth()
                        .background(if (on) onBg else Color.Transparent)
                        .drawBehind { if (on) drawRect(onColor, size = size.copy(width = 2.dp.toPx())) }
                        .clickable {
                            tracker.tapped = title
                            // ponytail: instant jump. animateScrollToItem composed every section on the way
                            // (one big item each), so long jumps stuttered; scrolling one by one was fine
                            scope.launch { tracker.list.scrollToItem(SECTIONS.indexOf(title)) }
                        }
                        .padding(start = 20.dp, end = 8.dp, top = 13.dp, bottom = 13.dp)
                )
            }
        }
    }
}

// ── Helpers ─────────────────────────────────────────────────────────────────

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val isDayMode     = LocalDayMode.current
    val sectionColor  = if (isDayMode) Color(0xFF888888) else Color(0xFF3A3A3A)
    val dividerColor  = if (isDayMode) Color(0xFFCCCCCC) else Color(0xFF1E1E1E)
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Text(
            text          = title.uppercase(),
            style         = MaterialTheme.typography.labelSmall,
            color         = sectionColor,
            letterSpacing = 2.sp,
            modifier      = Modifier.padding(top = 16.dp, bottom = 6.dp)
        )
        HorizontalDivider(color = dividerColor)
        Column(modifier = Modifier.fillMaxWidth(), content = content)
        HorizontalDivider(color = dividerColor)
    }
}

/** Launcher brightness for one theme: switch off = system default (-1), on = 5..100 %. */
@Composable
private fun BrightnessSetting(label: String, value: Int, accent: Color, onChange: (Int) -> Unit) {
    Column {
        SettingsRow(
            label    = label,
            sublabel = if (value < 0) "System default" else "$value% — launcher screen only",
            icon     = Icons.Default.BrightnessMedium
        ) {
            Switch(
                checked         = value >= 0,
                onCheckedChange = { onChange(if (it) 50 else -1) },
                colors          = switchColors(accent)
            )
        }
        if (value >= 0) {
            Slider(
                value         = value.toFloat(),
                onValueChange = { onChange(it.roundToInt()) },
                valueRange    = 5f..100f,
                steps         = 18,
                colors        = sliderColors(accent),
                modifier      = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
private fun SettingsRow(
    label: String,
    sublabel: String = "",
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable RowScope.() -> Unit
) {
    val isDayMode   = LocalDayMode.current
    val labelColor  = if (isDayMode) Color(0xFF111111) else Color(0xFFDDDDDD)
    val subColor    = if (isDayMode) Color(0xFF888888) else Color(0xFF444444)
    val iconTint    = if (isDayMode) Color(0xFF777777) else MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 0.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = iconTint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = labelColor, fontSize = 13.sp)
            if (sublabel.isNotEmpty())
                Text(sublabel, style = MaterialTheme.typography.labelSmall, color = subColor, fontSize = 11.sp)
        }
        content()
    }
}

@Composable
private fun ColumnScope.SettingsButton(
    label: String,
    sublabel: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    onClick: () -> Unit
) {
    val isDayMode  = LocalDayMode.current
    val labelColor = if (isDayMode) Color(0xFF111111) else Color(0xFFDDDDDD)
    val subColor   = if (isDayMode) Color(0xFF888888) else Color(0xFF444444)
    val chevronC   = if (isDayMode) Color(0xFFBBBBBB) else Color(0xFF2A2A2A)
    val iconTint   = if (isDayMode) Color(0xFF777777) else MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 0.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = iconTint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = labelColor, fontSize = 13.sp)
            if (sublabel.isNotEmpty())
                Text(sublabel, style = MaterialTheme.typography.labelSmall, color = subColor, fontSize = 11.sp)
        }
        Icon(Icons.Default.ChevronRight, null, tint = chevronC, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun ColumnScope.SettingsDivider() {
    val isDayMode = LocalDayMode.current
    HorizontalDivider(color = if (isDayMode) Color(0xFFDDDDDD) else Color(0xFF141414))
}

@Composable
private fun outlinedFieldColors(accent: Color): androidx.compose.material3.TextFieldColors {
    val isDayMode = LocalDayMode.current
    val textColor = if (isDayMode) Color(0xFF111111) else Color.White
    val borderU   = if (isDayMode) Color(0xFFCCCCCC) else Color(0xFF2A2A2A)
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor   = accent,
        unfocusedBorderColor = borderU,
        focusedTextColor     = textColor,
        unfocusedTextColor   = textColor,
        cursorColor          = accent,
        focusedLabelColor    = accent,
        unfocusedLabelColor  = if (isDayMode) Color(0xFF888888) else Color(0xFF666666)
    )
}

@Composable
private fun switchColors(accent: Color): androidx.compose.material3.SwitchColors {
    val isDayMode = LocalDayMode.current
    return SwitchDefaults.colors(
        checkedThumbColor    = if (isDayMode) Color.White else Color.Black,
        checkedTrackColor    = accent,
        uncheckedThumbColor  = if (isDayMode) Color(0xFFBBBBBB) else Color(0xFF888888),
        uncheckedTrackColor  = if (isDayMode) Color(0xFFDDDDDD) else Color(0xFF1E1E1E),
        uncheckedBorderColor = if (isDayMode) Color(0xFFCCCCCC) else Color(0xFF3A3A3A)
    )
}

@Composable
private fun sliderColors(accent: Color): androidx.compose.material3.SliderColors {
    val isDayMode = LocalDayMode.current
    return SliderDefaults.colors(
        thumbColor         = accent,
        activeTrackColor   = accent,
        inactiveTrackColor = if (isDayMode) Color(0xFFCCCCCC) else Color(0xFF2A2A2A)
    )
}


private fun fontDisplayName(font: AppFont): String = when (font) {
    AppFont.SYSTEM          -> "System"
    AppFont.JETBRAINS_MONO  -> "JetBrains Mono"
    AppFont.SOURCE_CODE_PRO -> "Source Code Pro"
}


// ── Launcher-style dialog (same look as the tile-size dialog on Home) ─────────

internal class DialogColors(day: Boolean) {
    val bg       = if (day) Color(0xFFFFFFFF) else Color(0xFF0C0C0C)
    val border   = if (day) Color(0xFFDDE1E5) else Color(0xFF1E1E1E)
    val fg       = if (day) Color(0xFF111111) else Color(0xFFE6E6E6)
    val sub      = if (day) Color(0xFF495057) else Color(0xFF8A8A8A)
    val muted    = if (day) Color(0xFF6C757D) else Color(0xFF777777)
    val red      = if (day) Color(0xFFD92D20) else Color(0xFFFF5A52)
    val solid    = if (day) Color(0xFF111111) else Color.White
    val onSolid  = if (day) Color.White else Color.Black
    val selected = if (day) Color.Black.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.05f)
}

@Composable
internal fun LexDialog(
    isDayMode: Boolean,
    title: String,
    body: String,
    onDismiss: () -> Unit,
    content: @Composable (DialogColors) -> Unit = {},
    buttons: @Composable RowScope.(DialogColors) -> Unit
) {
    val c = remember(isDayMode) { DialogColors(isDayMode) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .widthIn(max = 420.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(c.bg)
                .border(1.dp, c.border, RoundedCornerShape(14.dp))
                .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(title, color = c.fg, fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
            Text(body, color = c.sub, fontSize = 10.sp, lineHeight = 16.sp)
            content(c)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { buttons(c) }
        }
    }
}

@Composable
internal fun DialogText(text: String, color: Color, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(text, color = color, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold) }
}

@Composable
internal fun DialogSolid(text: String, c: DialogColors, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape   = RoundedCornerShape(6.dp),
        colors  = ButtonDefaults.buttonColors(containerColor = c.solid, contentColor = c.onSolid,
            disabledContainerColor = c.muted.copy(alpha = 0.25f), disabledContentColor = c.muted)
    ) { Text(text, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold) }
}

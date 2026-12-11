package com.openlauncher.app.ui.widget

import com.openlauncher.app.ui.theme.LexText
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.alpha
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import com.openlauncher.app.ui.components.LexMenu
import com.openlauncher.app.ui.components.MenuRow
import com.openlauncher.app.ui.theme.LexShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import com.openlauncher.app.ui.theme.LocalColors
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.model.NowPlayingState
import com.openlauncher.app.service.MediaListenerService
import kotlin.math.abs
import kotlinx.coroutines.delay

@Composable
fun NowPlayingWidget(
    state: NowPlayingState?,
    accent: Color,
    carPlayPackage: String,
    androidAutoPackage: String,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onLaunchCarPlay: () -> Unit,
    onLaunchAndroidAuto: () -> Unit,
    onTapToOpenApp: () -> Unit,
    modifier: Modifier = Modifier,
    isEditing: Boolean = false,
    isDayMode: Boolean = false,
    hardwareRadio: com.openlauncher.app.viewmodel.LauncherViewModel.HardwareRadioState? = null,
    onLaunchHardwareRadio: () -> Unit = {},
    onStopHardwareRadio: () -> Unit = {},
    onRadioSeekUp: () -> Unit = {},
    onRadioSeekDown: () -> Unit = {},
    onRadioCycleFm: () -> Unit = {},
    onRadioSwitchAm: () -> Unit = {},
    onRadioTune: (band: String, freq: Float) -> Unit = { _, _ -> },
    onAssignRadio: () -> Unit = {},
    radioLinked: Boolean = false
) {
    val context     = LocalContext.current
    val isConnected by MediaListenerService.isConnected.collectAsState()
    val hasCarPlay  = carPlayPackage.isNotEmpty()
    val hasAutoApp  = androidAutoPackage.isNotEmpty()
    val hasContent  = state != null && state.title.isNotEmpty()

    var selectedSource by rememberSaveable { mutableStateOf("Any Player") }

    // Auto-switch to radio view when hardware radio is detected.
    // Keyed on presence (not the state object) so freq/RDS updates don't
    // keep forcing the radio view after the user picks "Any Player".
    val hasHardwareRadio = hardwareRadio != null
    LaunchedEffect(hasHardwareRadio) {
        if (hasHardwareRadio) selectedSource = "FM/AM Radio"
        else if (selectedSource == "FM/AM Radio") selectedSource = "Any Player"
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(LexShape.Chip)
    ) {
        // 1. CONDITIONAL VIEW TOGGLE
        if (selectedSource == "FM/AM Radio") {
            // Real-tuner radio deck — mirrors the MCU or the radio app's session
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 8.dp)
            ) {
                RadioDeck(
                    accent = accent,
                    hardwareRadio = hardwareRadio,
                    onLaunchHardwareRadio = onLaunchHardwareRadio,
                    onStopHardwareRadio = onStopHardwareRadio,
                    onRadioSeekUp = onRadioSeekUp,
                    onRadioSeekDown = onRadioSeekDown,
                    onRadioCycleFm = onRadioCycleFm,
                    onRadioSwitchAm = onRadioSwitchAm,
                    onRadioTune = onRadioTune,
                    onAssignRadio = onAssignRadio,
                    radioLinked = radioLinked,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            // Standard Elegant Modern Media Player
            StandardMinimalPlayer(
                state = state,
                accent = accent,
                hasContent = hasContent,
                isEditing = isEditing,
                isConnected = isConnected,
                hasCarPlay = hasCarPlay,
                hasAutoApp = hasAutoApp,
                onPlayPause = onPlayPause,
                onNext = onNext,
                onPrev = onPrev,
                onLaunchCarPlay = onLaunchCarPlay,
                onLaunchAndroidAuto = onLaunchAndroidAuto,
                onTapToOpenApp = onTapToOpenApp,
                modifier = Modifier.fillMaxSize()
            )
        }

        // 2. FLOATING MULTI-SOURCE SELECTOR (Top-Right, always overlayed)
        var menuExpanded by remember { mutableStateOf(false) }
        val x = LocalColors.current
        val selectorIconColor = x.fg.copy(alpha = 0.4f)
        
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 4.dp, top = 4.dp)
        ) {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "Source Selector",
                    tint = selectorIconColor,
                    modifier = Modifier.size(16.dp)
                )
            }
            if (menuExpanded) LexMenu(onDismiss = { menuExpanded = false }) {
                MenuRow("Any Player", Icons.Default.MusicNote, first = true, on = selectedSource == "Any Player") {
                    selectedSource = "Any Player"
                    menuExpanded = false
                }
                MenuRow("FM/AM Radio", Icons.Default.Radio, on = selectedSource == "FM/AM Radio") {
                    selectedSource = "FM/AM Radio"
                    menuExpanded = false
                }
            }
        }
    }
}


/**
 * Radio deck backed by a REAL tuner only — either the vendor MCU (full control,
 * canTune = true) or the radio app's MediaSession (seek/open/stop, read-only
 * band). No simulated static, no demo stations: when no source exists the deck
 * says so and offers to assign the unit's radio app.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RadioDeck(
    accent: Color,
    hardwareRadio: com.openlauncher.app.viewmodel.LauncherViewModel.HardwareRadioState?,
    onLaunchHardwareRadio: () -> Unit,
    onStopHardwareRadio: () -> Unit,
    onRadioSeekUp: () -> Unit,
    onRadioSeekDown: () -> Unit,
    onRadioCycleFm: () -> Unit,
    onRadioSwitchAm: () -> Unit,
    onRadioTune: (band: String, freq: Float) -> Unit,
    onAssignRadio: () -> Unit,
    radioLinked: Boolean = false,
    modifier: Modifier = Modifier
) {
    val x = LocalColors.current
    val contentColor = x.fg
    val dimColor     = x.sub
    val borderColor  = x.ctl

    val topwayStatus by com.openlauncher.app.util.TopwayRadio.status.collectAsState()
    if (hardwareRadio == null) {
        // No real tuner detected — be honest about it instead of simulating one
        Column(
            modifier = modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Default.Radio, null, tint = dimColor, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(6.dp))
            Text(
                when { topwayStatus != null -> "TOPWAY RADIO"; radioLinked -> "RADIO APP LINKED"; else -> "NO RADIO SOURCE" },
                color = contentColor.copy(alpha = 0.85f),
                fontSize = LexText.Small, fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp
            )
            Spacer(Modifier.height(3.dp))
            Text(
                // Linked but silent: some vendor radios (e.g. TopWay's) don't share their
                // station with other apps — say so instead of looking like the link failed.
                topwayStatus ?: if (radioLinked) "This radio app doesn't share its station with other apps, so it can't be shown here. Open it to listen."
                else "Start your head unit's radio app — or assign it below so Open Launcher can mirror and control it",
                color = dimColor, fontSize = LexText.Label, fontFamily = FontFamily.Monospace,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                lineHeight = 10.sp,
                modifier = Modifier.padding(horizontal = 28.dp)
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (radioLinked) RadioDeckButton("OPEN RADIO", accent, onLaunchHardwareRadio)
                RadioDeckButton(if (radioLinked) "CHANGE" else "ASSIGN RADIO APP", accent, onAssignRadio)
            }
        }
        return
    }

    // Power is a local veil over the live source: stopping doesn't always clear
    // the vendor state, so a fresh emission flips it back on (radio re-engaged)
    var isManuallyOff by remember { mutableStateOf(false) }
    LaunchedEffect(hardwareRadio) {
        if (isManuallyOff) isManuallyOff = false
    }
    val powerOn = !isManuallyOff

    val displayBand = hardwareRadio.band.uppercase()
    val freqClean   = hardwareRadio.freq.replace(Regex("[^0-9.]"), "")
    val freqFloat   = freqClean.toFloatOrNull()
    val displayFreq = freqClean.ifEmpty { hardwareRadio.freq }
    val displayUnit = if (hardwareRadio.isAm) "kHz" else "MHz"

    val chipInactiveBg = x.btn
    val chipActiveBg   = x.sel
    val chipActiveText = x.selFg

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // ── Row 1: band (chips when switchable, read-only chip otherwise) + power
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hardwareRadio.canTune) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("FM1", "FM2", "FM3", "AM").forEach { b ->
                        val active = displayBand == b
                        Box(
                            modifier = Modifier
                                .height(22.dp)
                                .clip(LexShape.Chip)
                                .background(if (active) chipActiveBg else chipInactiveBg)
                                .border(x.borderWidth, if (active) borderColor else borderColor.copy(alpha = 0.5f), LexShape.Chip)
                                .clickable { if (b == "AM") onRadioSwitchAm() else onRadioCycleFm() }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                b,
                                color = if (active) chipActiveText else dimColor,
                                fontSize = LexText.Small, fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp
                            )
                        }
                    }
                }
            } else {
                // Session-mirrored tuner: band is whatever the radio app reports
                Box(
                    modifier = Modifier
                        .height(22.dp)
                        .clip(LexShape.Chip)
                        .background(chipActiveBg)
                        .border(x.borderWidth, borderColor, LexShape.Chip)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        displayBand,
                        color = chipActiveText,
                        fontSize = LexText.Small, fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp
                    )
                }
            }

            if (hardwareRadio.canSeek) Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(LexShape.Pill)
                    .background(if (powerOn) chipActiveBg else chipInactiveBg)
                    .border(x.borderWidth, borderColor, LexShape.Pill)
                    .clickable {
                        if (powerOn) { onStopHardwareRadio(); isManuallyOff = true }
                        else { onLaunchHardwareRadio(); isManuallyOff = false }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.PowerSettingsNew, "PWR",
                    tint = if (powerOn) chipActiveText else dimColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // ── Row 2: live frequency + station/RDS line ──────────────────────────
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    displayFreq,
                    color = if (powerOn) contentColor else contentColor.copy(alpha = 0.3f),
                    fontSize = LexText.Big, fontWeight = FontWeight.Light,
                    fontFamily = FontFamily.Monospace, letterSpacing = 0.sp
                )
                Text(
                    displayUnit,
                    color = dimColor, fontSize = LexText.Body,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(bottom = 5.dp)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = (if (!powerOn) "RADIO OFF" else hardwareRadio.stationName ?: "LIVE").uppercase(),
                    color = if (powerOn) accent else dimColor.copy(alpha = 0.5f),
                    fontSize = LexText.Small, fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (powerOn) {
                    Box(modifier = Modifier.size(5.dp).clip(LexShape.Pill).background(accent))
                }
            }
        }

        // ── Row 3: seek + open ────────────────────────────────────────────────
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (hardwareRadio.canSeek) RadioFlatButton(
                label = "◄ SEEK", enabled = powerOn, active = false,
                accent = accent, borderColor = borderColor, dimColor = dimColor,
                modifier = Modifier.weight(1f),
                onClick = onRadioSeekDown
            )
            RadioFlatButton(
                label = "OPEN", enabled = true, active = false,
                accent = accent, borderColor = borderColor, dimColor = dimColor,
                modifier = Modifier.weight(1f),
                onClick = onLaunchHardwareRadio
            )
            if (hardwareRadio.canSeek) RadioFlatButton(
                label = "SEEK ►", enabled = powerOn, active = false,
                accent = accent, borderColor = borderColor, dimColor = dimColor,
                modifier = Modifier.weight(1f),
                onClick = onRadioSeekUp
            )
        }

        // ── Presets: only when the backend supports direct frequency tuning ──
        if (hardwareRadio.canTune) {
            var fmPresets by rememberSaveable { mutableStateOf(listOf(88.5f, 91.5f, 98.1f, 101.9f, 104.3f, 107.5f)) }
            var amPresets by rememberSaveable { mutableStateOf(listOf(540f, 680f, 820f, 1040f, 1260f, 1420f)) }
            val isFm           = !hardwareRadio.isAm
            val currentPresets = if (isFm) fmPresets else amPresets
            val tolerance      = if (isFm) 0.15f else 5f

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (pIdx in 0 until 6) {
                    val presetFreq = currentPresets[pIdx]
                    val isTuned    = freqFloat != null && abs(freqFloat - presetFreq) < tolerance
                    val presetBg          = if (isTuned) accent.copy(alpha = 0.12f) else Color.Transparent
                    val presetBorderColor = if (isTuned) accent else x.line
                    val presetNumColor    = if (isTuned) accent else x.muted
                    val presetFreqColor   = if (isTuned) accent.copy(alpha = 0.9f) else x.muted.copy(alpha = 0.7f)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                            .border(x.borderWidth, presetBorderColor, LexShape.Bar)
                            .clip(LexShape.Bar)
                            .background(presetBg)
                            .combinedClickable(
                                enabled = powerOn,
                                onClick = { onRadioTune(displayBand, presetFreq) },
                                onLongClick = {
                                    // Store the REAL current frequency on this preset
                                    freqFloat?.let { f ->
                                        if (isFm) fmPresets = fmPresets.toMutableList().also { it[pIdx] = f }
                                        else      amPresets = amPresets.toMutableList().also { it[pIdx] = f }
                                    }
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text("${pIdx + 1}", color = presetNumColor, fontSize = LexText.Label,
                                fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                            Text(
                                if (isFm) "%.1f".format(presetFreq) else "%.0f".format(presetFreq),
                                color = presetFreqColor, fontSize = LexText.Foot,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioFlatButton(
    label: String,
    enabled: Boolean,
    active: Boolean,
    accent: Color,
    borderColor: Color,
    dimColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(28.dp)
            .border(LocalColors.current.borderWidth, if (active) accent else borderColor, LexShape.Chip)
            .clip(LexShape.Chip)
            .background(if (active) accent.copy(alpha = 0.15f) else Color.Transparent)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = when {
                !enabled -> dimColor.copy(alpha = 0.35f)
                active   -> accent
                else     -> dimColor
            },
            fontSize = LexText.Small,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        )
    }
}

@Composable
private fun StandardMinimalPlayer(
    state: NowPlayingState?,
    accent: Color,
    hasContent: Boolean,
    isEditing: Boolean,
    isConnected: Boolean,
    hasCarPlay: Boolean,
    hasAutoApp: Boolean,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onLaunchCarPlay: () -> Unit,
    onLaunchAndroidAuto: () -> Unit,
    onTapToOpenApp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    
    // UI Theme colors
    val x = LocalColors.current
    val idleIconColor = x.icon
    val idleTextColor = x.muted

    Box(modifier = modifier) {
        if (!hasContent) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                if (hasCarPlay || hasAutoApp) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hasCarPlay) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .let { if (!isEditing) it.clickable { onLaunchCarPlay() } else it }
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Default.PhoneAndroid, null, tint = accent.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
                                    Text("CARPLAY", color = accent.copy(alpha = 0.6f), fontSize = LexText.Small, letterSpacing = 2.sp)
                                }
                            }
                        }
                        if (hasCarPlay && hasAutoApp) {
                            androidx.compose.material3.VerticalDivider(
                                modifier = Modifier.fillMaxHeight().padding(vertical = 16.dp),
                                color = x.divider
                            )
                        }
                        if (hasAutoApp) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .let { if (!isEditing) it.clickable { onLaunchAndroidAuto() } else it }
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Default.DirectionsCar, null, tint = accent.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
                                    Text("ANDROID AUTO", color = accent.copy(alpha = 0.6f), fontSize = LexText.Small, letterSpacing = 2.sp)
                                }
                            }
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.MusicNote, null, tint = idleIconColor, modifier = Modifier.size(24.dp))
                        // Not connected = Android isn't giving the launcher media sessions at all
                        Text(if (isConnected) "NO MEDIA PLAYING" else "MEDIA ACCESS OFF — REOPEN THE LAUNCHER OR CHECK NOTIFICATION ACCESS",
                            color = idleTextColor, fontSize = LexText.Label, letterSpacing = 1.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        } else {
            // Non-null playing track state
            val nonNullState = state!!
            val durationMs = nonNullState.durationMs
            // PlaybackState.position is a snapshot taken at lastPositionUpdateTime; apps like
            // com.tw.bt only refresh it on play/pause, so extrapolate. A snapshot older than
            // the current track belongs to the previous one: count from the track start.
            // com.tw.bt also keeps counting the old track's position after a track change
            // (2026-12-03 09:26:03: new title, then pos=301920 2 ms later), so a snapshot that is
            // further in than the time since the track appeared is the old track's too.
            // ponytail: a seek forward on the phone fails the same check and shows time since
            // the track started until the next track; fine for a car, revisit if seeking matters.
            fun currentDur(): Long = durationMs
            fun currentPos(): Long {
                val ps = nonNullState.controller?.playbackState ?: return 0L
                val now = android.os.SystemClock.elapsedRealtime()
                val since = nonNullState.trackSince
                val prevTrack = since > 0 &&
                    (ps.lastPositionUpdateTime < since || ps.position > ps.lastPositionUpdateTime - since + TRACK_START_SLACK_MS)
                val p = when {
                    prevTrack ->
                        if (nonNullState.isPlaying) now - since else 0L
                    nonNullState.isPlaying && ps.lastPositionUpdateTime > 0 ->
                        ps.position + ((now - ps.lastPositionUpdateTime) * (ps.playbackSpeed.takeIf { it > 0f } ?: 1f)).toLong()
                    else -> ps.position
                }
                return if (durationMs > 0) p.coerceIn(0L, durationMs) else p.coerceAtLeast(0L)
            }
            var positionMs by remember { mutableLongStateOf(currentPos()) }
            var shownDurMs by remember { mutableLongStateOf(currentDur()) }

            LaunchedEffect(nonNullState.isPlaying, nonNullState.title, nonNullState.controller?.sessionToken, nonNullState.trackSince) {
                do { positionMs = currentPos(); shownDurMs = currentDur(); delay(500) } while (nonNullState.isPlaying)
            }

            // Draw Album Art as background with smooth blur overlay if present
            val hasAlbumArt = nonNullState.albumArt != null
            val onArt = Color.White // fixed: text over the 55%-darkened album art stays white on any cover

            val currentTextColor = if (hasAlbumArt) onArt else x.fg
            val currentSubTextColor = (if (hasAlbumArt) onArt else x.fg).copy(alpha = 0.6f)
            val currentProgressColor = x.accent
            val currentProgressTrack = currentTextColor.copy(alpha = 0.15f)
            val currentIconColor = currentTextColor.copy(alpha = 0.75f)
            val currentPlayBgColor = x.accent.copy(alpha = 0.9f)
            // Contrast with the circle, not the theme (the old "dark theme → black icon" drew black on black over album art, lexus.46 photo)
            val currentPlayIconColor = x.on(currentPlayBgColor)

            if (hasAlbumArt) {
                // Prefer the full-resolution art URI when the source app provides
                // one — the metadata bitmap is often a downscaled notification
                // thumbnail that looks soft stretched across the widget. Falls back
                // to the bitmap if the URI fails to load, and renders with high
                // filter quality so upscaling stays smooth either way.
                coil.compose.AsyncImage(
                    model = nonNullState.artUri ?: nonNullState.albumArt,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                    error = nonNullState.albumArt?.let {
                        androidx.compose.ui.graphics.painter.BitmapPainter(it.asImageBitmap())
                    },
                    modifier = Modifier.fillMaxSize()
                )
                // 55% dimming: the lowest that keeps white text >= 4.5:1 even on a pure-white cover (owner 2026-12-10; was 45%)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f)) // fixed: album-art scrim, 55% keeps white text >= 4.5:1 on any cover
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Track info (top — clickable to open app)
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .let { if (!isEditing) it.clickable { onTapToOpenApp() } else it }
                ) {
                    Text(
                        text = nonNullState.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = currentTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = LexText.Title
                    )
                    Text(
                        text = nonNullState.artist.ifEmpty { "Unknown" },
                        style = MaterialTheme.typography.bodySmall,
                        color = currentSubTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = LexText.Body
                    )
                }

                // Progress + controls (bottom)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (shownDurMs > 0) {
                        LinearProgressIndicator(
                            progress = { (positionMs.toFloat() / shownDurMs).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(2.dp),
                            color = currentProgressColor,
                            trackColor = currentProgressTrack
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(formatMs(positionMs), style = MaterialTheme.typography.labelSmall, color = currentSubTextColor.copy(alpha = 0.75f), fontSize = LexText.Small)
                            Text(formatMs(shownDurMs), style = MaterialTheme.typography.labelSmall, color = currentSubTextColor.copy(alpha = 0.75f), fontSize = LexText.Small)
                        }
                    }

                    // Owner 2026-12-11: mute and 50% beside the controls; the corner square's own VolumeDuck, so
                    // both show the same state and keep its safety rules (nothing sent before TopWay reports a level)
                    val duck = remember { com.openlauncher.app.nav.CornerOverlay.duck(context) }
                    val vol by duck.state.collectAsState()
                    val x = LocalColors.current
                    Row(
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val muted = vol.fresh && vol.muted
                        // owner 2026-12-11: smaller and a little lower than prev/play/next, so they read as extras
                        IconButton(
                            onClick = { if (!isEditing) duck.toggleMute() }, enabled = vol.fresh,
                            modifier = Modifier.align(Alignment.Bottom).size(28.dp)
                        ) {
                            Icon(if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                if (muted) "Unmute" else "Mute",
                                tint = if (muted) x.red else currentIconColor.copy(alpha = if (vol.fresh) 1f else 0.35f),
                                modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = { if (!isEditing) onPrev() }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.SkipPrevious, "Prev", tint = currentIconColor, modifier = Modifier.size(20.dp))
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(LexShape.Pill)
                                .background(currentPlayBgColor)
                        ) {
                            IconButton(onClick = { if (!isEditing) onPlayPause() }, modifier = Modifier.size(42.dp)) {
                                Icon(
                                    imageVector = if (nonNullState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (nonNullState.isPlaying) "Pause" else "Play",
                                    tint = currentPlayIconColor,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        IconButton(onClick = { if (!isEditing) onNext() }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.SkipNext, "Next", tint = currentIconColor, modifier = Modifier.size(20.dp))
                        }
                        val half = vol.duck == 50
                        // plain text, centred in the same 28 dp box as mute so the two line up;
                        // owner 2026-12-11: while lowered the text brightens, shrinks (as if the volume shrank) and gets a bar
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.align(Alignment.Bottom).size(width = 36.dp, height = 28.dp).alpha(if (vol.fresh) 1f else 0.35f)
                                .clickable(enabled = vol.fresh && !isEditing) { duck.tap(50) }
                        ) {
                            Text("50%", color = if (half) currentTextColor else currentIconColor,
                                fontSize = if (half) LexText.Label else LexText.Small, fontWeight = FontWeight.Bold)
                            // lit: a short bar near the box's bottom edge; drawn apart from the text so the text stays level with mute
                            if (half) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(width = 16.dp, height = 2.dp)
                                .clip(LexShape.Bar).background(currentTextColor))
                        }
                    }
                }
            }
        }
    }
}

// ponytail: fixed 5 s; widen if car logs show the end-of-track snapshot arriving later
// how much later than the real start a track's title may show up in the session
private const val TRACK_START_SLACK_MS = 10_000L

private fun formatMs(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}


@Composable
private fun RadioDeckButton(label: String, accent: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(26.dp)
            .border(LocalColors.current.borderWidth, accent.copy(alpha = 0.6f), LexShape.Chip)
            .clip(LexShape.Chip)
            .clickable { onClick() }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = accent, fontSize = LexText.Label, fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold, letterSpacing = 1.sp
        )
    }
}

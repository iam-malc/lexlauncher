package com.openlauncher.app.nav

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import com.openlauncher.app.ui.theme.StylePreset
import com.openlauncher.app.ui.theme.or
import com.openlauncher.app.ui.theme.tokensFor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.openlauncher.app.model.NowPlayingState
import com.openlauncher.app.service.BackKeyService
import com.openlauncher.app.util.TwCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * NAV-9, board K (mockups/nav-live/project/K-Column.dc.html): a square in the top-right corner,
 * beside OsmAnd+'s turn card, only while OsmAnd+ is in front. Song name, play/pause, mute and a
 * 50% / 25% pill (nav/VolumeDuck). A TYPE_APPLICATION_OVERLAY window ("Display over other apps"),
 * FLAG_NOT_FOCUSABLE so every touch outside it reaches OsmAnd+. Log tag LexCorner.
 *
 * Sizing: the board draws the 1280×720 screen at 75% (960×540) and the square at x=772, y=54,
 * 172×172. This window is outside the launcher's Compose density override (UI/Text Scale), so it
 * uses its own: 1 board px = screen width / 960 real px (1.333 on the unit). The square is
 * 229×229 px at x=1029, y=72, and every size inside is the board's number in "dp".
 */
class CornerOverlay(
    context: Context,
    private val nowPlaying: StateFlow<NowPlayingState?>,
    private val day: StateFlow<Boolean>,
    private val preset: StateFlow<StylePreset>,
    private val onPlayPause: () -> Unit,
) {
    private val app = context.applicationContext
    private val duck = duck(app)
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private var lp: WindowManager.LayoutParams? = null
    private var scale = 1f
    private val warned = mutableSetOf<String>()

    /**
     * Shows the square while [enabled], the accessibility service reports OsmAnd+ as the activity
     * in front (BackKeyService.foreground: TYPE_WINDOW_STATE_CHANGED), the launcher itself isn't
     * resumed, and the overlay permission is granted. Hides it on anything else. Runs until [scope] ends.
     */
    fun follow(scope: CoroutineScope, enabled: Flow<Boolean>, launcherResumed: Flow<Boolean>) = scope.launch {
        combine(enabled, BackKeyService.foreground, launcherResumed) { on, fg, self ->
            when {
                !on -> false
                !BackKeyService.isEnabled(app) -> { warnOnce("accessibility service \"Open Launcher Back Button\" is off: corner stays hidden"); false }
                fg != OsmAnd.PACKAGE || self -> false
                !canDraw(app) -> { warnOnce("no Display over other apps permission: corner stays hidden"); false }
                else -> true
            }
        }.distinctUntilChanged().collect { show(it) }
    }

    /** Removes the window; call from the activity's onDestroy. */
    fun destroy() = remove("destroy")

    private fun warnOnce(msg: String) { if (warned.add(msg)) Log.w(TAG, msg) }

    private fun show(on: Boolean) = if (on) add() else remove("not OsmAnd+ in front")

    private fun add() {
        if (view != null || Build.VERSION.SDK_INT < 26) return
        if (showing != null && showing !== this) return   // another activity instance already shows it
        val o = OverlayOwner()
        runCatching {
            val wm = app.getSystemService(WindowManager::class.java)
            val dm = DisplayMetrics().also { @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(it) }
            val s = dm.widthPixels / BOARD_W
            val size = ((if (collapsed.value) TAB else SQUARE) * s).roundToInt()
            val lp = WindowManager.LayoutParams(
                size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = (RIGHT * s).roundToInt(); y = (TOP * s).roundToInt()
                title = TAG
            }
            val v = ComposeView(app).apply {
                setViewTreeLifecycleOwner(o)
                setViewTreeSavedStateRegistryOwner(o)
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(s, 1f)) {
                        val np by nowPlaying.collectAsState()
                        val vol by duck.state.collectAsState()
                        val isDay by day.collectAsState()
                        val style by preset.collectAsState()
                        val small by collapsed.collectAsState()
                        if (small) CornerTab(np, vol, isDay, style) { setCollapsed(false) }
                        else CornerSquare(np, vol, isDay, style, onPlayPause, duck::toggleMute, duck::tap) { setCollapsed(true) }
                    }
                }
            }
            wm.addView(v, lp)
            view = v; owner = o; showing = this; this.lp = lp; scale = s
            Log.i(TAG, "shown ${size}x$size px at x=${dm.widthPixels - lp.x - size} y=${lp.y} (screen ${dm.widthPixels}x${dm.heightPixels}, 1 board px = $s px)")
        }.onFailure { o.destroy(); Log.w(TAG, "show failed", it) }
    }

    /** Board M option 1: the window shrinks to the tab in the same corner, so OsmAnd+ gets the rest back. */
    private fun setCollapsed(on: Boolean) {
        collapsed.value = on
        val v = view ?: return; val p = lp ?: return
        p.width = ((if (on) TAB else SQUARE) * scale).roundToInt(); p.height = p.width
        runCatching { app.getSystemService(WindowManager::class.java).updateViewLayout(v, p) }.onFailure { Log.w(TAG, "resize failed", it) }
        Log.i(TAG, if (on) "collapsed to ${p.width}x${p.height} px" else "expanded to ${p.width}x${p.height} px")
    }

    private fun remove(why: String) {
        val v = view ?: return
        view = null
        if (showing === this) showing = null
        runCatching { app.getSystemService(WindowManager::class.java).removeView(v) }.onFailure { Log.w(TAG, "remove failed", it) }
        owner?.destroy(); owner = null
        Log.i(TAG, "hidden ($why)")
    }

    companion object {
        private const val TAG = "LexCorner"
        // Board K, in board px (75% of the real screen)
        private const val BOARD_W = 960f
        private const val SQUARE = 172f
        private const val RIGHT = 960f - 772f - SQUARE   // 16 from the right edge
        private const val TOP = 54f
        private const val TAB = 64f   // board M: collapsed, 85 px on the unit

        // Owner (10 Dec): stays collapsed until tapped, open again on the next car start. ponytail: kept in
        // memory only; TopWay's TWService kills the launcher at ignition off, so a car start begins expanded.
        private val collapsed = kotlinx.coroutines.flow.MutableStateFlow(false)

        // ponytail: one window per process; a second MainActivity (e.g. the installer's Open) skips add()
        private var showing: CornerOverlay? = null

        fun canDraw(ctx: Context) = Build.VERSION.SDK_INT >= 26 && Settings.canDrawOverlays(ctx)

        private var shared: VolumeDuck? = null

        /**
         * One per process, wired to TwVolumeWatch: it holds the level from before a duck, so a
         * recreated activity can still restore it, and "fresh" means a 0x203 in this process.
         */
        fun duck(ctx: Context): VolumeDuck = shared ?: ctx.applicationContext.let { app ->
            VolumeDuck(
                setLevel = { n -> TwCommand.send(app, TwCommand.VOLUME_VALUE, n) { ok -> if (!ok) Log.w(TAG, "volumeValue($n) failed") } },
                setMute = { m -> TwCommand.send(app, TwCommand.SET_VOLUME_MUTE, if (m) 1 else 0) { ok -> if (!ok) Log.w(TAG, "setVolumeMute($m) failed") } },
                now = SystemClock::elapsedRealtime,
                log = { Log.i(TAG, it) },
            )
        }.also { shared = it; TwVolumeWatch.onVolume = it::onReport }
    }
}

/**
 * Lifecycle for the overlay's ComposeView. Not the activity's: Compose pauses a window's frame
 * clock when its lifecycle owner stops, and the launcher activity is stopped while OsmAnd+ is in front.
 */
private class OverlayOwner : SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry get() = saved.savedStateRegistry
    init { saved.performRestore(null); registry.currentState = Lifecycle.State.RESUMED }
    fun destroy() { registry.currentState = Lifecycle.State.DESTROYED }
}

/** The square's colours. lab = 50%/25% labels, pill = its outline, div = its divider, sel/selFg = the lit half. */
internal class CornerTokens(
    val col: Color, val colbd: Color, val bw: Dp, val pill: Color, val div: Color, val fg: Color, val lab: Color,
    val sub: Color, val icon: Color, val btn: Color, val sel: Color, val selFg: Color, val red: Color,
)
// Today's look = the Black preset (board K, mockups/gen_column.py M['day'] / M['night'])
private val DAY = CornerTokens(Color(0xF0FFFFFF), Color(0xFFCCCCCC), 1.dp, Color(0xFF999999), Color(0xFFCCCCCC), Color(0xFF111111), Color(0xFF111111),
    Color(0xFF666666), Color(0xFF111111), Color(0xFFE2E2E2), Color(0xFF111111), Color(0xFFFFFFFF), Color(0xFFD92D20))
private val NIGHT = CornerTokens(Color(0xEB0C0C0C), Color(0xFF2A2A2A), 1.dp, Color(0xFF2A2A2A), Color(0xFF2A2A2A), Color(0xFFE6E6E6), Color(0xFFE6E6E6),
    Color(0xFF8A8A8A), Color(0xFFE6E6E6), Color(0xFF2A2A2A), Color(0xFFE6E6E6), Color(0xFF0C0C0C), Color(0xFFFF5A52))
// Board L option A (owner pick 10 Dec): with a cover, white on the cover dimmed 55%, day and night alike.
// 55% keeps white text >= 4.5:1 even on a pure-white cover (the media tile's 45% gave 3.7:1).
internal const val ART_DIM = 0.55f
private const val DISABLED = 0.35f

/**
 * Board L, "In each Style preset" (mockups/gen_cornerart.py toks/art_toks; its contrast asserts = CornerTokensTest).
 * Night: preset outline and width, sub labels, icon icons, btn fill, divider, pale sel. Day: preset outline, accent
 * labels/icons/pill outline, pale sel. Black sets no token, so it stays today's look. With a cover only the
 * outline and the lit half follow the preset.
 */
internal fun cornerTokens(preset: StylePreset, day: Boolean, art: Boolean): CornerTokens {
    val s = tokensFor(preset, day)
    val b = if (day) DAY else NIGHT
    val t = CornerTokens(
        col = if (day) b.col else s.tile or b.col, colbd = s.border or b.colbd, bw = s.borderWidth,
        pill = (if (day) s.accent else s.border) or b.pill, div = s.divider or s.border or b.div,
        fg = s.fg or b.fg, lab = s.sub or s.accent or b.lab, sub = s.sub or b.sub, icon = s.icon or s.accent or b.icon,
        btn = s.btn or b.btn, sel = s.sel or b.sel, selFg = s.selFg or b.selFg, red = b.red,
    )
    if (!art) return t
    val w = Color.White
    return CornerTokens(
        col = Color.Transparent, colbd = t.colbd, bw = t.bw, pill = s.sel or w, div = w.copy(alpha = 0.45f),
        fg = w, lab = w, sub = w, icon = w, btn = w.copy(alpha = 0.20f), sel = s.sel or w, selFg = s.selFg or Color(0xFF111111),
        red = Color(0xFFFF5A52),
    )
}

/** Sizes are board px (see CornerOverlay's density). Smallest target: a pill half, 69×44 board = 92×59 px. */
@Composable
private fun CornerSquare(
    np: NowPlayingState?, vol: CornerVolume, day: Boolean, preset: StylePreset,
    onPlayPause: () -> Unit, onMute: () -> Unit, onDuck: (Int) -> Unit, onCollapse: () -> Unit,
) {
    val hasArt = np?.albumArt != null
    val t = cornerTokens(preset, day, hasArt)
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.fillMaxSize().clip(shape).background(if (hasArt) Color.Black else t.col).border(t.bw, t.colbd, shape)) {
    if (hasArt) {
        // Same source as the media tile (NowPlayingWidget): full-size URI first, the metadata bitmap if that fails
        coil.compose.AsyncImage(
            model = np?.artUri ?: np?.albumArt, contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
            error = np?.albumArt?.let { androidx.compose.ui.graphics.painter.BitmapPainter(it.asImageBitmap()) },
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = ART_DIM)))
    }
    Column(
        Modifier.fillMaxSize().padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        val song = np?.takeIf { it.title.isNotBlank() }?.let { listOf(it.title, it.artist).filter(String::isNotBlank).joinToString(" · ") }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    song ?: "Nothing playing", color = if (song != null) t.fg else t.sub,
                    fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                    modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),   // scrolls only when too long
                )
            }
            // board M: 40×32 board = 53×43 px
            Box(
                Modifier.size(40.dp, 32.dp).clip(RoundedCornerShape(16.dp)).background(t.btn).clickable(onClick = onCollapse),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.ChevronRight, "Collapse", tint = t.icon, modifier = Modifier.size(20.dp)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val playing = np?.isPlaying == true
            RoundButton(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", t.btn, t.icon, true, onPlayPause)
            val muted = vol.fresh && vol.muted
            RoundButton(
                if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, if (muted) "Unmute" else "Mute",
                if (muted) t.red else Color.Transparent, if (muted) Color.White else t.icon, vol.fresh, onMute,
            )
        }
        val pill = RoundedCornerShape(24.dp)
        Row(Modifier.width(138.dp).alpha(if (vol.fresh) 1f else DISABLED).clip(pill).border(1.5.dp, t.pill, pill)) {
            for ((i, pct) in listOf(50, 25).withIndex()) {
                if (i > 0) Box(Modifier.width(1.dp).height(44.dp).background(t.div))
                val on = vol.duck == pct
                Box(
                    Modifier.weight(1f).height(44.dp).background(if (on) t.sel else Color.Transparent).clickable(enabled = vol.fresh) { onDuck(pct) },
                    contentAlignment = Alignment.Center,
                ) { Text("$pct%", color = if (on) t.selFg else t.lab, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
    }
}

/** Board M option 1: the collapsed square. Cover (dimmed) and the lowered / muted state stay visible; tap to expand. */
@Composable
private fun CornerTab(np: NowPlayingState?, vol: CornerVolume, day: Boolean, preset: StylePreset, onExpand: () -> Unit) {
    val hasArt = np?.albumArt != null
    val t = cornerTokens(preset, day, hasArt)
    val muted = vol.fresh && vol.muted
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier.fillMaxSize().clip(shape).background(if (muted) t.red else if (hasArt) Color.Black else t.col)
            .border(t.bw, if (muted) t.red else t.colbd, shape).clickable(onClick = onExpand),
        contentAlignment = Alignment.Center,
    ) {
        if (hasArt && !muted) {
            coil.compose.AsyncImage(
                model = np?.artUri ?: np?.albumArt, contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                error = np?.albumArt?.let { androidx.compose.ui.graphics.painter.BitmapPainter(it.asImageBitmap()) },
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = ART_DIM)))
        }
        when {
            muted -> Icon(Icons.AutoMirrored.Filled.VolumeOff, "Muted. Show the music controls", tint = Color.White, modifier = Modifier.size(26.dp))
            vol.duck != 0 -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Icon(Icons.Default.MusicNote, "Volume lowered. Show the music controls", tint = t.icon, modifier = Modifier.size(20.dp))
                Text("${vol.duck}%", color = t.selFg, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(t.sel).padding(horizontal = 6.dp, vertical = 1.dp))
            }
            else -> Icon(Icons.Default.MusicNote, "Show the music controls", tint = t.icon, modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, bg: Color, fg: Color, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(64.dp, 52.dp).alpha(if (enabled) 1f else DISABLED).clip(RoundedCornerShape(26.dp)).background(bg).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = fg, modifier = Modifier.size(22.dp)) }
}

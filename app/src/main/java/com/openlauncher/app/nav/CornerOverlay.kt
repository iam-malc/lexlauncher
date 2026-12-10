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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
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
    private val onPlayPause: () -> Unit,
) {
    private val app = context.applicationContext
    private val duck = duck(app)
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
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
            val size = (SQUARE * s).roundToInt()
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
                        CornerSquare(np, vol, isDay, onPlayPause, duck::toggleMute, duck::tap)
                    }
                }
            }
            wm.addView(v, lp)
            view = v; owner = o; showing = this
            Log.i(TAG, "shown ${size}x$size px at x=${dm.widthPixels - lp.x - size} y=${lp.y} (screen ${dm.widthPixels}x${dm.heightPixels}, 1 board px = $s px)")
        }.onFailure { o.destroy(); Log.w(TAG, "show failed", it) }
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

// Board K tokens (mockups/gen_column.py, M['day'] / M['night'])
private class Tokens(val col: Color, val colSolid: Color, val colbd: Color, val edge: Color, val fg: Color, val sub: Color, val btn: Color, val red: Color)
private val DAY = Tokens(Color(0xF0FFFFFF), Color(0xFFFFFFFF), Color(0xFFCCCCCC), Color(0xFF999999), Color(0xFF111111), Color(0xFF666666), Color(0xFFE2E2E2), Color(0xFFD92D20))
private val NIGHT = Tokens(Color(0xEB0C0C0C), Color(0xFF0C0C0C), Color(0xFF2A2A2A), Color(0xFF2A2A2A), Color(0xFFE6E6E6), Color(0xFF8A8A8A), Color(0xFF2A2A2A), Color(0xFFFF5A52))
// Board L option A (owner pick 10 Dec): with a cover, white on the cover dimmed 55%, day and night alike.
// 55% keeps white text >= 4.5:1 even on a pure-white cover (the media tile's 45% gives 3.7:1).
private val ART = Tokens(Color.Transparent, Color(0xFF111111), Color.White.copy(alpha = 0.45f), Color.White, Color.White, Color.White, Color.White.copy(alpha = 0.20f), Color(0xFFFF5A52))
private const val ART_DIM = 0.55f
private const val DISABLED = 0.35f

/** Sizes are board px (see CornerOverlay's density). Smallest target: a pill half, 69×44 board = 92×59 px. */
@Composable
private fun CornerSquare(
    np: NowPlayingState?, vol: CornerVolume, day: Boolean,
    onPlayPause: () -> Unit, onMute: () -> Unit, onDuck: (Int) -> Unit,
) {
    val base = if (day) DAY else NIGHT
    val hasArt = np?.albumArt != null
    val t = if (hasArt) ART else base
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.fillMaxSize().clip(shape).background(if (hasArt) Color.Black else base.col).border(1.dp, base.colbd, shape)) {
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
        Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        val song = np?.takeIf { it.title.isNotBlank() }?.let { listOf(it.title, it.artist).filter(String::isNotBlank).joinToString(" · ") }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                song ?: "Nothing playing", color = if (song != null) t.fg else t.sub,
                fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),   // scrolls only when too long
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val playing = np?.isPlaying == true
            RoundButton(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", t.btn, t.fg, true, onPlayPause)
            val muted = vol.fresh && vol.muted
            RoundButton(
                if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, if (muted) "Unmute" else "Mute",
                if (muted) t.red else Color.Transparent, if (muted) Color.White else t.fg, vol.fresh, onMute,
            )
        }
        val pill = RoundedCornerShape(24.dp)
        Row(Modifier.width(138.dp).alpha(if (vol.fresh) 1f else DISABLED).clip(pill).border(1.5.dp, t.edge, pill)) {
            for ((i, pct) in listOf(50, 25).withIndex()) {
                if (i > 0) Box(Modifier.width(1.dp).height(44.dp).background(t.colbd))
                val on = vol.duck == pct
                Box(
                    Modifier.weight(1f).height(44.dp).background(if (on) t.fg else Color.Transparent).clickable(enabled = vol.fresh) { onDuck(pct) },
                    contentAlignment = Alignment.Center,
                ) { Text("$pct%", color = if (on) t.colSolid else t.fg, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            }
        }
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

package com.openlauncher.app.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.openlauncher.app.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * On Android 10, Back on an app's first screen finishes it; Home only backgrounds it.
 * For the apps picked in Settings → Back Button, this turns Back into Home so players keep
 * running. Every other app gets Back untouched.
 *
 * The nav bar's on-screen Back is injected by SystemUI past accessibility key filtering, so
 * while a picked app is in front an invisible accessibility overlay sits exactly over the
 * nav bar's Back button and turns a tap into Home. Hardware/steering Back keys still go
 * through [onKeyEvent]. Everything is logged under tag LexKeys.
 */
class BackKeyService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    @Volatile private var apps: Set<String> = emptySet()
    @Volatile private var fg = ""
    private var overlay: View? = null
    private var shownAt: Rect? = null
    private var dumped = false

    override fun onServiceConnected() {
        Log.i(TAG, "connected, uptime=${android.os.SystemClock.uptimeMillis() / 1000}s")
        dumped = false
        scope.launch { SettingsRepository(this@BackKeyService).settingsFlow.collect { apps = it.backAsHomeApps; update() } }
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> update()
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val pkg = e.packageName?.toString() ?: return
                val cls = e.className?.toString() ?: return
                // ponytail: only real activities move "foreground" — dialogs, the keyboard, volume
                // popups and systemui fire this event too. A dialog inside a picked app therefore
                // still counts as that app, so Back there goes Home rather than closing the dialog.
                val isActivity = runCatching { packageManager.getActivityInfo(ComponentName(pkg, cls), 0) }.isSuccess
                if (isActivity && pkg != fg) {
                    fg = pkg; foreground.value = pkg; Log.i(TAG, "fg: $pkg/$cls")
                    if (pkg == MUSIC) musicOpened()
                }
                update()
            }
        }
    }

    /**
     * TopWay reopens its Music app full screen at every switch-on to resume playback (TWService reads
     * /data/tw/music_name and starts it). Owner 2026-12-10: "It can start, but it doesn't need to take over".
     * Once per switch-on: wait until Music is playing (going Home earlier may stop the resume), then Home.
     * Skipped when the owner opened Music from the launcher (a touch on it in the last 2 s).
     */
    private fun musicOpened() {
        val now = android.os.SystemClock.elapsedRealtime()
        val since = now - carOnAt
        if (carOnAt == 0L || since > BOUNCE_WINDOW_MS) return
        carOnAt = 0L
        if (now - touchAt < 2_000) { Log.i(TAG, "music: opened from the launcher, left in front"); return }
        Log.i(TAG, "music: opened ${since / 1000}s after switch-on, Home once it plays")
        scope.launch {
            val playing = kotlinx.coroutines.withTimeoutOrNull(4_000) {
                MediaListenerService.nowPlaying.first { it?.isPlaying == true && it.controller?.packageName == MUSIC }
            } != null
            if (fg == MUSIC) { Log.i(TAG, "music: -> HOME (playing=$playing)"); performGlobalAction(GLOBAL_ACTION_HOME) }
        }
    }

    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_BACK) return false
        val remap = fg in apps
        if (e.action == KeyEvent.ACTION_UP) {
            Log.i(TAG, "back dev=${e.deviceId} src=0x${Integer.toHexString(e.source)} fg=$fg -> ${if (remap) "HOME" else "passed"}")
            if (remap && !e.isCanceled) performGlobalAction(GLOBAL_ACTION_HOME)
        }
        return remap   // consume both DOWN and UP so the app never sees half a press
    }

    /** Show the overlay over the nav bar Back while a picked app is in front; remove it otherwise. */
    private fun update() = runCatching {
        val r = if (fg in apps) findBack() else null
        if (r == null) { removeOverlay(); return@runCatching }
        if (r == shownAt) return@runCatching   // our own add/move fires WINDOWS_CHANGED too
        val lp = WindowManager.LayoutParams(
            r.width(), r.height(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START; x = r.left; y = r.top }
        val wm = getSystemService(WindowManager::class.java)
        val v = overlay
        if (v == null) {
            // ponytail: no pressed feedback — the real button underneath never sees the touch.
            val nv = View(this).apply { setOnClickListener { Log.i(TAG, "overlay tap -> HOME"); performGlobalAction(GLOBAL_ACTION_HOME) } }
            wm.addView(nv, lp)
            overlay = nv
        } else {
            wm.updateViewLayout(v, lp)
        }
        shownAt = r
        Log.i(TAG, "overlay shown at $r")
    }.onFailure { Log.w(TAG, "overlay update failed", it) }

    private fun removeOverlay() {
        val v = overlay ?: return
        overlay = null
        shownAt = null
        runCatching { getSystemService(WindowManager::class.java).removeView(v) }
        Log.i(TAG, "overlay removed")
    }

    /** Screen bounds of the nav bar Back button, or null (then Back stays untouched). */
    private fun findBack(): Rect? {
        val roots = windows.mapNotNull { it.root }.filter { it.packageName == SYSUI }
        val hit = roots.firstNotNullOfOrNull { root ->
            root.findAccessibilityNodeInfosByViewId("$SYSUI:id/back").firstOrNull { it.isVisibleToUser }
                ?: walk(root).firstOrNull { it.isVisibleToUser && it.contentDescription?.toString().equals("Back", ignoreCase = true) }
        }
        val r = hit?.let { Rect().also(it::getBoundsInScreen) }?.takeIf { !it.isEmpty }
        if (r == null && !dumped) {
            dumped = true   // ponytail: one dump per service connection; reconnect to get another
            Log.i(TAG, "back button not found; systemui windows=${roots.size}")
            roots.forEach { root ->
                walk(root).filter { it.viewIdResourceName != null || it.contentDescription != null }.forEach {
                    Log.i(TAG, "  node id=${it.viewIdResourceName} desc=${it.contentDescription} vis=${it.isVisibleToUser} at ${Rect().also(it::getBoundsInScreen)}")
                }
            }
        }
        return r
    }

    // ponytail: nodes aren't recycled; the nav bar tree is a few dozen nodes, GC copes.
    private fun walk(n: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        yield(n)
        for (i in 0 until n.childCount) n.getChild(i)?.let { yieldAll(walk(it)) }
    }

    override fun onInterrupt() {}
    override fun onUnbind(intent: android.content.Intent?): Boolean { removeOverlay(); return super.onUnbind(intent) }
    override fun onDestroy() { removeOverlay(); scope.cancel(); super.onDestroy() }

    companion object {
        private const val TAG = "LexKeys"
        private const val SYSUI = "com.android.systemui"
        private const val MUSIC = "com.tw.music"
        private const val BOUNCE_WINDOW_MS = 90_000L   // Music opened 8-44 s after switch-on (2026-12-10 logs)
        /** elapsedRealtime of the last switch-on (set by TripMeter), 0 = none or already used. */
        @Volatile var carOnAt = 0L
        /** elapsedRealtime of the last touch on the launcher (MainActivity). */
        @Volatile var touchAt = 0L
        /** Package of the activity in front (empty until the service sees one). */
        val foreground = kotlinx.coroutines.flow.MutableStateFlow("")
        fun isEnabled(ctx: Context): Boolean =
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.contains("${ctx.packageName}/${BackKeyService::class.java.name}") == true
    }
}

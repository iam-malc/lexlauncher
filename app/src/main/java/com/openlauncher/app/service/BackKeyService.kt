package com.openlauncher.app.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.openlauncher.app.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * On Android 10, Back on an app's first screen finishes it; Home only backgrounds it.
 * For the apps picked in Settings → Back Button, this turns Back into Home so players keep
 * running. Every other app gets Back untouched. Every Back press is logged (tag LexKeys)
 * with its device, so a drive shows which hardware buttons pass through here.
 */
class BackKeyService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    @Volatile private var apps: Set<String> = emptySet()
    @Volatile private var fg = ""

    override fun onServiceConnected() {
        Log.i(TAG, "connected, uptime=${android.os.SystemClock.uptimeMillis() / 1000}s")
        scope.launch { SettingsRepository(this@BackKeyService).settingsFlow.collect { apps = it.backAsHomeApps } }
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        val cls = e.className?.toString() ?: return
        // ponytail: only real activities move "foreground" — dialogs, the keyboard, volume
        // popups and systemui fire this event too. A dialog inside a picked app therefore
        // still counts as that app, so Back there goes Home rather than closing the dialog.
        val isActivity = runCatching { packageManager.getActivityInfo(ComponentName(pkg, cls), 0) }.isSuccess
        if (isActivity && pkg != fg) { fg = pkg; Log.i(TAG, "fg: $pkg/$cls") }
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

    override fun onInterrupt() {}
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        private const val TAG = "LexKeys"
        fun isEnabled(ctx: Context): Boolean =
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.contains("${ctx.packageName}/${BackKeyService::class.java.name}") == true
    }
}

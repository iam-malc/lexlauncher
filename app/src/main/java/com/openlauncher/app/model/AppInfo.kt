package com.openlauncher.app.model

import android.graphics.drawable.Drawable

data class AppInfo(
    val packageName: String,
    val appName: String,
    val icon: Drawable,
    /** Came with the unit: part of the firmware, or installed silently by it (no installer recorded). */
    val isSystemApp: Boolean = false,
    /** Has a home-screen icon (CATEGORY_LAUNCHER) — what the app library browses. */
    val hasLauncherIcon: Boolean = true
)

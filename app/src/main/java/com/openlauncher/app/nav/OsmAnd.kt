package com.openlauncher.app.nav

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.openlauncher.app.data.NavFavourite
import java.util.Locale

/**
 * OsmAnd+ (the unit has 5.4.11), opened through its public intents only. Its MapActivity is
 * singleTask, so each intent reaches the running map (onNewIntent) instead of a second copy.
 * Source: github.com/osmandapp/OsmAnd branch r5.4, OsmAnd/src/net/osmand/plus/helpers/
 * (IntentHelper.parseContentIntent, ExternalApiHelper, LauncherShortcutsHelper).
 */
object OsmAnd {
    const val PACKAGE = "net.osmand.plus"
    const val TAG = "LexNav"

    /** Brings OsmAnd+ to the front; a running one comes back on its current screen or route. */
    fun open(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(PACKAGE)
        if (intent == null || !start(context, intent)) notInstalled(context)
    }

    /**
     * OsmAnd's search screen. ponytail: osmand.api has no plain "open search" (navigate_search
     * needs a query and starts a route), so this is the scheme of OsmAnd's own launcher shortcut
     * (LauncherShortcutsHelper, id "search" -> showQuickSearch). Not a documented API: if a later
     * OsmAnd drops it, the map just opens.
     */
    fun search(context: Context) {
        if (!start(context, view("osmand.shortcuts://shortcut?id=search"))) open(context)
    }

    /**
     * Starts a route to [f]: osmand.api://navigate (ExternalApiHelper API_CMD_NAVIGATE, no caller
     * permission needed). With a route already running OsmAnd asks before replacing it (no force).
     * Fallback: google.navigation:q=lat,lon, which OsmAnd's MapActivity also takes.
     */
    fun navigate(context: Context, f: NavFavourite) {
        if (start(context, view(navigateUri(f))) || start(context, view(googleNavigationUri(f)))) return
        notInstalled(context)
    }

    /** Logs the installed OsmAnd+ version once per launcher start: the AIDL API differs by version. */
    fun logVersion(context: Context) {
        val info = try {
            context.packageManager.getPackageInfo(PACKAGE, 0)
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            null
        }
        if (info == null) android.util.Log.i(TAG, "OsmAnd+ ($PACKAGE) is not installed")
        else android.util.Log.i(TAG, "OsmAnd+ ${info.versionName} (versionCode ${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)})")
    }

    private fun view(uri: String) = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(PACKAGE)

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun notInstalled(context: Context) =
        Toast.makeText(context, "OsmAnd+ not installed", Toast.LENGTH_SHORT).show()
}

// Fixed-point with a dot whatever the locale: OsmAnd reads these with Double.parseDouble, and
// its google.navigation regex takes only [-0-9.] (no exponent). 6 places = about 0.1 m.
private fun coord(v: Double) = String.format(Locale.US, "%.6f", v)

/** profile=car is also what OsmAnd assumes without it (ExternalApiHelper.findNavigationProfile). */
internal fun navigateUri(f: NavFavourite): String =
    "osmand.api://navigate?dest_lat=${coord(f.lat)}&dest_lon=${coord(f.lon)}" +
        "&dest_name=${java.net.URLEncoder.encode(f.name, "UTF-8").replace("+", "%20")}&profile=car"

internal fun googleNavigationUri(f: NavFavourite): String = "google.navigation:q=${coord(f.lat)},${coord(f.lon)}"

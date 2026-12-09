package com.openlauncher.app.nav

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast

/** OsmAnd+ (the unit has 5.4.11), opened through its public intents only. */
object OsmAnd {
    const val PACKAGE = "net.osmand.plus"

    /** Brings OsmAnd+ to the front; a running one comes back on its current screen or route. */
    fun open(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(PACKAGE)
        if (intent == null || !start(context, intent)) notInstalled(context)
    }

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

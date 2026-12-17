package com.openlauncher.app.nav

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Bundle
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.osmand.aidlapi.map.ALatLon

/**
 * The route OsmAnd+ is running: its next turn and what's left of the trip, from getAppInfo()
 * (AppInfoParams.turnInfo, keys "next_turn_*"). A field is null when OsmAnd+ doesn't give it.
 */
data class NavRoute(
    val turnType: String? = null,      // OsmAnd TurnType.toXmlString(): C, TL, TSLR, KL, TU, RNDB3…
    val turnDistanceM: Int? = null,
    val street: String? = null,
    val lanes: List<Int>? = null,      // OsmAnd lane ints: bit 0 = a lane to take, (v shr 1) and 15 = its turn
    val roundaboutExit: Int? = null,
    val timeLeftS: Int? = null,
    val distanceLeftM: Int? = null,
    val arrivalEpochS: Long? = null,
)

/**
 * Null = no route. "Route active" is OsmAnd's isRouteCalculated(): also true while a planned route
 * is only previewed, or navigation is paused; no API field tells those apart (osmand-api-notes §4).
 */
internal fun parseRoute(
    turnInfo: Map<String, Any?>?, hasDestination: Boolean, leftTime: Int, leftDistance: Int, arrivalTime: Long
): NavRoute? {
    if (turnInfo == null && !hasDestination) return null
    val t = turnInfo.orEmpty()
    val type = (t["next_turn_type"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
    return NavRoute(
        turnType       = type,
        turnDistanceM  = (t["next_turn_distance"] as? Int)?.takeIf { it >= 0 },
        street         = (t["next_turn_name"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
        lanes          = (t["next_turn_lanes"] as? String)?.let(::parseLanes),
        roundaboutExit = navArrow(type).exit,
        timeLeftS      = leftTime.takeIf { it > 0 },
        distanceLeftM  = leftDistance.takeIf { it > 0 },
        arrivalEpochS  = arrivalTime.takeIf { it > 0 },   // OsmAnd sends epoch seconds
    )
}

/** "[4, 5, 11]" (Arrays.toString of OsmAnd's lane ints). */
internal fun parseLanes(s: String): List<Int>? =
    s.trim().removePrefix("[").removeSuffix("]").split(',').mapNotNull { it.trim().toIntOrNull() }.takeIf { it.isNotEmpty() }

enum class ArrowShape { STRAIGHT, SLIGHT, TURN, SHARP, KEEP, UTURN, ROUNDABOUT }

/** One of the tile's arrows; [right] mirrors the left-hand drawing, [exit] is a roundabout's exit. */
data class NavArrow(val shape: ArrowShape, val right: Boolean = false, val exit: Int? = null)

/** OsmAnd turn type string to arrow; unknown, off-route (OFFR) or none shows straight on. */
fun navArrow(turnType: String?): NavArrow {
    val t = turnType ?: return NavArrow(ArrowShape.STRAIGHT)
    // RNDB = counter-clockwise roundabout, RNLB = clockwise (left-hand traffic); the exit number follows
    if (t.startsWith("RNDB") || t.startsWith("RNLB"))
        return NavArrow(ArrowShape.ROUNDABOUT, right = t.startsWith("RNLB"), exit = t.drop(4).toIntOrNull()?.takeIf { it > 0 })
    return when (t) {
        "TL"   -> NavArrow(ArrowShape.TURN)
        "TR"   -> NavArrow(ArrowShape.TURN, right = true)
        "TSLL" -> NavArrow(ArrowShape.SLIGHT)
        "TSLR" -> NavArrow(ArrowShape.SLIGHT, right = true)
        "TSHL" -> NavArrow(ArrowShape.SHARP)
        "TSHR" -> NavArrow(ArrowShape.SHARP, right = true)
        "KL"   -> NavArrow(ArrowShape.KEEP)
        "KR"   -> NavArrow(ArrowShape.KEEP, right = true)
        "TU"   -> NavArrow(ArrowShape.UTURN)
        "TRU"  -> NavArrow(ArrowShape.UTURN, right = true)
        else   -> NavArrow(ArrowShape.STRAIGHT)
    }
}

// OsmAnd TurnType int values (checked in the 5.4.11 APK): 1 C … 14 RNLB
private val LANE_TURNS = listOf(null, "C", "TL", "TSLL", "TSHL", "TR", "TSLR", "TSHR", "KL", "KR", "TU", "TRU", "OFFR", "RNDB", "RNLB")
fun laneArrow(lane: Int): NavArrow = navArrow(LANE_TURNS.getOrNull((lane shr 1) and 15))
fun laneActive(lane: Int): Boolean = lane and 1 == 1

/**
 * A small hand-written client for OsmAnd+'s AIDL service (OsmandAidlServiceV2). No OsmAnd source
 * is copied: it speaks the binder protocol directly. Transaction code = 1-based method index in
 * IOsmAndAidlInterface; codes, interface tokens and parcel layouts were read from the generated
 * Stub$Proxy classes in the OsmAnd+ 5.4.11 APK (dexdump), see ~/headunit/plans/osmand-api-notes.md.
 *
 * Binding also starts OsmAnd+'s process, so it's warm when opened (NAV-8). On 5.3+ a new client
 * is DISABLED: every call returns null / -1 until the owner enables LexLauncher in OsmAnd+'s
 * Plugins screen, which this logs once.
 */
object OsmAndLink {
    private const val TAG = OsmAnd.TAG
    private const val ACTION = "net.osmand.aidl.OsmandAidlServiceV2"
    private const val IFACE = "net.osmand.aidlapi.IOsmAndAidlInterface"
    private const val CALLBACK = "net.osmand.aidlapi.IOsmAndAidlCallback"
    private const val TX_REGISTER_NAV_UPDATES = 66   // registerForNavigationUpdates(ANavigationUpdateParams, callback): long
    private const val TX_GET_APP_INFO = 79           // getAppInfo(): AppInfoParams
    private const val TX_GET_MAP_WIDGET_VALUES = 104 // getMapWidgetValues(out List<AMapWidgetValue>): boolean; 5.5+ only, Location group
    private const val CB_UPDATE_NAVIGATION_INFO = 5  // IOsmAndAidlCallback.updateNavigationInfo(ADirectionInfo)
    private const val CB_LAST = 9                    // the callback interface has 9 methods, all void
    private const val POLL_MS = 2_000L

    private val _route = MutableStateFlow<NavRoute?>(null)
    /** OsmAnd+'s route, or null: no route, not connected, or LexLauncher not enabled in OsmAnd+. */
    val route: StateFlow<NavRoute?> = _route

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var remote: IBinder? = null
    @Volatile private var navRegistered = false
    private var answering: Boolean? = null   // poll thread only; logs changes, not every poll
    @Volatile private var widgetApi = false   // OsmAnd+ 5.5+: code 104 is getMapWidgetValues (on older versions it may be another method)
    private var lastLimit: String? = null    // poll thread only
    private var bound = false                // main thread only
    private var app: Context? = null

    /**
     * Binds to OsmAnd+ unless already bound. Called from the launcher's onStart. A binding that
     * died (OsmAnd+ force-stopped, e.g. by TWService at ignition-off, or updated) is only renewed
     * here, so the launcher doesn't restart OsmAnd+ behind TopWay's back while the car sleeps.
     */
    fun connect(context: Context) {
        if (bound) return
        val a = context.applicationContext
        bound = try {
            a.bindService(Intent(ACTION).setPackage(OsmAnd.PACKAGE), conn, Context.BIND_AUTO_CREATE)
        } catch (e: SecurityException) {
            Log.w(TAG, "OsmAnd+ API bind refused: $e"); false
        }
        if (!bound) {
            runCatching { a.unbindService(conn) }
            Log.i(TAG, "OsmAnd+ API service unavailable (OsmAnd+ not installed?)")
            return
        }
        if (app == null) scope.launch { pollLoop() }
        app = a
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder) {
            Log.i(TAG, "OsmAnd+ API connected")
            navRegistered = false
            widgetApi = runCatching {
                androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(app!!.packageManager.getPackageInfo(OsmAnd.PACKAGE, 0)) >= 550_000
            }.getOrDefault(false)
            remote = service
            wake.trySend(Unit)
        }
        // process died: Android reconnects by itself when OsmAnd+'s service restarts
        override fun onServiceDisconnected(name: ComponentName?) {
            Log.i(TAG, "OsmAnd+ API disconnected (OsmAnd+ stopped)")
            remote = null
            _route.value = null
        }
        // force-stopped or updated: this binding never comes back, so drop it for connect() to renew
        override fun onBindingDied(name: ComponentName?) {
            Log.i(TAG, "OsmAnd+ API binding died; rebinding at the next launcher start")
            remote = null
            _route.value = null
            app?.let { runCatching { it.unbindService(this) } }
            bound = false
        }
        override fun onNullBinding(name: ComponentName?) {
            Log.w(TAG, "OsmAnd+ API service returned no binder")
        }
    }

    // Callbacks arrive on a binder thread: they only wake the poll loop, whose StateFlow the UI reads.
    private val callback = object : Binder() {
        init { attachInterface(null, CALLBACK) }
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code !in 1..CB_LAST) return super.onTransact(code, data, reply, flags)
            if (code == CB_UPDATE_NAVIGATION_INFO) wake.trySend(Unit)
            reply?.writeNoException()   // OsmAnd's proxy calls readException(): not oneway
            return true
        }
    }

    private suspend fun pollLoop() {
        while (true) {
            remote?.let { runCatching { poll(it) } }   // never let a surprise here crash the launcher
            withTimeoutOrNull(POLL_MS) { wake.receive() }
        }
    }

    private fun poll(b: IBinder) {
        val info = try {
            transact(b, TX_GET_APP_INFO) { r -> if (r.readInt() == 0) null else r.readBundle(ALatLon::class.java.classLoader) }
                ?.also { it.size() }   // unparcels now, inside the try
        } catch (_: DeadObjectException) {
            return   // onServiceDisconnected follows
        } catch (e: Exception) {
            Log.w(TAG, "OsmAnd+ getAppInfo failed: $e")
            null
        }
        if (info == null) {
            if (answering != false) Log.w(TAG, "OsmAnd+ API client disabled — enable LexLauncher (listed as 'Open Launcher') in OsmAnd Plugins (or OsmAnd+ is still starting)")
            answering = false
            _route.value = null
            return
        }
        if (answering != true) Log.i(TAG, "OsmAnd+ API answering (OsmAnd+ ${info.getString("osmAndVersion")})")
        answering = true
        _route.value = runCatching {
            val turn = info.getBundle("turnInfo")
            @Suppress("DEPRECATION")
            parseRoute(
                turn?.let { t -> t.keySet().associateWith { t.get(it) } },
                info.get("destinationLocation") != null,
                info.getInt("leftTime"), info.getInt("leftDistance"), info.getLong("arrivalTime")
            )
        }.getOrNull()
        if (!navRegistered) {
            navRegistered = true   // once per connection; -1 = refused (on 5.5+: Navigation group not granted)
            val id = runCatching { registerNavUpdates(b) }.getOrDefault(-1L)
            Log.i(TAG, "OsmAnd+ navigation updates: " + if (id >= 0) "registered" else "refused")
        }
        if (widgetApi) logSpeedLimit(b)
    }

    /**
     * Test (lexus.80, owner 2026-12-17): OsmAnd+'s Speed limit widget as it reads, logged on change.
     * Answers whether it stays current while OsmAnd+ is behind the launcher (its widgets may only
     * update while its map is on screen; compare with the LexKeys "fg:" lines). Also written to
     * logs/speedlimit.txt, because the logcat recorder has been dropping most lines since 12 Dec.
     * ponytail: log only; the nav/speed tile display waits for this answer.
     */
    private fun logSpeedLimit(b: IBinder) {
        val line = try {
            transact(b, TX_GET_MAP_WIDGET_VALUES) { r -> describeWidgets(r) }
        } catch (_: DeadObjectException) {
            return
        } catch (e: Exception) {
            "failed: $e"
        }
        if (line == lastLimit) return
        lastLimit = line
        Log.i(TAG, "speed limit: $line")
        app?.let { a ->
            runCatching {
                val f = java.io.File(com.openlauncher.app.util.Diagnostics.logsDir(a), "speedlimit.txt")
                if (f.length() > 1_000_000) f.delete()   // ~10,000 changes
                f.appendText(java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + " " + line + "\n")
            }
        }
    }

    private fun registerNavUpdates(b: IBinder): Long = transact(b, TX_REGISTER_NAV_UPDATES, { d ->
        d.writeInt(1)   // non-null ANavigationUpdateParams, written as its one Bundle
        d.writeBundle(Bundle().apply { putBoolean("subscribeToUpdates", true); putLong("callbackId", -1L) })
        d.writeStrongBinder(callback)
    }) { it.readLong() }

    private fun <T> transact(b: IBinder, code: Int, write: (Parcel) -> Unit = {}, read: (Parcel) -> T): T {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(IFACE)
            write(data)
            b.transact(code, data, reply, 0)
            reply.readException()
            return read(reply)
        } finally {
            reply.recycle()
            data.recycle()
        }
    }
}

/** Reply of getMapWidgetValues: boolean, then a typed list of AMapWidgetValue (each a Bundle: id, title, value, panel, visible). */
internal fun describeWidgets(r: Parcel): String {
    if (r.readInt() == 0) return "no answer (OsmAnd+ map not opened since it started, or Location not granted)"
    val n = r.readInt()
    val ws = (0 until n.coerceAtLeast(0)).mapNotNull { if (r.readInt() != 0) r.readBundle(Bundle::class.java.classLoader) else null }
    val w = ws.firstOrNull { it.getString("id").orEmpty().startsWith("max_speed") }
        ?: return "no Speed limit widget on OsmAnd+'s map (widgets: ${ws.joinToString(" ") { it.getString("id").orEmpty() }})"
    return "'${w.getString("value")}' visible=${w.getBoolean("visible")}"
}

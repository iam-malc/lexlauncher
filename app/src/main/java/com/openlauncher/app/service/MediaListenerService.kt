package com.openlauncher.app.service

import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.openlauncher.app.model.NowPlayingState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class MediaListenerService : NotificationListenerService() {

    private var activeController: MediaController? = null

    // Callbacks go on EVERY session, not just the one shown: head-unit vendor apps
    // (TopWay Music/BT) keep a session active permanently and may not post
    // notifications, so a session that starts playing is only noticed through its
    // own playback-state callback. Keyed by token: getActiveSessions returns new
    // MediaController instances on every call.
    private val watched = mutableMapOf<MediaSession.Token, MediaController>()

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = refreshNowPlaying()
        override fun onMetadataChanged(metadata: MediaMetadata?)   = refreshNowPlaying()
        override fun onSessionDestroyed()                          = refreshNowPlaying()
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { refreshNowPlaying() }

    override fun onListenerConnected() {
        super.onListenerConnected()
        android.util.Log.i(TAG, "listener connected")
        instance = this
        isConnected.value = true
        runCatching {
            (getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager).addOnActiveSessionsChangedListener(
                sessionsListener,
                ComponentName(this, MediaListenerService::class.java),
                android.os.Handler(android.os.Looper.getMainLooper())
            )
        }
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(this, progressReceiver,
                android.content.IntentFilter("com.tw.launcher.music_progress_duration"),
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        }.onFailure { android.util.Log.w(TAG, "tw progress receiver failed", it) }
        refreshNowPlaying()
    }

    // Read-only diagnostics: TopWay's launcher progress broadcast. Logged only (on a
    // duration change, a jump back, or every 10 s) to see whether it fires for BT; not used by the UI.
    private var lastTwLogMs = 0L
    private var lastTwDur = Int.MIN_VALUE
    private var lastTwPos = Int.MIN_VALUE
    private val progressReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
            val pos = intent?.getIntExtra("msg_music_progress", -1) ?: return
            val dur = intent.getIntExtra("msg_music_duration", -1)
            val now = android.os.SystemClock.elapsedRealtime()
            val jumpedBack = pos < lastTwPos
            lastTwPos = pos
            if (dur == lastTwDur && !jumpedBack && now - lastTwLogMs < 10_000) return
            lastTwDur = dur; lastTwLogMs = now
            // ponytail: sender is only knowable on API 34+; this unit is API 29, so usually "?"
            val from = if (android.os.Build.VERSION.SDK_INT >= 34) sentFromPackage else null
            android.util.Log.i(TAG, "tw progress: pos=$pos dur=$dur from=${from ?: "?"} now=$now")
        }
    }

    private fun unregisterProgressReceiver() = runCatching { unregisterReceiver(progressReceiver) }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        android.util.Log.i(TAG, "listener disconnected")
        instance = null
        isConnected.value = false
        removeSessionsListener()
        unregisterProgressReceiver()
        clearController()
        _nowPlaying.value = null
    }

    private fun removeSessionsListener() = runCatching {
        (getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager)
            .removeOnActiveSessionsChangedListener(sessionsListener)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?)  { refreshNowPlaying() }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { refreshNowPlaying() }

    override fun onDestroy() {
        instance = null
        removeSessionsListener()
        unregisterProgressReceiver()
        clearController()
        // Clear the static flow so the UI doesn't keep showing a dead session
        // (and pinning its album-art bitmap) after the service is killed
        _nowPlaying.value = null
        super.onDestroy()
    }

    private fun clearController() {
        watched.values.forEach { it.unregisterCallback(controllerCallback) }
        watched.clear()
        activeController = null
    }

    // com.tw.bt opens a new session every time its UI reopens and never releases the old
    // ones; the newest (listed first) is live but may have no metadata until the next
    // track change. Older sessions stay frozen with whatever title they last had — maybe
    // yesterday's — so only borrow metadata this process saw on a live, playing session.
    // ponytail: in-memory only; after a launcher restart a title-less live session shows
    // as untitled until its next track change.
    private var sessions: List<MediaController> = emptyList()
    private val liveMeta = mutableMapOf<String, MediaMetadata>()
    private fun titledMeta(c: MediaController): MediaMetadata? =
        c.metadata?.takeIf { hasTitle(it) } ?: liveMeta[c.packageName]

    // package -> (title, elapsedRealtime it first appeared), tracked for every live session so
    // switching back to a player keeps its real track start. Title only: com.tw.bt re-sends a
    // corrected or jittered length for the same song (2026-12-04 13:46:44 '39 Intro' 204457 ->
    // 366413; 13:56:12 after ACC_ON 176253 -> 176293), and keying on length restarted the
    // tile's clock mid-song. ponytail: when the next song's length lands ~1 s before its title
    // (2026-12-03 07:42:28-29), the start is ~1 s late; a repeated song keeps the old start.
    private val trackStart = mutableMapOf<String, Pair<String, Long>>()
    private fun trackKey(m: MediaMetadata?): String? = m?.let {
        val t = it.getString(MediaMetadata.METADATA_KEY_TITLE) ?: it.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: return null
        t
    }

    private fun hasTitle(m: MediaMetadata): Boolean {
        return !m.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank() ||
            !m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).isNullOrBlank()
    }

    private fun refreshNowPlaying() {
        val msm = getSystemService(MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        sessions = try {
            msm.getActiveSessions(ComponentName(this, MediaListenerService::class.java))
        } catch (e: SecurityException) {
            android.util.Log.w(TAG, "getActiveSessions refused: ${e.message}")
            emptyList()
        }

        // Diagnostics: log the session list whenever it (or a state/title) changes
        val summary = sessions.joinToString(" | ") { c ->
            "${c.packageName}#${sid(c)} state=${c.playbackState?.state} " +
                "'${c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()}'"
        }
        if (summary != lastSummary) {
            lastSummary = summary
            android.util.Log.i(TAG, "sessions: ${summary.ifEmpty { "none" }}")
        }
        val sincePress = android.os.SystemClock.elapsedRealtime() - pressAt
        if (sincePress < PRESS_LOG_MS) sessions.forEach { c ->
            val ps = c.playbackState
            android.util.Log.i(TAG, "press+${sincePress}ms: ${c.packageName}#${sid(c)}${if (c.sessionToken !in watched) " NEW" else ""} " +
                "state=${ps?.state} pos=${ps?.position} upd=${ps?.lastPositionUpdateTime} '${c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()}'")
        }

        // Watch every session; drop callbacks for sessions that are gone.
        val tokens = sessions.map { it.sessionToken }.toSet()
        watched.keys.filter { it !in tokens }.forEach { watched.remove(it)?.unregisterCallback(controllerCallback) }
        sessions.forEach { c ->
            if (c.sessionToken !in watched) {
                c.registerCallback(controllerCallback, android.os.Handler(android.os.Looper.getMainLooper()))
                watched[c.sessionToken] = c
            }
        }

        // Note when each session's position or title actually moves (own metadata only, not
        // borrowed): com.tw.bt leaks old sessions that sit at PLAYING for hours on a finished
        // song with a frozen position (2026-12-04 14:03-17:20).
        val now = android.os.SystemClock.elapsedRealtime()
        sessions.forEach { c ->
            val m = c.metadata
            val key = m?.getString(MediaMetadata.METADATA_KEY_TITLE) to c.playbackState?.position
            val prev = lastSeen.put(c.sessionToken, key)
            if (prev != null && prev != key && c.playbackState?.state == PlaybackState.STATE_PLAYING)
                movedAt[c.sessionToken] = now
        }
        lastSeen.keys.retainAll(tokens); movedAt.keys.retainAll(tokens)
        // One session per app: the one that moved last, else the first listed. Not simply the
        // first listed: a leaked com.tw.bt session can re-assert PLAYING and jump to the front
        // (2026-12-06 17:12:11, shown 10 min over the real, paused song).
        val live = perApp(sessions.map { it.packageName }, sessions.map { movedAt[it.sessionToken] ?: 0L })
            .map { sessions[it] }
        live.forEach { c ->
            val m = c.metadata
            // any titled metadata on the newest session, paused too: a copy kept only while
            // playing went stale on pause, and borrowing it flipped the length back and forth
            if (m != null && hasTitle(m)) liveMeta[c.packageName] = m
        }
        live.forEach { c ->
            val t = trackKey(titledMeta(c)) ?: return@forEach
            val known = trackStart[c.packageName]
            if (known?.first != t) trackStart[c.packageName] = t to (if (known == null) 0L else now)
        }

        // Always-on vendor sessions with no metadata are skipped — they showed up as "Unknown / Unknown".
        val i = pickActive(live.map {
            Cand(it.playbackState?.state == PlaybackState.STATE_PLAYING, titledMeta(it) != null, movedAt[it.sessionToken] ?: 0L)
        }, now)
        val active = i?.let { live[it] }

        if (active == null) {
            if (_nowPlaying.value != null) android.util.Log.i(TAG, "show: nothing")
            activeController = null
            _nowPlaying.value = null
            return
        }

        activeController = watched[active.sessionToken] ?: active
        updateFromController(activeController)
    }

    private fun updateFromController(controller: MediaController?) {
        if (controller == null) { _nowPlaying.value = null; return }
        // getMetadata() parcels a fresh copy on every call: read it once
        val own = controller.metadata
        val borrowed = (own == null || !hasTitle(own)) && liveMeta[controller.packageName] != null
        val meta = if (borrowed) liveMeta[controller.packageName] else own
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: "Unknown"
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: ""
        // Prefer the largest bitmap the source provides; many apps put a
        // downscaled image in ALBUM_ART and the full one in ART (or vice versa)
        val art = try {
            listOfNotNull(
                meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART),
                meta?.getBitmap(MediaMetadata.METADATA_KEY_ART),
                meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            ).maxByOrNull { it.width * it.height }
        } catch (_: Exception) { null }
        val artUri = meta?.getString(MediaMetadata.METADATA_KEY_ART_URI)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
        val ps = controller.playbackState
        val isPlaying = hold.shown(controller.packageName, controller.sessionToken, trackKey(meta), ps?.state)
        val durationMs = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val trackSince = trackStart[controller.packageName]?.takeIf { it.first == trackKey(meta) }?.second ?: 0L

        // Diagnostics: every raw change of the shown session, including position-only pushes,
        // which the redundant-emission check below swallows.
        val raw = "${controller.packageName} state=${ps?.state} '$title' dur=$durationMs pos=${ps?.position} upd=${ps?.lastPositionUpdateTime}"
        if (raw != lastRaw) {
            lastRaw = raw
            android.util.Log.i(TAG, "raw: $raw since=$trackSince now=${android.os.SystemClock.elapsedRealtime()}")
        }

        // Skip redundant emissions: metadata bitmaps parcel into fresh instances on
        // every read, so a plain data-class compare would never match and every
        // notification would force a recomposition + art redraw.
        val prev = _nowPlaying.value
        if (prev != null &&
            prev.controller?.sessionToken == controller.sessionToken &&
            prev.title == title && prev.artist == artist &&
            prev.isPlaying == isPlaying && prev.artUri == artUri &&
            prev.durationMs == durationMs && prev.trackSince == trackSince &&
            (prev.albumArt != null) == (art != null)
        ) return

        android.util.Log.i(TAG, "show: ${controller.packageName} playing=$isPlaying '$title' / '$artist'" +
            (if (borrowed) " (title seen live earlier)" else "") +
            " dur=$durationMs pos=${ps?.position} upd=${ps?.lastPositionUpdateTime} speed=${ps?.playbackSpeed}" +
            " since=$trackSince now=${android.os.SystemClock.elapsedRealtime()}")
        _nowPlaying.value = NowPlayingState(
            title      = title,
            artist     = artist,
            albumArt   = art,
            artUri     = artUri,
            isPlaying  = isPlaying,
            controller = controller,
            durationMs = durationMs,
            trackSince = trackSince
        )
    }

    private val lastSeen = mutableMapOf<MediaSession.Token, Pair<String?, Long?>>()
    private val movedAt = mutableMapOf<MediaSession.Token, Long>()

    private var lastSummary: String? = null
    private var lastRaw: String? = null
    private val hold = PlayHold()
    private var pressAt = -PRESS_LOG_MS

    private fun sid(c: MediaController) = "%04x".format(c.sessionToken.hashCode() and 0xffff)

    private fun onOwnPlayPause() {
        pressAt = android.os.SystemClock.elapsedRealtime()
        val np = _nowPlaying.value
        val c = activeController
        if (np != null && c != null) {
            hold.press(c.packageName, c.sessionToken, trackKey(titledMeta(c)), c.playbackState?.state, np.isPlaying)
            android.util.Log.i(TAG, "play/pause sent: show ${if (np.isPlaying) "paused" else "playing"} until ${c.packageName} really changes state or track")
        }
        refreshNowPlaying()
    }

    companion object {
        private const val TAG = "LexMedia"
        private val _nowPlaying = MutableStateFlow<NowPlayingState?>(null)
        val nowPlaying: StateFlow<NowPlayingState?> = _nowPlaying
        val isConnected = MutableStateFlow(false)

        @Volatile private var instance: MediaListenerService? = null
        fun requestRefresh() { instance?.refreshNowPlaying() }
        private const val PRESS_LOG_MS = 3_000L

        /** TopWay accepted our play/pause (TwCommand, main thread): flip the shown state now. See [PlayHold]. */
        fun notePlayPauseSent() { instance?.onOwnPlayPause() }

        private var lastToggleMs = 0L

        /**
         * Android drops the listener when the launcher is force-stopped — by an APK update
         * or by TopWay's TWService on ignition off ("killPackages=com.openlauncher.app") —
         * and doesn't bind it again, so Now Playing stays empty. requestRebind() doesn't
         * help (it only undoes requestUnbind; seen ignored 11× on 2026-12-01). Turning the
         * service component off and on makes Android see a package change and rebind
         * every enabled listener. Waits 3 s first so a normal startup bind isn't churned.
         */
        fun ensureConnected(context: android.content.Context, scope: kotlinx.coroutines.CoroutineScope) {
            scope.launch {
                kotlinx.coroutines.delay(3_000)
                if (isConnected.value) return@launch
                val now = android.os.SystemClock.elapsedRealtime()
                if (lastToggleMs != 0L && now - lastToggleMs < 30_000) return@launch
                lastToggleMs = now
                runCatching {
                    val pm = context.packageManager
                    val cn = ComponentName(context, MediaListenerService::class.java)
                    pm.setComponentEnabledSetting(cn, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        android.content.pm.PackageManager.DONT_KILL_APP)
                    pm.setComponentEnabledSetting(cn, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        android.content.pm.PackageManager.DONT_KILL_APP)
                    android.util.Log.i(TAG, "listener not connected; toggled component to force a rebind")
                }.onFailure { android.util.Log.w(TAG, "component toggle failed", it) }
            }
        }
    }
}

internal data class Cand(val playing: Boolean, val titled: Boolean, val movedAt: Long)

/**
 * Which session the tile shows, by index into [live] (Android's order), or null.
 * Android 10 moves a session to the front when it starts playing, so the first titled one
 * is the player used last, even when paused: a paused Music app stays ahead of a com.tw.bt
 * session stuck at PLAYING. A playing session further back only wins while its position
 * or title is really moving (Bluetooth playing on while the front app is paused).
 * ponytail: "moving" = a change in the last 2 min; com.tw.bt went 66 s between position
 * pushes on 2026-12-04, so a longer silence briefly shows the paused front app instead.
 */
internal fun pickActive(live: List<Cand>, now: Long): Int? {
    val front = live.indexOfFirst { it.titled }.takeIf { it >= 0 } ?: return null
    if (live[front].playing) return front
    val moving = live.indexOfFirst { it.playing && it.titled && it.movedAt > 0 && now - it.movedAt < MOVING_MS }
    return if (moving >= 0) moving else front
}

internal const val MOVING_MS = 120_000L

/**
 * Indices into Android's session list, one per app, in list order: per app the session
 * that moved last ([moved] > 0), else the app's first listed one.
 */
internal fun perApp(pkgs: List<String>, moved: List<Long>): List<Int> =
    pkgs.indices.groupBy { pkgs[it] }.values
        .map { idx -> idx.maxByOrNull { moved[it] }?.takeIf { moved[it] > 0 } ?: idx.first() }
        .sorted()

/**
 * The shown playing/paused state after our own play/pause press (12-10 log, lexus.64): com.tw.bt's
 * titled session re-pushes PLAYING after every btPlayMusic, pauses included, while the real state
 * lands on untitled sessions it creates or toggles (one created already PLAYING on a pause). So
 * after a press the shown state flips and holds until the session shown at the press really changes
 * state (differs from its state then), the track or app changes, or another press flips it. Another
 * session of the same app on the same track keeps the hold: it may be one of com.tw.bt's leaked ones.
 * ponytail: no timeout. com.tw.bt pushes only on presses and track changes, so a timeout would
 * fall back to its stale PLAYING. Ceiling: a press TopWay accepts but the phone ignores stays wrong
 * until the next change. Steering-wheel and phone presses aren't ours and don't hold.
 */
internal class PlayHold {
    private var held: Boolean? = null
    private var pkg: String? = null
    private var session: Any? = null
    private var track: String? = null
    private var base: Int? = null

    fun press(pkg: String, session: Any?, track: String?, state: Int?, shownNow: Boolean) {
        held = !shownNow; this.pkg = pkg; this.session = session; this.track = track; base = state
    }

    fun shown(pkg: String, session: Any?, track: String?, state: Int?): Boolean {
        val h = held
        if (h != null && pkg == this.pkg && track == this.track && (session != this.session || state == base)) return h
        held = null
        return state == PlaybackState.STATE_PLAYING
    }
}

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
        refreshNowPlaying()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        android.util.Log.i(TAG, "listener disconnected")
        instance = null
        isConnected.value = false
        removeSessionsListener()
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

    private fun hasTitle(c: MediaController): Boolean {
        val m = c.metadata ?: return false
        return !m.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank() ||
            !m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).isNullOrBlank()
    }

    private fun refreshNowPlaying() {
        val msm = getSystemService(MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        val sessions: List<MediaController> = try {
            msm.getActiveSessions(ComponentName(this, MediaListenerService::class.java))
        } catch (e: SecurityException) {
            android.util.Log.w(TAG, "getActiveSessions refused: ${e.message}")
            emptyList()
        }

        // Diagnostics: log the session list whenever it (or a state/title) changes
        val summary = sessions.joinToString(" | ") { c ->
            "${c.packageName} state=${c.playbackState?.state} " +
                "'${c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()}'"
        }
        if (summary != lastSummary) {
            lastSummary = summary
            android.util.Log.i(TAG, "sessions: ${summary.ifEmpty { "none" }}")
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

        // Whatever is playing wins (Android lists the most recently active first).
        // Otherwise keep showing the last session while it still has a track (paused),
        // else any session with a title. Always-on vendor sessions with no metadata
        // are skipped — they showed up as "Unknown / Unknown".
        val active = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: sessions.firstOrNull { it.sessionToken == activeController?.sessionToken && hasTitle(it) }
            ?: sessions.firstOrNull { hasTitle(it) }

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
        val meta = controller.metadata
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
        val isPlaying = controller.playbackState?.state == PlaybackState.STATE_PLAYING

        // Skip redundant emissions: metadata bitmaps parcel into fresh instances on
        // every read, so a plain data-class compare would never match and every
        // notification would force a recomposition + art redraw.
        val prev = _nowPlaying.value
        if (prev != null &&
            prev.controller?.sessionToken == controller.sessionToken &&
            prev.title == title && prev.artist == artist &&
            prev.isPlaying == isPlaying && prev.artUri == artUri &&
            (prev.albumArt != null) == (art != null)
        ) return

        android.util.Log.i(TAG, "show: ${controller.packageName} playing=$isPlaying '$title' / '$artist'")
        _nowPlaying.value = NowPlayingState(
            title      = title,
            artist     = artist,
            albumArt   = art,
            artUri     = artUri,
            isPlaying  = isPlaying,
            controller = controller
        )
    }

    private var lastSummary: String? = null

    companion object {
        private const val TAG = "LexMedia"
        private val _nowPlaying = MutableStateFlow<NowPlayingState?>(null)
        val nowPlaying: StateFlow<NowPlayingState?> = _nowPlaying
        val isConnected = MutableStateFlow(false)

        @Volatile private var instance: MediaListenerService? = null
        fun requestRefresh() { instance?.refreshNowPlaying() }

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

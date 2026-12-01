package com.openlauncher.app.model

import android.graphics.Bitmap
import android.media.session.MediaController

data class NowPlayingState(
    val title: String,
    val artist: String,
    val albumArt: Bitmap?,
    // Full-resolution artwork URI when the source app provides one —
    // preferred over the (often downscaled) metadata bitmap
    val artUri: String? = null,
    val isPlaying: Boolean,
    val controller: MediaController?,
    val durationMs: Long = 0L,
    // elapsedRealtime when this track's title first appeared (0 = unknown, e.g. already
    // playing when the launcher started). com.tw.bt only pushes PlaybackState on
    // play/pause, so a position updated before this belongs to the previous track.
    val trackSince: Long = 0L
)

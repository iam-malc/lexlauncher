package com.openlauncher.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Cover art for songs whose player sends none (com.tw.bt passes only title, artist, album and
 * length: checked in its code 2026-12-04). Looked up once per song in Apple's iTunes Search API
 * (free, no account; only artist + title are sent) and kept in cacheDir/art. A result is used
 * only when its title and artist match; otherwise, offline, or on any error: null, and the tile
 * keeps its plain look. Call off the main thread.
 */
object AlbumArt {
    private const val TAG = "LexArt"
    private const val MAX_FILES = 300

    // ponytail: misses are remembered per process only; a launcher restart asks again
    private val misses = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** Cover for the song, or null if there is none; throws IOException when offline. */
    fun find(context: Context, artist: String, title: String): Bitmap? = try {
        val key = "${norm(artist)}|${baseTitle(title)}"
        val dir = File(context.cacheDir, "art").apply { mkdirs() }
        val file = File(dir, sha1(key) + ".jpg")
        when {
            file.exists() -> BitmapFactory.decodeFile(file.path).also { file.setLastModified(System.currentTimeMillis()) }
            key in misses -> null
            else -> lookUp(artist, title)?.let { bytes ->
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also {
                    file.writeBytes(bytes)
                    trim(dir)
                }
            }.also {
                if (it == null) misses += key
                Log.i(TAG, "${if (it != null) "found" else "none"}: '$artist' - '$title'")
            }
        }
    } catch (e: java.io.IOException) {
        // no signal / no DNS: not a miss, the caller tries again later
        Log.w(TAG, "lookup failed: '$artist' - '$title': $e")
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "lookup failed: '$artist' - '$title': $e")
        null
    }

    private fun lookUp(artist: String, title: String): ByteArray? {
        val term = URLEncoder.encode("${firstArtist(artist)} ${title.substringBefore(" (")}", "UTF-8")
        val json = JSONObject(String(get("https://itunes.apple.com/search?media=music&entity=song&limit=10&term=$term")))
        val results = json.optJSONArray("results") ?: return null
        for (i in 0 until results.length()) {
            val r = results.getJSONObject(i)
            val art = r.optString("artworkUrl100").takeIf { it.isNotEmpty() } ?: continue
            if (matches(artist, title, r.optString("artistName"), r.optString("trackName"))) {
                return get(art.replace("100x100bb", "600x600bb"))
            }
        }
        return null
    }

    private fun get(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 5_000
        c.readTimeout = 5_000
        try {
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    /** Keeps the newest [MAX_FILES] covers (about 100 KB each). */
    private fun trim(dir: File) {
        val files = dir.listFiles() ?: return
        if (files.size > MAX_FILES) files.sortedBy { it.lastModified() }.take(files.size - MAX_FILES).forEach { it.delete() }
    }

    private fun sha1(s: String) =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    // ── Matching (pure, checked in AlbumArtTest) ─────────────────────────────

    /** Letters and digits only, lower case: "J. Cole" -> "jcole". */
    fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")

    /** Title without "(feat. …)", "[…]" or " - Remastered"-style suffixes. */
    fun baseTitle(s: String) = norm(s.replace(Regex("\\(.*?\\)|\\[.*?]"), "").substringBefore(" - "))

    /** "J. Cole, Future & Tems" -> "J. Cole". */
    fun firstArtist(s: String) =
        s.split(Regex(",|&|;| feat\\.? | ft\\.? | x | and | with ", RegexOption.IGNORE_CASE)).first().trim()

    /** Same base title, and the result's artist contains our first artist (or the other way round). */
    fun matches(artist: String, title: String, resultArtist: String, resultTitle: String): Boolean {
        val t = baseTitle(title)
        if (t.isEmpty() || t != baseTitle(resultTitle)) return false
        val ours = norm(firstArtist(artist))
        val theirs = norm(firstArtist(resultArtist))
        return ours.isNotEmpty() && theirs.isNotEmpty() &&
            (norm(resultArtist).contains(ours) || norm(artist).contains(theirs))
    }
}

package com.openlauncher.app.util

import android.content.Context
import android.provider.Settings
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Settings → Diagnostics: TopWay's sleep keep-list, a logcat recorder in internal memory,
 * and a one-tap copy of logs + a system snapshot to the USB stick.
 * Every call is wrapped so a failure can't crash the launcher.
 */
object Diagnostics {

    /** TWService skips the packages listed here (one per line) when the car sleeps. */
    val KEEP_FILE = File("/sdcard/.Tcfg/sleepKillPackage.cfg")
    // ponytail: TopWay mounts USB sticks at /storage/usbdiskN (this unit: usbdisk1); probe by
    // name rather than listing /storage. Add StorageManager volumes if a stick ever lands elsewhere.
    private val STICKS = (0..9).map { File("/storage/usbdisk$it") }

    /** The first USB stick mount that exists (any, writable or not); null when none is plugged in. */
    fun stickDir(): File? = runCatching { STICKS.firstOrNull { it.isDirectory } }.getOrNull()

    // ── Stay running when the car sleeps ────────────────────────────────────

    fun isKeptAlive(pkg: String): Boolean =
        runCatching { KEEP_FILE.readText().split("\n").any { it.trim() == pkg } }.getOrDefault(false)

    /** Adds or removes only our line; every other line is kept byte for byte. */
    fun setKeptAlive(pkg: String, on: Boolean): Result<Unit> = runCatching {
        val text = if (KEEP_FILE.exists()) KEEP_FILE.readText() else ""
        val lines = text.split("\n")
        if (on) {
            if (lines.any { it.trim() == pkg }) return@runCatching
            KEEP_FILE.parentFile?.mkdirs()
            val sep = if (text.isNotEmpty() && !text.endsWith("\n")) "\n" else ""
            KEEP_FILE.appendText("$sep$pkg\n")
        } else {
            if (!KEEP_FILE.exists()) return@runCatching
            val kept = lines.filter { it.trim() != pkg }
            // missing file = TopWay's default
            if (kept.none { it.isNotBlank() }) check(KEEP_FILE.delete()) { "Couldn't delete ${KEEP_FILE.path}" }
            else KEEP_FILE.writeText(kept.joinToString("\n"))
        }
    }

    // ── Record logs ─────────────────────────────────────────────────────────

    fun logsDir(context: Context) = File(context.filesDir, "logs")

    fun logsBytes(context: Context): Long =
        runCatching { logsDir(context).walk().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)

    /**
     * Kills any recorder we started earlier (also one left over from a previous process),
     * then starts a new one if [on]. logcat rotates by itself: 10 files × 10 MB.
     * logcat quits with "read: unexpected EOF!" now and then (2026-12-03 11:17, logs lost until
     * the next day), so a shell loop restarts it, from the restart time so nothing is repeated.
     */
    fun setLogging(context: Context, on: Boolean) {
        runCatching {
            val dir = logsDir(context).apply { mkdirs() }
            val pidFile = File(dir, "logcat.pid")       // the loop
            val childFile = File(dir, "logcat.child")   // the logcat it's running
            for (f in listOf(pidFile, childFile)) {
                f.takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull()?.let { pid ->
                    // only if that pid is still ours, never a reused pid
                    val cmd = runCatching { File("/proc/$pid/cmdline").readText() }.getOrDefault("")
                    if (cmd.contains("logcat")) android.os.Process.killProcess(pid)
                }
                f.delete()
            }
            if (on) {
                val log = File(dir, "logcat.txt").path
                val err = File(dir, "logcat.err").path
                val d = '$'
                ProcessBuilder(
                    "/system/bin/sh", "-c",
                    "echo ${d}${d} > '${pidFile.path}'; t=''; while :; do " +
                        "logcat -v threadtime -f '$log' -r 10240 -n 9 ${d}{t:+-T \"${d}t\"} " +
                        "GNSSMGT:S audio_hw_primary:S PowerController.RecogA:S >/dev/null 2>>'$err' & " +
                        "echo ${d}! > '${childFile.path}'; wait ${d}!; " +
                        "t=${d}(date '+%m-%d %H:%M:%S.000'); echo \"restarted ${d}t\" >> '$err'; sleep 2; done"
                ).start()
            }
        }
    }

    // ── Save to stick ───────────────────────────────────────────────────────

    fun writableStick(): File? = runCatching { STICKS.firstOrNull { it.isDirectory && it.canWrite() } }.getOrNull()
    fun stickWritable(): Boolean = writableStick() != null

    /** Copies the logs and a system snapshot to the stick. Returns the folder's stamp. */
    fun saveToStick(context: Context): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val stick = checkNotNull(writableStick()) { "Stick not connected" }
        val out = File(stick, "headunit-collect/$stamp")
        check(out.mkdirs()) { "Stick not connected" }

        val commands = listOf(
            "activities"           to "dumpsys activity activities",
            "role"                 to "dumpsys role",
            "preferred-activities" to "dumpsys package preferred-activities",
            "power"                to "dumpsys power",
            "media_session"        to "dumpsys media_session",
            "accessibility"        to "dumpsys accessibility",
            "getprop"              to "getprop",
            "uptime"               to "uptime",
            "logcat-events"        to "logcat -d -b events -v threadtime",
            "logcat-now"           to "logcat -d -b main -b system -b crash -v threadtime"
        )
        for ((name, cmd) in commands) {
            val f = File(out, "$name.txt")
            runCatching {
                val p = ProcessBuilder(cmd.split(" ")).redirectErrorStream(true).start()
                f.outputStream().use { o -> p.inputStream.use { it.copyTo(o) } }
                p.waitFor()
            }.onFailure { e -> runCatching { f.writeText("failed: $e\n") } }
        }
        // settings get secure … via the API: the `settings` shell command may refuse an app uid
        writeOrError(File(out, "enabled_accessibility_services.txt")) {
            Settings.Secure.getString(context.contentResolver, "enabled_accessibility_services") ?: "null"
        }
        writeOrError(File(out, "sleepKillPackage.cfg.txt")) {
            if (KEEP_FILE.exists()) KEEP_FILE.readText() else "(missing: ${KEEP_FILE.path})"
        }
        val logs = logsDir(context)
        if (logs.exists()) runCatching { logs.copyRecursively(File(out, "logs"), overwrite = true) }

        // Written last and not caught: if the stick went away, the caller reports the failure
        File(out, "summary.txt").writeText(
            "date: ${Date()}\n" +
                "app: ${com.openlauncher.app.BuildConfig.VERSION_NAME} (${com.openlauncher.app.BuildConfig.VERSION_CODE})\n" +
                "build: ${android.os.Build.DISPLAY}\n"
        )
        return stamp
    }

    private fun writeOrError(f: File, content: () -> String) {
        runCatching { f.writeText(content() + "\n") }.onFailure { e -> runCatching { f.writeText("failed: $e\n") } }
    }
}

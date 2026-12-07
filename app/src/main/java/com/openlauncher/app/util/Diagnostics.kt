package com.openlauncher.app.util

import android.content.Context
import android.provider.Settings
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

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

    /** No stick: saves go to the unit's Download folder, where Termux can pull them over Wi-Fi. */
    @Suppress("DEPRECATION")
    val UNIT_DIR = File(android.os.Environment.getExternalStorageDirectory(), "Download")
    private const val KEEP_UNIT_SAVES = 3

    /** Where a save goes now: the stick if one is writable, else the unit; null if neither. */
    fun saveTarget(): File? = writableStick() ?: UNIT_DIR.takeIf { runCatching { it.canWrite() }.getOrDefault(false) }

    /** Copies the logs, settings backups and a system snapshot to [saveTarget]. Returns the folder's stamp. */
    fun saveLogs(context: Context, root: File): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val out = File(root, "headunit-collect/$stamp")
        check(out.mkdirs()) { if (root == UNIT_DIR) "Can't write to Download" else "Stick not connected" }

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
        val backups = File(context.filesDir, "settings-backups")
        if (backups.exists()) runCatching { backups.copyRecursively(File(out, "settings-backups"), overwrite = true) }

        // Written last and not caught: if the stick went away, the caller reports the failure
        File(out, "summary.txt").writeText(
            "date: ${Date()}\n" +
                "app: ${com.openlauncher.app.BuildConfig.VERSION_NAME} (${com.openlauncher.app.BuildConfig.VERSION_CODE})\n" +
                "build: ${android.os.Build.DISPLAY}\n"
        )
        // the unit has room, but 10 × 10 MB of logs per save adds up: keep the newest few
        if (root == UNIT_DIR) runCatching {
            File(root, "headunit-collect").listFiles { f -> f.isDirectory && f.name[0].isDigit() }.orEmpty()
                .sortedByDescending { it.name }.drop(KEEP_UNIT_SAVES).forEach { it.deleteRecursively() }
        }
        return stamp
    }

    // ── One-tap save (top bar + Settings) and system logs via Termux ──────────

    enum class SaveState { IDLE, SAVING, SAVED, FAILED }
    val saveState = MutableStateFlow(SaveState.IDLE)
    /** Where the last save went, or why it failed (shown on tap). */
    @Volatile var saveMessage = ""
    /** The last save went to the stick (top bar says SAFE TO REMOVE) rather than the unit (SAVED). */
    @Volatile var savedToStick = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Launcher logs to the stick; with [systemLogs], Termux then runs collect.sh (stops its
     * recording, which is already on the stick, and dumps the system) and starts recording
     * again. Done when its marker appears, so SAVED means safe to unplug. Back to IDLE 10 s on.
     */
    fun save(context: Context, systemLogs: Boolean) {
        if (saveState.value == SaveState.SAVING) return
        saveState.value = SaveState.SAVING
        scope.launch {
            var root: File? = null
            val r = runCatching {
                root = checkNotNull(saveTarget()) { "No stick, and no storage permission for Download" }
                val stamp = saveLogs(context, root!!)
                // collect.sh sits next to headunit-collect: on the stick, or in Download for unit saves
                if (systemLogs && File(root!!, "collect.sh").exists()) {
                    val d = root!!.path
                    val done = File("$d/headunit-collect/.termux-done-$stamp")
                    val log = "$d/headunit-collect/$stamp/termux.txt"
                    termux(context, "STAMP=$stamp sh $d/collect.sh > $log 2>&1; touch ${done.path}; sh $d/log-start.sh >> $log 2>&1").getOrThrow()
                    // collect.sh takes ~20 s (10 s of sensor samples)
                    withTimeoutOrNull(180_000) { while (!done.exists()) delay(1_000) }
                        ?: error("Termux didn't finish. Run termux-link-setup.sh in Termux once")
                    done.delete()
                }
                stamp
            }
            savedToStick = root != null && root != UNIT_DIR
            saveMessage = r.fold(
                { if (savedToStick) "Saved to stick: headunit-collect/$it" else "Saved to unit: Download/headunit-collect/$it" },
                { "Save failed: ${it.message}" }
            )
            android.util.Log.i("LexDiag", saveMessage)
            saveState.value = if (r.isSuccess) SaveState.SAVED else SaveState.FAILED
            delay(10_000)
            saveState.compareAndSet(SaveState.SAVED, SaveState.IDLE)
            saveState.compareAndSet(SaveState.FAILED, SaveState.IDLE)
        }
    }

    const val TERMUX_PERMISSION = "com.termux.permission.RUN_COMMAND"

    /**
     * Runs [shell] in Termux's background (RunCommandService, Termux 0.95+). Needs our
     * RUN_COMMAND permission (the user allows it) and allow-external-apps = true in Termux
     * (termux-link-setup.sh); without the latter Termux refuses and we only see no result.
     * startForegroundService: plain startService throws while Termux is idle (Android 8+).
     */
    fun termux(context: Context, shell: String): Result<Unit> = runCatching {
        val i = android.content.Intent("com.termux.RUN_COMMAND")
            .setClassName("com.termux", "com.termux.app.RunCommandService")
            .putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/sh")
            .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", shell))
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
        val started = if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        checkNotNull(started) { "Termux isn't installed" }
    }

    /** Starts (log-start.sh, does nothing if already recording) or stops Termux's recorder. */
    fun setSystemLogs(context: Context, on: Boolean): Result<Unit> {
        val d = saveTarget()?.path ?: return Result.failure(IllegalStateException("No stick and no storage permission"))
        return termux(context, "sh $d/log-start.sh${if (on) "" else " stop"}")
    }

    /** log-start.sh keeps its loop's pid here while it records (collect.sh and stop remove it). */
    fun systemLogsRecording(): Boolean =
        runCatching { File(saveTarget(), "headunit-collect/stream/logcat.pid").exists() }.getOrDefault(false)

    /** Starts Termux's sshd if it isn't running. Quiet unless the user allowed us to run Termux commands. */
    @Volatile private var sshWarned = false
    fun ensureSsh(context: Context) {
        val allowed = androidx.core.content.ContextCompat.checkSelfPermission(context, TERMUX_PERMISSION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        termux(context, "pgrep -x sshd >/dev/null || sshd").onFailure {
            if (!sshWarned) android.util.Log.w("LexDiag", "ssh check failed: $it")
            sshWarned = true
        }
    }

    private fun writeOrError(f: File, content: () -> String) {
        runCatching { f.writeText(content() + "\n") }.onFailure { e -> runCatching { f.writeText("failed: $e\n") } }
    }
}

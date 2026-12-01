package com.openlauncher.app.ui.components

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif")
val AUDIO_EXTENSIONS = setOf("mp3", "wav", "ogg", "m4a", "aac", "flac")

/**
 * Picks a file and copies it into the launcher's own storage (filesDir/[dirName]), so it
 * keeps working after the USB stick is removed. Uses the system picker where one exists;
 * the TopWay unit has none (no DocumentsUI), so it falls back to a list of matching files
 * on the USB stick(s) and in Download/Pictures/Music/DCIM.
 *
 * [replaceOld]: delete earlier copies in the folder (single-file uses: logo, wallpaper).
 * [isValid]: checked on the copy; a failing file is deleted and the user is told.
 * Returns the function that starts picking.
 */
@Composable
fun rememberFileImporter(
    dirName: String,
    mimeType: String,
    extensions: Set<String>,
    replaceOld: Boolean,
    isValid: (File) -> Boolean = { true },
    onImported: (File) -> Unit
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showList by remember { mutableStateOf(false) }

    fun import(name: String, open: () -> InputStream) {
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching { copyIn(context, dirName, name, open, replaceOld, isValid) }.getOrNull()
            }
            if (file != null) onImported(file)
            else Toast.makeText(context, "Couldn't use that file", Toast.LENGTH_LONG).show()
        }
    }

    val systemPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) import(uri.lastPathSegment?.substringAfterLast('/') ?: "file") {
            context.contentResolver.openInputStream(uri)!!
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) showList = true
        else Toast.makeText(context, "Storage access is needed to read the USB stick", Toast.LENGTH_LONG).show()
    }

    if (showList) {
        var files by remember { mutableStateOf<List<File>?>(null) }
        LaunchedEffect(Unit) { files = withContext(Dispatchers.IO) { candidateFiles(extensions) } }
        AlertDialog(
            onDismissRequest = { showList = false },
            title = { Text("Choose a file", fontSize = 14.sp) },
            text = {
                val list = files
                when {
                    list == null -> Text("Looking on the USB stick…", fontSize = 12.sp)
                    list.isEmpty() -> Text(
                        "No ${extensions.joinToString("/")} files found on the USB stick or in Download, Pictures, Music or DCIM.",
                        fontSize = 12.sp
                    )
                    else -> LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(list) { f ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { showList = false; import(f.name) { f.inputStream() } }
                                    .padding(vertical = 10.dp)
                            ) {
                                Text(f.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(f.parent.orEmpty(), fontSize = 10.sp, maxLines = 1,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showList = false }) { Text("CANCEL") } }
        )
    }

    return {
        try {
            systemPicker.launch(arrayOf(mimeType))
        } catch (e: ActivityNotFoundException) {
            val readable = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
            if (readable) showList = true else permission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
}

/** Matching files at the top of each USB/SD volume and in the usual shared folders. */
private fun candidateFiles(extensions: Set<String>): List<File> {
    val volumes = File("/storage").listFiles().orEmpty().filter { it.name != "emulated" && it.name != "self" }
    @Suppress("DEPRECATION") val shared = Environment.getExternalStorageDirectory()
    val dirs = volumes + shared + listOf("Download", "Pictures", "Music", "DCIM").map { File(shared, it) }
    return dirs.flatMap { d ->
        d.listFiles().orEmpty().filter {
            // "._name" files are macOS metadata, not the real file
            it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in extensions
        }
    }.sortedBy { it.name.lowercase() }
}

private fun copyIn(
    context: Context, dirName: String, name: String, open: () -> InputStream,
    replaceOld: Boolean, isValid: (File) -> Boolean
): File {
    val dir = File(context.filesDir, dirName).apply { mkdirs() }
    // New name each time so anything showing the old copy reloads
    val out = File(dir, "${System.currentTimeMillis()}-${name.replace(Regex("[^A-Za-z0-9._-]"), "_")}")
    try {
        open().use { input -> out.outputStream().use { input.copyTo(it) } }
        require(isValid(out)) { "invalid file" }
    } catch (e: Throwable) {
        out.delete()
        throw e
    }
    if (replaceOld) dir.listFiles()?.filter { it != out }?.forEach { it.delete() }
    return out
}

/** True if Android can decode the file as an image. */
fun isImageFile(f: File): Boolean {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(f.path, o)
    return o.outWidth > 0
}

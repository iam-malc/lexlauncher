package com.openlauncher.app.ui.widget

import com.openlauncher.app.ui.theme.LexText
import com.openlauncher.app.ui.theme.LocalColors
import com.openlauncher.app.ui.components.DialogSolid
import com.openlauncher.app.ui.components.DialogText
import com.openlauncher.app.ui.components.LexDialog
import android.content.Intent
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import com.openlauncher.app.ui.theme.LexShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.data.SoundPadConfig

/**
 * Pads are one list in order (owner 2026-12-11). A page holds 3 pads across per tile column and 2 down per tile
 * row, so a bigger tile shows more pads rather than bigger ones; resizing only changes where pages break.
 * There is always one empty page at the end, up to [MAX_PAGES]. Empty pads at the end are trimmed on save.
 */
internal object SoundPages {
    const val MAX_PAGES = 5
    val EMPTY = SoundPadConfig("+", synthType = "")

    fun isEmpty(p: SoundPadConfig) = p.label == "+" || (p.audioUri.isEmpty() && p.synthType.isEmpty())
    fun perPage(spanX: Int, spanY: Int) = 3 * spanX * 2 * spanY
    fun at(pads: List<SoundPadConfig>, i: Int) = pads.getOrNull(i) ?: EMPTY

    fun pageCount(pads: List<SoundPadConfig>, per: Int): Int {
        val used = pads.indexOfLast { !isEmpty(it) } + 1
        val need = (used + per - 1) / per
        return maxOf(1, need, minOf(MAX_PAGES, need + 1))
    }

    fun free(pads: List<SoundPadConfig>, page: Int, per: Int) = (page * per until (page + 1) * per).count { isEmpty(at(pads, it)) }

    fun set(pads: List<SoundPadConfig>, i: Int, pad: SoundPadConfig): List<SoundPadConfig> {
        val out = pads.toMutableList()
        while (out.size <= i) out.add(EMPTY)
        out[i] = pad
        return out.dropLastWhile(::isEmpty)
    }

    /** Puts pad [from] in the first free pad of [page]; its old pad is left empty. Null if that page is full. */
    fun move(pads: List<SoundPadConfig>, from: Int, page: Int, per: Int): List<SoundPadConfig>? {
        val to = (page * per until (page + 1) * per).firstOrNull { isEmpty(at(pads, it)) } ?: return null
        return set(set(pads, to, at(pads, from)), from, EMPTY)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SoundboardWidget(
    pads: List<SoundPadConfig>,
    accent: Color,
    spanX: Int = 1,
    spanY: Int = 1,
    isDayMode: Boolean = false,
    isEditing: Boolean = false,
    onSetPads: (List<SoundPadConfig>) -> Unit,
    modifier: Modifier = Modifier
) {
    val context      = LocalContext.current
    val x            = LocalColors.current
    val contentColor = x.fg
    val dimColor     = x.sub
    val borderColor  = x.border
    val padFill      = x.btn

    var activePadIndex by remember { mutableStateOf<Int?>(null) }
    var assigningIndex by remember { mutableStateOf<Int?>(null) }
    var menuIndex      by remember { mutableStateOf<Int?>(null) }
    var moving         by remember { mutableStateOf(false) }

    val cols = 3 * spanX
    val rows = 2 * spanY
    val per = SoundPages.perPage(spanX, spanY)
    val pageCount = SoundPages.pageCount(pads, per)
    val pager = androidx.compose.foundation.pager.rememberPagerState(pageCount = { pageCount })

    Box(modifier.fillMaxSize()) {
        // Page dots beside the card's SOUNDBOARD label (same dots as the trip tile)
        if (pageCount > 1) Row(
            Modifier.align(Alignment.TopEnd).height(22.dp).padding(end = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(pageCount) { i ->
                Box(Modifier.size(5.dp).clip(LexShape.Pill)
                    .background(if (i == pager.currentPage) contentColor.copy(alpha = 0.8f) else contentColor.copy(alpha = 0.2f)))
            }
        }
        androidx.compose.foundation.pager.HorizontalPager(
            state = pager,
            userScrollEnabled = !isEditing,
            pageSpacing = 8.dp,
            modifier = Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp, top = 22.dp, bottom = 8.dp)
        ) { page ->
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(rows) { row ->
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(cols) { col ->
                            val idx = page * per + row * cols + col
                            val pad = SoundPages.at(pads, idx)
                            val isActive = activePadIndex == idx
                            val empty = SoundPages.isEmpty(pad)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .border(x.borderWidth, if (isActive) accent else borderColor, LexShape.Chip)
                                    .clip(LexShape.Chip)
                                    .background(if (isActive) accent.copy(alpha = 0.12f) else padFill)
                                    .then(
                                        if (!isEditing) Modifier.combinedClickable(
                                            onClick = {
                                                if (empty) assigningIndex = idx
                                                else {
                                                    activePadIndex = idx
                                                    playSoundPad(context = context, pad = pad, onDone = { activePadIndex = null })
                                                }
                                            },
                                            onLongClick = { if (empty) assigningIndex = idx else menuIndex = idx }
                                        ) else Modifier
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (empty) "+" else pad.label,
                                    color = if (isActive) accent else if (empty) dimColor else contentColor,
                                    fontSize = if (empty) LexText.Heading else LexText.Small,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    menuIndex?.let { idx ->
        val close = { menuIndex = null; moving = false }
        com.openlauncher.app.ui.components.LexMenu(onDismiss = close) {
            if (!moving) {
                com.openlauncher.app.ui.components.MenuRow("CHANGE SOUND", Icons.Default.AudioFile, first = true) { close(); assigningIndex = idx }
                com.openlauncher.app.ui.components.MenuRow("MOVE TO PAGE…", Icons.AutoMirrored.Filled.ArrowForward) { moving = true }
                com.openlauncher.app.ui.components.MenuRow("REMOVE", Icons.Default.Delete, danger = true) {
                    close(); onSetPads(SoundPages.set(pads, idx, SoundPages.EMPTY))
                }
            } else {
                val here = idx / per
                // pageCount already ends with the empty page, so a sound can start a new page
                repeat(pageCount) { pg ->
                    val free = SoundPages.free(pads, pg, per)
                    val ok = pg != here && free > 0
                    val label = "PAGE ${pg + 1} · " + when { pg == here -> "HERE"; free == 0 -> "FULL"; else -> "$free FREE" }
                    com.openlauncher.app.ui.components.MenuRow(label, Icons.AutoMirrored.Filled.ArrowForward, first = pg == 0, on = ok) {
                        if (ok) SoundPages.move(pads, idx, pg, per)?.let { close(); onSetPads(it) }
                    }
                }
            }
        }
    }

    assigningIndex?.let { idx ->
        PadAssignDialog(
            pad = SoundPages.at(pads, idx),
            accent = accent,
            onDismiss = { assigningIndex = null },
            onSave = { updated ->
                onSetPads(SoundPages.set(pads, idx, updated))
                assigningIndex = null
            }
        )
    }
}

@Composable
private fun PadAssignDialog(
    pad: SoundPadConfig,
    accent: Color,
    onDismiss: () -> Unit,
    onSave: (SoundPadConfig) -> Unit
) {
    val context    = LocalContext.current
    val x = LocalColors.current
    val contentColor = x.fg
    val dimColor   = x.sub
    val fieldBorder = x.divider

    var labelText   by remember { mutableStateOf(pad.label) }
    var synthType   by remember { mutableStateOf(pad.synthType) }
    var audioUri    by remember { mutableStateOf(pad.audioUri) }

    // Copied into the launcher's storage (each pad keeps its own file)
    val filePicker = com.openlauncher.app.ui.components.rememberFileImporter(
        dirName = "sounds", mimeType = "audio/*",
        extensions = com.openlauncher.app.ui.components.AUDIO_EXTENSIONS, replaceOld = false
    ) { f ->
        audioUri = android.net.Uri.fromFile(f).toString()
        labelText = f.name.substringAfter('-').substringBeforeLast('.')
    }

    LexDialog(false, "ASSIGN PAD SOUND", "", onDismiss = onDismiss, content = { _ ->
        Column(Modifier.width(304.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Label field
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("PAD LABEL", color = dimColor, fontSize = LexText.Small, fontFamily = FontFamily.Monospace, letterSpacing = 1.5.sp)
                BasicTextField(
                    value = labelText,
                    onValueChange = { if (it.length <= 12) labelText = it },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = contentColor,
                        fontSize = LexText.Body,
                        fontFamily = FontFamily.Monospace
                    ),
                    cursorBrush = SolidColor(accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(x.borderWidth, fieldBorder, LexShape.Chip)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }

            // Preloaded Audio Selector (replaces old raw waveform synth generation)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("PRELOADED AUDIO", color = dimColor, fontSize = LexText.Small, fontFamily = FontFamily.Monospace, letterSpacing = 1.5.sp)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val preloadedSounds = listOf(
                        "mario_jump" to "mario_jump",
                        "mario_coin" to "mario_coin",
                        "boom" to "boom",
                        "loud_fart" to "loud_fart"
                    )
                    preloadedSounds.forEach { (type, chipLabel) ->
                        val active = synthType == type && audioUri.isEmpty()
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(28.dp)
                                .border(x.borderWidth, if (active) accent else fieldBorder, LexShape.Chip)
                                .clip(LexShape.Chip)
                                .background(if (active) accent.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable { 
                                    synthType = type
                                    audioUri = ""
                                    labelText = type
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                chipLabel,
                                color = if (active) accent else dimColor,
                                fontSize = LexText.Small,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Custom audio file picker
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("CUSTOM AUDIO FILE", color = dimColor, fontSize = LexText.Small, fontFamily = FontFamily.Monospace, letterSpacing = 1.5.sp)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = filePicker,
                        modifier = Modifier.weight(1f).height(30.dp),
                        shape = LexShape.Chip,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = accent),
                        border = androidx.compose.foundation.BorderStroke(x.borderWidth, if (audioUri.isNotEmpty()) accent else fieldBorder),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Default.AudioFile, null, tint = accent, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (audioUri.isNotEmpty()) "CUSTOM FILE ASSIGNED" else "PICK AUDIO FILE",
                            color = accent,
                            fontSize = LexText.Title,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (audioUri.isNotEmpty()) {
                        IconButton(
                            onClick = { audioUri = "" },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Default.Clear, null, tint = dimColor, modifier = Modifier.size(14.dp))
                        }
                    }
                }
                if (audioUri.isNotEmpty()) {
                    Text(
                        audioUri.substringAfterLast('/').take(36),
                        color = dimColor.copy(alpha = 0.6f),
                        fontSize = LexText.Small,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (pad.label != "+" || pad.audioUri.isNotEmpty() || pad.synthType.isNotEmpty()) {
                OutlinedButton(
                    onClick = {
                        onSave(SoundPadConfig(
                            label     = "+",
                            audioUri  = "",
                            synthType = ""
                        ))
                    },
                    modifier = Modifier.fillMaxWidth().height(32.dp),
                    shape = LexShape.Chip,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = x.red),
                    border = androidx.compose.foundation.BorderStroke(x.borderWidth, x.red),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("CLEAR SOUND", color = x.red, fontSize = LexText.Title, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
            }
        }
    }) { d ->
        Spacer(Modifier.weight(1f))
        DialogText("CANCEL", d.muted, onDismiss)
        DialogSolid("SAVE SOUND", d) {
            onSave(SoundPadConfig(
                label     = labelText.trim().ifEmpty { pad.label },
                audioUri  = audioUri,
                synthType = synthType
            ))
        }
    }
}

private fun playSoundPad(context: android.content.Context, pad: SoundPadConfig, onDone: () -> Unit) {
    val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    mainHandler.post {
        try {
            if (pad.audioUri.isNotEmpty()) {
                val player = MediaPlayer()
                try {
                    player.setDataSource(context, android.net.Uri.parse(pad.audioUri))
                    player.setOnCompletionListener { mp ->
                        mp.release()
                        onDone()
                    }
                    // Async playback errors (revoked SAF grant, deleted file) must
                    // also release the player and un-highlight the pad
                    player.setOnErrorListener { mp, _, _ ->
                        mp.release()
                        onDone()
                        true
                    }
                    // prepareAsync: a blocking prepare() on the main thread is an
                    // ANR risk for content URIs on slow head-unit storage
                    player.setOnPreparedListener { it.start() }
                    player.prepareAsync()
                } catch (e: Exception) {
                    // Release on synchronous failure — this leaked a native player per failed tap
                    runCatching { player.release() }
                    throw e
                }
            } else {
                var resName = pad.synthType.lowercase().trim()
                var resId = context.resources.getIdentifier(resName, "raw", context.packageName)
                if (resId == 0) {
                    // Fallback mapping for legacy synth types saved in user settings
                    resName = when (resName) {
                        "horn", "beep", "alert" -> "mario_jump"
                        "kick", "snare", "bass" -> "mario_coin"
                        else -> "mario_jump"
                    }
                    resId = context.resources.getIdentifier(resName, "raw", context.packageName)
                }
                if (resId != 0) {
                    val player = MediaPlayer.create(context, resId)
                    if (player != null) {
                        player.setOnCompletionListener { mp ->
                            mp.release()
                            onDone()
                        }
                        player.setOnErrorListener { mp, _, _ ->
                            mp.release()
                            onDone()
                            true
                        }
                        player.start()
                    } else {
                        onDone()
                    }
                } else {
                    onDone()
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("Soundboard", "Error playing pad", e)
            onDone()
        }
    }
}

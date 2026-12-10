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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SoundboardWidget(
    pads: List<SoundPadConfig>,
    accent: Color,
    isDayMode: Boolean = false,
    isEditing: Boolean = false,
    onUpdatePad: (index: Int, pad: SoundPadConfig) -> Unit,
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

    val safePads = remember(pads) {
        if (pads.size >= 6) pads.take(6)
        else pads + List(6 - pads.size) { SoundPadConfig("+", synthType = "") }
    }

    // Outer grid Column with top padding = 22.dp to leave room for card header label "SOUNDBOARD"
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(start = 10.dp, end = 10.dp, top = 22.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        repeat(2) { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                repeat(3) { col ->
                    val idx = row * 3 + col
                    val pad = safePads[idx]
                    val isActive = activePadIndex == idx
                    val hasCustomAudio = pad.audioUri.isNotEmpty()

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .border(
                                x.borderWidth,
                                if (isActive) accent else borderColor,
                                LexShape.Chip
                            )
                            .clip(LexShape.Chip)
                            .background(if (isActive) accent.copy(alpha = 0.12f) else padFill)
                            .then(
                                if (!isEditing) Modifier.combinedClickable(
                                    onClick = {
                                        if (pad.label == "+" || (pad.audioUri.isEmpty() && pad.synthType.isEmpty())) {
                                            assigningIndex = idx
                                        } else {
                                            activePadIndex = idx
                                            playSoundPad(
                                                context = context,
                                                pad = pad,
                                                onDone = { activePadIndex = null }
                                            )
                                        }
                                    },
                                    onLongClick = { assigningIndex = idx }
                                ) else Modifier
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        val isPlus = pad.label == "+"
                        Text(
                            text = pad.label,
                            color = if (isActive) accent else if (isPlus) dimColor else contentColor,
                            fontSize = if (isPlus) LexText.Heading else LexText.Small,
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

    assigningIndex?.let { idx ->
        PadAssignDialog(
            pad = safePads[idx],
            accent = accent,
            onDismiss = { assigningIndex = null },
            onSave = { updated ->
                onUpdatePad(idx, updated)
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

package com.openlauncher.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.ui.theme.LexColors
import com.openlauncher.app.ui.theme.LocalColors

/** The launcher's one dialog look (owner 2026-12-10: one of each part). Colours come from the role table. */
class DialogColors(x: LexColors) {
    val bg       = x.surface
    val border   = x.border
    val fg       = x.fg
    val sub      = x.sub
    val muted    = x.muted
    val red      = x.red
    val solid    = x.accent
    val onSolid  = x.onAccent
    val selected = x.fg.copy(alpha = 0.06f)
}

/** [isDayMode] is unused (the role table already knows); kept so existing callers stay unchanged. */
@Composable
fun LexDialog(
    @Suppress("UNUSED_PARAMETER") isDayMode: Boolean,
    title: String,
    body: String,
    onDismiss: () -> Unit,
    content: @Composable (DialogColors) -> Unit = {},
    buttons: @Composable RowScope.(DialogColors) -> Unit
) {
    val x = LocalColors.current
    val c = remember(x) { DialogColors(x) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .widthIn(max = 420.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(c.bg)
                .border(x.borderWidth, c.border, RoundedCornerShape(14.dp))
                .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(title, color = c.fg, fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
            if (body.isNotEmpty()) Text(body, color = c.sub, fontSize = 10.sp, lineHeight = 16.sp)
            content(c)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { buttons(c) }
        }
    }
}

@Composable
fun DialogText(text: String, color: Color, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(text, color = color, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold) }
}

@Composable
fun DialogSolid(text: String, c: DialogColors, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape   = RoundedCornerShape(6.dp),
        colors  = ButtonDefaults.buttonColors(containerColor = c.solid, contentColor = c.onSolid,
            disabledContainerColor = c.muted.copy(alpha = 0.25f), disabledContentColor = c.muted)
    ) { Text(text, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold) }
}

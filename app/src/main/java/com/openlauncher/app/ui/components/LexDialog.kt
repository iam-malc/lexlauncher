package com.openlauncher.app.ui.components

import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import com.openlauncher.app.ui.theme.LexShape
import com.openlauncher.app.ui.theme.LexText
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
                .clip(LexShape.Dialog)
                .background(c.bg)
                .border(x.borderWidth, c.border, LexShape.Dialog)
                .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(title, color = c.fg, fontSize = LexText.Title, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
            if (body.isNotEmpty()) Text(body, color = c.sub, fontSize = LexText.Title, lineHeight = 18.sp)
            content(c)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { buttons(c) }
        }
    }
}

@Composable
fun DialogText(text: String, color: Color, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(text, color = color, fontSize = LexText.Title, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold) }
}

@Composable
fun DialogSolid(text: String, c: DialogColors, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape   = LexShape.Inset,
        colors  = ButtonDefaults.buttonColors(containerColor = c.solid, contentColor = c.onSolid,
            disabledContainerColor = c.muted.copy(alpha = 0.25f), disabledContentColor = c.muted)
    ) { Text(text, fontSize = LexText.Title, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold) }
}

/**
 * The launcher's one menu: a short list of actions in the dialog look (tile menu, shortcut menu, ...).
 * Rows are [MenuRow]s; each row after the first draws its own divider. A CLOSE row is added last.
 */
@Composable
fun LexMenu(onDismiss: () -> Unit, rows: @Composable ColumnScope.() -> Unit) {
    val x = LocalColors.current
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.width(260.dp).clip(LexShape.Dialog).background(x.surface)
                .border(x.borderWidth, x.border, LexShape.Dialog).padding(vertical = 4.dp)
        ) {
            rows()
            // owner 2026-12-10: every menu ends with a CLOSE row, like the dialogs' CLOSE button
            MenuRow("CLOSE", androidx.compose.material.icons.Icons.Default.Close, on = false, onClick = onDismiss)
        }
    }
}

/** One menu action. [on]: the row is the current choice (accent); [danger]: destructive (red). */
@Composable
fun MenuRow(label: String, icon: ImageVector, first: Boolean = false, on: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val x = LocalColors.current
    val tint = when { danger -> x.red; on -> x.accent; else -> x.icon }
    if (!first) HorizontalDivider(color = x.line)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        Text(label, color = tint, fontSize = LexText.Title, letterSpacing = 1.sp)
    }
}

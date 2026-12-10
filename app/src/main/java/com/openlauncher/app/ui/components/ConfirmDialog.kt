package com.openlauncher.app.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.openlauncher.app.ui.theme.LocalColors

/** A destructive yes/no on the shared LexDialog: Cancel muted on the left, the confirm action in red on the right. */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String = "Confirm",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    LexDialog(isDayMode = LocalColors.current.day, title = title, body = message, onDismiss = onDismiss) { d ->
        DialogText("Cancel", d.muted, onDismiss)
        Spacer(Modifier.weight(1f))
        DialogText(confirmLabel, d.red, onConfirm)
    }
}

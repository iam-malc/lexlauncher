package com.openlauncher.app.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * The one corner table (owner 2026-12-10: "elements should draw from the same models"). Every rounded
 * corner uses one of these; ShapeLiteralTest fails the build on a corner size or outline width written
 * anywhere else, unless the line says `// fixed: <reason>`.
 * Outline widths: object outlines use LexColors.borderWidth (the Style sets it: 1 dp Black, 1.5 dp presets).
 */
object LexShape {
    val Bar    = RoundedCornerShape(2.dp)    // level/progress bars, tiny swatches, thin fields
    val Chip   = RoundedCornerShape(4.dp)    // chips, small buttons, app icons, search field, cards inside a tile
    val Inset  = RoundedCornerShape(8.dp)    // inset panels, style swatches, list rows, dialog buttons
    val Tile   = RoundedCornerShape(10.dp)   // home tiles
    val Dialog = RoundedCornerShape(14.dp)   // dialogs, menus, the OsmAnd+ corner square
    val Pill   = CircleShape                 // pills, round buttons, dots
}

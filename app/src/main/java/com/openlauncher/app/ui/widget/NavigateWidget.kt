package com.openlauncher.app.ui.widget

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.data.NavFavourite
import com.openlauncher.app.data.firstFreeGridPos
import com.openlauncher.app.nav.OsmAnd

/** One button of the tile: S search, M map, A a favourite slot; placed at [x],[y] spanning [w]×[h]. */
internal data class NavButtonCell(val kind: Char, val x: Int, val y: Int, val w: Int, val h: Int)
internal class NavTileLayout(val cols: Int, val rows: Int, val cells: List<NavButtonCell>)

// Board F-TileIdle, as ~/headunit/mockups/gen_navtile.py IDLE: per tile size, the button grid
// (cols, rows) and the buttons in order (kind, colspan, rowspan), placed like CSS grid auto-flow.
private val IDLE: Map<Pair<Int, Int>, Triple<Int, Int, String>> = mapOf(
    (1 to 1) to Triple(2, 1, "S11 M11"),
    (2 to 1) to Triple(4, 1, "S11 M11 A11 A11"),
    (3 to 1) to Triple(5, 1, "S11 M11 A11 A11 A11"),
    (1 to 2) to Triple(2, 3, "S21 M21 A21"),
    (2 to 2) to Triple(4, 2, "S22 M21 A11 A11"),
    (3 to 2) to Triple(6, 2, "S22 M22 A11 A11 A11 A11"),
    (1 to 3) to Triple(2, 4, "S21 M21 A21 A21"),
    (2 to 3) to Triple(4, 3, "S22 M22 A21 A21"),
    (3 to 3) to Triple(6, 3, "S32 M32 A21 A21 A21"),
)

/** Layout for a [spanX]×[spanY] tile; wider or taller than 3 (a 4-column grid) uses the 3 layout. */
internal fun navTileLayout(spanX: Int, spanY: Int): NavTileLayout {
    val (cols, rows, spec) = IDLE.getValue(spanX.coerceIn(1, 3) to spanY.coerceIn(1, 3))
    val occupied = mutableSetOf<Pair<Int, Int>>()
    val cells = spec.split(' ').map { b ->
        val w = b[1].digitToInt(); val h = b[2].digitToInt()
        val (x, y) = firstFreeGridPos(w, h, occupied, cols, rows) ?: error("no room for $b in $spanX×$spanY")
        for (dx in 0 until w) for (dy in 0 until h) occupied += x + dx to y + dy
        NavButtonCell(b[0], x, y, w, h)
    }
    return NavTileLayout(cols, rows, cells)
}

/**
 * Navigate tile, no route (NAV-2). Search and Map open OsmAnd+ (Map = the bar's Nav button);
 * from 2×1 up the "+ Add" slots hold favourites, a tap starts that route.
 * [enabled] false (edit/move mode) leaves taps to the grid.
 */
@Composable
fun NavigateWidget(
    spanX: Int,
    spanY: Int,
    favourites: List<NavFavourite>,
    isDayMode: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    // Board F tokens; the card itself (bg #141414 / #FFFFFF, border) is HomeScreen's
    val fg    = if (isDayMode) Color(0xFF111111) else Color(0xFFE6E6E6)
    val sub   = if (isDayMode) Color(0xFF666666) else Color(0xFF8A8A8A)
    val big   = if (isDayMode) Color(0xFFE2E2E2) else Color(0xFF2A2A2A)   // Search, Map
    val fav   = if (isDayMode) Color(0xFFF0F0F0) else Color(0xFF1E1E1E)   // a set favourite
    val dash  = if (isDayMode) Color(0xFFCCCCCC) else Color(0xFF262626)   // + Add outline
    val label = if (isDayMode) Color(0xFF999999) else Color(0xFF888888)   // as HomeScreen's tile label
    val tall  = spanY >= 3
    val f     = if (spanY == 1) 13 else 16
    val shape = RoundedCornerShape(12.dp)
    val gap   = 8.dp
    val layout = remember(spanX, spanY) { navTileLayout(spanX, spanY) }

    Box(modifier) {
        Text(
            "OSMAND+", style = MaterialTheme.typography.labelSmall, color = label, letterSpacing = 2.sp, fontSize = 8.sp,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 10.dp, top = 7.dp)
        )
        BoxWithConstraints(Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp, top = 24.dp, bottom = 10.dp)) {
            val cw = (maxWidth - gap * (layout.cols - 1)) / layout.cols
            val ch = (maxHeight - gap * (layout.rows - 1)) / layout.rows
            var slot = 0
            layout.cells.forEach { c ->
                val m = Modifier
                    .absoluteOffset((cw + gap) * c.x, (ch + gap) * c.y)
                    .size(cw * c.w + gap * (c.w - 1), ch * c.h + gap * (c.h - 1))
                    .clip(shape)
                when (c.kind) {
                    'S', 'M' -> {
                        val search = c.kind == 'S'
                        val icon = if (search) Icons.Default.Search else Icons.Default.Map
                        val text = if (search) "Search" else "Map"
                        val desc = if (search) "Search in OsmAnd+" else "Open OsmAnd+"
                        val bm = m.background(big).clickable(enabled = enabled) {
                            if (search) OsmAnd.search(context) else OsmAnd.open(context)
                        }
                        if (c.h > 1) Column(bm.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
                            Icon(icon, desc, tint = fg, modifier = Modifier.size(if (tall) 48.dp else 40.dp))
                            Text(text, color = fg, fontSize = if (tall) 30.sp else 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        } else Row(
                            bm.padding(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(icon, desc, tint = fg, modifier = Modifier.size(18.dp))
                            Text(text, color = fg, fontSize = (f + 1).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    else -> {
                        val place = favourites.getOrNull(slot++)
                        Box(
                            (if (place != null) m.background(fav) else m.drawBehind {
                                drawRoundRect(
                                    dash, cornerRadius = CornerRadius(12.dp.toPx()),
                                    style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
                                )
                            }).clickable(enabled = enabled) {
                                // ponytail: the add-favourite UI isn't approved yet (owner, 2026-12-09)
                                if (place != null) OsmAnd.navigate(context, place)
                                else Toast.makeText(context, "Adding favourites comes next", Toast.LENGTH_SHORT).show()
                            }.padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (place != null) Text(place.name, color = fg, fontSize = f.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            else Text("+ Add", color = sub, fontSize = (f - 1).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

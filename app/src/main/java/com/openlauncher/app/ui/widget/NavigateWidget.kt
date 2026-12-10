package com.openlauncher.app.ui.widget

import com.openlauncher.app.ui.theme.or
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.*
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import com.openlauncher.app.ui.components.DialogColors
import com.openlauncher.app.ui.components.DialogSolid
import com.openlauncher.app.ui.components.DialogText
import com.openlauncher.app.ui.components.LexDialog
import com.openlauncher.app.ui.screen.widgetLongPress
import com.openlauncher.app.util.LocationData
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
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
import com.openlauncher.app.nav.NavRoute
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
 * Navigate tile: no route (NAV-2), or the next turn while OsmAnd+ runs one ([route], NAV-3).
 * No route: Search and Map open OsmAnd+ (Map = the bar's Nav button);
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
    location: LocationData?,
    onSetFavourites: (List<NavFavourite>) -> Unit,
    onTileMenu: () -> Unit,
    route: NavRoute? = null,
    use24h: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<FavDialog?>(null) }
    // Board F tokens; the card itself (bg, outline) is HomeScreen's. Style preset at night like the other
    // tiles (by day a preset only changes the card's outline); Black leaves every token unset = today's look.
    val st    = com.openlauncher.app.ui.theme.LocalStyle.current
    val fg    = if (isDayMode) Color(0xFF111111) else st.fg or Color(0xFFE6E6E6)
    val sub   = if (isDayMode) Color(0xFF666666) else st.sub or Color(0xFF8A8A8A)
    val ico   = if (isDayMode) fg else st.icon or fg                              // Search, Map icons
    val big   = if (isDayMode) Color(0xFFE2E2E2) else st.btn or Color(0xFF2A2A2A)   // Search, Map
    val fav   = if (isDayMode) Color(0xFFF0F0F0) else st.line or Color(0xFF1E1E1E)  // a set favourite
    val dash  = if (isDayMode) Color(0xFFCCCCCC) else st.divider or Color(0xFF262626) // + Add outline
    val tall  = spanY >= 3
    val f     = if (spanY == 1) 13 else 16
    val shape = RoundedCornerShape(12.dp)
    val gap   = 8.dp
    val layout = remember(spanX, spanY) { navTileLayout(spanX, spanY) }

    val density = LocalDensity.current
    // Favourite cells in px within the tile (slot index), filled by the layout below for the long-press
    val favCells = remember { mutableListOf<Pair<Rect, Int>>() }
    val onLong = rememberUpdatedState { pos: Offset ->
        val i = favCells.firstOrNull { it.first.contains(pos) }?.second
        if (route == null && i != null && i < favourites.size) dialog = FavDialog(i, manage = true) else onTileMenu()
    }
    // a stable lambda: widgetLongPress restarts its gesture when the lambda changes (GPS recomposes 1/s)
    val longPress = remember { { pos: Offset -> onLong.value(pos) } }
    // Stands in for HomeScreen's tile long-press (off for this tile), so that a long-press on a
    // set favourite edits it (board J) and anywhere else still opens the tile menu (Resize, Move…)
    BoxWithConstraints(modifier.widgetLongPress(enabled, longPress)) {
        // Board F/G header at board size (dp per board px from the tile; HomeScreen leaves this tile's label to us),
        // and the content starts under its 1.32 em line plus the board's 10 px gap
        val k = minOf(maxWidth.value / BOARD_W.getValue(spanX.coerceIn(1, 3)), maxHeight.value / BOARD_H.getValue(spanY.coerceIn(1, 3)))
        val top = 7.dp + with(density) { boardSp(LAB * 1.32f, k).toDp() } + (10 * k).dp
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            NavLabel("NAVIGATE", sub, k); NavLabel("OSMAND+", sub, k)
        }
        // Route running (NAV-3): the whole tile opens OsmAnd+; the long-press above still opens the tile menu
        if (route != null) NavRouteTile(
            route, spanX, spanY, isDayMode, use24h,
            Modifier.fillMaxSize().clickable(enabled = enabled) { OsmAnd.open(context) }
                .padding(start = 14.dp, end = 14.dp, top = top, bottom = 12.dp)
        ) else BoxWithConstraints(Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp, top = top, bottom = 10.dp)) {
            val cw = (maxWidth - gap * (layout.cols - 1)) / layout.cols
            val ch = (maxHeight - gap * (layout.rows - 1)) / layout.rows
            var slot = 0
            favCells.clear()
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
                            Icon(icon, desc, tint = ico, modifier = Modifier.size(if (tall) 48.dp else 40.dp))
                            Text(text, color = fg, fontSize = if (tall) 30.sp else 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        } else Row(
                            bm.padding(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(icon, desc, tint = ico, modifier = Modifier.size(18.dp))
                            Text(text, color = fg, fontSize = (f + 1).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    else -> {
                        val index = slot++
                        val place = favourites.getOrNull(index)
                        with(density) {
                            val x = 10.dp.toPx() + ((cw + gap) * c.x).toPx(); val y = top.toPx() + ((ch + gap) * c.y).toPx()
                            favCells += Rect(x, y, x + (cw * c.w + gap * (c.w - 1)).toPx(), y + (ch * c.h + gap * (c.h - 1)).toPx()) to index
                        }
                        Box(
                            (if (place != null) m.background(fav) else m.drawBehind {
                                drawRoundRect(
                                    dash, cornerRadius = CornerRadius(12.dp.toPx()),
                                    style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
                                )
                            }).clickable(enabled = enabled) {
                                if (place != null) OsmAnd.navigate(context, place)
                                else dialog = FavDialog(favourites.size)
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

    dialog?.let { d ->
        FavouriteDialog(d, favourites, location, isDayMode, onSet = onSetFavourites, onChange = { dialog = it })
    }
}

/** Board J: [index] == favourites.size adds one; else [manage] (Rename / Move here / Delete) or rename it. */
private data class FavDialog(val index: Int, val manage: Boolean = false)

@Composable
private fun FavouriteDialog(
    d: FavDialog,
    favourites: List<NavFavourite>,
    location: LocationData?,
    isDayMode: Boolean,
    onSet: (List<NavFavourite>) -> Unit,
    onChange: (FavDialog?) -> Unit
) {
    val place = favourites.getOrNull(d.index)
    val close = { onChange(null) }
    val here = location?.let { "${latLonText(it.latitude, it.longitude)} · ${if (it.gps) "GPS" else "Network"} ±${it.accuracy.roundToInt()} m" }
    val update = { f: NavFavourite? ->
        onSet(if (f == null) favourites.filterIndexed { i, _ -> i != d.index }
              else if (place == null) favourites + f
              else favourites.mapIndexed { i, old -> if (i == d.index) f else old })
        close()
    }
    if (place != null && d.manage) {
        LexDialog(isDayMode, place.name, latLonText(place.lat, place.lon), onDismiss = close, content = { c ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FavAction("Rename", c.fg, c) { onChange(d.copy(manage = false)) }
                FavAction("Move here (where the car is now)", c.fg, c, enabled = location != null) {
                    update(place.copy(lat = location!!.latitude, lon = location.longitude))
                }
                FavAction("Delete", c.red, c) { update(null) }
            }
        }) { c -> Spacer(Modifier.weight(1f)); DialogText("CANCEL", c.muted, close) }
        return
    }
    // Add (place == null) or Rename
    var name by remember(d) { mutableStateOf(place?.name.orEmpty()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(d) { focus.requestFocus() }   // opens the on-screen keyboard
    val canSave = name.isNotBlank() && (place != null || location != null)
    LexDialog(
        isDayMode, if (place == null) "Save this place" else "Rename",
        body = if (place != null) latLonText(place.lat, place.lon)
               else here?.let { "Where the car is now: $it" } ?: "Waiting for GPS… Save turns on once the car's position is known.",
        onDismiss = close,
        content = { c ->
            OutlinedTextField(
                name, { name = it }, label = { Text("Name") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = c.fg, unfocusedTextColor = c.fg, cursorColor = c.fg,
                    focusedBorderColor = c.fg, unfocusedBorderColor = c.border,
                    focusedLabelColor = c.sub, unfocusedLabelColor = c.sub
                )
            )
        }
    ) { c ->
        DialogText("CANCEL", c.muted, close)
        Spacer(Modifier.weight(1f))
        DialogSolid("SAVE", c, enabled = canSave) {
            val n = name.trim()
            update(place?.copy(name = n) ?: NavFavourite(n, location!!.latitude, location.longitude))
        }
    }
}

@Composable
private fun FavAction(text: String, color: Color, c: DialogColors, enabled: Boolean = true, onClick: () -> Unit) =
    Text(
        text, color = if (enabled) color else c.muted, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(c.selected)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp)
    )

/** "26.1076° S, 28.0567° E" (board J). */
internal fun latLonText(lat: Double, lon: Double): String = String.format(
    Locale.US, "%.4f° %s, %.4f° %s", abs(lat), if (lat < 0) "S" else "N", abs(lon), if (lon < 0) "W" else "E"
)

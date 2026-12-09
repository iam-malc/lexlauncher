package com.openlauncher.app.ui.widget

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.openlauncher.app.nav.ArrowShape
import com.openlauncher.app.nav.NavArrow
import com.openlauncher.app.nav.NavRoute
import com.openlauncher.app.nav.laneActive
import com.openlauncher.app.nav.laneArrow
import com.openlauncher.app.nav.navArrow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// Board G-TileNav, as ~/headunit/mockups/gen_navtile.py NAV: per tile size, A arrow box, D distance,
// S street, E ETA, L lane box (0 = no lanes), in px of the board's tiles (BOARD_W × BOARD_H, 1 dp = 1 px).
private data class NavSizes(val a: Int, val d: Int, val s: Int, val e: Int, val l: Int, val stats: Boolean)
private val NAV = mapOf(
    (1 to 1) to NavSizes(72, 30, 12, 20, 0, false),
    (2 to 1) to NavSizes(110, 40, 15, 28, 0, true),
    (3 to 1) to NavSizes(120, 44, 16, 30, 44, true),
    (2 to 2) to NavSizes(150, 64, 20, 40, 52, true),
    (3 to 2) to NavSizes(200, 76, 22, 48, 56, true),
    (3 to 3) to NavSizes(260, 104, 28, 64, 72, true),
    (1 to 2) to NavSizes(96, 44, 16, 28, 52, true),
    (1 to 3) to NavSizes(110, 48, 18, 40, 56, true),
    (2 to 3) to NavSizes(200, 80, 24, 52, 72, true),
)
private val BOARD_W = mapOf(1 to 310, 2 to 628, 3 to 946)
private val BOARD_H = mapOf(1 to 186, 2 to 381, 3 to 576)

/** "450" m, "1.2" km under 10 km, whole km above (value, unit). Metres round to 10 from 100 m. */
internal fun distanceText(m: Int): Pair<String, String> {
    val r = if (m < 100) m else (m + 5) / 10 * 10
    if (r < 1000) return "$r" to "m"
    val km = m / 1000.0
    return (if (km < 9.95) String.format(Locale.US, "%.1f", km) else "${km.roundToInt()}") to "km"
}

/** "18 min", "1 h 5 min". */
internal fun minutesText(s: Int): String {
    val min = (s + 30) / 60
    return if (min < 60) "$min min" else "${min / 60} h ${min % 60} min"
}

/**
 * Navigate tile while OsmAnd+ runs a route (NAV-3, board G): side by side when the tile is at
 * least 1.2× wider than tall in grid cells (the board's rule), else stacked. Board sizes scale to
 * the real tile. Fields OsmAnd+ doesn't give are left out, down to just the arrow and distance.
 */
@Composable
internal fun NavRouteTile(route: NavRoute, spanX: Int, spanY: Int, isDayMode: Boolean, use24h: Boolean, modifier: Modifier) {
    val w = spanX.coerceIn(1, 3); val h = spanY.coerceIn(1, 3)
    val n = NAV.getValue(w to h)
    val fg  = if (isDayMode) Color(0xFF111111) else Color(0xFFE6E6E6)
    val sub = if (isDayMode) Color(0xFF666666) else Color(0xFF8A8A8A)
    val box = if (isDayMode) Color(0xFFEDEDED) else Color(0xFF1E1E1E)
    val bg  = if (isDayMode) Color(0xFFFFFFFF) else Color(0xFF141414)
    val red = if (isDayMode) Color(0xFFD92D20) else Color(0xFFFF5A52)
    val density = LocalDensity.current

    BoxWithConstraints(modifier) {
        // the board's tile minus its 14/12 px padding, to the space here
        val k = minOf(maxWidth.value / (BOARD_W.getValue(w) - 28), maxHeight.value / (BOARD_H.getValue(h) - 24))
        fun dp(v: Int): Dp = (v * k).dp
        fun sp(v: Float): TextUnit = with(density) { (v * k).dp.toSp() }

        val dist = route.turnDistanceM ?: route.distanceLeftM
        val near = dist != null && dist < 100
        val arrow: @Composable () -> Unit = {
            Box(
                Modifier.size(dp(n.a)).background(if (near) red else box, RoundedCornerShape(dp(10))),
                contentAlignment = Alignment.Center
            ) { NavArrowIcon(navArrow(route.turnType), if (near) Color.White else fg, dp((n.a * 0.68f).roundToInt())) }
        }
        val distance: @Composable () -> Unit = {
            if (dist != null) Row(verticalAlignment = Alignment.Bottom) {
                val (v, u) = distanceText(dist)
                Text(v, color = fg, fontSize = sp(n.d.toFloat()), fontWeight = FontWeight.Bold, maxLines = 1, lineHeight = sp(n.d.toFloat()))
                Text(" $u", color = fg, fontSize = sp(n.d * 0.42f), fontWeight = FontWeight.Bold, maxLines = 1,
                    modifier = Modifier.padding(bottom = dp(n.d / 10)))
            }
        }
        val street: @Composable () -> Unit = {
            route.street?.let { Text(it, color = fg, fontSize = sp(n.s.toFloat()), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        val lanes: @Composable () -> Unit = {
            val ls = route.lanes
            if (n.l > 0 && ls != null) {
                // lanes shrink to fit a wide road into the tile
                val size = minOf(dp(n.l), (maxWidth + dp(8)) / ls.size - dp(8))
                Row(horizontalArrangement = Arrangement.spacedBy(dp(8))) {
                    ls.forEach { lane ->
                        val on = laneActive(lane)
                        Box(Modifier.size(size).background(if (on) fg else box, RoundedCornerShape(dp(8))), contentAlignment = Alignment.Center) {
                            NavArrowIcon(laneArrow(lane), if (on) bg else sub, size * 0.55f, stroke = 2.4f)
                        }
                    }
                }
            }
        }
        val eta = route.arrivalEpochS?.let { it * 1000 } ?: route.timeLeftS?.let { System.currentTimeMillis() + it * 1000L }
        val etaLabel: @Composable () -> Unit = {
            Text("ETA", color = sub, fontSize = sp(maxOf(10f, n.e * 0.32f)), fontWeight = FontWeight.Bold, maxLines = 1)
        }
        val etaTime: @Composable () -> Unit = {
            Text(
                SimpleDateFormat(if (use24h) "HH:mm" else "h:mm", Locale.getDefault()).format(Date(eta ?: 0)),
                color = fg, fontSize = sp(n.e.toFloat()), fontWeight = FontWeight.Bold, maxLines = 1, lineHeight = sp(n.e.toFloat())
            )
        }
        val statsText = listOfNotNull(
            route.distanceLeftM?.let { distanceText(it).let { (v, u) -> "$v $u" } }, route.timeLeftS?.let(::minutesText)
        ).joinToString(" · ").takeIf { n.stats && it.isNotEmpty() }
        val stats: @Composable () -> Unit = {
            statsText?.let { Text(it, color = sub, fontSize = sp(maxOf(11f, n.e * 0.4f)), maxLines = 1) }
        }

        if (w.toFloat() / h >= 1.2f) Row(
            Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dp(maxOf(12, n.a / 10)))
        ) {
            arrow()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(dp(maxOf(4, n.d / 8)))) {
                distance(); street(); if (h > 1) lanes()
            }
            if (h == 1) lanes()
            if (eta != null || statsText != null) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(dp(4))) {
                if (eta != null) { etaLabel(); etaTime() }
                stats()
            }
        } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(dp(12))) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dp(14))) { arrow(); distance() }
            street()
            lanes()
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                if (eta != null) Column(verticalArrangement = Arrangement.spacedBy(dp(4))) { etaLabel(); etaTime() } else Spacer(Modifier)
                stats()
            }
        }
    }
}

// Arrows as 24×24 stroke paths (the board's icon style); right turns mirror the left ones.
private val ARROW_PATHS = mapOf(
    ArrowShape.STRAIGHT   to "M12 21V4M8 8l4-4 4 4",
    ArrowShape.TURN       to "M16 21V11a3 3 0 0 0-3-3H5M9 4L5 8l4 4",   // board G's LEFT
    ArrowShape.SLIGHT     to "M15 21v-8L8 6M8 12V6h6",
    ArrowShape.SHARP      to "M16 21V6L7 15M7 9v6h6",
    ArrowShape.KEEP       to "M15 21v-6c0-3-6-4-6-8V4M6 7l3-3 3 3",
    ArrowShape.UTURN      to "M16 21V10a4 4 0 0 0-8 0v6M5 13l3 3 3-3",
    ArrowShape.ROUNDABOUT to "M12 22v-7M7 10a5 5 0 1 0 10 0a5 5 0 1 0-10 0M15.5 6.5L20 2M16 2h4v4",
)

@Composable
private fun NavArrowIcon(a: NavArrow, color: Color, size: Dp, stroke: Float = 2.2f) {
    val path = remember(a.shape) { PathParser().parsePathString(ARROW_PATHS.getValue(a.shape)).toPath() }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            scale(size.toPx() / 24f, pivot = Offset.Zero) {
                withTransform({ if (a.right) scale(-1f, 1f, pivot = Offset(12f, 12f)) }) {
                    drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        // roundabout exit number, in the ring (centre 12,10 of 24)
        a.exit?.let {
            Text("$it", color = color, fontWeight = FontWeight.Bold, maxLines = 1,
                fontSize = with(LocalDensity.current) { (size * 0.3f).toSp() },
                modifier = Modifier.offset(y = -size / 12))
        }
    }
}

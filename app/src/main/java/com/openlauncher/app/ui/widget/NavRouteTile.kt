package com.openlauncher.app.ui.widget

import com.openlauncher.app.ui.theme.or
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.openlauncher.app.nav.ArrowShape
import com.openlauncher.app.nav.NavArrow
import com.openlauncher.app.nav.NavRoute
import com.openlauncher.app.nav.laneActive
import com.openlauncher.app.nav.laneArrow
import com.openlauncher.app.ui.components.ShrinkToFit
import com.openlauncher.app.nav.navArrow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// Board G-TileNav v2, as ~/headunit/mockups/gen_navtile.py NAV: per tile size, A arrow box, D distance,
// U its unit, S street, E ETA time, T stats line, L lane box (0 = none), in px of the board's tiles
// (BOARD_W × BOARD_H). Board px ≈ physical px on the unit at uiScale 130% / Text Scale 120%.
internal data class NavSizes(val a: Int, val d: Int, val u: Int, val s: Int, val e: Int, val t: Int, val l: Int)
internal val NAV = mapOf(
    (1 to 1) to NavSizes(56, 34, 18, 20, 20, 0, 0),
    (2 to 1) to NavSizes(110, 44, 20, 22, 30, 20, 0),
    (3 to 1) to NavSizes(120, 48, 22, 24, 32, 20, 44),
    (1 to 2) to NavSizes(96, 52, 22, 24, 40, 22, 52),
    (2 to 2) to NavSizes(128, 64, 26, 28, 44, 24, 56),
    (3 to 2) to NavSizes(200, 80, 30, 30, 56, 26, 60),
    (1 to 3) to NavSizes(120, 60, 24, 26, 48, 24, 60),
    (2 to 3) to NavSizes(190, 88, 32, 32, 56, 26, 72),
    (3 to 3) to NavSizes(220, 110, 36, 36, 64, 30, 80),
)
internal val BOARD_W = mapOf(1 to 310, 2 to 628, 3 to 946)
internal val BOARD_H = mapOf(1 to 186, 2 to 381, 3 to 576)
/** Board label size (header, ETA): 15 px bold, 1.5 px letter-spacing. */
internal const val LAB = 15
/** The owner's Text Scale when board G v2 was signed off: at it, text shows at board size. */
internal const val BOARD_TEXT_SCALE = 1.2f

/**
 * [px] board px as sp on a tile drawn at [k] dp per board px. At Text Scale 120% the text is board
 * size whatever the UI scale (k carries it, like the dp sizes); it grows with Text Scale above that.
 */
internal fun boardSp(px: Float, k: Float): TextUnit = (px * k / BOARD_TEXT_SCALE).sp

/** The board's tile label (NAVIGATE / OSMAND+ header, ETA). */
@Composable
internal fun NavLabel(text: String, color: Color, k: Float, modifier: Modifier = Modifier) =
    Text(text, color = color, fontSize = boardSp(LAB.toFloat(), k), fontWeight = FontWeight.Bold,
        letterSpacing = boardSp(1.5f, k), maxLines = 1, modifier = modifier)

internal fun sideBySide(w: Int, h: Int) = w >= 1.2f * h

/**
 * What a [w]×[h] layout needs in board px (width, height) showing [dist] (as [distanceText]),
 * every other field at its longest ("123 km · 2 h 15 min").
 * Lines 1.32 em (JetBrains Mono), D/E lines 1 em.
 * ponytail: monospace ≈ 0.6 em per character, as ShrinkToFit's other callers; measure if it proves off.
 */
internal fun navRouteNeed(w: Int, h: Int, dist: Pair<String, String>?): Pair<Float, Float> {
    val n = NAV.getValue(w to h)
    fun tw(chars: Int, size: Int) = chars * 0.6f * size
    val line = 1.32f
    val lab = LAB * line
    val distW = dist?.let { (v, u) -> tw(v.length, n.d) + tw(u.length + 1, n.u) } ?: 0f
    val labW = tw(3, LAB) + 3 * 1.5f
    val lanes = if (n.l > 0) 4f * n.l + 3 * 8 else 0f
    val stats = tw(19, n.t)
    val statsH = if (n.t > 0) 6 + n.t * line else 0f
    if (sideBySide(w, h)) {
        val midH = n.d + 8 + n.s * line + if (h > 1 && n.l > 0) 8f + n.l else 0f
        val rightH = lab + 6 + n.e + statsH
        val width = n.a + 14 + distW + (if (h == 1 && n.l > 0) 14 + lanes else 0f) + 14 + maxOf(labW, tw(5, n.e), stats)
        return width to maxOf(n.a.toFloat(), midH, rightH)
    }
    val g = if (w == 1 && h == 1) 8 else 10
    val (bottomW, bottomH) = when {
        w == 1 && h == 1 -> labW + 8 + tw(5, n.e) + 8 + tw(12, 18) to maxOf(lab, n.e.toFloat(), 18 * line)
        w == 1 -> maxOf(labW, tw(5, n.e), stats) to lab + 6 + n.e + statsH
        else -> maxOf(labW, tw(5, n.e)) + 16 + stats to lab + 6 + n.e
    }
    val height = maxOf(n.a, n.d) + g + n.s * line + (if (n.l > 0) g + n.l else 0) + g + bottomH
    return maxOf(n.a + 14 + distW, bottomW, lanes) to height
}

/** "450" m, "1.2" km under 10 km, whole km above (value, unit). Metres round to 10 from 100 m. */
internal fun distanceText(m: Int): Pair<String, String> {
    val r = if (m < 100) m else (m + 5) / 10 * 10
    if (r < 1000) return "$r" to "m"
    val km = m / 1000.0
    return (if (km < 9.95) String.format(Locale.US, "%.1f", km) else "${km.roundToInt()}") to "km"
}

/** "· 18 min": the time left after the 1×1 tile's ETA. */
internal fun timeLeftText(s: Int) = "· ${minutesText(s)}"

/** "18 min", "1 h 5 min". */
internal fun minutesText(s: Int): String {
    val min = (s + 30) / 60
    return if (min < 60) "$min min" else "${min / 60} h ${min % 60} min"
}

/**
 * Navigate tile while OsmAnd+ runs a route (NAV-3, board G v2): side by side when the tile is at
 * least 1.2× wider than tall in grid cells (the board's rule), else stacked. Board sizes scale to
 * the real tile: boxes and gaps in dp, text in sp (see [boardSp]), and ShrinkToFit takes the text
 * back down when a bigger Text Scale wouldn't fit. Fields OsmAnd+ doesn't give are left out, down
 * to just the arrow and distance. The NAVIGATE / OSMAND+ header is NavigateWidget's.
 */
@Composable
internal fun NavRouteTile(route: NavRoute, spanX: Int, spanY: Int, isDayMode: Boolean, use24h: Boolean, modifier: Modifier) {
    val w = spanX.coerceIn(1, 3); val h = spanY.coerceIn(1, 3)
    val n = NAV.getValue(w to h)
    // Style preset at night as NavigateWidget (Black = today's look); the red arrow box stays red
    val st  = com.openlauncher.app.ui.theme.LocalStyle.current
    val fg  = if (isDayMode) Color(0xFF111111) else st.fg or Color(0xFFE6E6E6)
    val sub = if (isDayMode) Color(0xFF666666) else st.sub or Color(0xFF8A8A8A)
    val box = if (isDayMode) Color(0xFFEDEDED) else st.line or Color(0xFF1E1E1E)
    val bg  = if (isDayMode) Color(0xFFFFFFFF) else st.tile or Color(0xFF141414)
    val red = if (isDayMode) Color(0xFFD92D20) else Color(0xFFFF5A52)

    BoxWithConstraints(modifier) {
        // the board's tile minus its 14/12 px padding, 20 px header and 10 px gap, to the space here
        val k = minOf(maxWidth.value / (BOARD_W.getValue(w) - 28), maxHeight.value / (BOARD_H.getValue(h) - 54))
        fun dp(v: Int): Dp = (v * k).dp
        fun sp(v: Int): TextUnit = boardSp(v.toFloat(), k)

        val dist = route.turnDistanceM ?: route.distanceLeftM
        val near = dist != null && dist < 100
        val arrow: @Composable () -> Unit = {
            Box(
                Modifier.size(dp(n.a)).background(if (near) red else box, RoundedCornerShape(dp(10))),
                contentAlignment = Alignment.Center
            ) { NavArrowIcon(navArrow(route.turnType), if (near) Color.White else fg, dp((n.a * 0.68f).roundToInt())) }
        }
        val distance: @Composable () -> Unit = {
            if (dist != null) {
                val (v, u) = distanceText(dist)
                Text(
                    buildAnnotatedString { append(v); withStyle(SpanStyle(fontSize = sp(n.u))) { append(" $u") } },
                    color = fg, fontSize = sp(n.d), fontWeight = FontWeight.Bold, maxLines = 1, lineHeight = 1.em
                )
            }
        }
        val street: @Composable () -> Unit = {
            // measured before the weighted spacer and the ETA, so it's never squashed; long names ellipsize
            route.street?.let { Text(it, color = fg, fontSize = sp(n.s), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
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
        val etaLabel: @Composable (Modifier) -> Unit = { m -> NavLabel("ETA", sub, k, m) }
        val etaTime: @Composable (Modifier) -> Unit = { m ->
            Text(
                SimpleDateFormat(if (use24h) "HH:mm" else "h:mm", Locale.getDefault()).format(Date(eta ?: 0)),
                color = fg, fontSize = sp(n.e), fontWeight = FontWeight.Bold, maxLines = 1, lineHeight = 1.em, modifier = m
            )
        }
        val statsText = listOfNotNull(
            route.distanceLeftM?.let { distanceText(it).let { (v, u) -> "$v $u" } }, route.timeLeftS?.let(::minutesText)
        ).joinToString(" · ").takeIf { n.t > 0 && it.isNotEmpty() }
        val stats: @Composable () -> Unit = {
            statsText?.let { Text(it, color = sub, fontSize = sp(n.t), fontWeight = FontWeight.Bold, maxLines = 1) }
        }

        val (needW, needH) = navRouteNeed(w, h, dist?.let(::distanceText))
        ShrinkToFit(needW * k / BOARD_TEXT_SCALE, needH * k / BOARD_TEXT_SCALE) {
            if (sideBySide(w, h)) Row(
                Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dp(14))
            ) {
                arrow()
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(dp(8))) {
                    distance(); street(); if (h > 1) lanes()
                }
                if (h == 1) lanes()
                if (eta != null || statsText != null) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(dp(6))) {
                    if (eta != null) { etaLabel(Modifier); etaTime(Modifier) }
                    stats()
                }
            } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(dp(if (w == 1 && h == 1) 8 else 10))) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dp(14))) { arrow(); distance() }
                street()
                lanes()
                Spacer(Modifier.weight(1f))
                when {
                    // 1×1: one line, "ETA 17:48 · 18 min"; no distance left
                    w == 1 && h == 1 -> if (eta != null) Row(horizontalArrangement = Arrangement.spacedBy(dp(8))) {
                        etaLabel(Modifier.alignByBaseline()); etaTime(Modifier.alignByBaseline())
                        route.timeLeftS?.let {
                            Text(timeLeftText(it), color = sub, fontSize = sp(18), fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.alignByBaseline())
                        }
                    }
                    // 1 wide: the stats on their own line
                    w == 1 -> Column(verticalArrangement = Arrangement.spacedBy(dp(6))) {
                        if (eta != null) { etaLabel(Modifier); etaTime(Modifier) }
                        stats()
                    }
                    else -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                        if (eta != null) Column(verticalArrangement = Arrangement.spacedBy(dp(6))) { etaLabel(Modifier); etaTime(Modifier) } else Spacer(Modifier)
                        stats()
                    }
                }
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

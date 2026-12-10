package com.openlauncher.app.ui.widget

import com.openlauncher.app.ui.theme.LexText
import com.openlauncher.app.ui.theme.LocalColors
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import com.openlauncher.app.ui.theme.LexShape
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.util.LocationData
import kotlin.math.abs

@Composable
fun TelemetryWidget(
    location: LocationData?,
    bearing: Float,
    accent: Color,
    isDayMode: Boolean = false,
    // null = not tappable (edit mode, where the grid handles taps)
    onTap: (() -> Unit)? = null,
    isMetric: Boolean = true,
    isEditing: Boolean = false,
    modifier: Modifier = Modifier
) {
    val x = LocalColors.current
    val contentColor = x.fg
    val subColor     = x.sub
    val ringColor    = x.low
    val cardinalMain = x.fg.copy(alpha = 0.7f)
    val cardinalSub  = x.muted
    val arrowColor   = x.fg
    val pivotColor   = x.muted
    val north        = x.red

    // Turn smoothly between ~1 Hz GPS headings, always the short way round
    // (going straight from 350° to 10° would spin 340° the wrong way).
    val rotation = remember { Animatable(bearing) }
    LaunchedEffect(bearing) {
        val delta = ((bearing - rotation.value) % 360f + 540f) % 360f - 180f
        rotation.animateTo(rotation.value + delta, tween(durationMillis = 600, easing = LinearOutSlowInEasing))
    }

    // Page 1 compass, page 2 a test: the car's speed next to GPS speed (LauncherViewModel.runSpeedCheck)
    val pager = rememberPagerState(pageCount = { 2 })
    Box(modifier = modifier) {
    HorizontalPager(state = pager, userScrollEnabled = !isEditing, modifier = Modifier.fillMaxSize()) { page ->
    if (page == 1) SpeedCheckPage(location, isMetric, contentColor, subColor) else
    BoxWithConstraints(Modifier.fillMaxSize()) {
    // A short tile (1x1, 2x1: ~190 dp tall on the 4x3 grid) squeezed the ring to ~60 dp, so
    // it gets a big arrow and the 16-point direction instead
    if (maxHeight < COMPACT_BELOW) CompactCompass(
        location, bearing, rotation.value, onTap, contentColor, subColor, ringColor, arrowColor, north
    ) else
    Column(
        modifier = Modifier
            .fillMaxSize()
            // Long-press (widget menu) is caught by the grid before this tap handler sees it
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // ── Compass ring — fills available space ─────────────────────────────
        BoxWithConstraints(
            modifier         = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val minDim = minOf(maxWidth, maxHeight)
            val radius = minDim * 0.41f
            // Capture for use inside nested lambdas
            val capturedMaxWidth  = maxWidth
            val capturedMaxHeight = maxHeight

            // Rotating layer: ring + cardinal labels spin opposite to bearing
            Box(
                modifier         = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                // Ring canvas rotates with -bearing
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationZ = -rotation.value }
                ) {
                    val cx = size.width  / 2f
                    val cy = size.height / 2f
                    val r  = radius.toPx()

                    drawCircle(
                        color  = ringColor,
                        radius = r,
                        center = Offset(cx, cy),
                        style  = Stroke(width = 1.5.dp.toPx())
                    )
                }

                // Cardinal labels rotate with ring
                Box(
                    modifier         = Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationZ = -rotation.value },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text     = "N",
                        color    = cardinalMain,
                        fontSize = LexText.Body,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = (capturedMaxHeight / 2 - radius - 6.dp).coerceAtLeast(0.dp))
                    )
                    Text(
                        text     = "S",
                        color    = cardinalMain,
                        fontSize = LexText.Body,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = (capturedMaxHeight / 2 - radius - 6.dp).coerceAtLeast(0.dp))
                    )
                    Text(
                        text     = "E",
                        color    = cardinalSub,
                        fontSize = LexText.Small,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = (capturedMaxWidth / 2 - radius - 6.dp).coerceAtLeast(0.dp))
                    )
                    Text(
                        text     = "W",
                        color    = cardinalSub,
                        fontSize = LexText.Small,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = (capturedMaxWidth / 2 - radius - 6.dp).coerceAtLeast(0.dp))
                    )
                }
            }

            // Fixed layer: small arrow always points up + pivot circle
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width  / 2f
                val cy = size.height / 2f
                val r  = radius.toPx()

                // Small fixed arrow pointing straight up
                val arrowH = r * 0.20f
                val arrowW = arrowH * 0.48f
                drawPath(
                    path  = Path().apply {
                        moveTo(cx, cy - arrowH)                   // tip
                        lineTo(cx + arrowW, cy + arrowH * 0.42f) // bottom-right
                        lineTo(cx, cy + arrowH * 0.08f)          // centre notch
                        lineTo(cx - arrowW, cy + arrowH * 0.42f) // bottom-left
                        close()
                    },
                    color = arrowColor
                )

                // Hollow pivot circle
                drawCircle(
                    color  = pivotColor,
                    radius = 3.dp.toPx(),
                    center = Offset(cx, cy),
                    style  = Stroke(width = 1.5.dp.toPx())
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // ── Lat / Lon at the bottom ──────────────────────────────────────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text          = "LATITUDE",
                    style         = MaterialTheme.typography.labelSmall,
                    color         = subColor,
                    letterSpacing = 1.sp,
                    fontSize      = LexText.Label
                )
                Text(
                    text     = if (location != null) formatLat(location.latitude) else "—",
                    color    = contentColor,
                    fontSize = LexText.Body
                )
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text          = "LONGITUDE",
                    style         = MaterialTheme.typography.labelSmall,
                    color         = subColor,
                    letterSpacing = 1.sp,
                    fontSize      = LexText.Label,
                    textAlign     = TextAlign.End
                )
                Text(
                    text      = if (location != null) formatLon(location.longitude) else "—",
                    color     = contentColor,
                    fontSize  = LexText.Body,
                    textAlign = TextAlign.End
                )
            }
        }
    }
    }
    }
    Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center) {
        repeat(2) { i ->
            Box(
                Modifier.padding(horizontal = 2.5.dp).size(5.dp).clip(LexShape.Pill)
                    .background(if (i == pager.currentPage) contentColor.copy(alpha = 0.8f) else contentColor.copy(alpha = 0.2f))
            )
        }
    }
    }
}

private val COMPACT_BELOW = 260.dp

private val POINTS = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
private val POINT_NAMES = listOf(
    "NORTH", "NORTH-NORTHEAST", "NORTHEAST", "EAST-NORTHEAST", "EAST", "EAST-SOUTHEAST", "SOUTHEAST", "SOUTH-SOUTHEAST",
    "SOUTH", "SOUTH-SOUTHWEST", "SOUTHWEST", "WEST-SOUTHWEST", "WEST", "WEST-NORTHWEST", "NORTHWEST", "NORTH-NORTHWEST"
)

/** 16-point compass index (0 = N, 15 = NNW), 22.5° each. */
internal fun compassPoint(bearing: Float): Int = (Math.round(((bearing % 360f) + 360f) % 360f / 22.5f) % 16)

/**
 * Short tile, heading up (as the big compass): the arrow is the car and stays up, the north
 * pointer top-right turns. Mocked up 2026-12-04 ("Compass 1x1 Tile", option A). The tile's
 * COMPASS label sits top-left (HomeScreen). Heading only comes from GPS while moving (the unit
 * has no working magnetometer: OsmAnd 2026-12-03 "Sensor magnetic field could not be enabled"),
 * so a held heading is dimmed.
 */
@Composable
private fun CompactCompass(
    location: LocationData?, bearing: Float, rotation: Float, onTap: (() -> Unit)?,
    contentColor: Color, subColor: Color, ringColor: Color, arrowColor: Color, north: Color
) {
    val live = location != null && location.gps && location.speedMps >= com.openlauncher.app.util.LocationCompassManager.MIN_HEADING_SPEED_MPS
    val dim = if (live) 1f else 0.4f
    val point = compassPoint(bearing)
    Box(
        Modifier.fillMaxSize()
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
    ) {
        // North pointer: red half points north, so it turns opposite to the heading
        Canvas(
            Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 10.dp).size(36.dp)
                .graphicsLayer { rotationZ = -rotation; alpha = dim }
        ) {
            val c = size.width / 2f
            val tip = size.width * 0.41f
            val half = size.width * 0.11f
            drawCircle(ringColor, radius = c - 1.dp.toPx(), style = Stroke(1.dp.toPx()))
            drawPath(Path().apply { moveTo(c, c - tip); lineTo(c + half, c); lineTo(c - half, c); close() }, north)
            drawPath(Path().apply { moveTo(c - half, c); lineTo(c + half, c); lineTo(c, c + tip); close() }, subColor)
        }
        Row(
            Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 31.dp, bottom = 28.dp)
                .graphicsLayer { alpha = dim },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)
        ) {
            // The car: same shape as the big compass's centre arrow, always up
            Canvas(Modifier.size(80.dp)) {
                val s = size.width / 100f
                drawPath(Path().apply {
                    moveTo(50 * s, 6 * s); lineTo(86 * s, 90 * s); lineTo(50 * s, 72 * s); lineTo(14 * s, 90 * s); close()
                }, arrowColor)
            }
            Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(POINTS[point], color = contentColor, fontSize = LexText.Display, lineHeight = LexText.Display, letterSpacing = (-1).sp, maxLines = 1)
                Text("${Math.round(bearing) % 360}°", color = subColor, fontSize = LexText.Title, maxLines = 1)
                Text(POINT_NAMES[point], color = subColor, fontSize = LexText.Label, letterSpacing = 1.sp, maxLines = 1)
            }
        }
        // Coordinates either side of the page dots (drawn by TelemetryWidget). 4 decimals ≈ 11 m.
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(if (location != null) formatLat(location.latitude) else "—", color = subColor, fontSize = LexText.Small)
            Text(if (location != null) formatLon(location.longitude) else "—", color = subColor, fontSize = LexText.Small)
        }
    }
}

@Composable
private fun SpeedCheckPage(location: LocationData?, isMetric: Boolean, contentColor: Color, subColor: Color) {
    val car by com.openlauncher.app.util.TripMeter.speedKmh.collectAsState()
    val check by com.openlauncher.app.util.TripMeter.speedCheck.collectAsState()
    val gpsKmh = location?.takeIf { it.gps }?.let { it.speedMps * 3.6 }
    val unit = if (isMetric) "KM/H" else "MPH"
    fun shown(kmh: Double?) = kmh?.let { "%.0f".format(if (isMetric) it else it / 1.60934) } ?: "—"
    @Composable fun reading(label: String, value: String) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = subColor, letterSpacing = 1.sp, fontSize = LexText.Label)
            Text(value, color = contentColor, fontSize = LexText.Big)
            Text(unit, color = subColor, fontSize = LexText.Label, letterSpacing = 1.sp)
        }
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("SPEED CHECK", style = MaterialTheme.typography.labelSmall, color = subColor, letterSpacing = 1.sp, fontSize = LexText.Label)
        reading("CAR", shown(car))
        reading("GPS", shown(gpsKmh))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // CAR above is already corrected; this is how far the car's own figure is off GPS (lexus.51)
            Text("CAR SENSOR VS GPS", style = MaterialTheme.typography.labelSmall, color = subColor, letterSpacing = 1.sp, fontSize = LexText.Label)
            Text("%+.1f%%".format(check.diffPct), color = contentColor, fontSize = LexText.Title)
            Text(
                if (check.n >= com.openlauncher.app.util.TripMeter.SpeedCheck.PRIOR_N) "CORRECTED · ${check.n} S LEARNED"
                else "CORRECTED · LEARNING ${check.n}/${com.openlauncher.app.util.TripMeter.SpeedCheck.PRIOR_N} S",
                color = subColor, fontSize = LexText.Foot, letterSpacing = 0.5.sp, textAlign = TextAlign.Center
            )
        }
    }
}

private fun formatLat(lat: Double) = "%.4f° %s".format(abs(lat), if (lat >= 0) "N" else "S")
private fun formatLon(lon: Double) = "%.4f° %s".format(abs(lon), if (lon >= 0) "E" else "W")

/**
 * The heading in the home header, shown while the Compass tile is off the grid (mocked up
 * 2026-12-06, "Compass and Weather Off the Grid"). Moving: live direction and degrees.
 * Slow or stopped: the last live direction, dimmed. No live heading yet: nothing.
 */
@Composable
fun HeaderHeading(location: LocationData?, bearing: Float, fg: Color, dim: Color, onTap: () -> Unit, modifier: Modifier = Modifier) {
    val live = location != null && location.gps && location.speedMps >= com.openlauncher.app.util.LocationCompassManager.MIN_HEADING_SPEED_MPS
    var last by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<Float?>(null) }
    androidx.compose.runtime.SideEffect { if (live) last = bearing }
    val shown = if (live) bearing else last
    val rotation = remember { Animatable(shown ?: 0f) }
    LaunchedEffect(shown) {
        if (shown == null) return@LaunchedEffect
        val delta = ((shown - rotation.value) % 360f + 540f) % 360f - 180f
        rotation.animateTo(rotation.value + delta, tween(durationMillis = 600, easing = LinearOutSlowInEasing))
    }
    if (shown == null) return
    val c = if (live) fg else dim
    Row(
        modifier.clip(com.openlauncher.app.ui.theme.LexShape.Pill).clickable(onClick = onTap).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        androidx.compose.material3.Icon(
            androidx.compose.material.icons.Icons.Default.Navigation, "Heading", tint = c,
            modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = rotation.value }
        )
        Text(POINTS[compassPoint(shown)], color = c, fontSize = LexText.Heading, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = 2.sp, maxLines = 1)
        if (live) Text("%03d°".format(Math.round(shown) % 360), color = dim, fontSize = LexText.Body, maxLines = 1)
    }
}

package com.openlauncher.app.ui.widget

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
    val contentColor = if (isDayMode) Color(0xFF111111) else MaterialTheme.colorScheme.onBackground
    val subColor     = if (isDayMode) Color(0xFF888888) else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
    val ringColor    = if (isDayMode) Color(0xFFCCCCCC) else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.15f)
    val cardinalMain = if (isDayMode) Color(0xFF555555) else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
    val cardinalSub  = if (isDayMode) Color(0xFF888888) else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f)
    val arrowColor   = if (isDayMode) Color(0xFF222222) else MaterialTheme.colorScheme.onBackground

    // Turn smoothly between ~1 Hz GPS headings, always the short way round
    // (going straight from 350° to 10° would spin 340° the wrong way).
    val rotation = remember { Animatable(bearing) }
    LaunchedEffect(bearing) {
        val delta = ((bearing - rotation.value) % 360f + 540f) % 360f - 180f
        rotation.animateTo(rotation.value + delta, tween(durationMillis = 600, easing = LinearOutSlowInEasing))
    }

    // Page 1 compass, page 2 a test: the car's speed next to GPS speed (LauncherViewModel.runSpeedCheck)
    val pager = rememberPagerState(pageCount = { 2 })
    Column(modifier = modifier.padding(bottom = 6.dp)) {
    HorizontalPager(state = pager, userScrollEnabled = !isEditing, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
    if (page == 1) SpeedCheckPage(location, isMetric, contentColor, subColor) else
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
                        fontSize = 11.sp,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = (capturedMaxHeight / 2 - radius - 6.dp).coerceAtLeast(0.dp))
                    )
                    Text(
                        text     = "S",
                        color    = cardinalMain,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = (capturedMaxHeight / 2 - radius - 6.dp).coerceAtLeast(0.dp))
                    )
                    Text(
                        text     = "E",
                        color    = cardinalSub,
                        fontSize = 9.sp,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = (capturedMaxWidth / 2 - radius - 6.dp).coerceAtLeast(0.dp))
                    )
                    Text(
                        text     = "W",
                        color    = cardinalSub,
                        fontSize = 9.sp,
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
                    color  = Color(0xFF777777),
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
                    fontSize      = 7.sp
                )
                Text(
                    text     = if (location != null) formatLat(location.latitude) else "—",
                    color    = contentColor,
                    fontSize = 11.sp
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
                    fontSize      = 7.sp,
                    textAlign     = TextAlign.End
                )
                Text(
                    text      = if (location != null) formatLon(location.longitude) else "—",
                    color     = contentColor,
                    fontSize  = 11.sp,
                    textAlign = TextAlign.End
                )
            }
        }
    }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        repeat(2) { i ->
            Box(
                Modifier.padding(horizontal = 2.5.dp).size(5.dp).clip(CircleShape)
                    .background(if (i == pager.currentPage) contentColor.copy(alpha = 0.8f) else contentColor.copy(alpha = 0.2f))
            )
        }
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
            Text(label, style = MaterialTheme.typography.labelSmall, color = subColor, letterSpacing = 1.sp, fontSize = 7.sp)
            Text(value, color = contentColor, fontSize = 28.sp)
            Text(unit, color = subColor, fontSize = 7.sp, letterSpacing = 1.sp)
        }
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("SPEED CHECK", style = MaterialTheme.typography.labelSmall, color = subColor, letterSpacing = 1.sp, fontSize = 7.sp)
        reading("CAR", shown(car))
        reading("GPS", shown(gpsKmh))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("CAR VS GPS", style = MaterialTheme.typography.labelSmall, color = subColor, letterSpacing = 1.sp, fontSize = 7.sp)
            Text(check.diffPct?.let { "%+.1f%%".format(it) } ?: "—", color = contentColor, fontSize = 14.sp)
            Text(
                if (check.n > 0) "${check.n} S AT STEADY SPEED" else "NEEDS STEADY 30+ KM/H",
                color = subColor, fontSize = 6.sp, letterSpacing = 0.5.sp, textAlign = TextAlign.Center
            )
        }
    }
}

private fun formatLat(lat: Double) = "%.4f° %s".format(abs(lat), if (lat >= 0) "N" else "S")
private fun formatLon(lon: Double) = "%.4f° %s".format(abs(lon), if (lon >= 0) "E" else "W")

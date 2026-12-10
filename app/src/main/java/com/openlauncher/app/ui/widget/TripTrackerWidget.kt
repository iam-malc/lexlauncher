package com.openlauncher.app.ui.widget

import com.openlauncher.app.ui.theme.LocalStyle
import com.openlauncher.app.ui.theme.or
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.ui.components.ShrinkToFit
import com.openlauncher.app.util.TripMeter
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Trip tile: swipe between This journey (starts again after the car has been off for 2 h;
 * moving / idling / parked, CAR-8), Total (adds up until reset) and a 0–100 timer. All from
 * the car via util/TripMeter, which runs in the background, so nothing here needs starting.
 * lexus.51 (canvas "Speed Tile with Rev Counter", layout C): distance, the time split as a bar
 * with its three times, then top speed, stops, peak rpm and longest stop (Total: average
 * speed in that last place). Smaller tiles drop peak rpm and stops first, then top speed and
 * the "since" line; distance and the three times always stay.
 */
@Composable
fun TripTrackerWidget(
    spanX: Int = 1,
    spanY: Int = 2,
    isMetric: Boolean,
    accent: Color,
    isDayMode: Boolean = false,
    isEditing: Boolean = false,
    modifier: Modifier = Modifier
) {
    val fg = if (isDayMode) Color(0xFF111111) else MaterialTheme.colorScheme.onBackground
    val c = LcdColors(
        fg = fg,
        ghost = fg.copy(alpha = 0.08f),
        label = if (isDayMode) Color(0xFF888888) else LocalStyle.current.sub or fg.copy(alpha = 0.53f),
        border = if (isDayMode) Color(0xFFCCCCCC) else fg.copy(alpha = 0.12f),
        accent = accent
    )
    val red = Color(0xFFFF2D55)

    val journey by TripMeter.journey.collectAsState()
    val total by TripMeter.total.collectAsState()
    val speed by TripMeter.speedKmh.collectAsState()
    val sprint by TripMeter.sprintState.collectAsState()
    val lastSprint by TripMeter.lastSprintS.collectAsState()
    val bestSprint by TripMeter.bestSprintS.collectAsState()

    val pager = rememberPagerState(pageCount = { 3 })
    val grow = minOf(spanX / (if (spanX >= 2) 2f else 1f), spanY / (if (spanY >= 2) 2f else 1f))
    var confirmReset by remember { mutableStateOf(false) }
    LaunchedEffect(confirmReset) { if (confirmReset) { delay(3_000); confirmReset = false } }
    LaunchedEffect(pager.currentPage) { confirmReset = false }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(start = 14.dp, end = 14.dp, top = 22.dp, bottom = 8.dp)
    ) {
        HorizontalPager(
            state = pager,
            userScrollEnabled = !isEditing,
            pageSpacing = 8.dp,
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) { page ->
            // Bigger than the layout's own size (3×3 vs 2×2): every page grows with the tile (owner, 2026-12-08)
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density * grow, d.fontScale)) { when (page) {
                0 -> TripPage("THIS JOURNEY", journey, "SINCE ${since(journey.since, today = true)}",
                    if ((speed ?: 0.0) > 0) "MOVING" else "STOPPED", false, spanX, spanY, isMetric, c)
                1 -> TripPage("TOTAL", total, "SINCE ${since(total.since, today = false)}", "", true, spanX, spanY, isMetric, c)
                else -> SprintPage(speed, sprint, lastSprint, bestSprint, isMetric, c)
            } }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth().height(22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(3) { i ->
                    Box(
                        Modifier.size(5.dp).clip(CircleShape)
                            .background(if (i == pager.currentPage) c.fg.copy(alpha = 0.8f) else c.fg.copy(alpha = 0.2f))
                    )
                }
            }
            // A tile's long-press opens its menu (Resize, Move), so reset is tap + confirm tap
            if (pager.currentPage < 2) {
                Text(
                    text = if (confirmReset) "TAP AGAIN TO RESET" else "RESET",
                    color = if (confirmReset) red else c.label,
                    fontSize = 7.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .clickable(enabled = !isEditing) {
                            if (confirmReset) {
                                TripMeter.reset(journeyToo = pager.currentPage == 0, totalToo = pager.currentPage == 1)
                                confirmReset = false
                            } else confirmReset = true
                        }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }
        }
    }
}

private data class LcdColors(val fg: Color, val ghost: Color, val label: Color, val border: Color, val accent: Color)

@Composable
private fun TripPage(
    title: String, t: TripMeter.Trip, since: String, status: String, isTotal: Boolean,
    spanX: Int, spanY: Int, isMetric: Boolean, c: LcdColors
) {
    val unit = if (isMetric) "KM/H" else "MPH"
    val toUnit = if (isMetric) 1.0 else 1 / 1.60934
    val dist = distText(t.meters / (if (isMetric) 1000.0 else 1609.34))
    val top = "%.0f".format(t.topKmh * toUnit)
    val times = listOf("MOVING" to dur(t.movingS), "IDLING" to dur(t.idlingS), "PARKED" to dur(t.parkedS))
    // Top speed, stops and peak rpm keep their places on both pages; the last one swaps (owner, 2026-12-07)
    val last = if (isTotal) Triple("AVG SPEED", "%.0f".format(t.avgKmh * toUnit), unit) else Triple("LONGEST STOP", dur(t.longestStopS), "")
    val stats = listOf(
        Triple("TOP SPEED", top, unit), Triple("STOPS", "${t.stops}", ""),
        Triple("PEAK RPM", if (t.peakRpm > 0) "%,d".format(t.peakRpm) else "—", ""), last
    )
    val bar: @Composable (Float) -> Unit = { h -> SplitBar(t, h, c) }
    // 3×2 is no taller than 2×2, so it can't grow; the stats take the extra width instead (owner, 2026-12-08)
    val wide = spanX >= 3 && spanY == 2
    // ponytail: needs are estimates at text scale 1 (monospace ≈ 0.6 em per character); ShrinkToFit only ever shrinks
    when {
        spanX >= 2 && spanY >= 2 -> LcdPanel(c) {
            ShrinkToFit(needW = if (wide) 420f else 330f, needH = 190f) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                        Label(title, c)
                        Distance(dist, 33.sp, isMetric, c)
                        bar(7f)
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            times.forEachIndexed { i, (k, v) ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(1.5.dp)).background(splitColor(i, c)))
                                    Label(k, c, modifier = Modifier.weight(1f))
                                    Value(v, 10.sp, c)
                                }
                            }
                        }
                        Label(since, c, size = 5.5.sp)
                    }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(c.border))
                    if (wide) Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceEvenly) {
                        stats.chunked(2).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                row.forEach { (k, v, u) -> Column(Modifier.weight(1f)) { Label(k, c, size = 8.sp); ValueUnit(v, u, 21.sp, c) } }
                            }
                        }
                    } else Column(Modifier.weight(0.75f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceEvenly) {
                        stats.forEach { (k, v, u) -> Column { Label(k, c); ValueUnit(v, u, 15.sp, c) } }
                    }
                }
            }
        }
        spanX >= 2 -> LcdPanel(c) {
            ShrinkToFit(needW = 300f, needH = 58f) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(0.42f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                        Label(title, c)
                        Distance(dist, 23.sp, isMetric, c)
                        Label(since, c, size = 5.5.sp)
                    }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(c.border))
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                        bar(6f)
                        Row(Modifier.fillMaxWidth()) {
                            (times + Pair("TOP", "$top $unit")).forEach { (k, v) ->
                                Column(Modifier.weight(1f)) { Label(k, c); Value(v, 9.sp, c) }
                            }
                        }
                    }
                }
            }
        }
        spanY >= 2 -> LcdPanel(c) {
            ShrinkToFit(needW = 150f, needH = 150f) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    Label(title, c)
                    Distance(dist, 24.sp, isMetric, c)
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        bar(6f)
                        Row(Modifier.fillMaxWidth()) {
                            times.forEach { (k, v) -> Column(Modifier.weight(1f)) { Label(k, c); Value(v, 9.sp, c) } }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                        stats.chunked(2).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { (k, v, u) ->
                                    Column(Modifier.weight(1f)) { Label(if (k == "TOP SPEED") "TOP" else k, c); ValueUnit(v, u, 9.sp, c) }
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Label(since, c, size = 5.5.sp); Label(status, c, size = 5.5.sp)
                    }
                }
            }
        }
        else -> LcdPanel(c) {
            ShrinkToFit(needW = 150f, needH = 62f) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
                        Distance(dist, 22.sp, isMetric, c)
                        Label(title, c, size = 5.5.sp, modifier = Modifier.padding(bottom = 3.dp))
                    }
                    bar(5f)
                    Row(Modifier.fillMaxWidth()) {
                        times.forEach { (k, v) -> Column(Modifier.weight(1f)) { Label(k, c, size = 5.5.sp); Value(v, 8.5.sp, c) } }
                    }
                }
            }
        }
    }
}

/** Moving / idling / parked as one bar, each part as long as its share of the time. */
@Composable
private fun SplitBar(t: TripMeter.Trip, heightDp: Float, c: LcdColors) {
    val parts = listOf(t.movingS, t.idlingS, t.parkedS)
    Row(Modifier.fillMaxWidth().height(heightDp.dp).clip(RoundedCornerShape(1.5.dp)), horizontalArrangement = Arrangement.spacedBy(1.5.dp)) {
        if (parts.sum() <= 0) Box(Modifier.fillMaxSize().background(c.ghost))
        else parts.forEachIndexed { i, s ->
            if (s > 0) Box(Modifier.weight(s.toFloat()).fillMaxHeight().background(splitColor(i, c)))
        }
    }
}

private fun splitColor(i: Int, c: LcdColors) = when (i) { 0 -> c.fg; 1 -> c.fg.copy(alpha = 0.5f); else -> c.fg.copy(alpha = 0.18f) }

@Composable
private fun Distance(text: String, size: TextUnit, isMetric: Boolean, c: LcdColors) =
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Digits(text, text.replace(Regex("[0-9]"), "8"), size, c)
        UnitLabel(if (isMetric) "KM" else "MI", c)
    }

@Composable
private fun Value(text: String, size: TextUnit, c: LcdColors) =
    Text(text, color = c.fg, fontSize = size, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1)

@Composable
private fun ValueUnit(value: String, unit: String, size: TextUnit, c: LcdColors) =
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Value(value, size, c)
        if (unit.isNotEmpty()) Text(unit, color = c.label, fontSize = size * 0.55f, fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(bottom = 1.dp))
    }

@Composable
private fun SprintPage(
    speedKmh: Double?, state: TripMeter.Sprint.State, last: Double?, best: Double?,
    isMetric: Boolean, c: LcdColors
) {
    val shown = speedKmh?.let { if (isMetric) it else it / 1.60934 }
    LcdPanel(c) {
        Column(Modifier.weight(0.55f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
            Label("0–100 KM/H", c)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Digits(last?.let { "%05.2f".format(it) } ?: "--.--", "88.88", 24.sp, c)
                UnitLabel("SEC", c)
            }
            Label(
                when (state) {
                    TripMeter.Sprint.State.READY -> "READY · STARTS WHEN YOU PULL AWAY"
                    TripMeter.Sprint.State.RUNNING -> "TIMING…"
                    TripMeter.Sprint.State.DONE -> "DONE · STOP TO TRY AGAIN"
                },
                c, size = 5.5.sp,
                color = if (state == TripMeter.Sprint.State.RUNNING) c.accent else c.label
            )
        }
        Column(
            Modifier.weight(0.45f).fillMaxHeight(),
            verticalArrangement = Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.End
        ) {
            Stat("SPEED", shown?.let { "%.0f %s".format(it, if (isMetric) "KM/H" else "MPH") } ?: "NO CAR DATA", c)
            Stat("BEST", best?.let { "%.2f S".format(it) } ?: "--.-- S", c)
        }
    }
}

@Composable
private fun LcdPanel(c: LcdColors, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, c.border, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content
    )
}

@Composable
private fun Label(text: String, c: LcdColors, size: TextUnit = 6.5.sp, color: Color = c.label, modifier: Modifier = Modifier) = Text(
    text, color = color, fontSize = size, fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, maxLines = 1, modifier = modifier
)

@Composable
private fun UnitLabel(text: String, c: LcdColors) = Text(
    text, color = c.fg, fontSize = 9.sp, fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 2.dp)
)

/** LCD digits over dim "8"s, like a segment display. */
@Composable
private fun Digits(text: String, ghost: String, size: TextUnit, c: LcdColors) {
    Box(contentAlignment = Alignment.BottomStart) {
        if (text.length == ghost.length) {
            Text(ghost, color = c.ghost, fontSize = size, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
        }
        Text(text, color = c.fg, fontSize = size, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Stat(label: String, value: String, c: LcdColors) {
    Column(horizontalAlignment = Alignment.End) {
        Label(label, c, size = 5.5.sp)
        Text(value, color = c.fg, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** "09:03", "38:12"; hours only once there are any: "1:05:59" (owner, 2026-12-06). */
internal fun dur(seconds: Double): String {
    val s = seconds.toLong()
    return if (s < 3600) "%02d:%02d".format(s / 60, s % 60)
    else "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
}

/** "5.2", "23.4", "123.4", "1234": no leading zeros (owner, 2026-12-06). */
internal fun distText(d: Double): String = if (d >= 1000) "%.0f".format(d) else "%.1f".format(d)

/** "07:42" for a time today (journey), "4 DEC" otherwise; "—" before the first car data. */
private fun since(wall: Long, today: Boolean): String {
    if (wall == 0L) return "—"
    val sameDay = SimpleDateFormat("yyyyMMdd", Locale.US).let { it.format(Date(wall)) == it.format(Date()) }
    return SimpleDateFormat(if (today && sameDay) "HH:mm" else "d MMM", Locale.getDefault()).format(Date(wall)).uppercase()
}

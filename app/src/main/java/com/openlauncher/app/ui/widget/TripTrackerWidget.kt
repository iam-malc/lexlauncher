package com.openlauncher.app.ui.widget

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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
 * driving / idling / parked, CAR-8),
 * Total (adds up until reset) and a 0–100 timer. All from the car's speed via util/TripMeter,
 * which runs in the background, so nothing here needs starting.
 */
@Composable
fun TripTrackerWidget(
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
        label = if (isDayMode) Color(0xFF888888) else fg.copy(alpha = 0.53f),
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
            when (page) {
                0 -> TripPage("THIS JOURNEY", journey, "SINCE ${since(journey.since, today = true)}", isMetric, c)
                1 -> TripPage("TOTAL", total, "SINCE ${since(total.since, today = false)}", isMetric, c)
                else -> SprintPage(speed, sprint, lastSprint, bestSprint, isMetric, c)
            }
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
private fun TripPage(title: String, t: TripMeter.Trip, note: String, isMetric: Boolean, c: LcdColors) {
    val dist = if (isMetric) t.meters / 1000 else t.meters / 1609.34
    val avg = if (isMetric) t.avgKmh else t.avgKmh / 1.60934
    val distText = distText(dist)
    val stopped = "STOPPED ${dur(t.idlingS + t.parkedS)}"
    val stats = listOf(
        "DRIVING" to dur(t.movingS), "AVG SPEED" to "%.0f %s".format(avg, if (isMetric) "KM/H" else "MPH"),
        "IDLING" to dur(t.idlingS), "PARKED" to dur(t.parkedS)
    )
    // What this page needs at text scale 1, in sp (monospace ≈ 0.6 em per character): the
    // distance column and the 2×2 stats each get half the width, 8 between them.
    val leftW = maxOf(distText.length * 0.6f * 24 + 2 * 0.6f * 9 + 2, title.length * 0.6f * 6.5f, note.length * 0.6f * 5.5f)
    val statW = maxOf(stats.maxOf { it.second.length } * 0.6f * 10, 9 * 0.6f * 5.5f)
    LcdPanel(c) {
        ShrinkToFit(needW = 2 * maxOf(leftW, 2 * statW + 6) + 8, needH = 50f) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(0.5f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                    Label(title, c)
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Digits(distText, distText.replace(Regex("[0-9]"), "8"), 24.sp, c)
                        UnitLabel(if (isMetric) "KM" else "MI", c)
                    }
                    Label(note, c, size = 5.5.sp)
                }
                Column(Modifier.weight(0.5f).fillMaxHeight(), horizontalAlignment = Alignment.End) {
                    Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.SpaceEvenly) {
                        stats.chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                pair.forEach { (label, value) ->
                                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { Stat(label, value, c) }
                                }
                            }
                        }
                    }
                    // Idling + parked, lined up with the "SINCE" note (owner, 2026-12-06)
                    Label(stopped, c, size = 5.5.sp)
                }
            }
        }
    }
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
private fun Label(text: String, c: LcdColors, size: TextUnit = 6.5.sp, color: Color = c.label) = Text(
    text, color = color, fontSize = size, fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, maxLines = 1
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

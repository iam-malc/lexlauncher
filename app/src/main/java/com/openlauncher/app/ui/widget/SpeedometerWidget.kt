package com.openlauncher.app.ui.widget

import com.openlauncher.app.ui.theme.LocalStyle
import com.openlauncher.app.ui.theme.or
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.util.Gauges
import com.openlauncher.app.util.TripMeter
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// Speed limiter: the car tops out at 180 km/h (owner, 2026-12-07). Raise when it's removed.
private const val VMAX_KMH = 180f
private const val RPM_MAX = 8000f
private const val REDLINE = 6500f

/**
 * Speed tile (lexus.51, canvas "Speed Tile with Rev Counter"): revs on the left, speed on the
 * right, the engine's running time between them (coloured like the revs) and its average under the speed dial. Smaller
 * tiles keep the speed dial and turn the revs into a bar; at 1×1 both are bars. Speed is the
 * car's (corrected against GPS), GPS only when the car's feed stops ([Gauges]). Revs come
 * once a second, so the needles glide over a second to each new reading.
 *
 * Drawn on the mockup's own grid (628×381 for 2×2 and so on) scaled to the tile, so it fits at
 * any UI or text scale. The tile's SPEED label is drawn by the home screen in the top-left.
 */
@Composable
fun SpeedometerWidget(
    gauges: Gauges,
    spanX: Int,
    spanY: Int,
    isMetric: Boolean,
    accent: Color,
    isDayMode: Boolean = false,
    digitalOnly: Boolean = false,
    modifier: Modifier = Modifier
) {
    val toUnit = if (isMetric) 1f else 0.621371f
    val vmax = VMAX_KMH * toUnit
    val speed = gauges.kmh?.let { (it * toUnit).toFloat().coerceAtLeast(0f) }
    val unit = (if (isMetric) "KM/H" else "MPH") + if (gauges.fromGps) " · GPS" else ""
    val speedAnim by animateFloatAsState(speed ?: 0f, tween(900, easing = LinearEasing), label = "speed")
    val rpmAnim by animateFloatAsState((gauges.rpm ?: 0).toFloat(), tween(900, easing = LinearEasing), label = "rpm")
    val journey by TripMeter.journey.collectAsState()
    val warmth by TripMeter.warmth.collectAsState()

    val fg = if (isDayMode) Color(0xFF111111) else MaterialTheme.colorScheme.onBackground
    val c = Cols(
        fg = fg,
        sub = if (isDayMode) Color(0xFF666666) else LocalStyle.current.sub or fg.copy(alpha = 0.55f),
        track = fg.copy(alpha = if (isDayMode) 0.12f else 0.10f),
        tick = fg.copy(alpha = if (isDayMode) 0.55f else 0.40f),
        tickMin = fg.copy(alpha = if (isDayMode) 0.28f else 0.20f),
        accent = accent,
        red = if (isDayMode) Color(0xFFD92D20) else Color(0xFFFF5A52)
    )
    // Engine warm-up (TripMeter.WarmUp): the revs are blue while cold, fading to normal (owner, 2026-12-07)
    val blue = if (isDayMode) Color(0xFF1F6FEB) else Color(0xFF58A6FF)
    val revCol = lerp(blue, accent, warmth.toFloat())
    val speedText = speed?.let { "%.0f".format(it) } ?: "—"

    val v = Vals(
        speed = speedAnim, vmax = vmax, rpm = if (gauges.rpm != null) rpmAnim else 0f, speedText = speedText, unit = unit,
        rpmText = gauges.rpm?.let { "%,d".format(it) } ?: "—",
        rpmColor = if ((gauges.rpm ?: 0) >= REDLINE) c.red else lerp(blue, fg, warmth.toFloat()), revCol = revCol,
        avg = "%.0f".format(journey.avgKmh * toUnit), avgUnit = if (isMetric) "KM/H" else "MPH",
        engine = gauges.engineS?.let { dur(it.toDouble()) } ?: "—"
    )
    val tm = rememberTextMeasurer(cacheSize = 64)   // ~45 labels a frame while the needles glide
    val base = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Normal)
    Canvas(modifier.fillMaxSize()) {
        when {
            digitalOnly -> digital(v, c, tm, base)
            spanX >= 2 && spanY >= 2 -> two(M.fit(size, 628f, 381f), v, c, tm, base)
            spanX >= 2 -> wide(M.fit(size, 628f, 186f), v, c, tm, base)
            spanY >= 2 -> tall(M.fit(size, 310f, 381f), v, c, tm, base)
            else -> small(M.fit(size, 310f, 186f), v, c, tm, base)
        }
    }
}

private data class Cols(val fg: Color, val sub: Color, val track: Color, val tick: Color, val tickMin: Color, val accent: Color, val red: Color)

private data class Vals(
    val speed: Float, val vmax: Float, val rpm: Float, val speedText: String, val unit: String,
    val rpmText: String, val rpmColor: Color, val avg: String, val avgUnit: String, val engine: String,
    val revCol: Color
)

/** Mockup coordinates (px on the 1280×720 canvas) → this tile, centred. */
private class M(val ox: Float, val oy: Float, val u: Float) {
    fun x(v: Float) = ox + v * u
    fun y(v: Float) = oy + v * u
    fun d(v: Float) = v * u
    companion object {
        fun fit(s: Size, w: Float, h: Float): M {
            val u = min(s.width / w, s.height / h)
            return M((s.width - w * u) / 2, (s.height - h * u) / 2, u)
        }
    }
}

private fun DrawScope.two(m: M, v: Vals, c: Cols, tm: TextMeasurer, base: TextStyle) {
    dial(m, 157f, 186f, 116f, 12f, RPM_MAX, v.rpm, REDLINE, 16, c, tm, base, v.revCol) { "%.0f".format(it / 1000) }
    dial(m, 471f, 186f, 116f, 12f, v.vmax, v.speed, null, 18, c, tm, base, c.accent) { "%.0f".format(it) }
    text(m, tm, base, v.rpmText, 157f, 175f, 34f, v.rpmColor, center = true)
    text(m, tm, base, "RPM", 157f, 205f, 12f, c.sub, center = true, ls = 3f)
    text(m, tm, base, v.speedText, 471f, 175f, 50f, c.fg, center = true, ls = -1f)
    text(m, tm, base, v.unit, 471f, 213f, 12f, c.sub, center = true, ls = 3f)
    text(m, tm, base, "ENGINE", 314f, 57f, 10f, c.sub, center = true, ls = 2f)
    text(m, tm, base, v.engine, 314f, 76f, 18f, v.rpmColor, center = true)
    text(m, tm, base, "RPM × 1000", 157f, 287f, 11f, c.sub, center = true, ls = 2f)
    text(m, tm, base, "AVG SPEED", 471f, 278f, 10f, c.sub, center = true, ls = 2f)
    pair(m, tm, base, v.avg, 20f, c.fg, v.avgUnit, 12f, c.sub, 471f, 304f, 0)
}

private fun DrawScope.wide(m: M, v: Vals, c: Cols, tm: TextMeasurer, base: TextStyle) {
    dial(m, 520f, 104f, 72f, 10f, v.vmax, v.speed, null, 18, c, tm, base, c.accent, null)
    text(m, tm, base, v.speedText, 520f, 97f, 34f, c.fg, center = true, ls = -1f)
    text(m, tm, base, v.unit, 520f, 124f, 10f, c.sub, center = true, ls = 2f)
    pair(m, tm, base, "AVG", 10f, c.sub, "${v.avg} ${v.avgUnit}", 14f, c.fg, 520f, 165f, 0, lsA = 2f)
    text(m, tm, base, "RPM", 18f, 68f, 12f, c.sub, baseline = true, ls = 3f)
    text(m, tm, base, v.rpmText, 420f, 68f, 20f, v.rpmColor, baseline = true, align = 1)
    bar(m, 18f, 82f, 402f, 22f, 3f, v.rpm, c, v.revCol)
    barLabels(m, 18f, 402f, 118f, c, tm, base)
    pair(m, tm, base, "ENGINE", 10f, c.sub, v.engine, 14f, v.rpmColor, 219f, 165f, 0, lsA = 2f)
}

private fun DrawScope.tall(m: M, v: Vals, c: Cols, tm: TextMeasurer, base: TextStyle) {
    dial(m, 155f, 150f, 108f, 12f, v.vmax, v.speed, null, 18, c, tm, base, c.accent) { "%.0f".format(it) }
    text(m, tm, base, v.speedText, 155f, 141f, 46f, c.fg, center = true, ls = -1f)
    text(m, tm, base, v.unit, 155f, 174f, 11f, c.sub, center = true, ls = 2f)
    pair(m, tm, base, "AVG", 10f, c.sub, "${v.avg} ${v.avgUnit}", 14f, c.fg, 155f, 224f, 0, lsA = 2f)
    text(m, tm, base, "RPM", 18f, 258f, 12f, c.sub, baseline = true, ls = 3f)
    text(m, tm, base, v.rpmText, 292f, 258f, 20f, v.rpmColor, baseline = true, align = 1)
    bar(m, 18f, 272f, 274f, 22f, 2f, v.rpm, c, v.revCol)
    barLabels(m, 18f, 274f, 308f, c, tm, base)
    pair(m, tm, base, "ENGINE", 10f, c.sub, v.engine, 16f, v.rpmColor, 155f, 348f, 0, lsA = 2f)
}

private fun DrawScope.small(m: M, v: Vals, c: Cols, tm: TextMeasurer, base: TextStyle) {
    pair(m, tm, base, "ENGINE", 10f, c.sub, v.engine, 15f, v.rpmColor, 292f, 25f, 1, lsA = 2f)
    pair(m, tm, base, v.speedText, 44f, c.fg, v.unit, 11f, c.sub, 18f, 72f, -1, lsB = 2f)
    drawRect(c.track, Offset(m.x(18f), m.y(86f)), Size(m.d(274f), m.d(10f)))
    val fill = 274f * (v.speed / v.vmax).coerceIn(0f, 1f)
    if (fill > 0.5f) drawRect(c.accent, Offset(m.x(18f), m.y(86f)), Size(m.d(fill), m.d(10f)))
    text(m, tm, base, "RPM", 18f, 122f, 11f, c.sub, baseline = true, ls = 3f)
    text(m, tm, base, v.rpmText, 292f, 122f, 16f, v.rpmColor, baseline = true, align = 1)
    bar(m, 18f, 136f, 274f, 16f, 2f, v.rpm, c, v.revCol)
}

/**
 * Digital only (canvas board "Speed tile: digital mode with revs"): speed and revs as numbers,
 * side by side on wide tiles, revs under the speed on narrow ones, filling the tile below its label.
 */
private fun DrawScope.digital(v: Vals, c: Cols, tm: TextMeasurer, base: TextStyle) {
    val top = 21.dp.toPx(); val pad = 9.dp.toPx()   // 28 / 12 px on the mockup: clear of the SPEED label
    val side = size.width / size.height >= 1.2f
    val vw = if (side) 600f else 300f; val vh = if (side) 300f else 380f
    val u = min((size.width - 2 * pad) / vw, (size.height - top - pad) / vh)
    val m = M((size.width - vw * u) / 2, top + (size.height - top - pad - vh * u) / 2, u)
    if (side) {
        text(m, tm, base, v.speedText, 150f, 135f, 120f, c.fg, center = true, ls = -4f)
        text(m, tm, base, v.unit, 150f, 217f, 16f, c.sub, center = true, ls = 3f)
        drawRect(c.track, Offset(m.x(299f), m.y(70f)), Size(m.d(2f), m.d(160f)))
        text(m, tm, base, v.rpmText, 450f, 135f, 72f, v.rpmColor, center = true, ls = -2f)
        text(m, tm, base, "RPM", 450f, 193f, 16f, c.sub, center = true, ls = 3f)
    } else {
        text(m, tm, base, v.speedText, 150f, 126f, 110f, c.fg, center = true, ls = -4f)
        text(m, tm, base, v.unit, 150f, 201f, 15f, c.sub, center = true, ls = 3f)
        drawRect(c.track, Offset(m.x(70f), m.y(262f)), Size(m.d(160f), m.d(2f)))
        text(m, tm, base, v.rpmText, 150f, 314f, 52f, v.rpmColor, center = true, ls = -1f)
        text(m, tm, base, "RPM", 150f, 355f, 14f, c.sub, center = true, ls = 3f)
    }
}

/** A 240° dial like the old arc: track, red band from [red], fill to [value], ticks, labels. */
private fun DrawScope.dial(
    m: M, cx: Float, cy: Float, r: Float, sw: Float, max: Float, value: Float, red: Float?, steps: Int,
    c: Cols, tm: TextMeasurer, base: TextStyle, fill: Color, label: ((Float) -> String)?
) {
    val start = 150f; val sweep = 240f
    fun ang(x: Float) = start + sweep * (x.coerceIn(0f, max) / max)
    val tl = Offset(m.x(cx - r), m.y(cy - r)); val sz = Size(m.d(2 * r), m.d(2 * r))
    val st = Stroke(m.d(sw), cap = StrokeCap.Round)
    fun arc(col: Color, a1: Float, a2: Float) { if (a2 - a1 > 0.5f) drawArc(col, a1, a2 - a1, false, tl, sz, style = st) }
    arc(c.track, start, start + sweep)
    if (red != null) arc(c.red.copy(alpha = 0.25f), ang(red), start + sweep)
    val lim = red ?: max
    arc(fill, start, ang(minOf(value, lim)))
    if (value > lim) arc(c.red, ang(lim), ang(value))
    for (i in 0..steps) {
        val a = Math.toRadians((start + sweep * i / steps).toDouble())
        val major = i % 2 == 0
        val r1 = r - sw / 2 - 4; val r2 = r1 - if (major) 10 else 5
        drawLine(
            if (major) c.tick else c.tickMin,
            Offset(m.x(cx + r1 * cos(a).toFloat()), m.y(cy + r1 * sin(a).toFloat())),
            Offset(m.x(cx + r2 * cos(a).toFloat()), m.y(cy + r2 * sin(a).toFloat())),
            strokeWidth = m.d(if (major) 2f else 1f)
        )
        if (major && label != null) {
            val mark = max * i / steps
            val lr = r2 - 14
            text(m, tm, base, label(mark), cx + lr * cos(a).toFloat(), cy + lr * sin(a).toFloat(), 12f,
                if (red != null && mark >= red) c.red else c.sub, center = true)
        }
    }
}

/** 32 segments for 0–8000 rpm, red from 6500, lit up to [rpm]. */
private fun DrawScope.bar(m: M, x0: Float, y0: Float, w: Float, h: Float, gap: Float, rpm: Float, c: Cols, lit: Color) {
    val n = 32
    val sw = (w - gap * (n - 1)) / n
    for (i in 0 until n) {
        val lo = RPM_MAX * i / n
        val isRed = lo >= REDLINE
        val col = when {
            rpm > lo -> if (isRed) c.red else lit
            isRed -> c.red.copy(alpha = 0.25f)
            else -> c.track
        }
        drawRect(col, Offset(m.x(x0 + i * (sw + gap)), m.y(y0)), Size(m.d(sw), m.d(h)))
    }
}

private fun DrawScope.barLabels(m: M, x0: Float, w: Float, y: Float, c: Cols, tm: TextMeasurer, base: TextStyle) {
    for (k in 0..8) text(m, tm, base, "$k", x0 + w * k / 8, y, 11f, if (k * 1000 >= REDLINE) c.red else c.sub, center = true)
}

/**
 * Text at mockup size [px]. [center]: centred on (x, y); [baseline]: y is the baseline and
 * [align] -1 left / 0 centre / 1 right of x. Sizes are pixels on the mockup grid, so text
 * scales with the tile, not the text-size setting.
 */
private fun DrawScope.text(
    m: M, tm: TextMeasurer, base: TextStyle, s: String, x: Float, y: Float, px: Float, color: Color,
    center: Boolean = false, baseline: Boolean = false, align: Int = -1, ls: Float = 0f
) {
    val r = tm.measure(s, base.copy(fontSize = m.d(px).toSp(), color = color, letterSpacing = m.d(ls).toSp()))
    val w = r.size.width.toFloat()
    val left = if (center) m.x(x) - w / 2 else when (align) { 0 -> m.x(x) - w / 2; 1 -> m.x(x) - w; else -> m.x(x) }
    val top = when {
        center -> m.y(y) - r.size.height / 2f
        baseline -> m.y(y) - r.firstBaseline
        else -> m.y(y)
    }
    drawText(r, topLeft = Offset(left, top))
}

/** Two texts on one baseline, 8 px apart, placed as a group like [text]'s [align]. */
private fun DrawScope.pair(
    m: M, tm: TextMeasurer, base: TextStyle, a: String, aPx: Float, aCol: Color, b: String, bPx: Float, bCol: Color,
    x: Float, baseline: Float, align: Int, lsA: Float = 0f, lsB: Float = 0f
) {
    val ra = tm.measure(a, base.copy(fontSize = m.d(aPx).toSp(), color = aCol, letterSpacing = m.d(lsA).toSp()))
    val rb = tm.measure(b, base.copy(fontSize = m.d(bPx).toSp(), color = bCol, letterSpacing = m.d(lsB).toSp()))
    val total = ra.size.width + m.d(8f) + rb.size.width
    val left = when (align) { 0 -> m.x(x) - total / 2; 1 -> m.x(x) - total; else -> m.x(x) }
    val by = m.y(baseline)
    drawText(ra, topLeft = Offset(left, by - ra.firstBaseline))
    drawText(rb, topLeft = Offset(left + ra.size.width + m.d(8f), by - rb.firstBaseline))
}

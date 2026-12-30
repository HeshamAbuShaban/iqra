package com.iqra.quran.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A ranked bar chart: one row per bucket of time.
 *
 * WHY THIS REPLACED A LINE CHART
 * ------------------------------
 * The polyline that used to live here plotted every session in range - 49
 * points across 320 dp - on a y-axis fitted to the data's own min and max.
 * Two consequences were visible on the device. A truncated axis turned 86% to
 * 100% into a mountain range, so ordinary session-to-session variation looked
 * like collapse and recovery; and the axis moved whenever a session was added,
 * so the same week could be drawn as a different shape on a different day. The
 * faint volume columns behind it read as part of the fill, which made a
 * two-series chart that claimed to be one.
 *
 * A bar per bucket holds the axis still (accuracy is always 0-100%), prints the
 * value beside the shape, and fills from the reading edge of the row, so it
 * behaves in Arabic and English alike. [reference] is a measured number - the
 * pooled mean of the same window - never a target the app invented.
 */
data class BulletRow(
    val label: String,
    val value: Float,
    /** The full-track value for this metric. Must be > 0. */
    val max: Float,
    /** The value as it is printed at the end of the row. */
    val display: String,
)

@Composable
fun BulletBars(
    rows: List<BulletRow>,
    colour: Color,
    track: Color,
    /** A hairline at this value on every row. Null draws none. */
    reference: Float?,
    referenceColour: Color,
    labelColour: Color,
    valueColour: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { row ->
            val target = if (row.max > 0f) (row.value / row.max).coerceIn(0f, 1f) else 0f
            val fill by animateFloatAsState(
                target, tween(620, easing = FastOutSlowInEasing), label = "bar",
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.label, Modifier.width(58.dp),
                    fontSize = 10.5.sp, lineHeight = 13.sp, color = labelColour, maxLines = 2,
                )
                BoxWithConstraints(Modifier.weight(1f).height(10.dp)) {
                    Box(
                        Modifier.fillMaxWidth().height(10.dp)
                            .clip(RoundedCornerShape(5.dp)).background(track),
                    )
                    Box(
                        Modifier.fillMaxWidth(fill).height(10.dp)
                            .clip(RoundedCornerShape(5.dp)).background(colour),
                    )
                    if (reference != null && row.max > 0f) {
                        val rf = (reference / row.max).coerceIn(0f, 1f)
                        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                        Box(
                            Modifier
                                .offset(x = if (rtl) maxWidth * (1f - rf) else maxWidth * rf)
                                .width(2.dp)
                                .height(14.dp)
                                .background(referenceColour),
                        )
                    }
                }
                Text(
                    row.display, Modifier.width(58.dp),
                    fontSize = 11.sp, color = valueColour,
                    textAlign = TextAlign.Start, maxLines = 1,
                )
            }
        }
    }
}

/**
 * A single number, drawn as a ring.
 *
 * The old surface showed accuracy as text. A ring is not decoration here: it is
 * the one place the user's eye goes first, and it carries the fraction visually so
 * the number below it can be read as a claim rather than as the whole story.
 */
@Composable
fun AccuracyRing(
    fraction: Float?,
    accent: Color,
    track: Color,
    caption: String?,
    diameter: androidx.compose.ui.unit.Dp = 116.dp,
    strokeWidth: androidx.compose.ui.unit.Dp = 10.dp,
    captionColor: Color = Color(0xFF93A8A0),
    accentColor: Color = Color(0xFFEAF3EE),
) {
    val measurer = rememberTextMeasurer()
    val target = fraction ?: 0f
    val sweep by animateFloatAsState(target, tween(750), label = "ring")
    val capStyle = TextStyle(fontSize = 24.sp, color = accentColor)

    Canvas(Modifier.size(diameter)) {
        val sw = strokeWidth.toPx()
        val inset = sw / 2f
        val d = minOf(size.width, size.height) - sw
        val topLeft = Offset(inset, inset)
        val arcSize = Size(d, d)

        drawArc(
            track, 0f, 360f, false,
            topLeft = topLeft, size = arcSize,
            style = Stroke(width = sw, cap = StrokeCap.Round),
        )
        if (sweep > 0f) {
            drawArc(
                brush = Brush.sweepGradient(
                    listOf(accent.copy(alpha = 0.55f), accent, accent.copy(alpha = 0.55f)),
                ),
                startAngle = -90f, sweepAngle = 360f * sweep, useCenter = false,
                topLeft = topLeft, size = arcSize,
                style = Stroke(width = sw, cap = StrokeCap.Round),
            )
        }
        if (caption != null) {
            val t = measurer.measure(caption, capStyle)
            drawText(t, topLeft = Offset((size.width - t.size.width) / 2f, (size.height - t.size.height) / 2f - 4f))
        }
    }
}

/**
 * One cell per day, laid out in weeks.
 *
 * Columns are weeks and rows are weekdays, the arrangement GitHub uses and the one
 * people already know how to read. The previous strip was fourteen fixed-width
 * boxes filled or not, which cannot show a thirty-one-day streak on the same screen
 * that claims a thirty-one-day streak - and whose equal-width filled blocks
 * promised an intensity scale that did not exist behind them.
 *
 * [volume] is words judged per day key. An empty map is still a valid heatmap - it
 * draws the empty grid, which is itself information.
 */
@Composable
fun ActivityHeatmap(
    days: List<Long>,
    volume: Map<Long, Int>,
    weeks: Int = 26,
    accent: Color,
    empty: Color,
    frame: Color,
    todayKey: Long,
    modifier: Modifier = Modifier,
    cell: androidx.compose.ui.unit.Dp = 11.dp,
    gap: androidx.compose.ui.unit.Dp = 3.dp,
    /** A day the caller wants marked, usually the one its readout names. */
    selected: Long? = null,
    /** Called with the day key under a tap. Null leaves the grid read-only. */
    onPick: ((Long) -> Unit)? = null,
) {
    val measurer = rememberTextMeasurer()
    val monthStyle = TextStyle(fontSize = 10.sp, color = frame)
    // The configuration's locale, not Locale.getDefault(): below API 33 the
    // app locale is applied by a configuration-context wrap and the process
    // default still says the system language.
    val monthNames = java.text.DateFormatSymbols(
        androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
            ?: java.util.Locale.getDefault()
    ).shortMonths

    // The grid is a control as well as a picture: a tap names the day it
    // covers. Before this the cells described a volume the reader could not
    // look up, so "darker means more" was the end of the sentence.
    val grid = Modifier.pointerInput(days, weeks, cell, gap, onPick) {
        if (onPick == null) return@pointerInput
        detectTapGestures { at ->
            val cs = cell.toPx()
            val gp = gap.toPx()
            val weekW = cs + gp
            val totalW = weeks * weekW - gp
            val x0 = size.width - totalW
            val top = 16.dp.toPx()
            if (at.x < x0 || at.y < top) return@detectTapGestures
            val w = ((at.x - x0) / weekW).toInt()
            val d = ((at.y - top) / weekW).toInt()
            if (w !in 0 until weeks || d !in 0 until 7) return@detectTapGestures
            val idx = days.size - weeks * 7 + w * 7 + d
            if (idx in days.indices && days[idx] <= todayKey) onPick(days[idx])
        }
    }
    Canvas(if (onPick != null) modifier.then(grid) else modifier) {
        val cs = cell.toPx()
        val gp = gap.toPx()
        // One step per week and one per day. The old step was a whole week
        // (7 cells + 8 gaps) for the column and the same step again for the
        // day inside it, so columns sat seven weeks apart and a phone showed
        // one diagonal sliver of the calendar.
        val weekW = cs + gp
        val totalW = weeks * weekW - gp
        // Right-align so the newest week is at the right edge and the grid grows
        // leftwards as history accumulates, instead of shifting every time.
        val x0 = size.width - totalW
        // Month names sit above the first row. They used to be drawn at y=-10
        // and were clipped away by the canvas, so the labels never appeared.
        val top = 16.dp.toPx()
        val maxV = volume.values.maxOrNull()?.coerceAtLeast(1) ?: 1

        fun dayAt(week: Int, weekday: Int): Long? {
            val idx = days.size - weeks * 7 + week * 7 + weekday
            return if (idx in days.indices) days[idx] else null
        }
        fun stepFor(k: Long): Float {
            val v = volume[k] ?: return 0f
            // Four visible levels. A continuous ramp on a 11dp cell reads as noise,
            // because the eye cannot rank two adjacent cells that differ by 4%.
            return when {
                v <= 0 -> 0f
                v < maxV * 0.25f -> 0.34f
                v < maxV * 0.55f -> 0.58f
                v < maxV * 0.82f -> 0.80f
                else -> 1f
            }
        }

        var lastMonth = -1
        var lastMonthX = -1f
        for (w in 0 until weeks) {
            for (d in 0 until 7) {
                val x = x0 + w * weekW
                val y = top + d * weekW
                val k = dayAt(w, d)
                // Days after today hold no session. Drawn as blanks so today
                // keeps its real weekday row instead of sliding to the bottom.
                if (k == null || k > todayKey) {
                    drawRoundRect(
                        empty.copy(alpha = empty.alpha * 0.35f),
                        Offset(x, y), Size(cs, cs),
                        CornerRadius(cs * 0.22f),
                    )
                    continue
                }
                val t = stepFor(k)
                drawRoundRect(
                    if (t <= 0f) empty else accent.copy(alpha = 0.20f + 0.80f * t),
                    Offset(x, y), Size(cs, cs),
                    CornerRadius(cs * 0.22f),
                )
                if (k == todayKey) {
                    drawRoundRect(
                        accent, Offset(x - 1.5f, y - 1.5f), Size(cs + 3f, cs + 3f),
                        CornerRadius(cs * 0.28f), style = Stroke(width = 1.5f),
                    )
                }
                if (k == selected && k != todayKey) {
                    drawRoundRect(
                        accent, Offset(x - 1.5f, y - 1.5f), Size(cs + 3f, cs + 3f),
                        CornerRadius(cs * 0.28f), style = Stroke(width = 2f),
                    )
                }
                // Month label on the first day of a new month, when there is room.
                val mm = ((k / 100) % 100).toInt()
                if (d == 0 && mm != lastMonth && x > x0 + 2f) {
                    // Locale-aware short month name: an Arabic UI reads
                    // يناير, not Jan.
                    val nm = monthNames.getOrNull(mm - 1)
                    if (nm != null && x - lastMonthX > 26f) {
                        drawText(measurer.measure(nm, monthStyle), topLeft = Offset(x, 0f))
                        lastMonth = mm
                        lastMonthX = x
                    }
                }
            }
        }
    }
}

/**
 * One mark per ayah, in order, coloured by how that ayah went.
 *
 * This is the single most useful picture in the whole report and it was the one
 * thing the app could not draw, because [com.iqra.quran.data.PracticeLog.Record]
 * used to collapse `ayahStatus` into four session totals and throw the
 * surah:ayah key away. A hundred-percent session and one with three bad ayat in a
 * row produced identical numbers.
 *
 * @param outcomes per ayah, in recitation order: 0 clean, 1 wrong, 2 unjudged.
 */
@Composable
fun AyahStrip(
    outcomes: List<Int>,
    good: Color,
    bad: Color,
    unknown: Color,
    /** Index into [outcomes] to outline as the current ayah; -1 draws none. */
    currentIndex: Int = -1,
    current: Color = Color.Transparent,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 26.dp,
) {
    Canvas(modifier.height(height)) {
        if (outcomes.isEmpty()) return@Canvas
        val n = outcomes.size
        // Cap the bar so a whole surah does not become a smear of 1dp slivers: past
        // a point extra width carries no information and only makes it harder to
        // see which marks are bad.
        val gap = if (n > 120) 0f else if (n > 40) 1f else 2f
        val w = (size.width - gap * (n - 1)) / n
        outcomes.forEachIndexed { i, o ->
            val x = i * (w + gap)
            val c = when (o) {
                0 -> good
                1 -> bad
                else -> unknown
            }
            drawRoundRect(
                c.copy(alpha = if (o == 1) 0.95f else 0.42f),
                Offset(x, 0f), Size(w, size.height),
                CornerRadius(w.coerceAtMost(4f) * 0.35f),
            )
            if (o == 1) {
                drawRoundRect(
                    c, Offset(x, 0f), Size(w, size.height),
                    CornerRadius(w.coerceAtMost(4f) * 0.35f),
                )
            }
            // The current ayah, when the caller names one. The parameter was
            // accepted and never drawn - a marker that marks nothing reads as
            // "nothing is current" and is how the observer's scrubber would
            // have looked broken. An outline, not a fill: the mark's own
            // outcome stays readable underneath.
            if (i == currentIndex) {
                drawRoundRect(
                    current, Offset(x, 0f), Size(w, size.height),
                    CornerRadius(w.coerceAtMost(4f) * 0.35f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f),
                )
            }
        }
    }
}




/**
 * A comparison bar: this session against your best or against the last one.
 *
 * Two bars, never one. A single bar has nothing to be measured against, and a
 * figure with no baseline is the thing this whole screen exists to stop showing.
 */
@Composable
fun CompareBars(
    rows: List<Pair<String, Float>>,
    valueFmt: (Float) -> String,
    primary: Color,
    secondary: Color,
    track: Color,
    labelColor: Color,
    modifier: Modifier = Modifier,
    rowHeight: androidx.compose.ui.unit.Dp = 40.dp,
) {
    val measurer = rememberTextMeasurer()
    val name = TextStyle(fontSize = 12.sp, color = labelColor)
    val big = TextStyle(fontSize = 15.sp, color = labelColor)
    val small = TextStyle(fontSize = 10.sp, color = labelColor.copy(alpha = 0.75f))

    Column(modifier) {
        val top = rows.maxOfOrNull { it.second }?.coerceAtLeast(0.0001f) ?: 1f
        rows.forEachIndexed { idx, (label, v) ->
            Canvas(Modifier.fillMaxWidth().height(rowHeight)) {
                val n = measurer.measure(label, name)
                drawText(n, topLeft = Offset(0f, 0f))
                val isPrimary = idx == 0
                val vT = measurer.measure(
                    valueFmt(v), if (isPrimary) big else small,
                )
                drawText(
                    vT,
                    topLeft = Offset(size.width - vT.size.width, if (isPrimary) 2f else 4f),
                )
                val barY = if (isPrimary) n.size.height + 7f else n.size.height + 5f
                val bh = if (isPrimary) 9f else 6f
                val full = size.width
                drawRoundRect(track, Offset(0f, barY), Size(full, bh), CornerRadius(bh / 2f))
                val f = (v / top).coerceIn(0f, 1f)
                drawRoundRect(
                    if (isPrimary) primary else secondary,
                    Offset(0f, barY), Size(full * f, bh), CornerRadius(bh / 2f),
                )
            }
        }
    }
}

package app.enervue.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

@Immutable
class LineSeries(
    val label: String,
    val color: Color,
    /** X values in ascending order. */
    val xs: FloatArray,
    /** Y values; NaN breaks the line. */
    val ys: FloatArray,
    val fill: Boolean = false,
    val dashed: Boolean = false,
    val width: Dp = 2.dp,
)

@Immutable
data class BarDatum(val label: String, val value: Float?, val color: Color, val detail: String = "")

/** A y/x axis with a round step and 3–5 gridlines. */
@Immutable
data class Axis(val min: Float, val max: Float, val steps: Int)

fun niceAxis(dataMax: Float, min: Float = 0f, fixedMax: Float? = null): Axis {
    val span = ((fixedMax ?: (dataMax * 1.05f)) - min).coerceAtLeast(1e-3f)
    val step = niceCeil(span / 5f)
    val steps = ceil(span / step - 1e-4f).toInt().coerceAtLeast(1)
    return Axis(min, min + steps * step, steps)
}

/** Rounds up to a 1/2/2.5/5 × 10ⁿ boundary. */
fun niceCeil(v: Float): Float {
    if (v <= 0f) return 1f
    val exp = 10f.pow(floor(log10(v)))
    val f = v / exp
    val nice = when {
        f <= 1f -> 1f
        f <= 2f -> 2f
        f <= 2.5f -> 2.5f
        f <= 5f -> 5f
        else -> 10f
    }
    return nice * exp
}

private class ChartArea(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

private val axisText = TextStyle(fontSize = 10.sp)

private fun DrawScope.gridAndYAxis(area: ChartArea, yMin: Float, yMax: Float, steps: Int, measurer: TextMeasurer, color: Color, textColor: Color, format: (Float) -> String) {
    for (i in 0..steps) {
        val v = yMin + (yMax - yMin) * i / steps
        val y = area.bottom - area.height * i / steps
        drawLine(color, Offset(area.left, y), Offset(area.right, y), strokeWidth = 1f, pathEffect = if (i == 0) null else PathEffect.dashPathEffect(floatArrayOf(6f, 8f)))
        val layout = measurer.measure(format(v), axisText.copy(color = textColor))
        drawText(layout, topLeft = Offset(area.left - layout.size.width - 6.dp.toPx(), y - layout.size.height / 2f))
    }
}

/** Multi-series line/area chart with animated reveal and press-and-drag scrubbing. */
@Composable
fun LineChart(
    series: List<LineSeries>,
    xMin: Float,
    xMax: Float,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
    yMax: Float? = null,
    yMin: Float = 0f,
    xTicks: List<Float> = emptyList(),
    xLabel: (Float) -> String = { it.roundToInt().toString() },
    yLabel: (Float) -> String = { Fmt.num(it.toDouble(), 0) },
    tooltipTitle: (Float) -> String = xLabel,
    valueLabel: (LineSeries, Float) -> String = { _, v -> Fmt.num(v.toDouble(), 0) },
) {
    val measurer = rememberTextMeasurer()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val tooltipBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val onTooltip = MaterialTheme.colorScheme.onSurface
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(series) {
        reveal.snapTo(0f)
        reveal.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
    }
    val scrubX = remember { mutableFloatStateOf(Float.NaN) }

    val dataMax = remember(series) {
        series.maxOfOrNull { s -> s.ys.filter { !it.isNaN() }.maxOrNull() ?: 0f } ?: 0f
    }
    val axis = niceAxis(dataMax, yMin, yMax)
    val top = axis.max

    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(series) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    scrubX.floatValue = down.position.x
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        // Claim horizontal drags so scrubbing doesn't fight the vertical scroll.
                        if (abs(change.position.x - change.previousPosition.x) > abs(change.position.y - change.previousPosition.y)) change.consume()
                        scrubX.floatValue = change.position.x
                    } while (change.pressed)
                    scrubX.floatValue = Float.NaN
                }
            }
            .drawWithCache {
                val area = ChartArea(40.dp.toPx(), 8.dp.toPx(), size.width - 4.dp.toPx(), size.height - 20.dp.toPx())
                fun px(x: Float) = area.left + (x - xMin) / (xMax - xMin) * area.width
                fun py(y: Float) = area.bottom - ((y - yMin) / (top - yMin)).coerceIn(-0.05f, 1.05f) * area.height
                val paths = series.map { s ->
                    val line = Path()
                    val fill = Path()
                    var started = false
                    var startX = 0f
                    var lastX = 0f
                    for (i in s.xs.indices) {
                        val y = s.ys[i]
                        if (y.isNaN()) {
                            if (started && s.fill) {
                                fill.lineTo(lastX, area.bottom); fill.lineTo(startX, area.bottom); fill.close()
                            }
                            started = false
                            continue
                        }
                        val x = px(s.xs[i])
                        val yy = py(y)
                        if (!started) {
                            line.moveTo(x, yy)
                            if (s.fill) { fill.moveTo(x, area.bottom); fill.lineTo(x, yy) }
                            startX = x
                            started = true
                        } else {
                            line.lineTo(x, yy)
                            if (s.fill) fill.lineTo(x, yy)
                        }
                        lastX = x
                    }
                    if (started && s.fill) { fill.lineTo(lastX, area.bottom); fill.lineTo(startX, area.bottom); fill.close() }
                    Triple(s, line, fill)
                }
                val xLabels = xTicks.map { it to measurer.measure(xLabel(it), axisText.copy(color = textColor)) }
                onDrawBehind {
                    gridAndYAxis(area, yMin, top, axis.steps, measurer, grid, textColor, yLabel)
                    xLabels.forEach { (x, layout) ->
                        drawText(layout, topLeft = Offset(px(x) - layout.size.width / 2f, area.bottom + 4.dp.toPx()))
                    }
                    clipRect(right = area.left + area.width * reveal.value) {
                        paths.forEach { (s, line, fill) ->
                            if (s.fill) drawPath(fill, Brush.verticalGradient(listOf(s.color.copy(alpha = 0.35f), s.color.copy(alpha = 0.02f)), area.top, area.bottom))
                            drawPath(
                                line,
                                s.color,
                                style = Stroke(
                                    width = s.width.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                    pathEffect = if (s.dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null,
                                ),
                            )
                        }
                    }
                    val sx = scrubX.floatValue
                    if (!sx.isNaN() && sx in area.left..area.right) {
                        val xVal = xMin + (sx - area.left) / area.width * (xMax - xMin)
                        drawLine(onTooltip.copy(alpha = 0.4f), Offset(sx, area.top), Offset(sx, area.bottom), strokeWidth = 1.5f)
                        val rows = ArrayList<Pair<Color, String>>()
                        series.forEach { s ->
                            val i = nearestIndex(s.xs, xVal)
                            if (i >= 0 && !s.ys[i].isNaN() && abs(s.xs[i] - xVal) <= (xMax - xMin) * 0.03f) {
                                drawCircle(s.color, 4.dp.toPx(), Offset(px(s.xs[i]), py(s.ys[i])))
                                rows += s.color to "${s.label}: ${valueLabel(s, s.ys[i])}"
                            }
                        }
                        drawTooltip(measurer, tooltipTitle(xVal), rows, sx, area, tooltipBg, onTooltip)
                    }
                }
            },
    )
}

private fun DrawScope.drawTooltip(measurer: TextMeasurer, title: String, rows: List<Pair<Color, String>>, x: Float, area: ChartArea, bg: Color, fg: Color) {
    val titleLayout = measurer.measure(title, TextStyle(fontSize = 11.sp, color = fg.copy(alpha = 0.7f)))
    val rowLayouts = rows.map { it.first to measurer.measure(it.second, TextStyle(fontSize = 12.sp, color = fg)) }
    val pad = 8.dp.toPx()
    val dot = 8.dp.toPx()
    val w = max(titleLayout.size.width.toFloat(), (rowLayouts.maxOfOrNull { it.second.size.width } ?: 0) + dot + 6.dp.toPx()) + pad * 2
    val h = titleLayout.size.height + rowLayouts.sumOf { it.second.size.height } + pad * 2 + 2.dp.toPx()
    val left = (if (x + 12.dp.toPx() + w < area.right) x + 12.dp.toPx() else x - 12.dp.toPx() - w).coerceAtLeast(0f)
    drawRoundRect(bg, Offset(left, area.top), Size(w, h), CornerRadius(10.dp.toPx()))
    drawText(titleLayout, topLeft = Offset(left + pad, area.top + pad))
    var y = area.top + pad + titleLayout.size.height + 2.dp.toPx()
    rowLayouts.forEach { (c, l) ->
        drawCircle(c, dot / 2, Offset(left + pad + dot / 2, y + l.size.height / 2f))
        drawText(l, topLeft = Offset(left + pad + dot + 6.dp.toPx(), y))
        y += l.size.height
    }
}

private fun nearestIndex(xs: FloatArray, x: Float): Int {
    if (xs.isEmpty()) return -1
    var lo = 0
    var hi = xs.size - 1
    while (lo < hi) {
        val mid = (lo + hi) / 2
        if (xs[mid] < x) lo = mid + 1 else hi = mid
    }
    return if (lo > 0 && abs(xs[lo - 1] - x) < abs(xs[lo] - x)) lo - 1 else lo
}

/** Bar chart with optional overlay line (e.g. expected values) and trend line; tap or drag to inspect a bar. */
@Composable
fun BarChart(
    bars: List<BarDatum>,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
    overlay: List<Float?>? = null,
    overlayColor: Color = Color.Gray,
    overlayLabel: String = "",
    trend: Pair<Float, Float>? = null,
    trendColor: Color = Color.Magenta,
    valueLabel: (Float) -> String = { Fmt.num(it.toDouble(), 1) },
    yLabel: (Float) -> String = { Fmt.num(it.toDouble(), 0) },
    /** Bar drawn with an outline, e.g. the day shown in a detail view. */
    highlighted: Int = -1,
    /** Called when a bar is tapped without dragging. */
    onBarTap: ((Int) -> Unit)? = null,
) {
    val measurer = rememberTextMeasurer()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val tooltipBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val onTooltip = MaterialTheme.colorScheme.onSurface
    val grow = remember { Animatable(0f) }
    LaunchedEffect(bars) {
        grow.snapTo(0f)
        grow.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
    }
    val selected = remember { mutableIntStateOf(-1) }
    val dataMax = remember(bars, overlay) {
        max(bars.maxOfOrNull { it.value ?: 0f } ?: 0f, overlay?.maxOfOrNull { it ?: 0f } ?: 0f)
    }
    val axis = niceAxis(dataMax)
    val top = axis.max

    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(bars, onBarTap) {
                val leftPad = 40.dp.toPx()
                fun indexAt(x: Float): Int {
                    if (bars.isEmpty()) return -1
                    val w = (size.width - leftPad - 4.dp.toPx()) / bars.size
                    return ((x - leftPad) / w).toInt().coerceIn(0, bars.size - 1)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val tapped = indexAt(down.position.x)
                    selected.intValue = tapped
                    var dragged = false
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (abs(change.position.x - change.previousPosition.x) > abs(change.position.y - change.previousPosition.y)) change.consume()
                        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) dragged = true
                        selected.intValue = indexAt(change.position.x)
                    } while (change.pressed)
                    selected.intValue = -1
                    if (!dragged && tapped >= 0) onBarTap?.invoke(tapped)
                }
            }
            .drawWithCache {
                val area = ChartArea(40.dp.toPx(), 8.dp.toPx(), size.width - 4.dp.toPx(), size.height - 20.dp.toPx())
                val slot = if (bars.isEmpty()) 0f else area.width / bars.size
                val barW = slot * if (bars.size > 45) 0.86f else 0.68f
                val labelEvery = max(1, ceil(bars.size / 7f).toInt())
                val labels = bars.mapIndexedNotNull { i, b ->
                    if (i % labelEvery == 0) i to measurer.measure(b.label, axisText.copy(color = textColor)) else null
                }
                fun py(v: Float) = area.bottom - (v / top).coerceIn(0f, 1.05f) * area.height
                val overlayPath = overlay?.let { o ->
                    Path().apply {
                        var started = false
                        o.forEachIndexed { i, v ->
                            if (v == null) { started = false; return@forEachIndexed }
                            val x = area.left + slot * (i + 0.5f)
                            if (!started) moveTo(x, py(v)) else lineTo(x, py(v))
                            started = true
                        }
                    }
                }
                onDrawBehind {
                    gridAndYAxis(area, 0f, top, axis.steps, measurer, grid, textColor, yLabel)
                    labels.forEach { (i, l) ->
                        drawText(l, topLeft = Offset(area.left + slot * (i + 0.5f) - l.size.width / 2f, area.bottom + 4.dp.toPx()))
                    }
                    val sel = selected.intValue
                    bars.forEachIndexed { i, b ->
                        val v = b.value ?: return@forEachIndexed
                        val h = (v / top).coerceIn(0f, 1.05f) * area.height * grow.value
                        val x = area.left + slot * i + (slot - barW) / 2
                        val alpha = if (sel >= 0 && sel != i) 0.45f else 1f
                        drawRoundRect(b.color.copy(alpha = alpha), Offset(x, area.bottom - h), Size(barW, h), CornerRadius(min(barW / 2, 6.dp.toPx())))
                        if (i == highlighted) {
                            val pad = 2.5.dp.toPx()
                            drawRoundRect(
                                onTooltip,
                                Offset(x - pad, area.bottom - h - pad),
                                Size(barW + pad * 2, h + pad),
                                CornerRadius(min(barW / 2, 6.dp.toPx()) + pad),
                                style = Stroke(1.5.dp.toPx()),
                            )
                        }
                    }
                    overlayPath?.let {
                        drawPath(it, overlayColor, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
                    }
                    trend?.let { (slope, intercept) ->
                        val y0 = intercept
                        val y1 = intercept + slope * (bars.size - 1)
                        drawLine(trendColor, Offset(area.left + slot / 2, py(y0)), Offset(area.right - slot / 2, py(y1)), strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Round)
                    }
                    if (sel in bars.indices) {
                        val b = bars[sel]
                        val x = area.left + slot * (sel + 0.5f)
                        val rows = buildList {
                            add(b.color to (b.value?.let(valueLabel) ?: "No data"))
                            overlay?.getOrNull(sel)?.let { add(overlayColor to "$overlayLabel ${valueLabel(it)}") }
                            if (b.detail.isNotEmpty()) add(textColor to b.detail)
                        }
                        drawTooltip(measurer, b.label, rows, x, area, tooltipBg, onTooltip)
                    }
                }
            },
    )
}

@Composable
fun ScatterChart(
    points: List<Pair<Float, Float>>,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 200.dp,
    yMin: Float = 0f,
    yMax: Float? = null,
    xLabel: (Float) -> String = { Fmt.num(it.toDouble(), 0) },
    yLabel: (Float) -> String = { Fmt.num(it.toDouble(), 0) },
) {
    val measurer = rememberTextMeasurer()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(points) {
        reveal.snapTo(0f)
        reveal.animateTo(1f, tween(600))
    }
    val xAxis = remember(points) { niceAxis(points.maxOfOrNull { it.first } ?: 1f) }
    val yAxis = remember(points, yMin, yMax) { niceAxis(points.maxOfOrNull { it.second } ?: 1f, yMin, yMax) }
    val xMax = xAxis.max
    val top = yAxis.max
    Canvas(modifier.fillMaxWidth().height(height)) {
        val area = ChartArea(40.dp.toPx(), 8.dp.toPx(), size.width - 8.dp.toPx(), size.height - 20.dp.toPx())
        gridAndYAxis(area, yMin, top, yAxis.steps, measurer, grid, textColor, yLabel)
        for (i in 0..xAxis.steps) {
            val v = xMax * i / xAxis.steps
            val l = measurer.measure(xLabel(v), axisText.copy(color = textColor))
            drawText(l, topLeft = Offset(area.left + area.width * i / xAxis.steps - l.size.width / 2f, area.bottom + 4.dp.toPx()))
        }
        val r = 2.6.dp.toPx() * reveal.value
        val c = color.copy(alpha = 0.55f)
        points.forEach { (x, y) ->
            val px = area.left + x / xMax * area.width
            val py = area.bottom - ((y - yMin) / (top - yMin)).coerceIn(0f, 1f) * area.height
            drawCircle(c, r, Offset(px, py))
        }
    }
}

/** Days × time-of-day grid coloured by power. */
@Composable
fun HeatmapChart(
    rows: List<FloatArray>,
    rowLabels: List<String>,
    slotMinutes: Int,
    maxValue: Float,
    ramp: List<Color>,
    modifier: Modifier = Modifier,
    firstMinute: Int = 5 * 60,
    lastMinute: Int = 19 * 60 + 30,
) {
    val measurer = rememberTextMeasurer()
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    val firstSlot = firstMinute / slotMinutes
    val lastSlot = lastMinute / slotMinutes
    val cols = lastSlot - firstSlot
    val cellH = when {
        rows.size > 90 -> 4.dp
        rows.size > 45 -> 7.dp
        rows.size > 20 -> 12.dp
        else -> 18.dp
    }
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(rows) {
        reveal.snapTo(0f)
        reveal.animateTo(1f, tween(700))
    }
    Canvas(modifier.fillMaxWidth().height(cellH * rows.size.coerceAtLeast(1) + 22.dp)) {
        val left = 46.dp.toPx()
        val topPad = 16.dp.toPx()
        val cw = (size.width - left) / cols
        val ch = cellH.toPx()
        for (c in 0 until cols step 4) {
            val l = measurer.measure(Fmt.minutes((firstSlot + c) * slotMinutes), axisText.copy(color = textColor))
            drawText(l, topLeft = Offset(left + c * cw, 0f))
        }
        val labelEvery = max(1, ceil(12.dp.toPx() / ch).toInt())
        rows.forEachIndexed { r, row ->
            if (r % labelEvery == 0) {
                val l = measurer.measure(rowLabels[r], axisText.copy(color = textColor))
                drawText(l, topLeft = Offset(0f, topPad + r * ch + (min(ch * labelEvery, l.size.height.toFloat()) - l.size.height) / 2))
            }
            for (c in 0 until cols) {
                val v = row.getOrElse(firstSlot + c) { Float.NaN }
                val color = if (v.isNaN()) empty else rampColor(ramp, (v / maxValue) * reveal.value)
                drawRect(color, Offset(left + c * cw, topPad + r * ch), Size(cw - 1.5f, ch - 1.5f))
            }
        }
    }
}

fun rampColor(stops: List<Color>, t: Float): Color {
    val p = t.coerceIn(0f, 1f) * (stops.size - 1)
    val i = min(stops.size - 2, p.toInt())
    return lerp(stops[i], stops[i + 1], p - i)
}

/** 240° power gauge. */
@Composable
fun PowerGauge(fraction: Float, color: Color, modifier: Modifier = Modifier, stroke: Dp = 16.dp) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier) {
        val s = stroke.toPx()
        val rect = Rect(Offset(s / 2, s / 2), Size(size.width - s, size.height - s))
        drawArc(track, 150f, 240f, false, rect.topLeft, rect.size, style = Stroke(s, cap = StrokeCap.Round))
        val sweep = 240f * fraction.coerceIn(0f, 1f)
        if (sweep > 0.5f) {
            drawArc(
                Brush.sweepGradient(listOf(color.copy(alpha = 0.55f), color, color), center),
                150f,
                sweep,
                false,
                rect.topLeft,
                rect.size,
                style = Stroke(s, cap = StrokeCap.Round),
            )
        }
    }
}

package at.stefl.kinora.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.stefl.kinora.core.ticksAround
import at.stefl.kinora.shared.palette
import kotlin.math.abs

/** Points from left to right. A null is a gap, never a zero. */
class Series(val points: List<Pair<Double, Double?>>, val color: Color)

enum class Marks {
    LINE,
    BARS,
    /** Single values that belong to different days. */
    DOTS,
}

/** The numbers beside a chart, and how they are written. */
class Axis(
    val low: Double,
    val high: Double,
    val ticks: List<Double>,
    /** For a pace the small number is the good one, and belongs to the top. */
    val upsideDown: Boolean = false,
    val text: (Double) -> String,
)

/** Colours by height: [edges] are where the second and every later one begins, from low to high. */
class Bands(val edges: List<Double>, val colors: List<Color>) {
    fun of(value: Double): Color = colors[edges.count { value >= it }]

    /** The colours between [high] at the place [top] and [low] at the place [bottom]. */
    fun brush(low: Double, high: Double, top: Float, bottom: Float): Brush {
        // An edge right at the top begins above it.
        val stops = mutableListOf(0f to colors[edges.count { it < high }])
        for (i in edges.indices.reversed()) {
            if (edges[i] <= low || edges[i] >= high) continue
            val at = ((high - edges[i]) / (high - low)).toFloat()
            stops += at to colors[i + 1]
            stops += at to colors[i]
        }
        stops += 1f to of(low)
        return Brush.verticalGradient(*stops.toTypedArray(), startY = top, endY = bottom)
    }
}

/** An axis that begins and ends with a round number, and has room for all from [low] to [high]. */
fun roundAxis(
    low: Double,
    high: Double,
    smallest: Double = 0.0,
    steps: List<Double> = emptyList(),
    upsideDown: Boolean = false,
    text: (Double) -> String,
): Axis {
    val ticks = ticksAround(low, high, smallest, steps)
    return Axis(ticks.first(), ticks.last(), ticks, upsideDown, text)
}

private const val HOLD_MS = 200L

/**
 * Reads a chart where it is tapped, and along it when the finger moves. Sideways, or after holding
 * still for a moment, the finger belongs to the chart; up and down it scrolls the page. [read] gets
 * the place and the width. It is a state because the page is drawn anew with every value, which
 * must not end the drag.
 */
fun Modifier.scrub(read: State<(Float, Int) -> Unit>): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            var ours = true
            withTimeoutOrNull(HOLD_MS) {
                val moved =
                    awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                        read.value(change.position.x, size.width)
                        change.consume()
                    }
                if (moved == null) {
                    ours = false
                    // Lifted is a tap. Otherwise the page took the finger to scroll.
                    if (currentEvent.changes.any { it.id == down.id && it.changedToUp() })
                        read.value(down.position.x, size.width)
                }
            }
            if (ours) {
                currentEvent.changes
                    .firstOrNull { it.id == down.id }
                    ?.let { read.value(it.position.x, size.width) }
                drag(down.id) { change ->
                    read.value(change.position.x, size.width)
                    change.consume()
                }
            }
        }
    }

/**
 * A large chart with numbers to read. Touching it asks for the nearest point, and the page writes
 * down what it says: a label over the line would hide it. All series have the same places.
 */
@Composable
fun Chart(
    series: List<Series>,
    axis: Axis,
    below: List<Pair<Double, String>>,
    description: String,
    modifier: Modifier = Modifier,
    height: Dp = 260.dp,
    marks: Marks = Marks.LINE,
    from: Double? = null,
    to: Double? = null,
    average: Double? = null,
    usual: ClosedFloatingPointRange<Double>? = null,
    /** The running average behind single dots. */
    trend: List<Pair<Double, Double>> = emptyList(),
    chosen: Int? = null,
    marker: Int? = null,
    /** Lines and colours for the zones of the heart. */
    bands: Bands? = null,
    /** A soft area below the first line. */
    area: Boolean = series.size == 1,
    onMark: (Int) -> Unit = {},
) {
    val p = palette
    val measurer = rememberTextMeasurer()
    val style = Type.label.copy(fontSize = 14.sp, lineHeight = 17.sp, color = p.quiet)
    val edges = bands?.edges.orEmpty().filter { it > axis.low && it < axis.high }
    // Where a zone begins says more than a round number beside it.
    val ticks =
        axis.ticks.filter { tick ->
            edges.none { abs(it - tick) < (axis.high - axis.low) * 0.09 }
        } + edges
    val numbers = ticks.map { it to measurer.measure(axis.text(it), style, maxLines = 1) }
    val names = below.map { it.first to measurer.measure(it.second, style, maxLines = 1) }
    val density = LocalDensity.current
    val gutter =
        (numbers.maxOfOrNull { it.second.size.width } ?: 0) + with(density) { 10.dp.toPx() }
    val foot = (names.maxOfOrNull { it.second.size.height } ?: 0) + with(density) { 8.dp.toPx() }
    val main = series.first().points
    val first = from ?: main.firstOrNull()?.first ?: 0.0
    val last = to ?: main.lastOrNull()?.first ?: 1.0
    val length = (last - first).takeIf { it > 0 } ?: 1.0
    // Half a bar or dot needs room at both ends.
    val inset =
        with(density) {
            when (marks) {
                Marks.LINE -> 3.dp.toPx()
                else -> 11.dp.toPx()
            }
        }

    fun known(i: Int) = series.any { it.points.getOrNull(i)?.second != null }
    val read = rememberUpdatedState { x: Float, width: Int ->
        val at = first + (x - gutter - inset) / (width - gutter - 2 * inset) * length
        main.indices.filter(::known).minByOrNull { abs(main[it].first - at) }?.let(onMark)
        Unit
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = description }
            .scrub(read)
    ) {
        // The topmost number needs half its height.
        val roof = (numbers.firstOrNull()?.second?.size?.height ?: 0) / 2f + 2
        val floor = size.height - foot
        val wide = size.width - gutter - 2 * inset
        val span = (axis.high - axis.low).takeIf { it > 0 } ?: 1.0
        fun x(value: Double) = gutter + inset + ((value - first) / length).toFloat() * wide
        fun y(value: Double): Float {
            val part = ((value - axis.low) / span).coerceIn(0.0, 1.0)
            return floor - (floor - roof) * (if (axis.upsideDown) 1 - part else part).toFloat()
        }
        usual?.let {
            val a = y(it.start)
            val b = y(it.endInclusive)
            drawRoundRect(
                p.shallow.copy(alpha = if (p.dark) 0.35f else 0.28f),
                Offset(gutter, minOf(a, b)),
                Size(size.width - gutter, abs(a - b)),
                CornerRadius(6.dp.toPx()),
            )
        }
        for ((value, text) in numbers) {
            val at = y(value)
            val edge = value in edges
            drawLine(
                if (edge && bands != null) bands.of(value) else p.quiet.copy(alpha = 0.18f),
                Offset(gutter, at),
                Offset(size.width, at),
                (if (edge) 1.5.dp else 1.dp).toPx(),
            )
            drawText(
                text,
                topLeft =
                    Offset(gutter - 10.dp.toPx() - text.size.width, at - text.size.height / 2f),
            )
        }
        var until = Float.NEGATIVE_INFINITY
        for ((value, text) in names) {
            val left =
                (x(value) - text.size.width / 2f).coerceIn(gutter, size.width - text.size.width)
            if (left < until) continue
            drawText(text, topLeft = Offset(left, floor + 8.dp.toPx()))
            until = left + text.size.width + 10.dp.toPx()
        }
        average?.let {
            drawLine(
                p.quiet,
                Offset(gutter, y(it)),
                Offset(size.width, y(it)),
                1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())),
            )
        }
        when (marks) {
            Marks.LINE ->
                for ((i, one) in series.withIndex()) line(
                    one.points.map { (at, v) -> v?.let { Offset(x(at), y(it)) } },
                    one.color,
                    if (area && i == 0) floor else null,
                    bands?.brush(axis.low, axis.high, roof, floor),
                )
            Marks.BARS -> {
                val slot = wide / maxOf(1.0, length / smallestStep(main)).toFloat()
                val width = (slot * 0.72f).coerceIn(2.dp.toPx(), 22.dp.toPx())
                main.forEachIndexed { i, (at, v) ->
                    if (v == null || v <= 0) return@forEachIndexed
                    val round = CornerRadius(minOf(4.dp.toPx(), width / 2))
                    val top = minOf(y(v), floor - 2.dp.toPx())
                    val bar =
                        Path().apply {
                            addRoundRect(
                                RoundRect(
                                    Rect(x(at) - width / 2, top, x(at) + width / 2, floor),
                                    topLeft = round,
                                    topRight = round,
                                )
                            )
                        }
                    val color = if (i == chosen) p.sun else series.first().color
                    drawPath(bar, if (marker == null || marker == i) color else color.copy(0.45f))
                }
            }
            Marks.DOTS -> {
                if (trend.size > 1)
                    line(trend.map { (at, v) -> Offset(x(at), y(v)) }, series.first().color, null)
                main.forEachIndexed { i, (at, v) ->
                    if (v == null || i == chosen) return@forEachIndexed
                    drawCircle(
                        series.first().color.copy(alpha = if (trend.size > 1) 0.4f else 0.75f),
                        (if (main.size > 100) 2.5.dp else 4.5.dp).toPx(),
                        Offset(x(at), y(v)),
                    )
                }
                val now = chosen?.let { main.getOrNull(it) }
                now?.second?.let { dot(Offset(x(now.first), y(it)), p.sun, p.card) }
            }
        }
        val at = marker?.takeIf(::known)?.let { main.getOrNull(it) }
        if (at != null) {
            drawLine(
                p.text.copy(alpha = 0.5f),
                Offset(x(at.first), roof),
                Offset(x(at.first), floor),
                1.dp.toPx(),
            )
            if (marks != Marks.BARS)
                for (one in series) one.points.getOrNull(marker)?.second?.let {
                    dot(
                        Offset(x(at.first), y(it)),
                        if (marker == chosen) p.sun
                        else bands?.of(one.points[marker].second ?: 0.0) ?: one.color,
                        p.card,
                    )
                }
        }
    }
}

private fun smallestStep(points: List<Pair<Double, Double?>>): Double =
    points.zipWithNext { a, b -> b.first - a.first }.filter { it > 0 }.minOrNull() ?: 1.0

private fun DrawScope.dot(at: Offset, color: Color, ring: Color) {
    drawCircle(ring, 9.dp.toPx(), at)
    drawCircle(color, 6.5.dp.toPx(), at)
}

/** Gaps stay open. With a [floor] there is a soft area below. */
private fun DrawScope.line(
    points: List<Offset?>,
    color: Color,
    floor: Float?,
    bands: Brush? = null,
) {
    val ink = bands ?: SolidColor(color)
    // An area below many short pieces would only be stripes.
    val pieces = points.indices.count { points[it] != null && (it == 0 || points[it - 1] == null) }
    val filled = floor.takeIf { points.count { it != null } >= 40 * pieces || pieces == 1 }
    var run = mutableListOf<Offset>()
    fun finish() {
        // Two or three values between gaps are no line yet, only a stroke that says nothing.
        if (run.size in 1..3 && pieces > 1) for (at in run) drawCircle(ink, 3.dp.toPx(), at)
        else if (run.size > 1) {
            val line = smooth(run)
            if (filled != null) {
                val area =
                    Path().apply {
                        addPath(line)
                        lineTo(run.last().x, filled)
                        lineTo(run.first().x, filled)
                        close()
                    }
                if (bands != null) drawPath(area, bands, alpha = 0.16f)
                else
                    drawPath(
                        area,
                        Brush.verticalGradient(
                            listOf(color.copy(alpha = 0.22f), color.copy(alpha = 0.02f)),
                            endY = filled,
                        ),
                    )
            }
            drawPath(
                line,
                ink,
                style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        } else if (run.size == 1) drawCircle(ink, 3.dp.toPx(), run.first())
        run = mutableListOf()
    }
    for (point in points) if (point == null) finish() else run += point
    finish()
}

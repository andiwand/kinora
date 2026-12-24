package at.stefl.kinora.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.Personal
import at.stefl.kinora.core.WorkoutResult
import at.stefl.kinora.core.axis
import at.stefl.kinora.core.personal
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.WorkoutRow
import at.stefl.kinora.shared.palette
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

/** The metrics this workout knows enough about. */
fun metricsOf(row: WorkoutRow, result: WorkoutResult): List<Metric> =
    Metric.of(row.kind).filter { metric ->
        result.moments.count { metric.of(it) != null } > 10
    }

/** "6 s faster than usual", or that it is as always. */
@Composable
private fun compared(metric: Metric, value: Double, usual: Personal): String {
    val difference = value - usual.average
    val small = abs(difference) < abs(usual.average) * 0.01 || metric.difference(difference) == "0"
    return when {
        small -> stringResource(R.string.as_usual)
        metric == Metric.PACE || metric == Metric.SPEED ->
            stringResource(
                if ((difference < 0) == (metric == Metric.PACE)) R.string.faster_than_usual
                else R.string.slower_than_usual,
                metric.difference(difference),
            )
        else ->
            stringResource(
                if (difference > 0) R.string.more_than_usual else R.string.less_than_usual,
                metric.difference(difference),
            )
    }
}

/** This workout beside the ones before: each value, what is usual, and where it lies. */
@Composable
fun BesideUsual(row: WorkoutRow, before: List<WorkoutRow>, open: (Metric) -> Unit) {
    val known =
        Metric.of(row.kind).mapNotNull { metric ->
            val value = metric.of(row) ?: return@mapNotNull null
            val usual = personal(before.mapNotNull(metric::of)) ?: return@mapNotNull null
            Triple(metric, value, usual)
        }
    if (known.isEmpty()) return
    Card(Modifier.fillMaxWidth()) {
        CardTitle(stringResource(R.string.beside_usual))
        Quiet(stringResource(R.string.beside_usual_hint))
        for ((metric, value, usual) in known) Column(
            Modifier.fillMaxWidth().clickable { open(metric) }.padding(vertical = 10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(titleOf(metric))
                    Quiet(compared(metric, value, usual))
                }
                Number(metric.text(value), stringResource(metric.unit), small = true)
            }
            Place(metric, value, usual, Modifier.padding(top = 8.dp))
        }
    }
}

/** For a whole workout the elevation is what was climbed. */
@Composable
private fun titleOf(metric: Metric) =
    stringResource(if (metric == Metric.ELEVATION) R.string.climbed_title else metric.title)

/** The usual range as a band, the average as a line in it, and this workout as a point. */
@Composable
private fun Place(metric: Metric, value: Double, usual: Personal, modifier: Modifier = Modifier) {
    val p = palette
    val color = metric.color
    Canvas(modifier.fillMaxWidth().height(20.dp).clearAndSetSemantics {}) {
        val reach =
            maxOf(usual.high - usual.average, usual.average - usual.low, abs(value - usual.average))
                .coerceAtLeast(usual.average * 0.02) * 1.25
        val edge = 9.dp.toPx()
        fun x(v: Double): Float {
            val part = ((v - usual.average) / reach / 2 + 0.5).toFloat()
            return edge + (if (metric.upsideDown) 1 - part else part) * (size.width - 2 * edge)
        }
        val high = 8.dp.toPx()
        fun bar(from: Float, to: Float, color: androidx.compose.ui.graphics.Color) =
            drawRoundRect(
                color,
                Offset(from, center.y - high / 2),
                Size(to - from, high),
                CornerRadius(high / 2),
            )
        bar(0f, size.width, p.pale)
        val a = x(usual.low)
        val b = x(usual.high)
        bar(minOf(a, b), maxOf(a, b, minOf(a, b) + high), color.copy(alpha = 0.32f))
        drawLine(
            p.quiet,
            Offset(x(usual.average), center.y - 8.dp.toPx()),
            Offset(x(usual.average), center.y + 8.dp.toPx()),
            2.dp.toPx(),
        )
        drawCircle(p.card, 9.dp.toPx(), Offset(x(value), center.y))
        drawCircle(p.sun, 6.5.dp.toPx(), Offset(x(value), center.y))
    }
}

/** One curve of a workout, large, and the same value in the workouts before. */
@Composable
fun MetricScreen(library: Library, id: String, metric: Metric, onBack: () -> Unit) {
    val row by remember(id) { library.store.watchWorkout(id) }.collectAsState(null)
    val result by produceState<WorkoutResult?>(null, id) { value = library.result(id) }
    val before by
        produceState(emptyList<WorkoutRow>(), row) {
            value = row?.let { library.before(it) }.orEmpty()
        }
    val workout = row
    Page(stringResource(metric.title), onBack) {
        val now = result
        if (workout == null || now == null) return@Page
        val whole = metric.of(workout)
        val usual = personal(before.mapNotNull(metric::of))
        Column(Modifier.padding(horizontal = 12.dp)) {
            Quiet(
                titleOf(workout) +
                    ", " +
                    dateOf(workout.startedAt).let {
                        it.format(DateTimeFormatter.ofPattern(patternOf("d MMMM", it)))
                    }
            )
            if (whole != null) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(metric.text(whole), style = Type.hero)
                    Quiet(
                        stringResource(
                            if (metric == Metric.ELEVATION) R.string.metres_climbed else metric.unit
                        ),
                        Modifier.padding(start = 8.dp, bottom = 14.dp),
                    )
                }
                if (usual != null) Text(compared(metric, whole, usual), style = Type.title)
            }
        }
        Along(now, metric, whole.takeIf { metric != Metric.ELEVATION })
        if (whole != null && usual != null) Before(workout, before, metric, usual)
        Card(Modifier.fillMaxWidth()) {
            Quiet(stringResource(metric.what))
        }
    }
}

/** The curve along the way, or along the time when there is no way. */
@Composable
private fun Along(result: WorkoutResult, metric: Metric, average: Double?) {
    var marker by rememberSaveable { mutableStateOf<Int?>(null) }
    val byWay = result.distance > 200
    val points =
        remember(result, metric) {
            result.moments.map { m ->
                (if (byWay) m.distance / 1000 else m.timeMs / 60_000.0) to metric.of(m)
            }
        }
    val values = points.mapNotNull { it.second }
    if (values.size < 2) return
    Card(Modifier.fillMaxWidth()) {
        val at = marker?.let { points.getOrNull(it) }
        val value = at?.second
        val moment = marker?.let { result.moments.getOrNull(it) }
        if (value == null || moment == null) CardTitle(stringResource(R.string.on_the_way))
        else
            CardTitle(
                "${metric.text(value)} ${stringResource(metric.unit)}",
                if (byWay) stringResource(R.string.at_km, Format.kilometres(moment.distance))
                else Format.clock(moment.timeMs),
            )
        val last = points.last().first
        val ticks = axis(0.0, last, steps = if (byWay) emptyList() else TIME_STEPS)
        Chart(
            listOf(Series(points, metric.color)),
            remember(points) { metric.axisOf(values, wide = false) },
            ticks.map {
                it to
                    if (byWay) stringResource(R.string.km_value, plain(it))
                    else stringResource(R.string.minutes_short, it.roundToInt())
            },
            stringResource(
                R.string.chart_from_to,
                stringResource(metric.title),
                metric.text(values.min()),
                metric.text(values.max()),
            ),
            Modifier.padding(top = 10.dp),
            average = average,
            marker = marker,
        ) {
            marker = it
        }
        Quiet(
            stringResource(if (marker == null) R.string.touch_hint else R.string.dashed_average),
            Modifier.padding(top = 8.dp),
        )
    }
}

private val TIME_STEPS = listOf(1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0)

/** 1, 2.5: without zeros nobody needs. */
fun plain(value: Double): String =
    if (abs(value - value.roundToInt()) < 0.01) "${value.roundToInt()}"
    else Format.decimal(value, 1)

@Composable
private fun Before(row: WorkoutRow, before: List<WorkoutRow>, metric: Metric, usual: Personal) {
    val all =
        remember(row, before) {
            (before + row).filter { metric.of(it) != null }.sortedBy { it.startedAt }
        }
    var marker by rememberSaveable { mutableStateOf<Int?>(null) }
    val points = all.mapIndexed { i, w -> i.toDouble() to metric.of(w) }
    val format = DateTimeFormatter.ofPattern("d MMM")
    Card(Modifier.fillMaxWidth()) {
        val at = marker?.let { all.getOrNull(it) }
        CardTitle(
            if (at == null) stringResource(R.string.workouts_before)
            else "${metric.text(metric.of(at)!!)} ${stringResource(metric.unit)}",
            if (at == null) stringResource(R.string.average_of, metric.text(usual.average))
            else dateOf(at.startedAt).format(format),
        )
        Chart(
            listOf(Series(points, metric.color)),
            remember(points) {
                metric.axisOf(points.mapNotNull { it.second }).let { axis ->
                    // Here the elevation is what was climbed, and begins at zero.
                    if (metric == Metric.ELEVATION)
                        Axis(0.0, axis.high, axis(0.0, axis.high), text = metric::text)
                    else axis
                }
            },
            listOf(0, all.size / 2, all.lastIndex).distinct().map {
                it.toDouble() to dateOf(all[it].startedAt).format(format)
            },
            stringResource(
                R.string.chart_from_to,
                stringResource(metric.title),
                metric.text(usual.low),
                metric.text(usual.high),
            ),
            Modifier.padding(top = 10.dp),
            height = 200.dp,
            marks = Marks.DOTS,
            average = usual.average,
            usual = usual.low..usual.high,
            chosen = all.indexOfFirst { it.id == row.id },
            marker = marker,
        ) {
            marker = it
        }
        Quiet(stringResource(R.string.before_hint), Modifier.padding(top = 8.dp))
    }
}

package at.stefl.kinora.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.Dated
import at.stefl.kinora.core.Gather
import at.stefl.kinora.core.Per
import at.stefl.kinora.core.Period
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.change
import at.stefl.kinora.core.periods
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Palette
import at.stefl.kinora.shared.WorkoutRow
import at.stefl.kinora.shared.label
import at.stefl.kinora.shared.palette
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Span(val title: Int, val step: Per, val days: Long, val last: Int) {
    MONTHS_3(R.string.months_3, Per.WEEK, 91, R.string.last_3_months),
    YEAR(R.string.year, Per.MONTH, 365, R.string.last_12_months),
    ALL(R.string.all_time, Per.MONTH, 365, R.string.last_12_months);

    /** Whole weeks and months, so that the first one isn't smaller than it was. */
    fun from(today: LocalDate): LocalDate =
        when (this) {
            MONTHS_3 -> Per.WEEK.of(today).minusWeeks(12)
            YEAR -> Per.MONTH.of(today).minusMonths(11)
            ALL -> LocalDate.MIN
        }
}

/** One thing a sport is followed by: a [metric] of its workouts, or without one a plain total. */
private class Followed(
    val title: Int,
    val unit: Int,
    val metric: Metric?,
    val gather: Gather,
    val color: (Palette) -> Color,
    val text: (Double) -> String,
    val of: (WorkoutRow) -> Dated,
)

/** Large totals need no decimals. */
private fun total(value: Double) =
    if (value < 100) Format.decimal(value, 1) else Format.count(value.roundToInt())

private fun followed(metric: Metric): Followed {
    val climbed = metric == Metric.ELEVATION
    return Followed(
        if (climbed) R.string.climbed_title else metric.title,
        metric.unit,
        metric,
        if (climbed) Gather.TOTAL else Gather.AVERAGE,
        metric::color,
        if (climbed) { value -> Format.count(value.roundToInt()) } else metric::text,
    ) { row ->
        val weight =
            when (metric) {
                // Seconds per kilometre add up by the way, everything else by the time.
                Metric.PACE -> row.metres
                Metric.SPEED -> row.measuredMs.toDouble()
                else -> row.movingMs.toDouble()
            }
        Dated(dateOf(row.startedAt), metric.comparable(row), weight)
    }
}

private val DISTANCE =
    Followed(R.string.distance_title, R.string.km, null, Gather.TOTAL, { it.lake }, ::total) { row
        ->
        Dated(dateOf(row.startedAt), (row.metres / 1000).takeIf { it > 0 })
    }

private val TIME =
    Followed(R.string.time_title, R.string.hours, null, Gather.TOTAL, { it.lake }, ::total) { row ->
        Dated(dateOf(row.startedAt), row.movingMs / 3_600_000.0)
    }

/** What is known about these workouts of one sport, the most important first. */
private fun followedIn(sport: Sport, rows: List<WorkoutRow>): List<Followed> {
    val moving = rows.any { it.metres > 0 }
    val metrics =
        if (!moving) listOf(Metric.HEART)
        else if (sport.onFoot)
            listOf(
                Metric.PACE,
                Metric.HEART,
                Metric.STEP_LENGTH,
                Metric.CADENCE,
                Metric.BOUNCE,
                Metric.CONTACT,
                Metric.ELEVATION,
            )
        else listOf(Metric.SPEED, Metric.HEART, Metric.ELEVATION)
    val known =
        metrics.filter { metric -> rows.any { metric.comparable(it) != null } }.map(::followed)
    return if (moving) known.take(1) + DISTANCE + known.drop(1) else listOf(TIME) + known
}

/** Running first, because its numbers say the most, else what is done most. */
private fun firstSport(rows: List<WorkoutRow>): Sport? {
    val counts = rows.groupingBy { it.kind }.eachCount()
    return Sport.RUN.takeIf { (counts[it] ?: 0) >= 3 } ?: counts.maxByOrNull { it.value }?.key
}

/** The way to the long trends, with the last twelve months of the main sport. */
@Composable
fun ProgressCard(rows: List<WorkoutRow>, onClick: () -> Unit) {
    val today = today()
    val sport = remember(rows) { firstSport(rows) } ?: return
    val speeds =
        remember(rows, sport, today) {
            val from = Span.YEAR.from(today)
            val own =
                rows
                    .filter { it.kind == sport && !dateOf(it.startedAt).isBefore(from) }
                    .map { Dated(dateOf(it.startedAt), it.steadySpeed, it.measuredMs.toDouble()) }
            periods(own, Per.MONTH, Gather.AVERAGE, today).mapNotNull { it.value }
        }
    Card(Modifier.fillMaxWidth(), onClick) {
        CardTitle(
            stringResource(R.string.months_years),
            if (speeds.size > 1) stringResource(sport.label) else "",
        )
        if (speeds.size > 1) Spark(speeds, palette.lake, Modifier.padding(top = 12.dp))
        Quiet(stringResource(R.string.months_years_hint), Modifier.padding(top = 8.dp))
    }
}

/** How a sport changes over the months and years. */
@Composable
fun ProgressScreen(library: Library, onBack: () -> Unit) {
    val workouts by remember { library.store.watchWorkouts() }.collectKept(null)
    var chosen by rememberSaveable { mutableStateOf<Sport?>(null) }
    var span by rememberSaveable { mutableStateOf(Span.YEAR) }
    val today = today()
    Page(stringResource(R.string.months_years), onBack) {
        val all = workouts ?: return@Page
        val sports = remember(all) { Sport.entries.filter { s -> all.any { it.kind == s } } }
        val sport = chosen?.takeIf { it in sports } ?: remember(all) { firstSport(all) }
        if (sport == null) {
            Empty(
                stringResource(R.string.nothing_here),
                stringResource(R.string.months_years_none),
            )
            return@Page
        }
        if (sports.size > 1)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                Arrangement.spacedBy(8.dp),
            ) {
                for (one in sports) Pill(
                    stringResource(one.label),
                    Modifier.semantics { selected = one == sport },
                    strong = one == sport,
                ) {
                    chosen = one
                }
            }
        Choices(Span.entries.map { stringResource(it.title) }, span.ordinal) {
            span = Span.entries[it]
        }
        val rows = remember(all, sport) { all.filter { it.kind == sport } }
        val from = span.from(today)
        val shown = remember(rows, from) { rows.filter { !dateOf(it.startedAt).isBefore(from) } }
        if (shown.isEmpty()) {
            Empty(
                stringResource(R.string.nothing_here),
                stringResource(R.string.months_years_none),
            )
            return@Page
        }
        // One place for all charts: what was the heart like in the month with the best pace?
        var marker by remember(sport, span) { mutableStateOf<Int?>(null) }
        for (one in remember(shown, sport) { followedIn(sport, shown) }) FollowedCard(
            one,
            rows,
            shown,
            span,
            today,
            marker,
        ) {
            marker = it
        }
        Card(Modifier.fillMaxWidth()) {
            Quiet(
                stringResource(
                    if (span.step == Per.WEEK) R.string.each_week else R.string.each_month
                )
            )
            Quiet(stringResource(R.string.long_runs_count), Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun FollowedCard(
    followed: Followed,
    rows: List<WorkoutRow>,
    shown: List<WorkoutRow>,
    span: Span,
    today: LocalDate,
    marker: Int?,
    onMark: (Int) -> Unit,
) {
    val all =
        remember(followed, shown, span, today) {
            periods(shown.map(followed.of), span.step, followed.gather, today)
        }
    val values = all.mapNotNull { it.value }
    if (values.isEmpty()) return
    val change =
        remember(followed, rows, span, today) {
            change(rows.map(followed.of), followed.gather, span.days, today)
        }
    val at = marker?.let { all.getOrNull(it) }
    Card(Modifier.fillMaxWidth()) {
        CardTitle(
            stringResource(followed.title),
            if (at == null) stringResource(span.last) else nameOf(at, span.step),
        )
        val value = if (at == null) change?.now else at.value
        Number(
            value?.let(followed.text) ?: Format.NONE,
            if (value == null) "" else stringResource(followed.unit),
        )
        if (at != null) Quiet(stringResource(R.string.workout_count, at.count))
        else change?.before?.let { Quiet(compared(followed, change.now, it, span)) }
        val bars = followed.gather == Gather.TOTAL
        // What was first measured years later needs no empty years before.
        val begin = all.first { it.value != null }.start
        val suffix = followed.metric?.suffix.orEmpty()
        Chart(
            listOf(
                Series(
                    all.map { it.start.toEpochDay().toDouble() to it.value },
                    followed.color(palette),
                )
            ),
            remember(followed, values, suffix) {
                val metric = followed.metric
                if (bars || metric == null) {
                    roundAxis(0.0, values.max().coerceAtLeast(1.0), 0.1) {
                        if (it < 10) plain(it) else Format.count(it.roundToInt())
                    }
                } else metric.axisOf(values, suffix = suffix)
            },
            datesBelow(begin, all.last().start),
            stringResource(
                R.string.chart_from_to,
                stringResource(followed.title),
                followed.text(values.min()),
                followed.text(values.max()),
            ),
            Modifier.padding(top = 10.dp),
            height = 180.dp,
            marks = if (bars) Marks.BARS else Marks.LINE,
            from = begin.toEpochDay().toDouble(),
            chosen = all.lastIndex.takeIf { bars },
            marker = marker,
            onMark = onMark,
        )
    }
}

@Composable
private fun nameOf(period: Period, step: Per): String =
    if (step == Per.MONTH) period.start.format(MONTH_YEAR)
    else stringResource(R.string.week_from, period.start.format(DAY))

/** "12 s faster than in the 12 months before". */
@Composable
private fun compared(followed: Followed, now: Double, before: Double, span: Span): String {
    val difference = now - before
    val metric = followed.metric
    val size =
        if (metric == null || followed.gather == Gather.TOTAL)
            followed.text(abs(difference)) + Typography.nbsp + stringResource(followed.unit)
        else metric.difference(difference) + if (metric == Metric.PACE) "" else metric.suffix
    val quarter = span == Span.MONTHS_3
    if (abs(difference) < abs(before) * 0.005 || size.none { it in '1'..'9' })
        return stringResource(if (quarter) R.string.same_as_3 else R.string.same_as_12)
    val more = difference > 0
    val text =
        if (metric == Metric.PACE || metric == Metric.SPEED) {
            if (more == (metric == Metric.SPEED))
                if (quarter) R.string.faster_than_3 else R.string.faster_than_12
            else if (quarter) R.string.slower_than_3 else R.string.slower_than_12
        } else if (more) if (quarter) R.string.more_than_3 else R.string.more_than_12
        else if (quarter) R.string.less_than_3 else R.string.less_than_12
    return stringResource(text, size)
}

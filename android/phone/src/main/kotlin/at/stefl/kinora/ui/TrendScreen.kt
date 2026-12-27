package at.stefl.kinora.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.Dated
import at.stefl.kinora.core.DayResult
import at.stefl.kinora.core.Gather
import at.stefl.kinora.core.Per
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.periods
import at.stefl.kinora.core.personal
import at.stefl.kinora.shared.BodyKind
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.Palette
import at.stefl.kinora.shared.SettingsData
import at.stefl.kinora.shared.palette
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Everything Kinora follows from day to day. */
enum class Trend(val title: Int, val unit: Int, val what: Int, val marks: Marks = Marks.DOTS) {
    READINESS(R.string.readiness, R.string.of_hundred, R.string.what_readiness),
    RESTING(R.string.resting_heart, R.string.bpm, R.string.what_resting),
    VARIABILITY(R.string.variability, R.string.ms, R.string.what_variability),
    SLEEP(R.string.tab_sleep, R.string.hours, R.string.what_sleep, Marks.BARS),
    HIGHEST(R.string.highest_heart, R.string.bpm, R.string.what_highest),
    WEIGHT(R.string.weight, R.string.kg, R.string.what_weight),
    FAT(R.string.body_fat_title, R.string.percent, R.string.what_fat),
    BREATHING(R.string.breathing, R.string.per_minute, R.string.what_breathing),
    OXYGEN(R.string.oxygen, R.string.percent, R.string.what_oxygen),
    SKIN(R.string.skin, R.string.celsius, R.string.what_skin),
    RAISED(R.string.raised, R.string.min, R.string.what_raised, Marks.BARS),
    STRESS(R.string.stress, R.string.min, R.string.what_stress, Marks.BARS),
    STEPS(R.string.steps_title, R.string.steps, R.string.what_steps, Marks.BARS),
    MOVING(R.string.moving_title, R.string.min, R.string.what_moving, Marks.BARS),
    FLOORS(R.string.floors_title, R.string.floors, R.string.what_floors, Marks.BARS),
    ENERGY(R.string.burned, R.string.kcal, R.string.what_energy, Marks.BARS),
    EATEN(R.string.eaten_title, R.string.kcal, R.string.what_eaten, Marks.BARS),
    WEEKS(R.string.week_distance, R.string.km, R.string.what_weeks, Marks.BARS);

    fun color(p: Palette): Color =
        when (this) {
            RESTING,
            HIGHEST,
            RAISED,
            STRESS -> p.heart
            SKIN -> p.sun
            VARIABILITY,
            SLEEP -> p.dusk
            WEIGHT,
            FAT,
            EATEN -> p.moss
            ENERGY -> p.sun
            else -> p.lake
        }

    fun text(value: Double): String =
        when (this) {
            WEIGHT,
            FAT,
            BREATHING,
            OXYGEN,
            SKIN,
            WEEKS -> Format.decimal(value, 1)
            SLEEP -> Format.hours((value * 60).toLong()).let { (h, m) -> "$h:${"%02d".format(m)}" }
            else -> Format.count(value.roundToInt())
        }

    fun goal(settings: SettingsData): Double? =
        when (this) {
            SLEEP -> settings.sleepGoalMinutes / 60.0
            STEPS -> settings.stepGoal.toDouble()
            MOVING -> settings.movingGoal.toDouble()
            FLOORS -> settings.floorGoal.toDouble()
            WEEKS -> settings.weekGoalKm.toDouble()
            else -> null
        }

    /**
     * One value for a day, oldest first. Days nobody measured are missing. The distance is the one
     * exception: it comes by [step].
     */
    fun values(
        library: Library,
        from: LocalDate,
        step: Per = Per.WEEK,
    ): Flow<List<Pair<LocalDate, Double>>> {
        val store = library.store
        fun body(kind: BodyKind) =
            store.watchBody(kind.name, 20_000).map { rows ->
                // The last one of a day.
                rows.reversed().associate { dateOf(it.time) to it.value }.toList()
            }
        fun days(value: (DayResult) -> Double?) =
            library.history(from).map { all ->
                all.mapNotNull { (date, day) -> value(day)?.let { date to it } }
            }
        val all =
            when (this) {
                READINESS ->
                    library.watchReadiness(from).map { all ->
                        all.toSortedMap().mapNotNull { (date, one) ->
                            one.score?.let { date to it.toDouble() }
                        }
                    }
                RESTING -> body(BodyKind.RESTING_HEART_RATE)
                VARIABILITY -> body(BodyKind.VARIABILITY)
                WEIGHT -> body(BodyKind.WEIGHT)
                FAT -> body(BodyKind.BODY_FAT)
                BREATHING -> body(BodyKind.BREATHING)
                OXYGEN -> body(BodyKind.OXYGEN)
                SKIN -> body(BodyKind.SKIN_TEMPERATURE)
                RAISED -> body(BodyKind.RAISED_HEART)
                STRESS ->
                    store.watchBody(BodyKind.STRESS.name, 20_000).map { rows ->
                        rows
                            .groupBy { dateOf(it.time) }
                            .toSortedMap()
                            .map { (date, own) -> date to own.sumOf { it.value } }
                    }
                SLEEP ->
                    store.watchNights(20_000).map { rows ->
                        rows.reversed().map {
                            LocalDate.ofEpochDay(it.day) to it.toNight().asleep / 60.0
                        }
                    }
                HIGHEST ->
                    store.watchWorkouts().map { rows ->
                        rows
                            .filter { it.highestHeartRate != null }
                            .groupBy { dateOf(it.startedAt) }
                            .map { (date, own) ->
                                date to own.maxOf { it.highestHeartRate!! }.toDouble()
                            }
                            .sortedBy { it.first }
                    }
                EATEN ->
                    store.watchFood(from.toEpochDay(), Long.MAX_VALUE).map { rows ->
                        rows
                            .groupBy { it.day }
                            .toSortedMap()
                            .map { (day, own) ->
                                LocalDate.ofEpochDay(day) to own.sumOf { it.kcal }
                            }
                    }
                WEEKS ->
                    store.watchWorkouts().map { rows ->
                        val own =
                            rows
                                .filter { it.kind != Sport.STRENGTH }
                                .map { Dated(dateOf(it.startedAt), it.metres / 1000) }
                        // A week without a workout is a real zero.
                        periods(own, step, Gather.TOTAL, LocalDate.now()).map {
                            it.start to (it.value ?: 0.0)
                        }
                    }
                STEPS -> days { it.steps.toDouble() }
                MOVING -> days { it.movingMinutes.toDouble() }
                FLOORS -> days { it.floors.toDouble() }
                ENERGY -> days { it.energy }
            }
        return all.map { rows -> rows.filter { !it.first.isBefore(from) } }
    }
}

/** Days that reach back before anything was measured. */
internal const val ALL_DAYS = 18_262

private val RANGES =
    listOf(
        R.string.month to 30,
        R.string.months_3 to 91,
        R.string.year to 365,
        R.string.all_time to ALL_DAYS,
    )

@Composable
fun TrendScreen(library: Library, trend: Trend, onBack: () -> Unit) {
    val settings by library.settings.data.collectAsState()
    // A week is a point, so a month would be four of them.
    var days by rememberSaveable { mutableIntStateOf(if (trend == Trend.WEEKS) 91 else 30) }
    val today = today()
    val from = today.minusDays(days - 1L)
    // Years of single days are a cloud. By months they are a line.
    val months = days == ALL_DAYS
    val points by
        remember(trend, from) {
                trend.values(library, from, if (months) Per.MONTH else Per.WEEK)
            }
            .collectKept(null)
    var marker by remember(trend, days) { mutableStateOf<Int?>(null) }
    var weighing by rememberSaveable { mutableStateOf(false) }
    // Today isn't over, so it says nothing about the average or the lowest day.
    val growing = trend.marks == Marks.BARS && trend != Trend.SLEEP
    val single = points?.let { all ->
        if (months && growing && trend != Trend.WEEKS && all.size > 1)
            all.filter { it.first != today }
        else all
    }
    val known = remember(single, months) { if (months) single?.let(trend::byMonth) else single }
    val title = if (months && trend == Trend.WEEKS) R.string.month_distance else trend.title
    Page(stringResource(title), onBack) {
        Choices(
            RANGES.map { stringResource(it.first) },
            RANGES.indexOfFirst { it.second == days },
        ) {
            days = RANGES[it].second
        }
        if (single == null || known == null) return@Page
        if (known.isEmpty())
            Empty(stringResource(R.string.nothing_here), stringResource(trend.what))
        else {
            Card(Modifier.fillMaxWidth()) {
                val at = known.getOrNull(marker ?: known.lastIndex) ?: known.last()
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                    Number(trend.text(at.second), stringResource(trend.unit))
                    Quiet(
                        if (months) at.first.format(MONTH_YEAR)
                        else if (trend == Trend.WEEKS)
                            stringResource(R.string.week_from, at.first.format(DAY))
                        else at.first.format(if (days > 91) DAY_YEAR else WEEKDAY),
                        Modifier.padding(bottom = 3.dp),
                    )
                }
                TrendChart(trend, known, from, today, settings, months, marker) { marker = it }
                Quiet(stringResource(R.string.touch_hint), Modifier.padding(top = 8.dp))
            }
            val open =
                when {
                    trend != Trend.WEEKS -> today
                    months -> Per.MONTH.of(today)
                    else -> mondayOf(today)
                }
            // The days of a month were looked at before.
            val whole = months && trend != Trend.WEEKS
            val values =
                known
                    .filter { !growing || whole || it.first != open }
                    .ifEmpty { known }
                    .map { it.second }
            val average =
                if (whole && trend != Trend.HIGHEST) single.map { it.second }.average()
                else values.average()
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Fact(trend.text(average), stringResource(R.string.average))
                    Fact(trend.text(values.min()), stringResource(R.string.lowest))
                    Fact(trend.text(values.max()), stringResource(R.string.highest))
                }
            }
            Card(Modifier.fillMaxWidth()) { Quiet(stringResource(trend.what)) }
        }
        if (trend == Trend.WEIGHT)
            Pill(stringResource(R.string.weigh), Modifier.fillMaxWidth(), strong = true) {
                weighing = true
            }
    }
    if (weighing) {
        val last by remember {
            library.store.watchBody(BodyKind.WEIGHT.name, 1)
        }
            .collectKept(emptyList())
        WeighDialog(library, last.firstOrNull()) { weighing = false }
    }
}

internal val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")

/** A pattern for a day, which says the year when it isn't this one. */
internal fun patternOf(day: String, date: LocalDate): String =
    if (date.year == LocalDate.now().year) day else "$day yyyy"

/** One value for each month, named by its first day. Months nobody measured are missing. */
private fun Trend.byMonth(days: List<Pair<LocalDate, Double>>): List<Pair<LocalDate, Double>> {
    // They are totals of a month already.
    if (this == Trend.WEEKS) return days
    val gather = if (this == Trend.HIGHEST) Gather.HIGHEST else Gather.AVERAGE
    val last = days.lastOrNull()?.first ?: return emptyList()
    return periods(days.map { Dated(it.first, it.second) }, Per.MONTH, gather, last).mapNotNull {
        period ->
        period.value?.let { period.start to it }
    }
}

/** The dates below a chart: years when there are enough of them, else four places. */
internal fun datesBelow(from: LocalDate, to: LocalDate): List<Pair<Double, String>> {
    val length = to.toEpochDay() - from.toEpochDay()
    if (length > 3 * 365) {
        val years = (from.year + 1)..to.year
        val every = (years.count() + 4) / 5
        return years
            .filter { (to.year - it) % every == 0 }
            .map { LocalDate.of(it, 1, 1).toEpochDay().toDouble() to "$it" }
    }
    val format =
        when {
            length > 400 -> DateTimeFormatter.ofPattern("MMM yyyy")
            length > 180 -> DateTimeFormatter.ofPattern("MMM")
            else -> DAY
        }
    return (0..3).map {
        val date = from.plusDays(length * it / 3)
        date.toEpochDay().toDouble() to date.format(format)
    }
}

internal val MONTH_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("LLLL yyyy")
private val WEEKDAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM")
private val DAY_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")

@Composable
fun Fact(value: String, label: String) = Column {
    Text(value, style = Type.numberSmall)
    Quiet(label)
}

@Composable
private fun TrendChart(
    trend: Trend,
    known: List<Pair<LocalDate, Double>>,
    from: LocalDate,
    today: LocalDate,
    settings: SettingsData,
    months: Boolean,
    marker: Int?,
    onMark: (Int) -> Unit,
) {
    val values = known.map { it.second }
    // The goal for a week is none for a month.
    val goal = trend.goal(settings).takeIf { !months || trend != Trend.WEEKS }
    val bars = trend.marks == Marks.BARS
    val axis =
        remember(values, goal) {
            val text = { value: Double -> trend.axisText(value) }
            val steps = if (trend == Trend.SLEEP) listOf(1.0, 2.0, 3.0) else emptyList()
            val smallest = if (trend.decimals) 0.1 else 1.0
            if (bars)
                roundAxis(0.0, maxOf(values.max(), goal ?: 0.0, 1.0), smallest, steps, text = text)
            else {
                val usual = values.min()..values.max()
                // One kilogram more or less is no mountain.
                val missing = (usual.endInclusive * 0.04 - (usual.endInclusive - usual.start)) / 2
                val room = missing.coerceAtLeast(0.0)
                roundAxis(
                    usual.start - room,
                    usual.endInclusive + room,
                    smallest,
                    steps,
                    text = text,
                )
            }
        }
    val points = known.map { (date, v) -> date.toEpochDay().toDouble() to v }
    // A line must not run through months nobody measured.
    val dates =
        if (!months || bars) known.map { it.first }
        else
            generateSequence(known.first().first, Per.MONTH::after)
                .takeWhile { !it.isAfter(known.last().first) }
                .toList()
    val places = remember(known) { known.withIndex().associate { (i, one) -> one.first to i } }
    // Few single values say more without a line through them.
    val soft =
        if (bars || months || known.size < 10) emptyList()
        else
            points.indices.map { i ->
                val near = points.filter { it.first in points[i].first - 3..points[i].first + 3 }
                points[i].first to near.map { it.second }.average()
            }
    // Not an empty month because of three days, but room for two weeks.
    val start = maxOf(from, minOf(known.first().first, today.minusDays(if (bars) 13 else 0)))
    val end = if (months) maxOf(known.last().first, start.plusDays(1)) else today
    Chart(
        listOf(
            Series(
                dates.map { date ->
                    date.toEpochDay().toDouble() to places[date]?.let { known[it].second }
                },
                trend.color(palette),
            )
        ),
        axis,
        datesBelow(start, end),
        stringResource(
            R.string.chart_from_to,
            stringResource(trend.title),
            trend.text(values.min()),
            trend.text(values.max()),
        ),
        Modifier.padding(top = 12.dp),
        marks = if (months && !bars) Marks.LINE else trend.marks,
        from = start.toEpochDay().toDouble(),
        to = end.toEpochDay().toDouble(),
        average = goal ?: values.average().takeIf { bars },
        usual = if (bars) null else personal(values)?.let { it.low..it.high },
        trend = soft,
        chosen =
            known.lastIndex.takeIf {
                if (months) known.last().first == Per.MONTH.of(today)
                else known.last().first == today || trend == Trend.WEEKS
            },
        marker = marker?.let { known.getOrNull(it) }?.let { dates.indexOf(it.first) },
        onMark = { place -> places[dates[place]]?.let(onMark) },
    )
    if (months)
        Quiet(
            stringResource(
                when (trend) {
                    Trend.WEEKS -> R.string.month_total
                    Trend.HIGHEST -> R.string.month_highest
                    else -> if (bars) R.string.month_bars else R.string.month_points
                }
            ),
            Modifier.padding(top = 10.dp),
        )
    Quiet(
        stringResource(
            when {
                goal != null -> R.string.dashed_goal
                bars -> R.string.dashed_average
                else -> R.string.band_usual
            }
        ),
        Modifier.padding(top = 10.dp),
    )
}

/** Whether the numbers beside the chart have a digit after the point. */
private val Trend.decimals: Boolean
    get() =
        when (this) {
            Trend.WEIGHT,
            Trend.FAT,
            Trend.BREATHING,
            Trend.OXYGEN,
            Trend.SKIN,
            Trend.WEEKS -> true
            else -> false
        }

/** Without decimals where they are always zero. */
private fun Trend.axisText(value: Double) =
    when (this) {
        Trend.SLEEP -> "${plain(value)} h"
        Trend.WEIGHT,
        Trend.FAT,
        Trend.BREATHING,
        Trend.OXYGEN,
        Trend.SKIN,
        Trend.WEEKS -> plain(value)
        else -> text(value)
    }

/** The heart of one day, and the way to the days before. */
@Composable
fun HeartScreen(library: Library, onBack: () -> Unit) {
    val today = today()
    var back by rememberSaveable { mutableLongStateOf(0) }
    val date = today.minusDays(back)
    val day by remember(date) { library.watchDay(date) }.collectKept(null)
    var marker by remember(date) { mutableStateOf<Int?>(null) }
    Page(stringResource(R.string.heart_title), onBack) {
        DaySwitch(today, back) { back = it }
        val line = day?.heartRate.orEmpty()
        val values = line.filterNotNull().map { it.toDouble() }
        if (day == null) return@Page
        if (values.size < 2)
            Empty(stringResource(R.string.nothing_here), stringResource(R.string.heart_none))
        else {
            Card(Modifier.fillMaxWidth()) {
                val at = marker ?: line.indexOfLast { it != null }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                    Number("${line[at] ?: Format.NONE}", stringResource(R.string.bpm))
                    Quiet(
                        "${at / 12}:${"%02d".format(at % 12 * 5)}",
                        Modifier.padding(bottom = 3.dp),
                    )
                }
                val zones = heartZones(library)
                val low = minOf(40.0, values.min())
                val high = maxOf(120.0, values.max())
                Chart(
                    listOf(
                        Series(line.mapIndexed { i, v -> i / 12.0 to v?.toDouble() }, palette.heart)
                    ),
                    roundAxis(low, high, 1.0) { "${it.roundToInt()}" },
                    listOf(0, 6, 12, 18, 24).map { it.toDouble() to "$it:00" },
                    stringResource(
                        R.string.chart_from_to,
                        stringResource(R.string.heart_title),
                        "${values.min().roundToInt()}",
                        "${values.max().roundToInt()}",
                    ),
                    Modifier.padding(top = 12.dp),
                    from = 0.0,
                    to = 24.0,
                    marker = marker,
                    bands = zones,
                ) {
                    marker = it
                }
                Quiet(
                    stringResource(if (zones == null) R.string.touch_hint else R.string.zones_hint),
                    Modifier.padding(top = 8.dp),
                )
            }
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Fact("${values.average().roundToInt()}", stringResource(R.string.average))
                    Fact("${values.min().roundToInt()}", stringResource(R.string.lowest))
                    Fact("${values.max().roundToInt()}", stringResource(R.string.highest))
                }
            }
            Card(Modifier.fillMaxWidth()) { Quiet(stringResource(R.string.what_heart_day)) }
        }
    }
}

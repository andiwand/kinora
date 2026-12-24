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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.DayResult
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.axis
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

    /** One value for a day, oldest first. Days nobody measured are missing. */
    fun values(library: Library, from: LocalDate): Flow<List<Pair<LocalDate, Double>>> {
        val store = library.store
        fun body(kind: BodyKind) =
            store.watchBody(kind.name, 5000).map { rows ->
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
                    store.watchNights(2000).map { rows ->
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
                        val weeks =
                            rows
                                .filter { it.kind != Sport.STRENGTH }
                                .groupBy { mondayOf(dateOf(it.startedAt)) }
                                .mapValues { (_, own) -> own.sumOf { it.metres } / 1000 }
                        val first = weeks.keys.minOrNull() ?: return@map emptyList()
                        // A week without a workout is a real zero.
                        generateSequence(first) { it.plusWeeks(1) }
                            .takeWhile { !it.isAfter(LocalDate.now()) }
                            .map { it to (weeks[it] ?: 0.0) }
                            .toList()
                    }
                STEPS -> days { it.steps.toDouble() }
                MOVING -> days { it.movingMinutes.toDouble() }
                FLOORS -> days { it.floors.toDouble() }
                ENERGY -> days { it.energy }
            }
        return all.map { rows -> rows.filter { !it.first.isBefore(from) } }
    }
}

private val RANGES = listOf(R.string.month to 30, R.string.months_3 to 91, R.string.year to 365)

@Composable
fun TrendScreen(library: Library, trend: Trend, onBack: () -> Unit) {
    val settings by library.settings.data.collectAsState()
    // A week is a point, so a month would be four of them.
    var days by rememberSaveable { mutableIntStateOf(if (trend == Trend.WEEKS) 91 else 30) }
    val today = LocalDate.now()
    val from = today.minusDays(days - 1L)
    val points by remember(trend, from) { trend.values(library, from) }.collectAsState(null)
    var marker by remember(trend, days) { mutableStateOf<Int?>(null) }
    var weighing by rememberSaveable { mutableStateOf(false) }
    val known = points
    Page(stringResource(trend.title), onBack) {
        Choices(
            RANGES.map { stringResource(it.first) },
            RANGES.indexOfFirst { it.second == days },
        ) {
            days = RANGES[it].second
        }
        if (known == null) return@Page
        if (known.isEmpty())
            Empty(stringResource(R.string.nothing_here), stringResource(trend.what))
        else {
            Card(Modifier.fillMaxWidth()) {
                val at = known.getOrNull(marker ?: known.lastIndex) ?: known.last()
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                    Number(trend.text(at.second), stringResource(trend.unit))
                    Quiet(
                        if (trend == Trend.WEEKS)
                            stringResource(R.string.week_from, at.first.format(DAY))
                        else at.first.format(if (days > 91) DAY_YEAR else WEEKDAY),
                        Modifier.padding(bottom = 3.dp),
                    )
                }
                TrendChart(trend, known, from, today, settings, marker) { marker = it }
                Quiet(stringResource(R.string.touch_hint), Modifier.padding(top = 8.dp))
            }
            // Today isn't over, so it says nothing about the average or the lowest day.
            val growing = trend.marks == Marks.BARS && trend != Trend.SLEEP
            val values =
                known
                    .filter {
                        !growing || it.first != if (trend == Trend.WEEKS) mondayOf(today) else today
                    }
                    .ifEmpty { known }
                    .map { it.second }
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Fact(trend.text(values.average()), stringResource(R.string.average))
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
            .collectAsState(emptyList())
        WeighDialog(library, last.firstOrNull()) { weighing = false }
    }
}

internal val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")

/** A pattern for a day, which says the year when it isn't this one. */
internal fun patternOf(day: String, date: LocalDate): String =
    if (date.year == LocalDate.now().year) day else "$day yyyy"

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
    marker: Int?,
    onMark: (Int) -> Unit,
) {
    val values = known.map { it.second }
    val goal = trend.goal(settings)
    val bars = trend.marks == Marks.BARS
    val axis =
        remember(values, goal) {
            val low = if (bars) 0.0 else values.min()
            val high = maxOf(values.max(), if (bars) goal ?: 0.0 else 0.0)
            // One kilogram more or less is no mountain.
            val room = if (bars) 0.0 else maxOf((high - low) * 0.12, high * 0.02)
            val top = if (bars) high * 1.04 else high + room
            val steps = if (trend == Trend.SLEEP) listOf(1.0, 2.0, 3.0) else emptyList()
            Axis(low - room, top, axis(low - room, top, steps = steps)) { trend.axisText(it) }
        }
    val points = known.map { (date, v) -> date.toEpochDay().toDouble() to v }
    // Few single values say more without a line through them.
    val soft =
        if (bars || known.size < 10) emptyList()
        else
            points.indices.map { i ->
                val near = points.filter { it.first in points[i].first - 3..points[i].first + 3 }
                points[i].first to near.map { it.second }.average()
            }
    // Not an empty month because of three days, but room for two weeks.
    val start = maxOf(from, minOf(known.first().first, today.minusDays(if (bars) 13 else 0)))
    val length = today.toEpochDay() - start.toEpochDay()
    val format = if (length > 180) DateTimeFormatter.ofPattern("MMM") else DAY
    Chart(
        listOf(Series(points, trend.color(palette))),
        axis,
        (0..3).map {
            val date = start.plusDays(length * it / 3)
            date.toEpochDay().toDouble() to date.format(format)
        },
        stringResource(
            R.string.chart_from_to,
            stringResource(trend.title),
            trend.text(values.min()),
            trend.text(values.max()),
        ),
        Modifier.padding(top = 12.dp),
        marks = trend.marks,
        from = start.toEpochDay().toDouble(),
        to = today.toEpochDay().toDouble(),
        average = goal ?: values.average().takeIf { bars },
        usual = if (bars) null else personal(values)?.let { it.low..it.high },
        trend = soft,
        chosen = known.lastIndex.takeIf { known.last().first == today || trend == Trend.WEEKS },
        marker = marker,
        onMark = onMark,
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
    val today = LocalDate.now()
    var back by rememberSaveable { mutableLongStateOf(0) }
    val date = today.minusDays(back)
    val day by produceState<DayResult?>(null, date) { value = library.day(date) }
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
                val low = minOf(40.0, values.min())
                val high = maxOf(120.0, values.max())
                Chart(
                    listOf(
                        Series(line.mapIndexed { i, v -> i / 12.0 to v?.toDouble() }, palette.heart)
                    ),
                    Axis(low, high, axis(low, high)) { "${it.roundToInt()}" },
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
                ) {
                    marker = it
                }
                Quiet(stringResource(R.string.touch_hint), Modifier.padding(top = 8.dp))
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

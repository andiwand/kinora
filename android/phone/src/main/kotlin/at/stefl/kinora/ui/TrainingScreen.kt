package at.stefl.kinora.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.core.Advice
import at.stefl.kinora.core.Form
import at.stefl.kinora.core.form
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Library
import at.stefl.kinora.shared.WorkoutRow
import at.stefl.kinora.shared.palette
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit

@Composable
fun TrainingScreen(library: Library, bottom: Int, open: (Route) -> Unit) {
    val workouts by remember { library.store.watchWorkouts() }.collectKept(null)
    val settings by library.settings.data.collectAsState()
    val rows = workouts ?: return
    LazyColumn(
        Modifier.fillMaxSize().background(palette.background).statusBarsPadding(),
        contentPadding = PaddingValues(EDGE, 24.dp, EDGE, bottom.dp),
        verticalArrangement = Arrangement.spacedBy(GAP),
    ) {
        item { Week(rows, settings.weekGoalKm) { open(Route.Follow(Trend.WEEKS)) } }
        item { PlanCard(library, rows) { open(Route.Plan) } }
        if (rows.isEmpty())
            item {
                Empty(
                    stringResource(R.string.no_workouts),
                    stringResource(R.string.no_workouts_hint),
                    stringResource(R.string.import_files),
                ) {
                    open(Route.Settings)
                }
            }
        else {
            if (rows.any { it.load != null }) item { FormCard(library, rows) { open(Route.Form) } }
            item { MonthCard(rows) }
            item { ProgressCard(rows) { open(Route.Progress) } }
            if (rows.any { it.best1k != null }) item { BestCard(rows) }
            item { GearCard(library) { open(Route.Gear) } }
            items(rows, key = { it.id }) {
                WorkoutCard(it, date = true) { open(Route.Workout(it.id)) }
            }
        }
    }
}

@Composable
private fun Week(rows: List<WorkoutRow>, goal: Int, onClick: () -> Unit) {
    val today = today()
    val monday = mondayOf(today)
    val metres =
        (0L..6L).map { i ->
            rows.filter { dateOf(it.startedAt) == monday.plusDays(i) }.sumOf { it.metres }
        }
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(Modifier.padding(start = 12.dp)) {
            Quiet(stringResource(R.string.this_week))
            Text(
                stringResource(R.string.week_of_goal, Format.decimal(metres.sum() / 1000, 1), goal),
                style = Type.headline,
            )
        }
        Card(Modifier.fillMaxWidth(), onClick) {
            // A short walk is no tall bar: it stands beside a fifth of the goal at least.
            val top = metres.max().coerceAtLeast(goal * 200.0).coerceAtLeast(1.0)
            Row(
                Modifier.fillMaxWidth().height(150.dp),
                Arrangement.SpaceBetween,
                Alignment.Bottom,
            ) {
                metres.forEachIndexed { i, m ->
                    val date = monday.plusDays(i.toLong())
                    Column(
                        Modifier.width(40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (m > 0) Quiet(Format.decimal(m / 1000, 1))
                        Box(
                            Modifier.padding(vertical = 4.dp)
                                .fillMaxWidth()
                                .height(if (m > 0) (92 * m / top).dp.coerceAtLeast(16.dp) else 9.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (m <= 0) palette.pale
                                    else if (date == today) palette.lake else palette.shallow
                                )
                        )
                        Quiet(date.dayOfWeek.getDisplayName(TextStyle.NARROW, locale))
                    }
                }
            }
        }
    }
}

private fun formOf(rows: List<WorkoutRow>, today: LocalDate): List<Form> {
    val first = dateOf(rows.last().startedAt)
    val loads =
        rows.groupBy { dateOf(it.startedAt) }.mapValues { (_, all) -> all.sumOf { it.load ?: 0.0 } }
    return form((0..ChronoUnit.DAYS.between(first, today)).map { loads[first.plusDays(it)] ?: 0.0 })
}

@Composable
private fun FormCard(library: Library, rows: List<WorkoutRow>, onClick: () -> Unit) {
    val today = today()
    val ready by remember(today) { library.watchReadiness(today) }.collectKept(emptyMap())
    val rest = ready[today]?.takeIf { it.advice == Advice.EASY || it.advice == Advice.REST }
    val all = remember(rows, today) { formOf(rows, today) }
    val shown = all.takeLast(42)
    val p = palette
    Card(Modifier.fillMaxWidth(), onClick) {
        CardTitle(stringResource(R.string.fitness_fatigue), stringResource(R.string.six_weeks))
        if (shown.size > 2)
            Canvas(Modifier.padding(top = 12.dp).fillMaxWidth().height(94.dp)) {
                val top = shown.maxOf { maxOf(it.fitness, it.fatigue) }.coerceAtLeast(1.0)
                fun line(value: (Form) -> Double) =
                    smooth(
                        shown.mapIndexed { i, f ->
                            Offset(
                                i * size.width / (shown.size - 1),
                                (size.height * (0.95 - 0.88 * value(f) / top)).toFloat(),
                            )
                        }
                    )
                drawPath(
                    line { it.fatigue },
                    p.sun,
                    style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round),
                )
                drawPath(
                    line { it.fitness },
                    p.lake,
                    style = Stroke(3.6.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        val now = all.last()
        val growing = all.size > 14 && now.fitness > all[all.size - 14].fitness * 1.03
        Quiet(
            when {
                // Rested legs in a body that isn't well are no reason to train hard.
                rest != null -> adviceOf(rest)
                all.size < 28 -> stringResource(R.string.form_early)
                now.fatigue > now.fitness * 1.4 -> stringResource(R.string.form_tired)
                growing && now.balance < 0 -> stringResource(R.string.form_building)
                now.balance > now.fitness * 0.25 -> stringResource(R.string.form_fresh)
                else -> stringResource(R.string.form_steady)
            },
            Modifier.padding(top = 8.dp),
        )
    }
}

/** Both lines with numbers. They have the same unit, so they share the axis. */
@Composable
fun FormScreen(library: Library, onBack: () -> Unit) {
    val workouts by remember { library.store.watchWorkouts() }.collectKept(emptyList())
    var marker by remember { mutableStateOf<Int?>(null) }
    val today = today()
    Page(stringResource(R.string.fitness_fatigue), onBack) {
        if (workouts.none { it.load != null }) {
            Empty(stringResource(R.string.nothing_here), stringResource(R.string.what_form))
            return@Page
        }
        val all = remember(workouts, today) { formOf(workouts, today).takeLast(182) }
        val days = all.indices.map { today.minusDays((all.lastIndex - it).toLong()) }
        val format = DateTimeFormatter.ofPattern("d MMM")
        Card(Modifier.fillMaxWidth()) {
            val at = marker?.takeIf { it in all.indices } ?: all.lastIndex
            Quiet(days[at].format(format))
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                Arrangement.spacedBy(28.dp),
            ) {
                Named(palette.lake, "${all[at].fitness.toInt()}", stringResource(R.string.fitness))
                Named(palette.sun, "${all[at].fatigue.toInt()}", stringResource(R.string.fatigue))
            }
            val top = all.maxOf { maxOf(it.fitness, it.fatigue) }.coerceAtLeast(10.0)
            fun points(value: (Form) -> Double) = all.mapIndexed { i, f ->
                days[i].toEpochDay().toDouble() to value(f)
            }
            Chart(
                listOf(
                    Series(points { it.fitness }, palette.lake),
                    Series(points { it.fatigue }, palette.sun),
                ),
                roundAxis(0.0, top, 1.0) { "${it.toInt()}" },
                (0..3).map {
                    val date = days[all.lastIndex * it / 3]
                    date.toEpochDay().toDouble() to date.format(format)
                },
                stringResource(R.string.fitness_fatigue),
                Modifier.padding(top = 12.dp),
                marker = marker,
            ) {
                marker = it
            }
            Quiet(stringResource(R.string.touch_hint), Modifier.padding(top = 8.dp))
        }
        Card(Modifier.fillMaxWidth()) { Quiet(stringResource(R.string.what_form)) }
    }
}

@Composable
private fun Named(color: Color, value: String, name: String) =
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(color))
        Column(Modifier.padding(start = 10.dp)) {
            Text(value, style = Type.numberSmall)
            Quiet(name)
        }
    }

@Composable
private fun MonthCard(rows: List<WorkoutRow>) {
    val today = today()
    val first = today.withDayOfMonth(1)
    val own = rows.filter { !dateOf(it.startedAt).isBefore(first) }
    val minutes =
        own.groupBy { dateOf(it.startedAt).dayOfMonth }
            .mapValues { (_, all) -> all.sumOf { it.movingMs } / 60_000 }
    Card(Modifier.fillMaxWidth()) {
        CardTitle(
            today.format(DateTimeFormatter.ofPattern("LLLL")),
            stringResource(R.string.workout_count, own.size),
        )
        val lead = first.dayOfWeek.value - 1
        val weeks = (lead + today.lengthOfMonth() + 6) / 7
        Column(Modifier.padding(top = 8.dp)) {
            for (week in 0 until weeks) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                for (i in 0..6) {
                    val date = week * 7 + i - lead + 1
                    Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                        if (date in 1..today.lengthOfMonth()) {
                            val length = (minutes[date] ?: 0L).toInt()
                            Box(
                                Modifier.size(
                                        if (length > 0) (11 + length / 6).coerceAtMost(25).dp
                                        else 7.dp
                                    )
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            date == today.dayOfMonth -> palette.sun
                                            length > 0 -> palette.lake
                                            date > today.dayOfMonth -> palette.pale
                                            else -> palette.shallow.copy(alpha = 0.6f)
                                        }
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BestCard(rows: List<WorkoutRow>) {
    val best1 = rows.mapNotNull { it.best1k }.minOrNull()
    val best5 = rows.mapNotNull { it.best5k }.minOrNull()
    val longest = rows.filter { it.kind.onFoot }.maxOfOrNull { it.metres }
    Card(Modifier.fillMaxWidth()) {
        CardTitle(stringResource(R.string.best_on_foot))
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.SpaceBetween) {
            best1?.let { Best(Format.clock(it), "1 km") }
            best5?.let { Best(Format.clock(it), "5 km") }
            longest?.let { Best(Format.kilometres(it), stringResource(R.string.km_longest)) }
        }
    }
}

@Composable
private fun Best(value: String, label: String) = Column {
    Text(value, style = Type.number)
    Quiet(label)
}

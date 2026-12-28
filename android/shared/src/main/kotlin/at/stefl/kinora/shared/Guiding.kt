package at.stefl.kinora.shared

import android.content.res.Resources
import at.stefl.kinora.core.Intervals
import at.stefl.kinora.core.PlanException
import at.stefl.kinora.core.PlannedWorkout
import at.stefl.kinora.core.Progress
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.Step
import at.stefl.kinora.core.StepKind
import at.stefl.kinora.core.Target
import at.stefl.kinora.core.doneOf
import at.stefl.kinora.core.paceText
import at.stefl.kinora.core.readSteps
import at.stefl.kinora.core.readWorkout
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/** A line of a plan or of the settings, or null when this version can't read it. */
fun workoutOf(line: String): PlannedWorkout? =
    try {
        readWorkout(line)
    } catch (_: PlanException) {
        null
    }

/** Intervals that were remembered as text, or null when a few numbers can't say them. */
fun intervalsOf(text: String): Intervals? =
    try {
        Intervals.of(readSteps(text))
    } catch (_: PlanException) {
        null
    }

/** What the plan has for each day. */
fun SettingsData.planned(): List<Pair<LocalDate, PlannedWorkout>> = agenda.mapNotNull { line ->
    val day = line.substringBefore(' ').toLongOrNull() ?: return@mapNotNull null
    LocalDate.ofEpochDay(day) to (workoutOf(line.substringAfter(' ')) ?: return@mapNotNull null)
}

/** What one can follow today: what is planned, the other days of this week, and one's own. */
fun SettingsData.choices(sport: Sport, today: LocalDate = LocalDate.now()): List<PlannedWorkout> {
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val week = planned().filter { it.first >= monday && it.first < monday.plusDays(7) }
    val plan = week.sortedBy { if (it.first == today) 0 else 1 }.map { it.second }
    return (plan + workouts.mapNotNull(::workoutOf))
        .filter { it.sport == sport && it.steps.isNotEmpty() }
        .distinct()
}

/** What of the plan of this week still waits, given what was done in it. */
fun SettingsData.leftOver(
    today: LocalDate,
    done: List<Pair<DayOfWeek, Sport>>,
): List<Pair<LocalDate, PlannedWorkout>> {
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val week = planned().filter { it.first >= monday && it.first < monday.plusDays(7) }
    val found = doneOf(week.map { it.first.dayOfWeek to it.second.sport }, done)
    return week.filterIndexed { i, _ -> i !in found }
}

/** What is chosen without asking: the plan of today, or what the user does usually. */
fun SettingsData.usual(
    sport: Sport,
    today: LocalDate = LocalDate.now(),
    /** The week as days and sports of the workouts that were made. */
    done: List<Pair<DayOfWeek, Sport>> = emptyList(),
): PlannedWorkout? =
    leftOver(today, done)
        .firstOrNull { (day, w) -> day == today && w.sport == sport && w.steps.isNotEmpty() }
        ?.second ?: usualWorkout?.let(::workoutOf)?.takeIf { it.sport == sport }

/** What the plan has for today, whatever the sport. */
fun SettingsData.today(today: LocalDate = LocalDate.now()): PlannedWorkout? =
    planned().firstOrNull { (day, w) -> day == today && w.steps.isNotEmpty() }?.second

/** 800 m, 2 km, 90 s, 10 min. */
fun Resources.amount(step: Step): String {
    val metres = step.metres
    val time = step.timeMs
    return when {
        metres != null ->
            if (metres < 1000) getString(R.string.amount_m, metres.roundToInt())
            else
                getString(
                    R.string.amount_km,
                    Format.decimal(metres / 1000, 3).trimEnd('0').trimEnd('.', ','),
                )
        time != null ->
            when {
                time < 60_000 -> getString(R.string.amount_s, (time / 1000).toInt())
                time % 60_000 == 0L -> getString(R.string.amount_min, "${time / 60_000}")
                else -> getString(R.string.amount_min, Format.clock(time))
            }
        else -> getString(R.string.amount_open)
    }
}

/** Without the unit, for where the pace itself stands right above. */
fun Resources.shortTarget(target: Target): String =
    when (target) {
        is Target.Speed ->
            if (target.asPace) "${paceText(target.high)}–${paceText(target.low)}"
            else "${Format.speed(target.low)}–${Format.speed(target.high)}"
        else -> target(target)
    }

fun Resources.target(target: Target): String =
    when (target) {
        is Target.Speed ->
            if (target.asPace)
                getString(R.string.target_pace, paceText(target.high), paceText(target.low))
            else
                getString(
                    R.string.target_speed,
                    Format.speed(target.low),
                    Format.speed(target.high),
                )
        is Target.Heart -> getString(R.string.target_heart, target.low, target.high)
        is Target.Zone ->
            if (target.low == target.high) getString(R.string.target_zone, target.low)
            else getString(R.string.target_zones, target.low, target.high)
    }

/** How much of the step is left, to count down. */
fun leftOf(progress: Progress): String {
    val metres = progress.leftMetres
    val time = progress.leftMs
    return when {
        metres != null ->
            if (metres < 995) "${(metres / 10).roundToInt() * 10}" else Format.kilometres(metres)
        // Rounded up, or the last second would show zero.
        time != null -> Format.clock(time + 999)
        else -> Format.NONE
    }
}

/** Warm-up, rest 2 of 5, or what the plan calls it. */
fun Resources.nameOf(placed: PlannedWorkout.Placed): String {
    val step = placed.step
    val note = step.note.replaceFirstChar(Char::uppercase)
    return when (step.kind) {
        StepKind.WARM_UP -> getString(R.string.step_warm_up)
        StepKind.COOL_DOWN -> getString(R.string.step_cool_down)
        StepKind.REST -> note.ifEmpty { getString(R.string.step_rest) }
        StepKind.WORK ->
            if (placed.rounds > 1) getString(R.string.step_interval, placed.round, placed.rounds)
            else note.ifEmpty { getString(R.string.step_work) }
    }
}

/** "2 km warm-up, 5 × (800 m 4:40–4:50 per km, 2 min rest)". */
fun Resources.summary(workout: PlannedWorkout): String =
    workout.blocks.joinToString(", ") { block ->
        val steps =
            block.steps.joinToString(", ") { step ->
                val name =
                    when (step.kind) {
                        StepKind.WORK -> step.note
                        else -> nameOf(PlannedWorkout.Placed(step, 1, 1)).lowercase()
                    }
                val aim =
                    step.target?.let {
                        val how = if (it is Target.Zone) R.string.step_in else R.string.step_at
                        getString(how, target(it))
                    }
                listOf(amount(step), name, aim.orEmpty())
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")
            }
        when {
            block.times == 1 -> steps
            block.steps.size == 1 -> "${block.times} × $steps"
            else -> "${block.times} × ($steps)"
        }
    }

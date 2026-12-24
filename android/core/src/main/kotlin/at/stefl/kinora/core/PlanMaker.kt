package at.stefl.kinora.core

import java.time.DayOfWeek
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Longer without tiring, or faster. */
enum class Focus {
    ENDURANCE,
    PACE,
}

/** What the user wants to train for. */
data class PlanWish(
    /** Metres of the goal. */
    val goal: Double,
    val weeks: Int,
    val days: Set<DayOfWeek>,
    /** What is run in a week now. */
    val weekKm: Double,
    val vo2max: Double?,
    val focus: Focus = Focus.PACE,
)

private const val GROWTH = 1.08
private const val MOST_GROWTH = 1.1
private const val HARDEST_LONG_KM = 30.0

/** Metres per second that need [part] of the oxygen uptake (the cost of Daniels and Gilbert). */
fun speedAt(vo2max: Double, part: Double): Double {
    val c = 4.6 + vo2max * part
    val perMinute = (-0.182258 + sqrt(0.182258 * 0.182258 + 4 * 0.000104 * c)) / (2 * 0.000104)
    return perMinute / 60
}

/** Five seconds to both sides of a pace, which is as exact as anybody can run. */
private fun around(speed: Double): Target.Speed {
    val pace = (1000 / speed / 5).roundToInt() * 5
    return Target.Speed(1000.0 / (pace + 5), 1000.0 / (pace - 5))
}

private fun round(km: Double, step: Double) = (km / step).roundToInt() * step

/**
 * Weeks that grow slowly, with a lighter one now and then. See "Plans the app makes" in
 * spec/plan.md.
 */
fun makePlan(title: String, wish: PlanWish): Plan {
    val days = wish.days.sorted()
    require(days.isNotEmpty() && wish.weeks in 2..52)
    // The long run belongs to the weekend, when there is one.
    val long =
        listOf(DayOfWeek.SUNDAY, DayOfWeek.SATURDAY).firstOrNull { it in days } ?: days.last()
    fun apart(a: DayOfWeek, b: DayOfWeek) = abs(a.value - b.value).let { minOf(it, 7 - it) }
    val hard = if (days.size < 3) null else (days - long).maxBy { apart(it, long) * 10 - it.value }
    val easy = days - long - setOfNotNull(hard)

    val goalKm = wish.goal / 1000
    val start = maxOf(wish.weekKm, days.size * 3.0)
    // Nobody needs endless kilometres for five of them.
    val most = maxOf(start, 25 + goalKm * 1.3)
    val longest = minOf(maxOf(goalKm * 1.3, 10.0), HARDEST_LONG_KM)
    val share =
        if (days.size == 1) 1.0 else if (days.size == 2) 0.5 else if (days.size == 3) 0.4 else 0.33

    var load = start
    // What the largest week so far really adds up to.
    var reached = start
    val weeks =
        (1..wish.weeks).map { week ->
            val last = week == wish.weeks
            val light = !last && week % 4 == 0
            if (week > 1 && !light && !last) load = minOf(load * GROWTH, most)
            val km = load * if (last) 0.5 else if (light) 0.7 else 1.0
            var longKm = round((km * share).coerceIn(3.0, maxOf(3.0, longest)), 1.0)
            val session =
                if (hard == null) null
                // Who wants to run longer needs only half of the hard runs.
                else if (!last && wish.focus == Focus.ENDURANCE && week % 2 == 1) null
                else if (last) Triple("Short and quick", quick(wish.vo2max), 5.0)
                else if (week % 2 == 1) intervals(wish, week, km * 0.4)
                else tempo(wish, week, km * 0.4)
            val rest = (km - (if (last) 0.0 else longKm) - (session?.third ?: 0.0))
            val easyRuns = easy.size + if (hard != null && session == null) 1 else 0
            var easyKm =
                if (easyRuns == 0) 0.0 else round((rest / easyRuns).coerceIn(3.0, 14.0), 0.5)
            fun sum() = longKm + easyKm * easyRuns + (session?.third ?: 0.0)
            // Rounding and the shortest runs must not make a week grow faster than it should.
            while (!last && sum() > reached * MOST_GROWTH && (longKm > 3 || easyKm > 3)) {
                if (longKm > 3 && longKm > easyKm) longKm -= 1.0 else easyKm -= 0.5
            }
            if (!last) reached = maxOf(reached, sum())
            val plan = mutableListOf<PlannedDay>()
            for (day in easy) plan +=
                PlannedDay(
                    day,
                    PlannedWorkout("Easy run", Sport.RUN, single(easyKm, Target.Zone(2, 2))),
                )
            if (hard != null)
                plan +=
                    PlannedDay(
                        hard,
                        if (session == null)
                            PlannedWorkout("Easy run", Sport.RUN, single(easyKm, Target.Zone(2, 2)))
                        else PlannedWorkout(session.first, Sport.RUN, session.second),
                    )
            plan +=
                PlannedDay(
                    long,
                    if (last)
                        PlannedWorkout(
                            "The goal",
                            Sport.RUN,
                            listOf(
                                Block(
                                    1,
                                    listOf(
                                        Step(
                                            StepKind.WORK,
                                            metres = wish.goal,
                                            target =
                                                wish.vo2max
                                                    ?.takeIf { wish.focus == Focus.PACE }
                                                    ?.let {
                                                        around(wish.goal / raceTime(it, wish.goal))
                                                    },
                                        )
                                    ),
                                )
                            ),
                        )
                    else
                        PlannedWorkout(
                            "Long run",
                            Sport.RUN,
                            single(longKm, Target.Zone(2, 2)),
                        ),
                )
            PlanWeek(
                if (last) "Rest, then the goal" else if (light) "Lighter" else "",
                plan.sortedBy { it.day },
            )
        }
    return Plan(
        title,
        "Easy runs are easy: you should be able to talk. Leave a run out when you are ill or " +
            "something hurts, and don't catch up on it.",
        weeks,
    )
}

private fun single(km: Double, target: Target) =
    listOf(Block(1, listOf(Step(StepKind.WORK, metres = km * 1000, target = target))))

/** With a warm-up and a cool-down. Single steps are one block, as in a plan that is read. */
private fun framed(main: Block): List<Block> {
    val warm = Step(StepKind.WARM_UP, timeMs = 10 * 60_000L)
    val cool = Step(StepKind.COOL_DOWN, timeMs = 10 * 60_000L)
    return if (main.times == 1) listOf(Block(1, listOf(warm) + main.steps + cool))
    else listOf(Block(1, listOf(warm)), main, Block(1, listOf(cool)))
}

/** A title, the steps, and about how many kilometres they are. */
private fun intervals(
    wish: PlanWish,
    week: Int,
    mostKm: Double,
): Triple<String, List<Block>, Double>? {
    val metres = if (wish.goal <= 5000) 400.0 else if (wish.goal <= 10_000) 800.0 else 1000.0
    val most = if (metres == 400.0) 10 else 6
    // From half of them in the first week to all in the last hard one.
    val wanted = (most * (0.5 + 0.5 * week / wish.weeks)).roundToInt()
    // Somebody who runs little gets fewer, or an easy run instead.
    val times = minOf(wanted, ((mostKm - 3) / (metres / 1000 + 0.25)).toInt())
    if (times < 3) return null
    val target = wish.vo2max?.let { around(speedAt(it, 0.97)) } ?: Target.Zone(5, 5)
    val steps =
        listOf(
            Step(StepKind.WORK, metres = metres, target = target),
            Step(
                StepKind.REST,
                timeMs = if (metres == 400.0) 90_000L else 120_000L,
                note = "jog",
            ),
        )
    return Triple("Intervals", framed(Block(times, steps)), times * (metres / 1000 + 0.25) + 3)
}

private fun tempo(
    wish: PlanWish,
    week: Int,
    mostKm: Double,
): Triple<String, List<Block>, Double>? {
    val wanted = ((15 + 15.0 * week / wish.weeks) / 5).roundToInt() * 5
    val minutes = minOf(wanted, (mostKm - 3).toInt() * 5)
    if (minutes < 10) return null
    val target = wish.vo2max?.let { around(speedAt(it, 0.86)) } ?: Target.Zone(4, 4)
    return Triple(
        "Tempo",
        framed(Block(1, listOf(Step(StepKind.WORK, timeMs = minutes * 60_000L, target = target)))),
        minutes / 5.0 + 3,
    )
}

/** Keeps the legs awake in the week of the goal. */
private fun quick(vo2max: Double?): List<Block> {
    val target = vo2max?.let { around(speedAt(it, 0.97)) } ?: Target.Zone(4, 5)
    return framed(
        Block(
            4,
            listOf(
                Step(StepKind.WORK, metres = 200.0, target = target),
                Step(StepKind.REST, timeMs = 90_000L, note = "jog"),
            ),
        )
    )
}

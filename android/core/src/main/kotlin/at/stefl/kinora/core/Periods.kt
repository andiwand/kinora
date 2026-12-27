package at.stefl.kinora.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * What one workout or day says. It counts by its [weight], because a long run says more about the
 * pace of a month than a short one. A null was not measured.
 */
data class Dated(val date: LocalDate, val value: Double?, val weight: Double = 1.0)

enum class Per {
    WEEK,
    MONTH;

    /** The first day of the week or month a day belongs to. */
    fun of(date: LocalDate): LocalDate =
        when (this) {
            WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            MONTH -> date.withDayOfMonth(1)
        }

    fun after(date: LocalDate): LocalDate =
        when (this) {
            WEEK -> date.plusWeeks(1)
            MONTH -> date.plusMonths(1)
        }
}

/** How many values become one. */
enum class Gather {
    AVERAGE,
    TOTAL,
    HIGHEST;

    fun of(values: List<Dated>): Double? {
        val known = values.filter { it.value != null }
        // Nothing done is a real zero. Something done that nobody measured is not.
        if (known.isEmpty()) return if (this == TOTAL && values.isEmpty()) 0.0 else null
        return when (this) {
            TOTAL -> known.sumOf { it.value!! }
            HIGHEST -> known.maxOf { it.value!! }
            AVERAGE -> {
                val weight = known.sumOf { it.weight }
                if (weight > 0) known.sumOf { it.value!! * it.weight } / weight
                else known.map { it.value!! }.average()
            }
        }
    }
}

/** A week or month, by its first day. The value is null when nobody knows it. */
data class Period(val start: LocalDate, val value: Double?, val count: Int)

/** Every week or month from the first value to [until], also the empty ones. */
fun periods(values: List<Dated>, step: Per, gather: Gather, until: LocalDate): List<Period> {
    val groups = values.groupBy { step.of(it.date) }
    val first = groups.keys.minOrNull() ?: return emptyList()
    return generateSequence(first, step::after)
        .takeWhile { !it.isAfter(until) }
        .map { start ->
            val own = groups[start].orEmpty()
            Period(start, gather.of(own), own.size)
        }
        .toList()
}

/** The last days, and as many days before them. */
data class Change(val now: Double, val before: Double?)

/**
 * The last [days] days until [today] beside those before. There is no before when it has fewer than
 * three values, or when a total would lack the days before the first value.
 */
fun change(values: List<Dated>, gather: Gather, days: Long, today: LocalDate): Change? {
    val start = today.minusDays(days - 1)
    val earlier = start.minusDays(days)
    val now = values.filter { it.date in start..today && it.value != null }
    if (now.isEmpty()) return null
    val then = values.filter { it.date >= earlier && it.date < start && it.value != null }
    val whole = gather != Gather.TOTAL || values.any { it.date <= earlier }
    return Change(gather.of(now)!!, if (then.size < 3 || !whole) null else gather.of(then))
}

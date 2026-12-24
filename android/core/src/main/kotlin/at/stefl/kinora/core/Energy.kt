package at.stefl.kinora.core

import java.time.DayOfWeek

/** What a day will probably have used at midnight. Most days end between [low] and [high]. */
data class Expected(
    val likely: Double,
    val low: Double,
    val high: Double,
    /** From how many days before. */
    val from: Int,
    /** The active energy still to come, hour by hour from the one under way on. */
    val toCome: List<Double>,
)

/**
 * What was used so far, the resting energy until midnight, and the movement that usually still
 * comes at this time. The same day of the week counts twice, because weeks have habits.
 *
 * @param minute what the clock shows, in minutes since midnight. @param restingEnergy of a day.
 * @return null with fewer than three days to learn from.
 */
fun expectedEnergy(
    today: DayResult,
    weekday: DayOfWeek,
    past: List<Pair<DayOfWeek, DayResult>>,
    minute: Int,
    restingEnergy: Double,
): Expected? {
    val soFar = today.energy ?: return null
    // Days on which the watch lay in a drawer say nothing.
    val days = past.filter { (it.second.activeEnergy ?: 0.0) > 0 && it.second.steps > 0 }
    if (days.size < 3) return null
    val hour = minute / 60
    fun rest(day: DayResult) =
        (hour until 24).map { h ->
            val part = if (h == hour) 1 - minute % 60 / 60.0 else 1.0
            day.activeByHour[h] * part
        }
    val weights = days.map { if (it.first == weekday) 2.0 else 1.0 }
    val rests = days.map { rest(it.second) }
    val toCome =
        (0 until 24 - hour).map { i ->
            rests.indices.sumOf { rests[it][i] * weights[it] }.coerceAtLeast(0.0) / weights.sum()
        }
    val sums = rests.map { it.sum().coerceAtLeast(0.0) }.sorted()
    fun at(part: Double) = sums[((sums.size - 1) * part).toInt()]
    val base = soFar + restingEnergy * (1 - minute / (24 * 60.0)).coerceAtLeast(0.0)
    val likely = base + toCome.sum()
    return Expected(
        likely,
        minOf(likely, base + at(0.2)),
        maxOf(likely, base + sums[sums.lastIndex - ((sums.size - 1) * 0.2).toInt()]),
        days.size,
        toCome,
    )
}

/** Energy in kilocalories, the rest in grams. */
data class FoodGoal(val kcal: Double, val protein: Double, val carbs: Double, val fat: Double)

const val PROTEIN_PER_KG = 1.6
private const val FAT_SHARE = 0.3

/**
 * What to eat on a day that uses [burned], with [difference] more or less. Never less than the body
 * needs at rest.
 */
fun foodGoal(
    burned: Double,
    difference: Int,
    restingEnergy: Double,
    weightKg: Double,
): FoodGoal {
    val kcal = maxOf(burned + difference, restingEnergy)
    val protein = PROTEIN_PER_KG * weightKg
    val fat = kcal * FAT_SHARE / 9
    return FoodGoal(kcal, protein, ((kcal - protein * 4 - fat * 9) / 4).coerceAtLeast(0.0), fat)
}

/** The energy in grams of protein, carbohydrate and fat, for when the packet doesn't say it. */
fun energyOf(protein: Double, carbs: Double, fat: Double): Double =
    protein * 4 + carbs * 4 + fat * 9

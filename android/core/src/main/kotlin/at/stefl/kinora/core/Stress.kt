package at.stefl.kinora.core

/** For this long after the last step the heart is still busy with it. */
private const val SETTLED = 10L
/** So many beats above the usual are more than a day's ups and downs. */
private const val RAISED = 15
private const val RAISED_MINUTES = 5

/**
 * The heart rate of every minute in which somebody sat or stood still, awake.
 *
 * @param except when they slept or trained, or had just done so.
 */
fun stillHeart(minutes: List<Minute>, except: List<LongRange>): Map<Long, Int> {
    val walked = minutes.filter { it.steps > 0 }.map { it.minute }.toSet()
    return heartByMinute(minutes)
        .filterKeys { minute ->
            except.none { minute in it } && (minute - SETTLED..minute).none { it in walked }
        }
        .toSortedMap()
}

/** What is usual for a day while being still, or null with less than two hours of it. */
fun usualStill(still: Map<Long, Int>): Double? =
    if (still.size < 120) null else median(still.values.map { it.toDouble() })

/**
 * The minutes in which the heart beat clearly faster than [usual], for five of them at least,
 * though nobody moved. Stress does that, and so do coffee, heat, an illness or a good film.
 */
fun raisedMinutes(still: Map<Long, Int>, usual: Double): Int {
    var sum = 0
    var run = 0
    var last = Long.MIN_VALUE
    for ((minute, rate) in still.toSortedMap()) {
        if (rate < usual + RAISED) continue
        run = if (minute == last + 1) run + 1 else 1
        if (run == RAISED_MINUTES) sum += RAISED_MINUTES else if (run > RAISED_MINUTES) sum++
        last = minute
    }
    return sum
}

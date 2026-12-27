package at.stefl.kinora.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** A value we work out rather than measure, with the range it most likely lies in. */
data class Estimate(val value: Double, val low: Double, val high: Double, val from: Int)

/**
 * The oxygen uptake one steady stretch of running or walking points to, in ml/kg/min.
 *
 * The energy cost comes from speed and slope (ACSM), how hard it was from the heart rate: the part
 * of the heart rate reserve in use is about the part of the oxygen reserve in use.
 */
fun vo2maxOf(speed: Double, slope: Double, heartRate: Double, resting: Int, max: Int): Double? {
    val effort = (heartRate - resting) / (max - resting)
    // Too easy says nothing, and above the threshold the relation bends.
    if (effort !in 0.45..0.92) return null
    val perMinute = speed * 60
    val cost =
        if (speed >= 2.0) 0.2 * perMinute + 0.9 * perMinute * slope
        else 0.1 * perMinute + 1.8 * perMinute * slope
    return (cost / effort + 3.5).takeIf { it in 15.0..95.0 }
}

/** What one workout says about VO2max, or null when it had no steady part. */
fun vo2maxOf(result: WorkoutResult, sport: Sport, resting: Int, max: Int): Double? {
    if (!sport.onFoot || max <= resting) return null
    // The first ten minutes the heart still catches up.
    val steady = result.moments.filter { it.timeMs >= 600_000 }
    val values = mutableListOf<Double>()
    var i = 0
    while (i < steady.size) {
        val from = steady[i]
        val window = steady.drop(i).takeWhile { it.timeMs < from.timeMs + 180_000 }
        i += max(1, window.size)
        val length = window.last().distance - from.distance
        if (window.last().timeMs - from.timeMs < 120_000 || length < 100) continue
        val speeds = window.mapNotNull { it.speed }
        val beats = window.mapNotNull { it.heartRate }
        if (speeds.size < window.size * 0.8 || beats.size < window.size * 0.8) continue
        val speed = speeds.average()
        if (speeds.any { abs(it - speed) > speed * 0.25 } || beats.max() - beats.min() > 15)
            continue
        val top = window.last().altitude
        val bottom = from.altitude
        val rise = if (top == null || bottom == null) 0.0 else top - bottom
        val slope = rise / length
        if (abs(slope) > 0.06) continue
        vo2maxOf(speed, slope, beats.average(), resting, max)?.let { values += it }
    }
    return if (values.size < 3) null else median(values)
}

fun median(values: List<Double>): Double {
    val sorted = values.sorted()
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
}

fun deviation(values: List<Double>): Double {
    if (values.size < 2) return 0.0
    val mean = values.average()
    return sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1))
}

/** The estimate from the last workouts. The method itself is good to about 5 % at best. */
fun estimate(values: List<Double>, atLeast: Int = 3): Estimate? {
    if (values.size < atLeast) return null
    val value = median(values)
    val error = max(value * 0.04, 1.5 * deviation(values) / sqrt(values.size.toDouble()))
    return Estimate(value, value - error, value + error, values.size)
}

/** Seconds for a race at one's best (Daniels and Gilbert). */
fun raceTime(vo2max: Double, metres: Double): Double {
    var fast = metres / 10.0 / 60
    var slow = metres / 0.8 / 60
    repeat(50) {
        val minutes = (fast + slow) / 2
        val v = metres / minutes
        val cost = -4.6 + 0.182258 * v + 0.000104 * v * v
        val part =
            0.8 + 0.1894393 * exp(-0.012778 * minutes) + 0.2989558 * exp(-0.1932605 * minutes)
        if (cost / part > vo2max) fast = minutes else slow = minutes
    }
    return slow * 60
}

/** Fitness and fatigue after each day, from the load of each day (Banister, 42 and 7 days). */
data class Form(val fitness: Double, val fatigue: Double) {
    val balance: Double
        get() = fitness - fatigue
}

fun form(dailyLoad: List<Double>): List<Form> {
    var fitness = 0.0
    var fatigue = 0.0
    return dailyLoad.map { load ->
        fitness += (load - fitness) * (1 - exp(-1.0 / 42))
        fatigue += (load - fatigue) * (1 - exp(-1.0 / 7))
        Form(fitness, fatigue)
    }
}

enum class Usual {
    UNKNOWN,
    BELOW,
    USUAL,
    ABOVE,
}

/**
 * Is today's value inside this person's own normal? Says nothing with less than two weeks of data.
 */
fun usual(today: Double, before: List<Double>): Usual {
    if (before.size < 14) return Usual.UNKNOWN
    val middle = median(before)
    val reach = max(1.5 * deviation(before), abs(middle) * 0.02)
    return when {
        today < middle - reach -> Usual.BELOW
        today > middle + reach -> Usual.ABOVE
        else -> Usual.USUAL
    }
}

/** What is usual for one person: the average, and the range most values lie in. */
data class Personal(val average: Double, val low: Double, val high: Double, val from: Int)

/** Says nothing about fewer than three values. The range leaves out a tenth at both ends. */
fun personal(values: List<Double>): Personal? {
    if (values.size < 3) return null
    val sorted = values.sorted()
    fun at(part: Double): Double {
        val place = part * (sorted.size - 1)
        val i = place.toInt().coerceAtMost(sorted.size - 2)
        return sorted[i] + (place - i) * (sorted[i + 1] - sorted[i])
    }
    return Personal(values.average(), at(0.1), at(0.9), values.size)
}

/**
 * Round numbers for an axis from [low] to [high], about [count] of them. [steps] are the distances
 * that are easy to read, for example 15 and 30 for seconds; without them 1, 2 and 5 of any size.
 */
fun axis(
    low: Double,
    high: Double,
    count: Int = 4,
    steps: List<Double> = emptyList(),
): List<Double> {
    val span = high - low
    if (!span.isFinite() || span <= 0) return listOf(low)
    val rough = span / count
    val size = 10.0.pow(floor(log10(rough)))
    val step =
        steps.firstOrNull { it >= rough * 0.7 }
            ?: listOf(1.0, 2.0, 5.0, 10.0).map { it * size }.first { it >= rough * 0.99 }
    val first = ceil(low / step - 1e-9).toLong()
    val last = floor(high / step + 1e-9).toLong()
    return (first..last).map { it * step }
}

/**
 * Round numbers around all from [low] to [high]: the first and the last are the ends of an axis. Of
 * the distances that give three to five parts it takes the one that leaves the least empty.
 * [smallest] is the finest distance the numbers are written with, [steps] as for [axis].
 */
fun ticksAround(
    low: Double,
    high: Double,
    smallest: Double = 0.0,
    steps: List<Double> = emptyList(),
): List<Double> {
    val span = high - low
    if (!span.isFinite() || span <= 0) return listOf(low, low + maxOf(1.0, smallest))
    val size = 10.0.pow(floor(log10(span)))
    val round =
        steps
            .ifEmpty { listOf(0.1, 0.2, 0.5, 1.0, 2.0, 5.0).map { it * size } }
            .filter { it >= smallest * 0.999 }
            .ifEmpty { listOf(smallest) }
    fun first(step: Double) = floor(low / step + 1e-9).toLong()
    fun last(step: Double) = ceil(high / step - 1e-9).toLong()
    fun parts(step: Double) = last(step) - first(step)
    val step =
        round.filter { parts(it) in 3..5 }.minByOrNull { parts(it) * it }
            ?: round.minBy { abs(parts(it) - 4) }
    return (first(step)..last(step)).map { it * step }
}

/**
 * The lowest and the highest of the values that belong together. A few that are far away, because
 * something was measured wrong, would press all others flat. With few values nobody can tell.
 */
fun usualSpan(values: List<Double>): ClosedFloatingPointRange<Double> {
    val sorted = values.sorted()
    if (sorted.size < 8) return sorted.first()..sorted.last()
    fun at(part: Double) = sorted[((sorted.size - 1) * part).toInt()]
    val reach = maxOf(5 * (at(0.75) - at(0.25)), abs(at(0.5)) * 0.1)
    val near = sorted.filter { it >= at(0.25) - reach && it <= at(0.75) + reach }
    return near.first()..near.last()
}

/**
 * Whether an average speed in m/s can be one of this sport. Services state runs of 900 m in 80
 * minutes: they don't know how long somebody stood still, so the pace isn't known either.
 */
fun Sport.believes(speed: Double): Boolean =
    when (this) {
        Sport.RUN -> speed in 1.4..7.5
        Sport.WALK -> speed in 0.7..3.0
        Sport.HIKE -> speed in 0.3..3.0
        Sport.RIDE -> speed in 2.0..20.0
        else -> true
    }

/** The fastest stretch of [metres] inside a workout, in milliseconds. */
fun bestEffort(track: List<CorrectedPoint>, metres: Double): Long? {
    var best: Long? = null
    var from = 0
    for (to in track.indices) {
        if (track[to].afterGap) from = to
        while (
            track[to].distance - track[from + if (from < to) 1 else 0].distance >= metres &&
                from < to
        ) from++
        val length = track[to].distance - track[from].distance
        if (length >= metres) {
            val time = ((track[to].timeMs - track[from].timeMs) * metres / length).toLong()
            if (best == null || time < best) best = time
        }
    }
    return best
}

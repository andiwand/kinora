package at.stefl.kinora.core

/** One minute of everyday life from one source. Null means nobody measured. */
data class Minute(
    /** Minutes since 1970, UTC. */
    val minute: Long,
    val source: Source,
    val steps: Int = 0,
    val floors: Double = 0.0,
    val metres: Double = 0.0,
    val energy: Double = 0.0,
    val heartRate: Int? = null,
)

data class DayResult(
    val steps: Int,
    val floors: Int,
    val metres: Double,
    val movingMinutes: Int,
    /** All energy of the day, rest included, when the watch or the profile knows it. */
    val energy: Double?,
    val activeEnergy: Double?,
    val stepsByHour: List<Int>,
    /** [activeEnergy] by the hour it was used in. */
    val activeByHour: List<Double>,
    /** The average heart rate of every five minutes, null where nothing was measured. */
    val heartRate: List<Int?>,
    val lowestHeartRate: Int?,
    val highestHeartRate: Int?,
    /** False when no device has counted anything yet. Then zero steps are not a fact. */
    val measured: Boolean,
)

/** From this many steps in a minute on, somebody walks briskly. */
const val MOVING_STEPS = 60
private const val BLOCK_MINUTES = 15

/** For every minute the heart rate of the best source that measured one. */
fun heartByMinute(minutes: List<Minute>): Map<Long, Int> =
    minutes
        .filter { it.heartRate != null }
        .groupBy { it.minute }
        .mapValues { (_, all) -> all.minBy { it.source.ordinal }.heartRate!! }

/** Turns beats that arrive one by one into the average of each minute. */
class MinuteHeart {
    private var minute = -1L
    private var sum = 0L
    private var count = 0

    /** The minute before, when this beat begins a new one. */
    fun add(timeMs: Long, heartRate: Int): Minute? {
        val now = timeMs / 60_000
        val done = if (now != minute) end() else null
        minute = now
        sum += heartRate
        count++
        return done
    }

    /** What there is of the minute under way. */
    fun end(): Minute? {
        val rate = if (count > 0) Math.round(sum.toDouble() / count).toInt() else return null
        sum = 0
        count = 0
        return Minute(minute, Source.STRAP, heartRate = rate)
    }
}

/**
 * One day out of the minutes of all devices. Phone and watch see the same steps, so in each quarter
 * of an hour only the source that saw more counts: the other one lay on a table.
 *
 * Floors and energy come from the source that measured them, even where another one saw more steps.
 *
 * @param start the first minute of the day, @param now the minute it is, for the energy at rest.
 * @param end the first minute of the next day: when the clocks change, a day has 23 or 25 hours.
 * @param minuteOfDay what the clock on the wall shows, in minutes since midnight.
 */
fun day(
    minutes: List<Minute>,
    start: Long,
    now: Long,
    profile: Profile,
    year: Int,
    end: Long = start + 24 * 60,
    minuteOfDay: (Long) -> Int = { (it - start).toInt() },
): DayResult {
    val own = minutes.filter { it.minute in start until end }
    val blocks =
        own.groupBy { (it.minute - start) / BLOCK_MINUTES }
            .values
            .map { block -> block.groupBy { it.source }.values }
    val counted = blocks.flatMap { sources -> sources.maxBy { b -> b.sumOf { it.steps } } }
    val climbing = blocks.flatMap { sources -> sources.maxBy { b -> b.sumOf { it.floors } } }
    val burning = blocks.flatMap { sources -> sources.maxBy { b -> b.sumOf { it.energy } } }
    val byHour = IntArray(24)
    for (m in counted) byHour[minuteOfDay(m.minute) / 60] += m.steps

    val bestBeats = heartByMinute(own)
    val slots = bestBeats.entries.groupBy({ minuteOfDay(it.key) / 5 }, { it.value })
    val line = (0 until 288).map { slots[it]?.average()?.toInt() }

    val max = profile.maxHeartRateOr(year)
    val moving =
        counted.filter { it.steps >= MOVING_STEPS }.map { it.minute }.toSet() +
            if (max == null) emptySet() else bestBeats.filter { it.value >= 0.6 * max }.keys
    val restPerMinute = profile.restingEnergy(year)?.div(24 * 60)
    val elapsed = (now - start).coerceIn(0, end - start)
    val measured = burning.sumOf { it.energy }
    val active =
        when {
            restPerMinute == null -> null
            measured > 0 ->
                (measured - restPerMinute * burning.count { it.energy > 0 }).coerceAtLeast(0.0)
            // Without a watch: half a kilocalorie per kilogram and kilometre on foot.
            else -> counted.sumOf { it.metres } / 1000 * 0.5 * (profile.weightKg ?: 0.0)
        }
    val activeByHour = DoubleArray(24)
    if (restPerMinute != null)
        if (measured > 0)
            for (m in burning) {
                if (m.energy > 0)
                    activeByHour[minuteOfDay(m.minute) / 60] += m.energy - restPerMinute
            }
        else
            for (m in counted) activeByHour[minuteOfDay(m.minute) / 60] +=
                m.metres / 1000 * 0.5 * (profile.weightKg ?: 0.0)
    return DayResult(
        steps = counted.sumOf { it.steps },
        floors = climbing.sumOf { it.floors }.toInt(),
        metres = counted.sumOf { it.metres },
        movingMinutes = moving.size,
        energy =
            restPerMinute?.let { it * elapsed + (active ?: 0.0) } ?: measured.takeIf { it > 0 },
        activeEnergy = active,
        stepsByHour = byHour.toList(),
        activeByHour = activeByHour.toList(),
        heartRate = line,
        lowestHeartRate = line.filterNotNull().minOrNull(),
        highestHeartRate = line.filterNotNull().maxOrNull(),
        // A strap counts no steps.
        measured = own.any { it.source != Source.STRAP },
    )
}

/** The calmest half hour of a day, or null with too little heart rate to tell. */
fun restingHeartRate(minutes: List<Minute>): Int? {
    val walked = minutes.filter { it.steps > 0 }.map { it.minute }.toSet()
    val beats = heartByMinute(minutes).filter { it.key !in walked }.toSortedMap().toList()
    if (beats.size < 60) return null
    return beats
        .windowed(30, 5)
        .filter { it.last().first - it.first().first < 60 }
        .minOfOrNull { window -> window.map { it.second }.average() }
        ?.toInt()
}

/** A stretch of everyday life that looks like a workout. */
data class Detected(
    val from: Long,
    val to: Long,
    val sport: Sport,
    val steps: Int,
    val metres: Double,
)

/**
 * Finds walks and runs of ten minutes and more in the minutes of a day. A short stop, for example
 * at a traffic light, doesn't end one.
 */
fun detect(minutes: List<Minute>, atLeast: Int = 10, stop: Int = 2): List<Detected> {
    val steps = minutes.groupBy { it.minute }.mapValues { (_, all) -> all.maxBy { it.steps } }
    val busy = steps.values.filter { it.steps >= MOVING_STEPS }.sortedBy { it.minute }
    val groups = mutableListOf<MutableList<Minute>>()
    for (m in busy) {
        if (groups.isEmpty() || m.minute - groups.last().last().minute > stop + 1)
            groups += mutableListOf(m)
        else groups.last() += m
    }
    return groups
        .filter { it.last().minute - it.first().minute + 1 >= atLeast }
        .map { group ->
            val cadence = median(group.map { it.steps.toDouble() })
            Detected(
                group.first().minute,
                group.last().minute + 1,
                if (cadence >= 140) Sport.RUN else Sport.WALK,
                group.sumOf { it.steps },
                group.sumOf { it.metres },
            )
        }
}

/**
 * Shares what was counted between two times (milliseconds since 1970) among the minutes in between.
 * The parts add up to [value].
 */
fun spread(fromMs: Long, toMs: Long, value: Double): List<Pair<Long, Double>> {
    val first = fromMs / 60_000
    val length = toMs - fromMs
    if (length <= 0) return listOf(first to value)
    return (first..(toMs - 1) / 60_000).map { minute ->
        val part = minOf(toMs, (minute + 1) * 60_000) - maxOf(fromMs, minute * 60_000)
        minute to value * part / length
    }
}

/** As [spread], in whole numbers. */
fun spread(fromMs: Long, toMs: Long, value: Int): List<Pair<Long, Int>> {
    var sum = 0.0
    var given = 0
    return spread(fromMs, toMs, value.toDouble()).map { (minute, part) ->
        sum += part
        val whole = Math.round(sum).toInt() - given
        given += whole
        minute to whole
    }
}

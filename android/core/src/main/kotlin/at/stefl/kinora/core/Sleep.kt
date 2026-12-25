package at.stefl.kinora.core

enum class Phase {
    AWAKE,
    DREAM,
    LIGHT,
    DEEP,
}

/** Minutes since 1970, from inclusive, to exclusive. */
data class PhaseSpan(val from: Long, val to: Long, val phase: Phase) {
    val minutes: Long
        get() = to - from
}

data class Night(
    val from: Long,
    val to: Long,
    val phases: List<PhaseSpan>,
    val lowestHeartRate: Int?,
) {
    /** Null where nothing is known. */
    fun phaseAt(minute: Long): Phase? =
        phases.firstOrNull { minute >= it.from && minute < it.to }?.phase

    fun minutes(phase: Phase): Long = phases.filter { it.phase == phase }.sumOf { it.minutes }

    /** Whether more is known than when somebody was awake. */
    val hasPhases: Boolean
        get() = phases.any { it.phase != Phase.AWAKE }

    val asleep: Long
        get() = (if (hasPhases) phases.sumOf { it.minutes } else to - from) - minutes(Phase.AWAKE)
}

/** Joins stretches of sleep with short interruptions. Keeps what is long enough to be a sleep. */
fun joinSleep(asleep: List<LongRange>, interruption: Int = 45, atLeast: Int = 20): List<LongRange> {
    val joined = mutableListOf<LongRange>()
    for (span in asleep.filter { it.last > it.first }.sortedBy { it.first }) {
        val last = joined.lastOrNull()
        if (last != null && span.first - last.last <= interruption)
            joined[joined.size - 1] = last.first..maxOf(last.last, span.last)
        else joined += span
    }
    return joined.filter { it.last - it.first >= atLeast }
}

/** The times awake within a [night], between the stretches of sleep. */
fun awakeWithin(night: LongRange, asleep: List<LongRange>): List<LongRange> {
    val awake = mutableListOf<LongRange>()
    var until = night.first
    for (span in asleep.filter { it.last > it.first }.sortedBy { it.first }) {
        if (span.last <= night.first || span.first >= night.last) continue
        if (span.first > until) awake += until..span.first
        until = maxOf(until, span.last)
    }
    return awake
}

private const val EPOCH = 5

/**
 * Our own estimate of the phases, from heart rate and movement alone. Deep sleep has the slowest
 * and calmest heart, mostly early in the night; dreams have a faster, restless one, mostly late.
 * Studies reach about 60 to 70 % agreement with a sleep laboratory this way, so the app always
 * calls it an estimate.
 *
 * @param awake when the watch itself said that its wearer was awake.
 */
fun night(
    from: Long,
    to: Long,
    minutes: List<Minute>,
    awake: List<LongRange> = emptyList(),
): Night {
    val own = minutes.filter { it.minute in from until to }
    val beats = heartByMinute(own).toList()
    val lowest = beats.minOfOrNull { it.second }
    val epochs = ((to - from) / EPOCH).toInt()
    // Less than a value in half of the epochs is not enough for phases.
    if (epochs < 6 || beats.map { (it.first - from) / EPOCH }.toSet().size < epochs / 2)
        return Night(
            from,
            to,
            awake.map { PhaseSpan(it.first, it.last, Phase.AWAKE) },
            lowest,
        )

    val means = DoubleArray(epochs) { Double.NaN }
    val restless = DoubleArray(epochs)
    val moved = BooleanArray(epochs)
    for (e in 0 until epochs) {
        val start = from + e * EPOCH
        val around = beats.filter { it.first >= start - EPOCH && it.first < start + 2 * EPOCH }
        val values = around.map { it.second.toDouble() }
        if (values.isNotEmpty()) means[e] = values.average()
        restless[e] = deviation(values)
        moved[e] =
            own.filter { it.minute >= start && it.minute < start + EPOCH }.sumOf { it.steps } > 5 ||
                awake.sumOf {
                    (minOf(it.last, start + EPOCH) - maxOf(it.first, start)).coerceAtLeast(0)
                } * 2 > EPOCH
    }
    for (e in 1 until epochs) if (means[e].isNaN()) means[e] = means[e - 1]
    val known = means.filter { !it.isNaN() }.sorted()
    val calm = known[known.size * 35 / 100]
    val quick = known[known.size * 70 / 100]
    val middle = median(restless.toList())

    val phases =
        Array(epochs) { e ->
            val late = e.toDouble() / epochs
            when {
                moved[e] -> Phase.AWAKE
                means[e] <= calm && restless[e] <= middle * 1.2 && late < 0.75 && e >= 2 ->
                    Phase.DEEP
                (means[e] >= quick || restless[e] > middle * 1.5) && late > 0.15 -> Phase.DREAM
                else -> Phase.LIGHT
            }
        }
    // A single epoch between two equal ones is noise.
    for (e in 1 until epochs - 1) if (phases[e] != Phase.AWAKE && phases[e - 1] == phases[e + 1])
        phases[e] = phases[e - 1]

    val spans = mutableListOf<PhaseSpan>()
    phases.forEachIndexed { e, phase ->
        val start = from + e * EPOCH
        val end = if (e == epochs - 1) to else start + EPOCH
        val last = spans.lastOrNull()
        if (last?.phase == phase) spans[spans.size - 1] = last.copy(to = end)
        else spans += PhaseSpan(start, end, phase)
    }
    return Night(from, to, spans, lowest)
}

/**
 * Heart rate variability (RMSSD) in milliseconds from beat-to-beat intervals. Beats that jump by
 * more than a fifth are extra beats or errors and don't count.
 */
fun rmssd(intervals: List<Double>): Double? {
    val squares =
        intervals.zipWithNext().mapNotNull { (a, b) ->
            if (a !in 300.0..2000.0 || kotlin.math.abs(b - a) > a * 0.2) null else (b - a) * (b - a)
        }
    return if (squares.size < 60) null else kotlin.math.sqrt(squares.average())
}

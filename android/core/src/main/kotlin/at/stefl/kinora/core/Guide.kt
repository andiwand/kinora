package at.stefl.kinora.core

/** Where one is in a planned workout. */
data class Progress(
    val index: Int,
    val placed: PlannedWorkout.Placed,
    val next: Step?,
    /** What is left of the step, or null when it has no such end. */
    val leftMetres: Double?,
    val leftMs: Long?,
    /** 0 to 1, or null for a step without an end. */
    val part: Double?,
) {
    val over: Boolean
        get() = (leftMetres != null && leftMetres <= 0) || (leftMs != null && leftMs <= 0)
}

/**
 * The step under way. Each step begins with a lap, so the number of laps says which one it is, and
 * a recording that was cut off goes on in the right place.
 *
 * @param lap counts from 1. @param sinceMs and [sinceMetres] are what the lap under way has so far.
 * @return null when all steps are done.
 */
fun progress(workout: PlannedWorkout, lap: Int, sinceMs: Long, sinceMetres: Double): Progress? {
    val steps = workout.steps
    val placed = steps.getOrNull(lap - 1) ?: return null
    val step = placed.step
    return Progress(
        lap - 1,
        placed,
        steps.getOrNull(lap)?.step,
        step.metres?.let { it - sinceMetres },
        step.timeMs?.let { it - sinceMs },
        step.metres?.let { (sinceMetres / it).coerceIn(0.0, 1.0) }
            ?: step.timeMs?.let { (sinceMs.toDouble() / it).coerceIn(0.0, 1.0) },
    )
}

/** Something to say or to feel while training. */
sealed interface Cue {
    /** A step begins. */
    data class Begins(val placed: PlannedWorkout.Placed) : Cue

    /** The step ends in a few seconds. */
    data object Soon : Cue

    /** Beside the target. [low] means too slow, or a heart rate too low. */
    data class Beside(val low: Boolean, val value: Double, val target: Target) : Cue

    data object Back : Cue

    data object Done : Cue
}

/** Where a value lies: below, inside or above the range. */
fun sideOf(target: Target, speed: Double?, heartRate: Int?, maxHeartRate: Int?): Int? {
    val (value, range) = placeOf(target, speed, heartRate, maxHeartRate) ?: return null
    return if (value < range.start) -1 else if (value > range.endInclusive) 1 else 0
}

/** What is compared, and with which range. Null when nobody measures it. */
fun placeOf(
    target: Target,
    speed: Double?,
    heartRate: Int?,
    maxHeartRate: Int?,
): Pair<Double, ClosedFloatingPointRange<Double>>? =
    when (target) {
        is Target.Speed -> speed?.let { it to target.low..target.high }
        is Target.Heart ->
            heartRate?.let { it.toDouble() to target.low.toDouble()..target.high.toDouble() }
        is Target.Zone ->
            if (heartRate == null || maxHeartRate == null) null
            else {
                val low =
                    if (target.low == 1) 0.0 else (0.5 + 0.1 * (target.low - 1)) * maxHeartRate
                val high = if (target.high == 5) 250.0 else (0.5 + 0.1 * target.high) * maxHeartRate
                heartRate.toDouble() to low..high
            }
    }

/**
 * Decides when it is worth disturbing somebody. A value has to be beside the target for a while,
 * and the same is said again only after a longer one: a watch that nags is taken off.
 */
class Coach(private val maxHeartRate: Int?) {
    private var index = -1
    private var stepSince = 0L
    private var soon = false
    private var outside = 0
    private var outsideSince = 0L
    private var said = 0
    private var saidAt = 0L
    private var finished = false

    /** @param nowMs the time without pauses. Call it about once a second. */
    fun look(progress: Progress?, nowMs: Long, speed: Double?, heartRate: Int?): List<Cue> {
        if (progress == null) {
            if (finished || index < 0) return emptyList()
            finished = true
            return listOf(Cue.Done)
        }
        val cues = mutableListOf<Cue>()
        val step = progress.placed.step
        if (progress.index != index) {
            index = progress.index
            stepSince = nowMs
            soon = false
            outside = 0
            said = 0
            cues += Cue.Begins(progress.placed)
        }
        val length = step.timeMs ?: Long.MAX_VALUE
        // At the speed of now, so that the last metres of an interval are announced as well.
        val left =
            progress.leftMs
                ?: progress.leftMetres?.let { m ->
                    speed?.takeIf { it > 0.5 }?.let { (m / it * 1000).toLong() }
                }
        if (
            !soon &&
                left != null &&
                left in 1..5_000 &&
                nowMs - stepSince > 10_000 &&
                length > 15_000
        ) {
            soon = true
            cues += Cue.Soon
        }
        // Nobody changes their pace for the last five seconds.
        val target = step.target?.takeIf { !soon } ?: return cues
        // Pace is the last half minute, and the heart needs even longer to follow.
        val settle = if (target is Target.Speed) 25_000 else 90_000
        if (nowMs - stepSince < settle) return cues
        val side = sideOf(target, speed, heartRate, maxHeartRate)
        if (side == null) {
            // Without a value nobody knows, so ten seconds begin again.
            outsideSince = nowMs
            return cues
        }
        if (side != outside) {
            outside = side
            outsideSince = nowMs
        }
        val lasted = nowMs - outsideSince
        if (side == 0) {
            if (said != 0 && lasted >= 5_000) {
                said = 0
                cues += Cue.Back
            }
        } else if (lasted >= 10_000 && (said != side || nowMs - saidAt >= 60_000)) {
            said = side
            saidAt = nowMs
            val value = placeOf(target, speed, heartRate, maxHeartRate)!!.first
            cues += Cue.Beside(side < 0, value, target)
        }
        return cues
    }
}

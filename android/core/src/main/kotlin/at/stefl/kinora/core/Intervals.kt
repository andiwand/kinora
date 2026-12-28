package at.stefl.kinora.core

import java.io.Serializable
import kotlin.math.roundToInt

/** What to hold on to during a hard part. */
enum class Aim {
    NONE,
    PACE,
    ZONE,
}

/** Fine steps for short times, coarse ones for long times. In seconds. */
fun timeStep(seconds: Int): Int = if (seconds >= 180) 60 else 15

/** The same for distances, in metres. */
fun metreStep(metres: Int): Int = if (metres >= 2000) 500 else if (metres >= 400) 100 else 50

/**
 * Intervals as a few numbers to turn up and down: a warm-up, the same hard part some times with a
 * rest behind each, and a cool-down. Everything else needs the text of spec/plan.md.
 */
data class Intervals(
    val warmUpMinutes: Int = 10,
    val times: Int = 5,
    /** Whether [metres] says how long each one is, or [seconds]. The other is only remembered. */
    val byMetres: Boolean = true,
    val metres: Int = 800,
    val seconds: Int = 180,
    val restSeconds: Int = 120,
    val coolDownMinutes: Int = 10,
    val aim: Aim = Aim.NONE,
    /** Seconds per kilometre, give or take five. */
    val pace: Int = 300,
    val zone: Int = 4,
) : Serializable {
    val target: Target?
        get() =
            when (aim) {
                Aim.NONE -> null
                Aim.PACE -> Target.Speed(1000.0 / (pace + 5), 1000.0 / (pace - 5))
                Aim.ZONE -> Target.Zone(zone, zone)
            }

    val work: Step
        get() =
            if (byMetres) Step(StepKind.WORK, metres = metres.toDouble(), target = target)
            else Step(StepKind.WORK, timeMs = seconds * 1000L, target = target)

    /** Nothing stands for a part that takes no time. */
    fun blocks(): List<Block> {
        fun part(kind: StepKind, seconds: Int) =
            if (seconds == 0) emptyList() else listOf(Step(kind, timeMs = seconds * 1000L))
        return listOf(
                Block(1, part(StepKind.WARM_UP, warmUpMinutes * 60)),
                Block(times, listOf(work) + part(StepKind.REST, restSeconds)),
                Block(1, part(StepKind.COOL_DOWN, coolDownMinutes * 60)),
            )
            .filter { it.steps.isNotEmpty() }
    }

    companion object {
        /** The numbers behind [blocks], or null when these can't say all that is in them. */
        fun of(blocks: List<Block>): Intervals? {
            val steps = blocks.flatMap { it.steps }
            fun seconds(kind: StepKind) =
                ((steps.firstOrNull { it.kind == kind }?.timeMs ?: 0) / 1000).toInt()
            val work = steps.firstOrNull { it.kind == StepKind.WORK } ?: return null
            val usual = Intervals()
            val target = work.target
            val found =
                Intervals(
                    warmUpMinutes = seconds(StepKind.WARM_UP) / 60,
                    times = blocks.maxOf { it.times },
                    byMetres = work.metres != null,
                    metres = work.metres?.roundToInt() ?: usual.metres,
                    seconds = work.timeMs?.let { (it / 1000).toInt() } ?: usual.seconds,
                    restSeconds = seconds(StepKind.REST),
                    coolDownMinutes = seconds(StepKind.COOL_DOWN) / 60,
                    aim =
                        when (target) {
                            null -> Aim.NONE
                            is Target.Zone -> Aim.ZONE
                            else -> Aim.PACE
                        },
                    pace =
                        (target as? Target.Speed)?.let {
                            ((1000 / it.low + 1000 / it.high) / 2).roundToInt()
                        } ?: usual.pace,
                    zone = (target as? Target.Zone)?.low ?: usual.zone,
                )
            // Whatever was left out above shows here.
            return found.takeIf { writeSteps(it.blocks()) == writeSteps(blocks) }
        }
    }
}

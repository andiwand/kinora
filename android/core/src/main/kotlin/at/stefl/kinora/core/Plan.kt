package at.stefl.kinora.core

import java.time.DayOfWeek
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** What a step of a workout is for. */
enum class StepKind {
    WARM_UP,
    WORK,
    REST,
    COOL_DOWN,
}

/** The range one should stay in during a step. */
sealed interface Target {
    /** Metres per second, the slow end first. */
    data class Speed(val low: Double, val high: Double, val asPace: Boolean = true) : Target

    /** Beats per minute. */
    data class Heart(val low: Int, val high: Int) : Target

    /** Heart rate zones, 1 to 5. */
    data class Zone(val low: Int, val high: Int) : Target
}

/** One step. Without metres and time it lasts until the lap button. */
data class Step(
    val kind: StepKind,
    val metres: Double? = null,
    val timeMs: Long? = null,
    val target: Target? = null,
    /** What else was written, for example "uphill". */
    val note: String = "",
)

data class Block(val times: Int, val steps: List<Step>)

/** A workout somebody planned: a name, a sport, and steps if it has any. */
data class PlannedWorkout(val title: String, val sport: Sport, val blocks: List<Block>) {
    /** A step with its place in the repeats. */
    data class Placed(val step: Step, val round: Int, val rounds: Int)

    val steps: List<Placed> by lazy {
        blocks.flatMap { b -> (1..b.times).flatMap { r -> b.steps.map { Placed(it, r, b.times) } } }
    }

    /** The metres of all steps, with [speed] for those that only have a time. */
    fun metres(speed: Double): Double = steps.sumOf { (step) ->
        step.metres
            ?: (step.timeMs ?: 0) / 1000.0 *
                ((step.target as? Target.Speed)?.let { (it.low + it.high) / 2 }
                    ?: if (step.kind == StepKind.REST) speed * 0.8 else speed)
    }

    /** The time of all steps, with [speed] for those that only have a distance. */
    fun timeMs(speed: Double): Long = steps.sumOf { (step) ->
        step.timeMs
            ?: ((step.metres ?: 0.0) /
                    ((step.target as? Target.Speed)?.let { (it.low + it.high) / 2 } ?: speed) *
                    1000)
                .roundToLong()
    }
}

data class PlannedDay(val day: DayOfWeek, val workout: PlannedWorkout)

data class PlanWeek(val title: String, val days: List<PlannedDay>)

data class Plan(val title: String, val notes: String, val weeks: List<PlanWeek>)

/** What the reader didn't understand, and where. */
data class PlanError(val line: Int, val text: String, val what: What) {
    enum class What {
        DAY,
        WEEK,
        STEP,
        AMOUNT,
        TARGET,
        REPEAT,
        EMPTY,
    }
}

class PlanException(val what: PlanError.What, val part: String) : Exception("$what: $part")

data class ReadPlan(val plan: Plan?, val errors: List<PlanError>)

private const val NUMBER = """[0-9]+(?:[.,][0-9]+)?"""
private val DISTANCE =
    Regex(
        """^($NUMBER)\s*(kilometers?|kilometres?|km|meters?|metres?|m)\b""",
        RegexOption.IGNORE_CASE,
    )
private val DURATION =
    Regex(
        """^([0-9]+:[0-9]{2}|$NUMBER)\s*(hours?|hrs?|h|minutes?|mins?|min|seconds?|secs?|sec|s)\b\.?""",
        RegexOption.IGNORE_CASE,
    )
private val REPEAT = Regex("""^([0-9]+)\s*[x×*]\s*(.+)$""", RegexOption.IGNORE_CASE)
private val WARM_UP = Regex("""\bwarm(ing)?[- ]?up\b""", RegexOption.IGNORE_CASE)
private val COOL_DOWN = Regex("""\b(cool(ing)?|warm)[- ]?down\b""", RegexOption.IGNORE_CASE)
private val REST =
    Regex("""\b(rest|recover(y)?|jog(ging)?|walk(ing)?|pause|float)\b""", RegexOption.IGNORE_CASE)
private val PLAIN = Regex("""\b(run|ride|work)\b""", RegexOption.IGNORE_CASE)
private val OPEN = Regex("""^(open|until lap)\b""", RegexOption.IGNORE_CASE)

/** An amount in the middle of a text, where nothing should be left over. */
private val AMOUNT =
    Regex(
        """[0-9]\s*(km|kilomet[a-z]+|m|met(er|re)s?|h|hours?|min|minutes?|s|sec|seconds?)\b|[0-9]\s*[x×*]|[x×*]\s*[0-9]""",
        RegexOption.IGNORE_CASE,
    )
private val THOUSANDS = Regex("""^[0-9]{1,3}[.,][0-9]{3}$""")

private fun number(text: String): Double =
    text.replace(',', '.').toDoubleOrNull() ?: fail(PlanError.What.AMOUNT, text)

private fun fail(what: PlanError.What, part: String): Nothing = throw PlanException(what, part)

/** Splits at commas outside brackets. A comma between two digits belongs to a number. */
private fun parts(text: String): List<String> {
    val result = mutableListOf<String>()
    var depth = 0
    val now = StringBuilder()
    text.forEachIndexed { i, c ->
        when {
            c == '(' -> depth++
            c == ')' -> depth--
        }
        val inside = i > 0 && i + 1 < text.length && text[i - 1].isDigit() && text[i + 1].isDigit()
        if ((c == ',' && !inside || c == ';') && depth == 0) {
            result += now.toString()
            now.clear()
        } else now.append(c)
    }
    if (depth != 0) fail(PlanError.What.REPEAT, text.trim())
    return (result + now.toString()).map { it.trim() }.filter { it.isNotEmpty() }
}

private fun seconds(text: String): Double? {
    val (minutes, seconds) = text.split(':').takeIf { it.size == 2 } ?: return null
    return (minutes.toIntOrNull() ?: return null) * 60.0 + (seconds.toIntOrNull() ?: return null)
}

/** A pace, a speed, a heart rate or a zone, as written behind the @. */
fun readTarget(text: String): Target {
    fun wrong(): Nothing = fail(PlanError.What.TARGET, text.trim())
    val clean = text.trim().lowercase(Locale.ROOT).replace('–', '-').replace('—', '-')
    Regex("""^(?:zone|z)\s*([1-5])(?:\s*-\s*(?:zone|z)?\s*([1-5]))?$""").find(clean)?.let {
        val low = it.groupValues[1].toInt()
        val high = it.groupValues[2].toIntOrNull() ?: low
        return Target.Zone(minOf(low, high), maxOf(low, high))
    }
    Regex("""^([0-9]{2,3})(?:\s*-\s*([0-9]{2,3}))?\s*bpm$""").find(clean)?.let {
        val low = it.groupValues[1].toInt()
        val high = it.groupValues[2].toIntOrNull()
        val range = if (high == null) low - 5 to low + 5 else minOf(low, high) to maxOf(low, high)
        if (range.first < 40 || range.second > 230) wrong()
        return Target.Heart(range.first, range.second)
    }
    Regex("""^($NUMBER)(?:\s*-\s*($NUMBER))?\s*(?:km/h|kmh|kph)$""").find(clean)?.let {
        val low = number(it.groupValues[1])
        val high = it.groupValues[2].takeIf(String::isNotEmpty)?.let(::number)
        val range =
            if (high == null) low * 0.97 to low * 1.03 else minOf(low, high) to maxOf(low, high)
        if (range.first < 1 || range.second > 100) wrong()
        return Target.Speed(range.first / 3.6, range.second / 3.6, asPace = false)
    }
    Regex(
            """^([0-9]{1,2}:[0-9]{2})(?:\s*-\s*([0-9]{1,2}:[0-9]{2}))?\s*(?:min)?\s*(?:/|per)?\s*(?:km)?$"""
        )
        .find(clean)
        ?.let {
            val one = seconds(it.groupValues[1]) ?: wrong()
            val two = seconds(it.groupValues[2])
            // One number is meant as "about": five seconds to both sides.
            val slow = if (two == null) one + 5 else maxOf(one, two)
            val fast = if (two == null) one - 5 else minOf(one, two)
            if (fast < 120 || slow > 1500) wrong()
            return Target.Speed(1000 / slow, 1000 / fast)
        }
    wrong()
}

private fun readStep(text: String): Step {
    val at = text.indexOf('@')
    val target = if (at < 0) null else readTarget(text.substring(at + 1))
    var rest = (if (at < 0) text else text.substring(0, at)).trim()
    var metres: Double? = null
    var time = 0L
    val distance = DISTANCE.find(rest)
    if (distance != null) {
        val unit = distance.groupValues[2].lowercase(Locale.ROOT)
        val value = distance.groupValues[1]
        val far =
            if (unit.startsWith("k")) number(value) * 1000
            // 10,000 m are ten kilometres and not ten metres, and so are 10.000 m.
            else if (THOUSANDS.matches(value)) number(value.filter(Char::isDigit))
            else number(value)
        // Or 16.1 km would be a hair more than that.
        metres = (far * 10).roundToLong() / 10.0
        rest = rest.substring(distance.range.last + 1)
    } else
        while (true) {
            val found = DURATION.find(rest.trim()) ?: break
            val unit = found.groupValues[2].lowercase(Locale.ROOT)
            val value = found.groupValues[1]
            // 1:30 min is a minute and a half, 1:30 h an hour and a half.
            val amount = seconds(value)?.div(60) ?: number(value)
            time +=
                (amount *
                        when (unit.first()) {
                            'h' -> 3_600_000
                            'm' -> 60_000
                            else -> 1000
                        })
                    .roundToLong()
            rest = rest.trim().substring(found.range.last + 1)
        }
    val open = OPEN.find(rest.trim())
    if (metres == null && time == 0L && open == null) fail(PlanError.What.AMOUNT, text.trim())
    if (open != null) rest = rest.trim().substring(open.range.last + 1)
    if (metres != null && metres !in 10.0..500_000.0 || time > 24 * 3_600_000L)
        fail(PlanError.What.AMOUNT, text.trim())
    // "6 x 400 m with 90 s rest" says more than one step can hold.
    if (AMOUNT.containsMatchIn(rest)) fail(PlanError.What.STEP, text.trim())
    val kind =
        when {
            WARM_UP.containsMatchIn(rest) -> StepKind.WARM_UP
            COOL_DOWN.containsMatchIn(rest) -> StepKind.COOL_DOWN
            REST.containsMatchIn(rest) -> StepKind.REST
            else -> StepKind.WORK
        }
    val note =
        listOf(WARM_UP, COOL_DOWN, PLAIN)
            .fold(rest) { left, known -> left.replace(known, "") }
            // These mean something in the text of a plan, and it has to be readable again.
            .replace(Regex("""[(),;@|\s]+"""), " ")
            .take(60)
            .trim(' ', '-', '.')
    return Step(
        kind,
        metres,
        time.takeIf { it > 0 && metres == null },
        target,
        // "Rest" says no more than the kind, "easy jog" does.
        if (kind == StepKind.REST && note.lowercase(Locale.ROOT) in setOf("rest", "recovery")) ""
        else note,
    )
}

/** Reads the steps of a workout: "2 km warm-up, 5 x (800 m @ 4:40-4:50, 2 min jog)". */
fun readSteps(text: String): List<Block> {
    val blocks = mutableListOf<Block>()
    val single = mutableListOf<Step>()
    fun finish() {
        if (single.isNotEmpty()) blocks += Block(1, single.toList())
        single.clear()
    }
    // Brackets around everything, or around some steps that aren't repeated, change nothing.
    val all =
        parts(text).flatMap {
            if (it.startsWith("(") && it.endsWith(")")) parts(it.substring(1, it.length - 1))
            else listOf(it)
        }
    for (part in all) {
        val repeat = REPEAT.find(part)
        if (repeat == null) {
            single += readStep(part)
            continue
        }
        finish()
        val times =
            repeat.groupValues[1].toIntOrNull()?.takeIf { it in 1..100 }
                ?: fail(PlanError.What.REPEAT, part)
        val inner = repeat.groupValues[2].trim()
        // Repeats inside repeats would be hard to follow while running, too.
        if (inner.drop(1).contains('(')) fail(PlanError.What.REPEAT, part)
        val steps =
            if (inner.startsWith("(")) {
                if (!inner.endsWith(")")) fail(PlanError.What.REPEAT, part)
                parts(inner.substring(1, inner.length - 1)).map(::readStep)
            } else listOf(readStep(inner))
        if (steps.isEmpty()) fail(PlanError.What.REPEAT, part)
        blocks += Block(times, steps)
    }
    finish()
    return blocks
}

private val SPORT_WORDS =
    mapOf(
        "run" to Sport.RUN,
        "walk" to Sport.WALK,
        "hike" to Sport.HIKE,
        "ride" to Sport.RIDE,
        "bike" to Sport.RIDE,
        "cycling" to Sport.RIDE,
        "strength" to Sport.STRENGTH,
        "other" to Sport.OTHER,
    )

/** The sport in brackets at the end of a title. */
private val SPORT_BEHIND = Regex("""\(([A-Za-z]+)\)\s*$""")

private fun sportBehind(title: String): Sport? =
    SPORT_BEHIND.find(title)?.let { SPORT_WORDS[it.groupValues[1].lowercase(Locale.ROOT)] }

/** Reads "Intervals (run) | 2 km warm-up, 5 x (...)". Without a sport it is a run. */
fun readWorkout(text: String): PlannedWorkout {
    val bar = text.indexOf('|')
    var title = (if (bar < 0) text else text.substring(0, bar)).trim()
    val behind = sportBehind(title)
    if (behind != null) title = title.replace(SPORT_BEHIND, "").trim()
    if (title.isEmpty()) fail(PlanError.What.EMPTY, text.trim())
    return PlannedWorkout(
        title.take(80),
        behind ?: Sport.RUN,
        if (bar < 0) emptyList() else readSteps(text.substring(bar + 1)),
    )
}

/**
 * Reads a plan. It is forgiving, because people and language models write it: see spec/plan.md. A
 * plan with errors isn't returned, so that nobody follows half of one.
 */
fun readPlan(text: String): ReadPlan {
    var title: String? = null
    val notes = mutableListOf<String>()
    val weeks = mutableListOf<Pair<String, MutableList<PlannedDay>>>()
    val errors = mutableListOf<PlanError>()
    // A sentence between the days is an error, one behind them is only a goodbye.
    val sentences = mutableListOf<PlanError>()
    var over = false
    text.lines().forEachIndexed { i, raw ->
        // What chat programs put around a text, and the marks of lists and bold letters.
        val line = raw.replace("**", "").trim().removePrefix("- ").removePrefix("* ").trim()
        if (line.startsWith("```") && weeks.isNotEmpty()) over = true
        if (over || line.isEmpty() || line.startsWith("```") || line.all { it == '-' })
            return@forEachIndexed
        fun wrong(what: PlanError.What, part: String = line) {
            errors += PlanError(i + 1, part, what)
        }
        when {
            line.startsWith("## ") || line.startsWith("### ") -> {
                val name = line.trimStart('#').trim()
                if (!name.startsWith("week", ignoreCase = true)) wrong(PlanError.What.WEEK)
                val about =
                    name.replace(Regex("""^week\s*\d*\s*[-–:.]?\s*""", RegexOption.IGNORE_CASE), "")
                weeks += about to mutableListOf()
            }
            line.startsWith("# ") -> if (title == null) title = line.drop(2).trim()
            // What a chat program says before the plan isn't part of it.
            title == null && weeks.isEmpty() -> Unit
            weeks.isEmpty() -> notes += line.removePrefix(">").trim()
            else -> {
                val colon = line.indexOf(':')
                val day =
                    if (colon < 0) null
                    else
                        line.substring(0, colon).trim().lowercase(Locale.ROOT).let { name ->
                            DayOfWeek.entries.firstOrNull {
                                name.length >= 3 && it.name.lowercase(Locale.ROOT).startsWith(name)
                            }
                        }
                if (day == null) {
                    if (colon < 0 && line.none { it.isDigit() || it == '|' })
                        sentences += PlanError(i + 1, line, PlanError.What.DAY)
                    else wrong(PlanError.What.DAY)
                    return@forEachIndexed
                }
                errors += sentences
                sentences.clear()
                val rest = line.substring(colon + 1).trim()
                if (Regex("""^(rest|off|free)( day)?\.?$""", RegexOption.IGNORE_CASE).matches(rest))
                    return@forEachIndexed
                try {
                    weeks.last().second += PlannedDay(day, readWorkout(rest))
                } catch (e: PlanException) {
                    wrong(e.what, e.part)
                }
            }
        }
    }
    if (errors.isEmpty() && weeks.all { it.second.isEmpty() })
        errors += PlanError(1, "", PlanError.What.EMPTY)
    if (errors.isNotEmpty()) return ReadPlan(null, errors.sortedBy { it.line })
    return ReadPlan(
        Plan(
            title ?: "Plan",
            notes.joinToString("\n"),
            weeks.map { (about, days) -> PlanWeek(about, days.sortedBy { it.day }) },
        ),
        emptyList(),
    )
}

/**
 * Which workouts of a week are done, by their place in [planned]. First by the day; what is left
 * over counts for one that was planned up to two days away, because runs get moved.
 */
fun doneOf(
    planned: List<Pair<DayOfWeek, Sport>>,
    done: List<Pair<DayOfWeek, Sport>>,
): Set<Int> {
    val left = done.toMutableList()
    val found = planned.indices.filter { left.remove(planned[it]) }.toMutableSet()
    for (i in planned.indices) {
        if (i in found) continue
        val (day, sport) = planned[i]
        val other =
            left.firstOrNull { it.second == sport && abs(it.first.value - day.value) <= 2 }
                ?: continue
        left.remove(other)
        found += i
    }
    return found
}

private fun short(value: Double): String = if (value % 1.0 == 0.0) "${value.toLong()}" else "$value"

private fun clock(seconds: Int) = "${seconds / 60}:${"%02d".format(Locale.ROOT, seconds % 60)}"

/** The pace of a speed, in whole seconds per kilometre. */
fun paceText(speed: Double): String = clock((1000 / speed).roundToInt())

fun writeTarget(target: Target): String =
    when (target) {
        is Target.Zone ->
            if (target.low == target.high) "zone ${target.low}"
            else "zone ${target.low}-${target.high}"
        is Target.Heart -> "${target.low}-${target.high} bpm"
        is Target.Speed ->
            if (target.asPace) "${paceText(target.high)}-${paceText(target.low)}"
            else {
                fun kmh(v: Double) = short((v * 36).roundToInt() / 10.0)
                "${kmh(target.low)}-${kmh(target.high)} km/h"
            }
    }

private fun writeStep(step: Step): String {
    val amount =
        when {
            step.metres != null ->
                if (step.metres >= 1000 && step.metres % 100 == 0.0)
                    "${short(step.metres / 1000)} km"
                else "${short(step.metres)} m"
            step.timeMs != null ->
                if (step.timeMs % 60_000 == 0L) "${step.timeMs / 60_000} min"
                else if (step.timeMs < 60_000) "${step.timeMs / 1000} s"
                else "${clock((step.timeMs / 1000).toInt())} min"
            else -> "open"
        }
    val kind =
        when (step.kind) {
            StepKind.WARM_UP -> "warm-up"
            StepKind.COOL_DOWN -> "cool-down"
            StepKind.REST -> if (REST.containsMatchIn(step.note)) "" else "rest"
            StepKind.WORK -> ""
        }
    return listOf(amount, kind, step.note, step.target?.let { "@ " + writeTarget(it) }.orEmpty())
        .filter { it.isNotEmpty() }
        .joinToString(" ")
}

fun writeSteps(blocks: List<Block>): String =
    blocks.joinToString(", ") { block ->
        val steps = block.steps.joinToString(", ", transform = ::writeStep)
        when {
            block.times == 1 -> steps
            block.steps.size == 1 -> "${block.times} x $steps"
            else -> "${block.times} x ($steps)"
        }
    }

/** One line that [readWorkout] reads again. */
fun writeWorkout(workout: PlannedWorkout): String =
    workout.title.replace('|', '/') +
        // "Hills (walk)" can also be the name of a run.
        (if (workout.sport == Sport.RUN && sportBehind(workout.title) == null) ""
        else " (${workout.sport.name.lowercase(Locale.ROOT)})") +
        if (workout.blocks.isEmpty()) "" else " | " + writeSteps(workout.blocks)

fun writePlan(plan: Plan): String = buildString {
    append("# ").append(plan.title).append('\n')
    if (plan.notes.isNotEmpty()) append(plan.notes).append('\n')
    plan.weeks.forEachIndexed { i, week ->
        append("\n## Week ").append(i + 1)
        if (week.title.isNotEmpty()) append(": ").append(week.title)
        append('\n')
        for (day in week.days) append(
                day.day.name.take(3).lowercase(Locale.ROOT).replaceFirstChar(Char::uppercase)
            )
            .append(": ")
            .append(writeWorkout(day.workout))
            .append('\n')
    }
}

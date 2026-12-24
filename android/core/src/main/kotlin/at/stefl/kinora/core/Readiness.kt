package at.stefl.kinora.core

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/** What a night says about the body. */
enum class NightSign(
    /** Less than this is noise, however steady somebody is. */
    val floor: Double,
    /** Whether more is worse. */
    val up: Boolean,
) {
    VARIABILITY(0.05, false),
    RESTING(1.0, true),
    BREATHING(0.3, true),
    TEMPERATURE(0.2, true),
    OXYGEN(0.5, false),
}

/** How far a value lies from the usual one of the last 30 days. */
data class Away(
    val sign: NightSign,
    val value: Double,
    val usual: Double,
    /** In standard deviations. Above zero is worse. */
    val strain: Double,
)

/** Null without fourteen days to compare with. */
fun away(sign: NightSign, value: Double, before: List<Double>): Away? {
    if (before.size < 14 || value <= 0) return null
    // The variability of one person spreads like a ratio, not like a sum.
    fun scale(v: Double) = if (sign == NightSign.VARIABILITY) ln(max(v, 1.0)) else v
    val usual = before.map(::scale)
    val difference = (scale(value) - median(usual)) / max(sign.floor, deviation(usual))
    return Away(sign, value, median(before), if (sign.up) difference else -difference)
}

enum class Advice {
    /** Fresh: a good day for something hard. */
    GO,
    NORMAL,
    EASY,
    REST,
}

enum class Illness {
    NONE,
    /** One night out of the ordinary. Often it was the evening before. */
    UNUSUAL,
    /** Many signs at once, or for the second night. */
    POSSIBLE,
}

data class Readiness(
    /** 1 to 100. Null when only the user said how they feel. */
    val score: Int?,
    val advice: Advice,
    val illness: Illness,
    val signs: List<Away>,
    /** Minutes of sleep missing against the usual. */
    val shortBy: Long,
    val unwell: Boolean,
)

/** The signs that something is wrong. Breathing or temperature has to be one of them. */
private fun odd(signs: List<Away>, from: Double): Int {
    val clear = signs.filter { it.strain >= from }.map { it.sign }
    return if (NightSign.BREATHING in clear || NightSign.TEMPERATURE in clear) clear.size else 0
}

/**
 * How ready the body is today. See "Readiness" in spec/data.md for where the numbers come from.
 *
 * @param signs of the last night, and @param before those of the night before.
 * @param asleep minutes, null when unknown; @param usualSleep the median of the last weeks.
 * @param unwell the user said so today, @param unwellBefore yesterday.
 */
fun readiness(
    signs: List<Away>,
    before: List<Away> = emptyList(),
    asleep: Long? = null,
    usualSleep: Long? = null,
    unwell: Boolean = false,
    unwellBefore: Boolean = false,
): Readiness? {
    val variability = signs.firstOrNull { it.sign == NightSign.VARIABILITY }
    val resting = signs.firstOrNull { it.sign == NightSign.RESTING }
    fun part(away: Away?, points: Double) = points * (away?.strain ?: 0.0).coerceIn(-2.5, 2.5)
    val shortBy =
        if (asleep == null || usualSleep == null) 0 else (usualSleep - asleep).coerceAtLeast(0)
    val body =
        when {
            variability == null && resting == null -> null
            // The resting heart rate alone knows half as much.
            variability == null -> 60 - part(resting, 10.0)
            else -> 61 - part(variability, 13.5) - part(resting, 4.5)
        }
    if (body == null && !unwell) return null
    val illness =
        when {
            odd(signs, 2.0) >= 3 || odd(signs, 2.0) >= 2 && odd(before, 1.5) >= 2 ->
                Illness.POSSIBLE
            odd(signs, 2.0) >= 2 -> Illness.UNUSUAL
            else -> Illness.NONE
        }
    // An hour less now and then is nothing.
    val slept = body?.minus(((shortBy - 60) / 60.0 * 5).coerceIn(0.0, 20.0))
    val most =
        when {
            unwell || illness == Illness.POSSIBLE -> 15
            illness == Illness.UNUSUAL -> LOW - 1
            else -> 100
        }
    val score = slept?.roundToInt()?.coerceIn(1, most)
    val advice =
        when {
            unwell || illness == Illness.POSSIBLE -> Advice.REST
            unwellBefore || score!! < LOW -> Advice.EASY
            score < HIGH -> Advice.NORMAL
            else -> Advice.GO
        }
    return Readiness(score, advice, illness, signs, shortBy, unwell)
}

private const val LOW = 30
private const val HIGH = 65

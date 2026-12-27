package at.stefl.kinora.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import at.stefl.kinora.R
import at.stefl.kinora.core.Moment
import at.stefl.kinora.core.Sport
import at.stefl.kinora.core.usualSpan
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.Palette
import at.stefl.kinora.shared.WorkoutRow
import at.stefl.kinora.shared.palette
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** What a workout can be looked at by. The values are in the unit that is shown. */
enum class Metric(val title: Int, val unit: Int, val what: Int) {
    PACE(R.string.pace, R.string.per_km, R.string.what_pace),
    SPEED(R.string.speed, R.string.kmh, R.string.what_speed),
    HEART(R.string.heart_rate, R.string.bpm, R.string.what_heart),
    ELEVATION(R.string.elevation, R.string.metres, R.string.what_elevation),
    CADENCE(R.string.cadence_title, R.string.cadence, R.string.what_cadence),
    STEP_LENGTH(R.string.step_length, R.string.metres, R.string.what_step_length),
    CONTACT(R.string.ground_contact, R.string.ms, R.string.what_contact),
    BOUNCE(R.string.bounce, R.string.centimetres, R.string.what_bounce);

    /** Seconds for a kilometre: less is faster, and belongs to the top. */
    val upsideDown: Boolean
        get() = this == PACE

    fun of(moment: Moment): Double? =
        when (this) {
            PACE -> moment.speed?.takeIf { it > 0.3 }?.let { 1000 / it }
            SPEED -> moment.speed?.let { it * 3.6 }
            HEART -> moment.heartRate
            ELEVATION -> moment.altitude
            CADENCE -> moment.cadence?.takeIf { it > 20 }
            STEP_LENGTH -> moment.stepLength
            CONTACT -> moment.contact
            BOUNCE -> moment.bounce?.let { it * 100 }
        }

    /** The value of a whole workout, as it was stated. */
    fun of(row: WorkoutRow): Double? =
        when (this) {
            PACE -> row.speed?.let { 1000 / it }
            SPEED -> row.speed?.let { it * 3.6 }
            HEART -> row.heartRate?.toDouble()
            ELEVATION -> row.climbed
            CADENCE -> row.cadence
            STEP_LENGTH -> row.stepLength
            CONTACT -> row.contact
            BOUNCE -> row.bounce?.let { it * 100 }
        }

    /**
     * The same for averages and comparisons: null when the workout counts standing still. Then its
     * cadence is as wrong as its pace.
     */
    fun comparable(row: WorkoutRow): Double? =
        of(row).takeIf {
            this !in listOf(PACE, SPEED, CADENCE, STEP_LENGTH) ||
                row.speed == null ||
                row.steadySpeed != null
        }

    fun text(value: Double): String =
        when (this) {
            PACE -> Format.pace(1000 / value)
            SPEED,
            BOUNCE -> Format.decimal(value, 1)
            STEP_LENGTH -> String.format(Locale.getDefault(), "%.2f", value)
            else -> "${value.roundToInt()}"
        }

    /** The size of a difference, without a sign. A pace differs by seconds. */
    fun difference(value: Double): String =
        if (this != PACE) text(abs(value))
        else if (abs(value) < 99.5) "${abs(value).roundToInt()} s"
        else "${Format.clock(abs(value).roundToInt() * 1000L)} min"

    fun color(p: Palette): Color =
        when (this) {
            PACE,
            SPEED -> p.lake
            HEART -> p.heart
            ELEVATION -> p.moss
            CADENCE,
            STEP_LENGTH -> p.dusk
            CONTACT,
            BOUNCE -> if (p.dark) Color(0xFFC9A0D8) else Color(0xFF8A5A9E)
        }

    val color: Color
        @Composable get() = color(palette)

    /** What follows a number when there is little room. Pace and heart rate are known without. */
    val suffix: String
        @Composable
        get() =
            when (this) {
                PACE,
                HEART -> ""
                CADENCE -> stringResource(R.string.each_minute)
                else -> Typography.nbsp + stringResource(unit)
            }

    /** An axis around what is usual in these values: one stop would press everything else flat. */
    fun axisOf(values: List<Double>, wide: Boolean = true, suffix: String = ""): Axis {
        val sorted = values.sorted()
        fun at(part: Double) = sorted[((sorted.size - 1) * part).roundToInt()]
        val usual =
            if (this == ELEVATION) sorted.first()..sorted.last()
            else if (wide) usualSpan(values) else at(0.03)..at(0.97)
        var low = usual.start
        var high = usual.endInclusive
        // What hardly changes looks as if it hardly changed.
        val least =
            when (this) {
                PACE -> 60.0
                SPEED -> 5.0
                HEART,
                CADENCE -> 20.0
                ELEVATION -> 30.0
                STEP_LENGTH -> 0.2
                CONTACT -> 30.0
                BOUNCE -> 2.0
            }
        val missing = least - (high - low)
        if (missing > 0) {
            low -= if (this == ELEVATION) 0.0 else missing / 2
            high += if (this == ELEVATION) missing else missing / 2
        }
        if (this != ELEVATION) low = low.coerceAtLeast(0.0)
        val steps =
            if (this == PACE) listOf(5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0)
            else emptyList()
        val smallest =
            when (this) {
                STEP_LENGTH -> 0.01
                SPEED,
                BOUNCE -> 0.1
                else -> 1.0
            }
        val axis = roundAxis(low, high, smallest, steps, upsideDown) { text(it) + suffix }
        val whole =
            (this == SPEED || this == BOUNCE) && axis.ticks.all { abs(it - it.roundToInt()) < 0.01 }
        return if (!whole) axis
        else Axis(axis.low, axis.high, axis.ticks) { "${it.roundToInt()}" + suffix }
    }

    companion object {
        fun of(sport: Sport): List<Metric> =
            if (sport.onFoot) entries - SPEED else listOf(SPEED, HEART, ELEVATION)
    }
}

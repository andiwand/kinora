package at.stefl.kinora.shared

import at.stefl.kinora.core.Gears
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Numbers for people. Inside, everything is metres and seconds. */
object Format {
    const val NONE = "–"

    fun count(value: Int): String = NumberFormat.getIntegerInstance().format(value)

    fun decimal(value: Double, digits: Int): String =
        String.format(Locale.getDefault(), "%.${digits}f", value)

    fun kilometres(metres: Double): String = decimal(metres / 1000, if (metres < 100_000) 2 else 1)

    /** 43:16 or 1:02:03. */
    fun clock(ms: Long): String {
        val seconds = ms / 1000
        val parts = String.format(Locale.ROOT, "%02d:%02d", seconds / 60 % 60, seconds % 60)
        val hours = seconds / 3600
        return when {
            hours > 0 -> "$hours:$parts"
            else -> "${seconds / 60}:${String.format(Locale.ROOT, "%02d", seconds % 60)}"
        }
    }

    /** Minutes and seconds per kilometre, from metres per second. */
    fun pace(speed: Double?): String {
        if (speed == null || speed < 0.4) return NONE
        return clock((1000 / speed).roundToLong() * 1000)
    }

    fun speed(speed: Double?): String = if (speed == null) NONE else decimal(speed * 3.6, 1)

    /** 2-7 is the second chainring and the seventh cog. */
    fun gears(gears: Gears): String = listOfNotNull(gears.front, gears.rear).joinToString("-")

    fun hours(minutes: Long): Pair<Long, Long> = minutes / 60 to minutes % 60

    fun orNone(value: Number?): String = value?.toDouble()?.roundToInt()?.let(::count) ?: NONE
}

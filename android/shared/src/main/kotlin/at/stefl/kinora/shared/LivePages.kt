package at.stefl.kinora.shared

import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import at.stefl.kinora.core.Sport
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** Everything a live screen can say in one number. */
/** How fast one is, in the way of the sport. Strength has no way to go. */
val Sport.fast: LiveValue
    get() =
        when {
            onFoot -> LiveValue.PACE
            this == Sport.STRENGTH -> LiveValue.ENERGY
            else -> LiveValue.SPEED
        }

enum class LiveValue(@param:StringRes val label: Int) {
    PACE(R.string.live_pace),
    SPEED(R.string.live_speed),
    DISTANCE(R.string.live_distance),
    TIME(R.string.live_time),
    HEART(R.string.live_heart),
    AVERAGE_PACE(R.string.live_average_pace),
    AVERAGE_SPEED(R.string.live_average_speed),
    TOP_SPEED(R.string.live_top_speed),
    /** The pace of the kilometre under way. */
    SPLIT_PACE(R.string.live_split_pace),
    LAST_SPLIT(R.string.live_last_split),
    CADENCE(R.string.live_cadence),
    STEPS(R.string.live_steps),
    CLIMBED(R.string.live_climbed),
    DESCENDED(R.string.live_descended),
    ALTITUDE(R.string.live_altitude),
    AVERAGE_HEART(R.string.live_average_heart),
    HIGHEST_HEART(R.string.live_highest_heart),
    ENERGY(R.string.live_energy),
    LAP_TIME(R.string.live_lap_time),
    LAP_DISTANCE(R.string.live_lap_distance),
    GEAR(R.string.live_gear),
    SHIFTER_BATTERY(R.string.live_shifter_battery);

    /** [active] is the time without pauses. No data is a dash, never a zero. */
    fun text(live: LiveState, active: Long): String {
        val stats = live.stats
        val average =
            if (active > 5_000 && live.distance > 10) live.distance / (active / 1000.0) else null
        return when (this) {
            PACE -> Format.pace(live.speed)
            SPEED -> Format.speed(live.speed)
            DISTANCE -> if (live.located) Format.kilometres(live.distance) else Format.NONE
            TIME -> Format.clock(active)
            HEART -> Format.orNone(live.heartRate)
            AVERAGE_PACE -> Format.pace(average)
            AVERAGE_SPEED -> Format.speed(average)
            TOP_SPEED -> Format.speed(stats.topSpeed)
            SPLIT_PACE -> {
                val metres = live.distance - live.splits.size * 1000
                val seconds = (active - live.splitStartMs) / 1000.0
                Format.pace(if (metres > 30 && seconds > 0) metres / seconds else null)
            }
            LAST_SPLIT -> live.splits.lastOrNull()?.let { Format.clock(it.timeMs) } ?: Format.NONE
            CADENCE -> Format.orNone(stats.cadence)
            STEPS -> Format.orNone(live.steps)
            CLIMBED -> Format.orNone(stats.climbed)
            DESCENDED -> Format.orNone(stats.descended)
            ALTITUDE -> Format.orNone(stats.altitude)
            AVERAGE_HEART -> Format.orNone(stats.averageHeartRate)
            HIGHEST_HEART -> Format.orNone(stats.highestHeartRate)
            ENERGY -> Format.orNone(stats.energy)
            LAP_TIME -> Format.clock(active - live.lapStartMs)
            LAP_DISTANCE ->
                if (live.located) Format.kilometres(live.distance - live.lapStartMetres)
                else Format.NONE
            GEAR -> live.gears?.let(Format::gears) ?: Format.NONE
            SHIFTER_BATTERY -> live.shifterBattery?.let { "$it %" } ?: Format.NONE
        }
    }
}

/** The pages of the live screen. The first one has to do for one glance. */
sealed interface LivePage {
    /** One number large, two small, and the heart rate in the water. */
    data class Main(val large: LiveValue, val left: LiveValue, val right: LiveValue) : LivePage

    /** Up to six numbers, the most useful first: the watch shows only four. */
    data class Numbers(val values: List<LiveValue>) : LivePage

    /** Set or rest, and how long already. */
    data object Sets : LivePage

    data object Heart : LivePage

    data class Route(val left: LiveValue, val right: LiveValue) : LivePage

    data object Splits : LivePage

    /** The step of a planned workout, what is left of it, and whether one is on target. */
    data object Guide : LivePage
}

/** What matters depends on what one does. With a plan, the step comes first. */
fun livePages(
    sport: Sport,
    guided: Boolean = false,
    shifter: Boolean = false,
): List<LivePage> {
    val pages = pagesOf(sport)
    return (if (guided) listOf(LivePage.Guide) else emptyList()) +
        if (shifter && sport == Sport.RIDE) pages.take(1) + GEARS + pages.drop(1) else pages
}

private val GEARS =
    LivePage.Numbers(
        listOf(
            LiveValue.GEAR,
            LiveValue.SPEED,
            LiveValue.HEART,
            LiveValue.CLIMBED,
            LiveValue.DISTANCE,
            LiveValue.SHIFTER_BATTERY,
        )
    )

private fun pagesOf(sport: Sport): List<LivePage> =
    when (sport) {
        Sport.RUN ->
            listOf(
                LivePage.Main(LiveValue.PACE, LiveValue.DISTANCE, LiveValue.TIME),
                LivePage.Numbers(
                    listOf(
                        LiveValue.SPLIT_PACE,
                        LiveValue.AVERAGE_PACE,
                        LiveValue.CADENCE,
                        LiveValue.CLIMBED,
                        LiveValue.LAP_TIME,
                        LiveValue.LAP_DISTANCE,
                    )
                ),
                LivePage.Heart,
                LivePage.Route(LiveValue.DISTANCE, LiveValue.ALTITUDE),
                LivePage.Splits,
            )
        Sport.WALK ->
            listOf(
                LivePage.Main(LiveValue.DISTANCE, LiveValue.TIME, LiveValue.STEPS),
                LivePage.Numbers(
                    listOf(
                        LiveValue.PACE,
                        LiveValue.AVERAGE_PACE,
                        LiveValue.CLIMBED,
                        LiveValue.ENERGY,
                        LiveValue.CADENCE,
                        LiveValue.ALTITUDE,
                    )
                ),
                LivePage.Heart,
                LivePage.Route(LiveValue.DISTANCE, LiveValue.ALTITUDE),
            )
        Sport.HIKE ->
            listOf(
                LivePage.Main(LiveValue.CLIMBED, LiveValue.DISTANCE, LiveValue.TIME),
                LivePage.Route(LiveValue.ALTITUDE, LiveValue.DISTANCE),
                LivePage.Numbers(
                    listOf(
                        LiveValue.ALTITUDE,
                        LiveValue.DESCENDED,
                        LiveValue.AVERAGE_PACE,
                        LiveValue.ENERGY,
                        LiveValue.STEPS,
                        LiveValue.PACE,
                    )
                ),
                LivePage.Heart,
            )
        Sport.RIDE ->
            listOf(
                LivePage.Main(LiveValue.SPEED, LiveValue.DISTANCE, LiveValue.TIME),
                LivePage.Numbers(
                    listOf(
                        LiveValue.AVERAGE_SPEED,
                        LiveValue.TOP_SPEED,
                        LiveValue.CLIMBED,
                        LiveValue.ALTITUDE,
                        LiveValue.LAP_TIME,
                        LiveValue.LAP_DISTANCE,
                    )
                ),
                LivePage.Heart,
                LivePage.Route(LiveValue.DISTANCE, LiveValue.CLIMBED),
                LivePage.Splits,
            )
        Sport.STRENGTH -> listOf(LivePage.Sets, LivePage.Heart)
        Sport.OTHER ->
            listOf(
                LivePage.Main(LiveValue.TIME, LiveValue.DISTANCE, LiveValue.ENERGY),
                LivePage.Heart,
                LivePage.Numbers(
                    listOf(
                        LiveValue.STEPS,
                        LiveValue.AVERAGE_SPEED,
                        LiveValue.CLIMBED,
                        LiveValue.ALTITUDE,
                    )
                ),
                LivePage.Route(LiveValue.DISTANCE, LiveValue.ALTITUDE),
            )
    }

/** Whether there has been any position or distance. Until then nobody knows how far it was. */
val LiveState.located: Boolean
    get() = distance > 0 || stats.route.isNotEmpty()

/** In strength training a lap is a set, and the next one the rest after it. */
val LiveState.resting: Boolean
    get() = lap % 2 == 0

val LiveState.set: Int
    get() = (lap + 1) / 2

/** The way so far, north up, as large as it fits. */
fun DrawScope.drawRoute(route: List<Pair<Double, Double>>, line: Color, here: Color, edge: Float) {
    if (route.isEmpty()) return
    val shrink = cos(Math.toRadians(route.first().first))
    val xs = route.map { it.second * shrink }
    val ys = route.map { -it.first }
    val wide = xs.max() - xs.min()
    val high = ys.max() - ys.min()
    // The first hundred metres don't fill the screen, or every wobble would look like a turn.
    val least = 100 / 111_195.0
    val scale =
        min((size.width - 2 * edge) / max(least, wide), (size.height - 2 * edge) / max(least, high))
    val points =
        route.indices.map {
            Offset(
                (size.width / 2 + (xs[it] - xs.min() - wide / 2) * scale).toFloat(),
                (size.height / 2 + (ys[it] - ys.min() - high / 2) * scale).toFloat(),
            )
        }
    if (points.size > 1)
        drawPath(
            curve(points.map { it.x to it.y }).asComposePath(),
            line,
            style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    drawCircle(Color.White, 8.dp.toPx(), points.last())
    drawCircle(here, 5.5.dp.toPx(), points.last())
}

/** A line with a soft area below, over the whole canvas. [least] keeps flat things flat. */
fun DrawScope.drawLive(values: List<Double>, colour: Color, least: Double) {
    if (values.size < 2) return
    val low = values.min()
    val span = max(values.max() - low, least)
    val points = values.mapIndexed { i, v ->
        i * size.width / (values.size - 1) to
            (size.height * (0.95 - 0.88 * (v - low) / span)).toFloat()
    }
    val line = curve(points).asComposePath()
    val area =
        Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
    drawPath(area, colour.copy(alpha = 0.2f))
    drawPath(line, colour, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round))
}

/** How much of the time so far was in each zone, 0 to 1. */
fun LiveState.zoneParts(): List<Float> {
    val sum = stats.zonesMs.sum()
    return stats.zonesMs.map { if (sum == 0L) 0f else it.toFloat() / sum }
}

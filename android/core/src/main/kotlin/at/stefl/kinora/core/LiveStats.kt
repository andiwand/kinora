package at.stefl.kinora.core

import kotlin.math.max

/** What the live screen shows beside distance and pace. Null is what nobody has measured yet. */
data class Stats(
    val averageHeartRate: Int? = null,
    val highestHeartRate: Int? = null,
    /** Milliseconds in each zone, very easy first. */
    val zonesMs: List<Long> = List(5) { 0 },
    /** Kilocalories, estimated from the heart rate. */
    val energy: Double? = null,
    /** Steps per minute, over the last half minute. */
    val cadence: Int? = null,
    val topSpeed: Double? = null,
    /** Metres above sea level: the height from GPS, the changes from the air pressure. */
    val altitude: Double? = null,
    val climbed: Double? = null,
    val descended: Double? = null,
    /** One value for every ten seconds of the last quarter of an hour. */
    val heartLine: List<Double> = emptyList(),
    /** The height along the way, thinned out. */
    val heightLine: List<Double> = emptyList(),
    /** The way so far, thinned out: latitude and longitude. */
    val route: List<Pair<Double, Double>> = emptyList(),
)

/** Keeps [Stats] up to date while recording, from the past alone and with little memory. */
class LiveStats(private val profile: Profile, private val year: Int) {
    var stats = Stats()
        private set

    private var lastHeart: Long? = null
    private var heartTime = 0L
    private var heartSum = 0.0
    private var energy = 0.0
    private var heartSlot = -1L
    private val steps = ArrayDeque<Pair<Long, Int>>()
    private var pressureHeight: Double? = null
    private var gpsHeight: Double? = null
    private var climbFrom: Double? = null
    private var up = 0.0
    private var down = 0.0
    private val heights = Thinned<Double>(120)
    private val route = Thinned<Pair<Double, Double>>(400)
    private var lastRoute: Pair<Double, Double>? = null

    /** What happens in a pause doesn't count, nor does the time across it. */
    fun pause() {
        lastHeart = null
        steps.clear()
        climbFrom = null
        stats = stats.copy(cadence = null)
    }

    fun heartRate(timeMs: Long, rate: Int) {
        val passed = lastHeart?.let { (timeMs - it).coerceIn(0, LONGEST_GAP_MS) } ?: 0
        lastHeart = max(timeMs, lastHeart ?: 0)
        heartTime += passed
        heartSum += rate.toDouble() * passed
        val zones = stats.zonesMs.toMutableList()
        profile.maxHeartRateOr(year)?.let { zones[zoneOf(rate.toDouble(), it)] += passed }
        val weight = profile.weightKg
        val born = profile.birthYear
        if (weight != null && born != null)
            energy +=
                energyPerMinute(rate.toDouble(), weight, year - born, profile.sex) * passed / 60_000
        val slot = timeMs / 10_000
        val line =
            if (slot > heartSlot) (stats.heartLine + rate.toDouble()).takeLast(90)
            else stats.heartLine
        heartSlot = max(slot, heartSlot)
        stats =
            stats.copy(
                averageHeartRate =
                    if (heartTime > 0) Math.round(heartSum / heartTime).toInt() else rate,
                highestHeartRate = max(rate, stats.highestHeartRate ?: 0),
                zonesMs = zones,
                energy = if (weight != null && born != null) energy else null,
                heartLine = line,
            )
    }

    fun steps(timeMs: Long, total: Int) {
        steps += timeMs to total
        while (steps.size > 2 && timeMs - steps.first().first > 30_000) steps.removeFirst()
        val (from, before) = steps.first()
        val cadence =
            if (timeMs - from < 8_000) stats.cadence
            else Math.round((total - before) * 60_000.0 / (timeMs - from)).toInt()
        stats = stats.copy(cadence = cadence)
    }

    /** Nobody steps any more, or the counter fell silent: an old cadence is no cadence. */
    fun expire(timeMs: Long) {
        val last = steps.lastOrNull() ?: return
        if (stats.cadence != null && timeMs - last.first > 15_000) {
            steps.clear()
            stats = stats.copy(cadence = null)
        }
    }

    /** [speed] over the last half minute, so a single bad position is no record. */
    fun position(latitude: Double, longitude: Double, height: Double?, speed: Double?) {
        if (height != null) {
            val known = gpsHeight
            // The pressure tells the changes, GPS slowly corrects where they start from.
            val base = pressureHeight ?: 0.0
            gpsHeight = if (known == null) height - base else known + 0.03 * (height - base - known)
            if (pressureHeight == null) moveTo(height, 10.0)
        }
        val here = latitude to longitude
        val moved = lastRoute?.let { apart(it, here) > 4 } ?: true
        if (moved) {
            lastRoute = here
            route.add(here)
        }
        val at = altitude()
        if (moved && at != null) heights.add(at)
        stats =
            stats.copy(
                topSpeed = speed?.let { max(it, stats.topSpeed ?: 0.0) } ?: stats.topSpeed,
                altitude = at,
                route = if (moved) route.values() else stats.route,
                heightLine = if (moved) heights.values() else stats.heightLine,
            )
    }

    fun pressure(hectopascal: Double) {
        val height = altitudeOf(hectopascal)
        val before = pressureHeight
        // Wind and arm swing shake the pressure.
        val now = if (before == null) height else before + 0.2 * (height - before)
        if (before == null) {
            // Until now GPS alone gave the height.
            gpsHeight = gpsHeight?.minus(now)
            climbFrom = null
        }
        pressureHeight = now
        moveTo(now, 3.0)
        stats = stats.copy(altitude = altitude())
    }

    private fun altitude(): Double? = gpsHeight?.let { it + (pressureHeight ?: 0.0) }

    /** Counts climbs, but no wobble smaller than [threshold]. */
    private fun moveTo(height: Double, threshold: Double) {
        val from = climbFrom
        if (from == null) climbFrom = height
        else if (height - from >= threshold) {
            up += height - from
            climbFrom = height
        } else if (from - height >= threshold) {
            down += from - height
            climbFrom = height
        }
        stats = stats.copy(climbed = up, descended = down)
    }

    private fun apart(a: Pair<Double, Double>, b: Pair<Double, Double>) =
        distance(
            TrackPoint(0, a.first, a.second, null, null),
            TrackPoint(0, b.first, b.second, null, null),
        )

    private companion object {
        const val LONGEST_GAP_MS = 10_000L
    }
}

/** Keeps at most [size] values of a line that grows for hours, evenly thinned out. */
class Thinned<T>(private val size: Int) {
    private val kept = mutableListOf<T>()
    private var last: T? = null
    private var every = 1
    private var count = 0

    fun add(value: T) {
        if (count % every == 0) kept += value
        last = value
        count++
        if (kept.size > size) {
            val half = kept.filterIndexed { i, _ -> i % 2 == 0 }
            kept.clear()
            kept += half
            every *= 2
        }
    }

    /** The end is always there. */
    fun values(): List<T> {
        val end = last ?: return emptyList()
        return if ((count - 1) % every == 0) kept.toList() else kept + end
    }
}

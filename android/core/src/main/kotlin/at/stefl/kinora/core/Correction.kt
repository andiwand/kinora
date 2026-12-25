package at.stefl.kinora.core

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max

/** One point of the corrected track. */
data class CorrectedPoint(
    val timeMs: Long,
    val latitude: Double,
    val longitude: Double,
    val altitude: Double?,
    /** Metres since the start. */
    val distance: Double,
    /** Metres per second. Zero when standing, however much the GPS wanders. */
    val speed: Double,
    /** True for the first point after a loss of GPS: the way to it is a guess. */
    val afterGap: Boolean = false,
)

private const val WORST_ACCURACY_M = 60.0
private const val DEFAULT_ACCURACY_M = 10.0
private const val GAP_MS = 20_000L
private const val LONGEST_GAP_MS = 120_000L
/** Who gets no further than this in [STANDING_MS] stands, and the GPS only wanders. */
private const val STANDING_MPS = 0.5
private const val STANDING_MS = 30_000L
/** Turning round also brings nobody forward, but it happens at more than this speed. */
private const val STROLLING_MPS = 1.2
/** How quickly people change their speed, in m/s². The balance between smooth and quick. */
private const val ACCELERATION = 0.6

/**
 * Removes jumps and noise from one or more tracks of the same workout. Tracks from several devices
 * simply become more measurements: each counts by its accuracy. See "Distance" in spec/data.md.
 */
fun correctTrack(
    points: List<TrackPoint>,
    sport: Sport,
    pauses: List<LongRange> = emptyList(),
): List<CorrectedPoint> {
    val usable =
        points
            .filter { p -> (p.accuracy ?: DEFAULT_ACCURACY_M) <= WORST_ACCURACY_M }
            .filter { p -> pauses.none { p.timeMs > it.first && p.timeMs < it.last } }
            .sortedBy { it.timeMs }
    if (usable.size < 2) return emptyList()

    // Some programs keep only a point every half a minute. That is no loss of GPS.
    val usual = usable.zipWithNext { a, b -> b.timeMs - a.timeMs }.sorted()[(usable.size - 1) / 2]
    val gap = (usual * 3).coerceIn(GAP_MS, LONGEST_GAP_MS)
    val segments = mutableListOf(mutableListOf(usable.first()))
    for (p in usable.drop(1)) {
        val last = segments.last().last()
        val paused = pauses.any { it.first >= last.timeMs && it.last <= p.timeMs }
        if (paused || p.timeMs - last.timeMs > gap) segments += mutableListOf(p)
        else segments.last() += p
    }

    val result = mutableListOf<CorrectedPoint>()
    var distance = 0.0
    for (segment in segments) {
        val smooth = smoothSegment(segment, sport)
        if (smooth.isEmpty()) continue
        val before = result.lastOrNull()
        if (before != null) {
            val paused = pauses.any {
                it.first >= before.timeMs - 1000 && it.last <= smooth.first().timeMs + 1000
            }
            // What was walked during a pause doesn't count; what was run in a tunnel does.
            if (!paused) distance += greatCircle(before, smooth.first())
        }
        smooth.forEachIndexed { i, p ->
            if (i > 0 && p.speed > 0) distance += greatCircle(smooth[i - 1], p)
            result += p.copy(distance = distance, afterGap = i == 0 && before != null)
        }
    }
    return result
}

private fun greatCircle(a: CorrectedPoint, b: CorrectedPoint) =
    distance(
        TrackPoint(0, a.latitude, a.longitude),
        TrackPoint(0, b.latitude, b.longitude),
    )

/** Position and speed along one axis, with the uncertainty of both. */
private class State(val x: Double, val v: Double, val p00: Double, val p01: Double, val p11: Double)

private fun predict(s: State, dt: Double): State {
    val q = ACCELERATION * ACCELERATION
    return State(
        s.x + s.v * dt,
        s.v,
        s.p00 + 2 * dt * s.p01 + dt * dt * s.p11 + q * dt * dt * dt * dt / 4,
        s.p01 + dt * s.p11 + q * dt * dt * dt / 2,
        s.p11 + q * dt * dt,
    )
}

private fun update(s: State, measured: Double, variance: Double): State {
    val k0 = s.p00 / (s.p00 + variance)
    val k1 = s.p01 / (s.p00 + variance)
    val error = measured - s.x
    return State(
        s.x + k0 * error,
        s.v + k1 * error,
        (1 - k0) * s.p00,
        (1 - k0) * s.p01,
        s.p11 - k1 * s.p01,
    )
}

/** A Kalman filter forwards and a Rauch-Tung-Striebel smoother backwards, on a flat map. */
private fun smoothSegment(segment: List<TrackPoint>, sport: Sport): List<CorrectedPoint> {
    val origin = segment.first()
    val metresPerDegree = Math.toRadians(1.0) * 6_371_008.8
    val shrink = max(0.01, cos(Math.toRadians(origin.latitude)))
    fun wrap(degrees: Double) = (degrees + 540) % 360 - 180

    val kept = mutableListOf<TrackPoint>()
    val filtered = Array(2) { mutableListOf<State>() }
    val predicted = Array(2) { mutableListOf<State>() }
    var rejected = 0
    for (p in segment) {
        val accuracy = max(2.0, p.accuracy ?: DEFAULT_ACCURACY_M)
        val variance = accuracy * accuracy
        val at =
            doubleArrayOf(
                wrap(p.longitude - origin.longitude) * metresPerDegree * shrink,
                (p.latitude - origin.latitude) * metresPerDegree,
            )
        if (kept.isEmpty()) {
            kept += p
            for (axis in 0..1) {
                val first = State(at[axis], 0.0, variance, 0.0, 25.0)
                filtered[axis] += first
                predicted[axis] += first
            }
            continue
        }
        val dt = (p.timeMs - kept.last().timeMs) / 1000.0
        val next = Array(2) { predict(filtered[it].last(), dt) }
        val off = hypot(at[0] - next[0].x, at[1] - next[1].x)
        val previous = filtered[0].last().x to filtered[1].last().x
        val needed =
            if (dt > 0) hypot(at[0] - previous.first, at[1] - previous.second) / dt else 0.0
        // A jump: further away than the noise explains, and faster than the sport allows. After a
        // few
        // of them in a row it is the filter that is wrong.
        if (off > 3 * accuracy + 5 && needed > sport.fastest && rejected < 5) {
            rejected++
            continue
        }
        rejected = 0
        kept += p
        for (axis in 0..1) {
            predicted[axis] += next[axis]
            filtered[axis] += update(next[axis], at[axis], variance)
        }
    }

    val smooth =
        Array(2) { axis ->
            val f = filtered[axis]
            val out = f.toMutableList()
            for (i in f.size - 2 downTo 0) {
                val dt = (kept[i + 1].timeMs - kept[i].timeMs) / 1000.0
                val s = f[i]
                val n = predicted[axis][i + 1]
                val determinant = n.p00 * n.p11 - n.p01 * n.p01
                if (determinant <= 1e-12) continue
                // The gain is P · Fᵀ · N⁻¹.
                val a00 = s.p00 + dt * s.p01
                val a10 = s.p01 + dt * s.p11
                val g00 = (a00 * n.p11 - s.p01 * n.p01) / determinant
                val g01 = (s.p01 * n.p00 - a00 * n.p01) / determinant
                val g10 = (a10 * n.p11 - s.p11 * n.p01) / determinant
                val g11 = (s.p11 * n.p00 - a10 * n.p01) / determinant
                val dx = out[i + 1].x - n.x
                val dv = out[i + 1].v - n.v
                out[i] =
                    State(s.x + g00 * dx + g01 * dv, s.v + g10 * dx + g11 * dv, s.p00, s.p01, s.p11)
            }
            out
        }
    fun stands(i: Int): Boolean {
        if (hypot(smooth[0][i].v, smooth[1][i].v) > STROLLING_MPS) return false
        val time = kept[i].timeMs
        var from = i
        while (from > 0 && time - kept[from - 1].timeMs <= STANDING_MS / 2) from--
        var to = i
        while (to < kept.size - 1 && kept[to + 1].timeMs - time <= STANDING_MS / 2) to++
        val seconds = (kept[to].timeMs - kept[from].timeMs) / 1000.0
        if (seconds < STANDING_MS / 2000) return false
        val way = hypot(smooth[0][to].x - smooth[0][from].x, smooth[1][to].x - smooth[1][from].x)
        return way / seconds < STANDING_MPS
    }
    return kept.mapIndexed { i, p ->
        CorrectedPoint(
            p.timeMs,
            origin.latitude + smooth[1][i].x / metresPerDegree,
            wrap(origin.longitude + smooth[0][i].x / metresPerDegree / shrink),
            p.altitude,
            0.0,
            if (stands(i)) 0.0 else hypot(smooth[0][i].v, smooth[1][i].v),
        )
    }
}

/** Metres above sea level in the standard atmosphere. Only differences are to be trusted. */
fun altitudeOf(pressureHpa: Double, seaLevelHpa: Double = 1013.25): Double =
    44_330.0 * (1 - Math.pow(pressureHpa / seaLevelHpa, 1 / 5.255))

/** Metres climbed and descended, ignoring wobbles smaller than [threshold]. */
fun climb(altitudes: List<Double>, threshold: Double = 3.0): Pair<Double, Double> {
    if (altitudes.isEmpty()) return 0.0 to 0.0
    var up = 0.0
    var down = 0.0
    var from = altitudes.first()
    for (altitude in altitudes) {
        if (altitude - from >= threshold) {
            up += altitude - from
            from = altitude
        } else if (from - altitude >= threshold) {
            down += from - altitude
            from = altitude
        }
    }
    return up to down
}

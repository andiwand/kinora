package at.stefl.kinora.core

import kotlin.math.max

/**
 * Distance and pace while recording, from the past alone. The result after the workout, which knows
 * the whole track, is better and replaces it.
 */
class LiveTrack(private val sport: Sport) {
    var distance = 0.0
        private set

    private var anchor: TrackPoint? = null
    private val recent = ArrayDeque<Pair<Long, Double>>()

    /** Forget the last position, so that the way walked in a pause doesn't count. */
    fun pause() {
        anchor = null
        recent.clear()
    }

    fun add(point: TrackPoint) {
        val accuracy = point.accuracy ?: 10.0
        if (accuracy > 30) return
        val last = anchor
        if (last == null) {
            anchor = point
            recent += point.timeMs to distance
            return
        }
        val way = distance(last, point)
        val seconds = (point.timeMs - last.timeMs) / 1000.0
        if (seconds <= 0) return
        // Only a step that is larger than the noise is a step. A jump waits for the next point.
        if (way / seconds > sport.fastest) {
            if (seconds > 10) anchor = point
            return
        }
        if (way < max(2.0, accuracy * 0.6)) return
        distance += way
        anchor = point
        recent += point.timeMs to distance
        while (recent.size > 2 && point.timeMs - recent.first().first > 30_000) recent.removeFirst()
    }

    /** Metres per second over the last half minute, or null while standing. */
    fun speed(now: Long): Double? {
        val (from, before) = recent.firstOrNull() ?: return null
        val (to, _) = recent.last()
        if (now - to > 12_000 || now - from < 5_000) return null
        return (distance - before) / ((to - from).coerceAtLeast(1) / 1000.0)
    }
}

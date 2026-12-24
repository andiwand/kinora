package at.stefl.kinora.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** One position as the device gave it. Angles in degrees (WGS 84), lengths in metres. */
data class TrackPoint(
    /** Milliseconds since the start of the recording. */
    val timeMs: Long,
    val latitude: Double,
    val longitude: Double,
    val altitude: Double? = null,
    /** The radius around the position that holds the true one with a chance of 68 %. */
    val accuracy: Double? = null,
)

private const val EARTH_RADIUS_M = 6_371_008.8

/** The great-circle distance in metres. */
fun distance(a: TrackPoint, b: TrackPoint): Double {
    val latitudeA = Math.toRadians(a.latitude)
    val latitudeB = Math.toRadians(b.latitude)
    val sinLatitude = sin((latitudeB - latitudeA) / 2)
    val sinLongitude = sin(Math.toRadians(b.longitude - a.longitude) / 2)
    val h =
        sinLatitude * sinLatitude + cos(latitudeA) * cos(latitudeB) * sinLongitude * sinLongitude
    // Rounding can lift h just above 1 for opposite points.
    return 2 * EARTH_RADIUS_M * asin(sqrt(min(1.0, h)))
}

/** The length of the track as recorded, with its noise. See "Distance" in spec/data.md. */
fun rawLength(track: List<TrackPoint>): Double = track.zipWithNext(::distance).sum()

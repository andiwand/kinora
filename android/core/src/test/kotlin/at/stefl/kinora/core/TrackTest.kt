package at.stefl.kinora.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackTest {
    private fun point(latitude: Double, longitude: Double) = TrackPoint(0, latitude, longitude)

    @Test
    fun oneDegreeOfLatitude() {
        assertEquals(111_195.1, distance(point(0.0, 0.0), point(1.0, 0.0)), 0.1)
    }

    @Test
    fun aDegreeOfLongitudeIsHalfAsLongAt60Degrees() {
        val atEquator = distance(point(0.0, 0.0), point(0.0, 0.001))
        val at60 = distance(point(60.0, 0.0), point(60.0, 0.001))
        assertEquals(atEquator / 2, at60, 0.001)
    }

    @Test
    fun acrossTheDateLine() {
        val across = distance(point(0.0, 179.9995), point(0.0, -179.9995))
        assertEquals(distance(point(0.0, 0.0), point(0.0, 0.001)), across, 0.001)
    }

    @Test
    fun oppositePoints() {
        assertEquals(20_015_115.0, distance(point(0.0, 0.0), point(0.0, 180.0)), 1.0)
    }

    @Test
    fun lengthAddsTheParts() {
        val track = listOf(point(0.0, 0.0), point(1.0, 0.0), point(0.0, 0.0))
        assertEquals(2 * 111_195.1, rawLength(track), 0.2)
    }

    @Test
    fun noLengthWithoutTwoPoints() {
        assertEquals(0.0, rawLength(emptyList()), 0.0)
        assertEquals(0.0, rawLength(listOf(point(48.0, 16.0))), 0.0)
    }
}

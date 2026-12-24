package at.stefl.kinora.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveTest {
    private fun point(second: Int, metres: Double, accuracy: Double = 4.0) =
        TrackPoint(second * 1000L, 48.0 + metres / 111_195.08, 16.0, null, accuracy)

    @Test
    fun followsARun() {
        val live = LiveTrack(Sport.RUN)
        for (s in 0..300) live.add(point(s, s * 3.0))
        assertEquals(900.0, live.distance, 5.0)
        assertEquals(3.0, live.speed(300_000)!!, 0.05)
        assertNull(live.speed(330_000))
    }

    @Test
    fun ignoresJumpsBadPointsAndPauses() {
        val live = LiveTrack(Sport.RUN)
        for (s in 0..100) live.add(if (s == 50) point(s, 900.0) else point(s, s * 3.0))
        live.add(point(101, 800.0, 80.0))
        assertEquals(300.0, live.distance, 5.0)
        live.pause()
        for (s in 200..210) live.add(point(s, 900.0 + s))
        assertEquals(310.0, live.distance, 6.0)
    }
}

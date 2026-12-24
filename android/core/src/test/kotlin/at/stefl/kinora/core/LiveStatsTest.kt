package at.stefl.kinora.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveStatsTest {
    private val profile = Profile(Sex.MALE, 1986, 180.0, 75.0, 190, 50)

    private fun hpa(height: Double) = 1013.25 * Math.pow(1 - height / 44_330, 5.255)

    @Test
    fun followsTheHeart() {
        val live = LiveStats(profile, 2026)
        for (s in 0..600) live.heartRate(s * 1000L, if (s < 300) 120 else 160)
        val stats = live.stats
        assertEquals(140, stats.averageHeartRate)
        assertEquals(160, stats.highestHeartRate)
        // 120 of 190 is easy, 160 is hard.
        assertEquals(300_000.0, stats.zonesMs[1].toDouble(), 2000.0)
        assertEquals(300_000.0, stats.zonesMs[3].toDouble(), 2000.0)
        assertEquals(600_000L, stats.zonesMs.sum())
        assertTrue(stats.energy!! in 80.0..160.0)
        assertEquals(61, stats.heartLine.size)
    }

    @Test
    fun aGapOrAPauseIsNotCounted() {
        val live = LiveStats(profile, 2026)
        for (s in 0..60) live.heartRate(s * 1000L, 150)
        live.pause()
        for (s in 600..660) live.heartRate(s * 1000L, 150)
        assertEquals(120_000L, live.stats.zonesMs.sum())
        assertNull(LiveStats(Profile(), 2026).apply { heartRate(0, 100) }.stats.energy)
    }

    @Test
    fun climbsWithTheAirPressure() {
        val live = LiveStats(profile, 2026)
        for (s in 0..400) {
            val height = if (s < 200) 300 + s * 0.5 else 400 - (s - 200) * 0.25
            live.pressure(hpa(height + if (s % 2 == 0) 0.4 else -0.4))
            live.position(48.0 + s * 3 / 111_195.0, 16.0, height + 40, 3.0)
        }
        // The filter loses a little at the top. The result after the workout knows better.
        assertEquals(100.0, live.stats.climbed!!, 7.0)
        assertEquals(50.0, live.stats.descended!!, 7.0)
        // The height itself is the one of GPS.
        assertEquals(390.0, live.stats.altitude!!, 4.0)
        assertEquals(3.0, live.stats.topSpeed!!, 0.0)
    }

    @Test
    fun countsStepsPerMinute() {
        val live = LiveStats(profile, 2026)
        for (s in 0..60) live.steps(s * 1000L, s * 3)
        assertEquals(180, live.stats.cadence)
        live.pause()
        assertNull(live.stats.cadence)
    }

    @Test
    fun aLongWayStaysShortInMemory() {
        val line = Thinned<Int>(100)
        for (i in 0..12_345) line.add(i)
        assertTrue(line.values().size <= 102)
        assertEquals(0, line.values().first())
        assertEquals(12_345, line.values().last())
    }
}

package at.stefl.kinora.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeavenTest {
    private val vienna = ZoneId.of("Europe/Vienna")

    private fun hour(h: Int, m: Int) = h + m / 60.0

    @Test
    fun sunriseAndSunsetMatchTheAlmanac() {
        val winter = daylight(LocalDate.of(2026, 12, 21), 48.2, 16.4, vienna)
        assertEquals(hour(7, 42), winter.rise, 0.06)
        assertEquals(hour(16, 3), winter.set, 0.06)
        val summer = daylight(LocalDate.of(2026, 6, 21), 48.2, 16.4, vienna)
        assertEquals(hour(4, 54), summer.rise, 0.06)
        assertEquals(hour(20, 58), summer.set, 0.06)
        // The other half of the world has its long day in December.
        val sydney =
            daylight(LocalDate.of(2026, 12, 21), -33.9, 151.2, ZoneId.of("Australia/Sydney"))
        assertEquals(hour(5, 41), sydney.rise, 0.06)
        assertEquals(hour(20, 5), sydney.set, 0.06)
    }

    @Test
    fun theDateLineMovesNoSunrise() {
        val samoa = daylight(LocalDate.of(2026, 12, 21), -13.8, -171.8, ZoneId.of("Pacific/Apia"))
        assertEquals(hour(5, 58), samoa.rise, 0.1)
        assertEquals(hour(18, 53), samoa.set, 0.1)
    }

    @Test
    fun farNorthHasDaysWithoutNight() {
        val zone = ZoneId.of("Europe/Oslo")
        assertEquals(Daylight(0.0, 24.0), daylight(LocalDate.of(2026, 6, 21), 69.6, 18.9, zone))
        val dark = daylight(LocalDate.of(2026, 12, 21), 69.6, 18.9, zone)
        assertEquals(dark.rise, dark.set, 0.0)
    }

    @Test
    fun theMoonIsFullWhenItIs() {
        // Eclipses happen at a full or a new moon to the minute, so their times are well known.
        for (full in
            listOf("2025-03-14T06:55:00Z", "2025-09-07T18:09:00Z", "2026-03-03T11:38:00Z")) {
            assertEquals(full, 0.5, moonPhase(Instant.parse(full)), 0.02)
        }
        for (new in listOf("2024-04-08T18:21:00Z", "2026-08-12T17:37:00Z")) {
            val phase = moonPhase(Instant.parse(new))
            assertTrue("$new $phase", phase < 0.02 || phase > 0.98)
        }
    }
}

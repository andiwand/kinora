package at.stefl.kinora.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DayTest {
    private val start = 29_000_160L
    private val profile = Profile(Sex.MALE, 1990, 180.0, 75.0, 190, 50)

    private fun walk(from: Int, count: Int, steps: Int, source: Source = Source.WATCH) =
        (0 until count).map { Minute(start + from + it, source, steps, metres = steps * 0.75) }

    @Test
    fun twoDevicesCountTheSameStepsOnce() {
        val minutes =
            walk(480, 30, 100) + walk(480, 30, 95, Source.PHONE) + walk(600, 15, 80, Source.PHONE)
        val day = day(minutes, start, start + 1440, profile, 2026)
        assertEquals(30 * 100 + 15 * 80, day.steps)
        assertEquals(3000, day.stepsByHour[8])
        assertEquals(45, day.movingMinutes)
    }

    @Test
    fun energyGrowsWithTheClock() {
        val resting = profile.restingEnergy(2026)!!
        assertEquals(1700.0, resting, 60.0)
        val noon = day(emptyList(), start, start + 720, profile, 2026)
        assertEquals(resting / 2, noon.energy!!, 0.1)
        assertNull(day(emptyList(), start, start + 720, Profile(), 2026).energy)
        assertNull(noon.lowestHeartRate)
    }

    @Test
    fun findsWalksAndRuns() {
        val minutes = walk(100, 6, 100) + walk(108, 8, 100) + walk(300, 20, 165) + walk(400, 5, 100)
        val found = detect(minutes)
        assertEquals(listOf(Sport.WALK, Sport.RUN), found.map { it.sport })
        assertEquals(start + 100, found[0].from)
        assertEquals(start + 116, found[0].to)
    }

    @Test
    fun restingHeartRateIsTheCalmestHalfHour() {
        val minutes =
            (0 until 200).map {
                Minute(start + it, Source.WATCH, heartRate = if (it in 100..139) 52 else 64)
            }
        assertEquals(52, restingHeartRate(minutes))
        assertNull(restingHeartRate(minutes.take(40)))
    }

    @Test
    fun aNightInOnePiece() {
        val spans = listOf(0L..200L, 215L..480L, 900L..910L)
        assertEquals(listOf(0L..480L), joinSleep(spans))
    }

    @Test
    fun aNightHasPhases() {
        // Calm and slow early, restless and faster late, a walk in between.
        val minutes =
            (0 until 480).map { m ->
                val rate =
                    when {
                        m < 30 -> 62
                        m < 180 -> 50
                        m % 90 in 40..70 -> 62 + (m * 7) % 9
                        else -> 56 + m % 2
                    }
                Minute(start + m, Source.WATCH, if (m in 240..243) 20 else 0, heartRate = rate)
            }
        val night = night(start, start + 480, minutes)
        assertEquals(480, night.phases.sumOf { it.minutes })
        assertTrue(night.minutes(Phase.DEEP) > 60)
        assertTrue(night.minutes(Phase.DREAM) > 30)
        assertEquals(5, night.minutes(Phase.AWAKE))
        assertEquals(50, night.lowestHeartRate)
        assertTrue(night(start, start + 480, emptyList()).phases.isEmpty())
        assertEquals(480, night(start, start + 480, emptyList()).asleep)
    }

    @Test
    fun thePhaseAtAMinute() {
        val spans = listOf(PhaseSpan(100, 130, Phase.LIGHT), PhaseSpan(140, 200, Phase.DEEP))
        val night = Night(100, 200, spans, null)
        assertEquals(Phase.LIGHT, night.phaseAt(129))
        assertNull(night.phaseAt(130))
        assertEquals(Phase.DEEP, night.phaseAt(140))
        assertNull(night.phaseAt(200))
    }

    @Test
    fun variability() {
        val beats = List(200) { if (it % 2 == 0) 1000.0 else 1050.0 }
        assertEquals(50.0, rmssd(beats)!!, 0.01)
        assertNull(rmssd(beats.take(20)))
        assertNotNull(rmssd(beats + 400.0 + beats))
    }

    @Test
    fun spreadKeepsTheSum() {
        val parts = spread(90_000L, 330_000L, 101)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), parts.map { it.first })
        assertEquals(101, parts.sumOf { it.second })
        assertEquals(listOf(1L to 7), spread(60_000L, 60_000L, 7))
        assertEquals(1.0, spread(0L, 120_000L, 2.0).first().second, 1e-9)
    }

    @Test
    fun energyAndFloorsComeFromWhereTheyWereMeasured() {
        val watch = walk(480, 15, 100).map { it.copy(energy = 5.0, floors = 0.2) }
        val day = day(watch + walk(480, 15, 102, Source.PHONE), start, start + 1440, profile, 2026)
        assertEquals(15 * 102, day.steps)
        assertEquals(3, day.floors)
        assertEquals(75 - 15 * profile.restingEnergy(2026)!! / 1440, day.activeEnergy!!, 0.01)
    }

    @Test
    fun aDayWithTwentyFiveHours() {
        val zone = ZoneId.of("Europe/Berlin")
        val date = LocalDate.of(2026, 10, 25)
        val from = date.atStartOfDay(zone).toEpochSecond() / 60
        val to = date.plusDays(1).atStartOfDay(zone).toEpochSecond() / 60
        val late = Minute(to - 30, Source.WATCH, 100, heartRate = 60)
        val day =
            day(listOf(late), from, to, profile, 2026, to) {
                val time = Instant.ofEpochSecond(it * 60).atZone(zone)
                time.hour * 60 + time.minute
            }
        assertEquals(100, day.stepsByHour[23])
        assertEquals(60, day.heartRate[23 * 12 + 6])
    }

    @Test
    fun lyingAwakeIsNoSleep() {
        val asleep = listOf(0L..240L, 280L..480L)
        val awake = awakeWithin(0L..480L, asleep)
        assertEquals(listOf(240L..280L), awake)
        assertEquals(440, night(0, 480, emptyList(), awake).asleep)
        val beats =
            (0L until 480).map { Minute(it, Source.WATCH, heartRate = 50 + (it % 7).toInt()) }
        assertEquals(440, night(0, 480, beats, awake).asleep)
    }

    @Test
    fun beatsBecomeTheAverageOfTheirMinute() {
        val heart = MinuteHeart()
        assertNull(heart.add(60_000, 60))
        assertNull(heart.add(100_000, 71))
        assertEquals(Minute(1, Source.STRAP, heartRate = 66), heart.add(120_000, 90))
        assertEquals(Minute(2, Source.STRAP, heartRate = 90), heart.end())
        assertNull(heart.end())
    }

    @Test
    fun theStrapKnowsTheHeartBetterThanTheWatch() {
        val minutes =
            listOf(
                Minute(0, Source.WATCH, steps = 80, heartRate = 120),
                Minute(0, Source.STRAP, heartRate = 96),
                Minute(1, Source.WATCH, heartRate = 70),
            )
        assertEquals(mapOf(0L to 96, 1L to 70), heartByMinute(minutes))
    }

    @Test
    fun aStrapAloneCountsNoSteps() {
        val day = day(listOf(Minute(5, Source.STRAP, heartRate = 60)), 0, 10, Profile(), 2026)
        assertFalse(day.measured)
        assertEquals(60, day.lowestHeartRate)
    }

    @Test
    fun walkingWithAStrapIsNoRest() {
        val walk =
            (0L until 60).flatMap {
                listOf(
                    Minute(it, Source.WATCH, steps = 90, heartRate = 100),
                    Minute(it, Source.STRAP, heartRate = 50),
                )
            }
        val rest = (60L until 130).map { Minute(it, Source.STRAP, heartRate = 62) }
        assertEquals(62, restingHeartRate(walk + rest))
    }
}

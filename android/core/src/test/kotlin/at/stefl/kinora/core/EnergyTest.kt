package at.stefl.kinora.core

import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyTest {
    private val profile = Profile(Sex.MALE, 1990, 180.0, 75.0, 190, 50)
    private val resting = profile.restingEnergy(2026)!!

    /** A walk of an hour at [hour] with 300 kcal more than rest, seen at [now]. */
    private fun walked(hour: Int, now: Int = 24 * 60, extra: Double = 300.0): DayResult {
        val rest = resting / (24 * 60)
        val minutes =
            (0 until now).map { m ->
                val busy = m / 60 == hour
                Minute(
                    m.toLong(),
                    Source.WATCH,
                    steps = if (busy) 100 else 0,
                    energy = rest + if (busy) extra / 60 else 0.0,
                )
            }
        return day(minutes, 0, now.toLong(), profile, 2026)
    }

    @Test
    fun theHoursAddUpToTheActiveEnergy() {
        val day = walked(18)
        assertEquals(300.0, day.activeEnergy!!, 0.01)
        assertEquals(300.0, day.activeByHour.sum(), 0.01)
        assertEquals(300.0, day.activeByHour[18], 0.01)
    }

    @Test
    fun whatUsuallyComesIsExpected() {
        val past = List(7) { DayOfWeek.of(it + 1) to walked(18) }
        val noon = expectedEnergy(walked(18, 720), DayOfWeek.MONDAY, past, 720, resting)!!
        assertEquals(resting + 300, noon.likely, 1.0)
        // Afterwards nothing more is to come, and what was done counts.
        val night = expectedEnergy(walked(18, 1200), DayOfWeek.MONDAY, past, 1200, resting)!!
        assertEquals(resting + 300, night.likely, 1.0)
        // Somebody who did nothing today doesn't get the walk that didn't happen.
        val lazy = expectedEnergy(walked(18, 1200, 0.0), DayOfWeek.MONDAY, past, 1200, resting)!!
        assertEquals(resting, lazy.likely, 1.0)
    }

    @Test
    fun theSameWeekdayCountsTwice() {
        val past =
            List(7) { DayOfWeek.of(it + 1) to walked(18, extra = if (it == 5) 800.0 else 80.0) }
        fun at(day: DayOfWeek) = expectedEnergy(walked(3, 600), day, past, 600, resting)!!
        val saturday = at(DayOfWeek.SATURDAY)
        assertTrue(saturday.likely > at(DayOfWeek.MONDAY).likely + 50)
        assertTrue(saturday.low <= saturday.likely && saturday.likely <= saturday.high)
    }

    @Test
    fun fewDaysSayNothing() {
        val past = List(2) { DayOfWeek.MONDAY to walked(18) }
        assertNull(expectedEnergy(walked(18, 720), DayOfWeek.MONDAY, past, 720, resting))
        val drawer = List(9) { DayOfWeek.MONDAY to day(emptyList(), 0, 1440, profile, 2026) }
        assertNull(expectedEnergy(walked(18, 720), DayOfWeek.MONDAY, drawer, 720, resting))
        assertNotNull(expectedEnergy(walked(18, 720), DayOfWeek.MONDAY, past + past, 720, resting))
    }

    @Test
    fun theGoalNeverGoesBelowRest() {
        val goal = foodGoal(2500.0, -300, 1700.0, 75.0)
        assertEquals(2200.0, goal.kcal, 0.01)
        assertEquals(120.0, goal.protein, 0.01)
        assertEquals(2200.0, energyOf(goal.protein, goal.carbs, goal.fat), 0.01)
        assertEquals(1700.0, foodGoal(1900.0, -500, 1700.0, 75.0).kcal, 0.01)
    }
}

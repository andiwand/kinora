package at.stefl.kinora.core

import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanTest {
    private val intervals =
        "Intervals | 2 km warm-up, 5 x (800 m @ 4:40-4:50, 2 min jog), 1 km cool-down"

    @Test
    fun readsIntervals() {
        val workout = readWorkout(intervals)
        assertEquals(Sport.RUN, workout.sport)
        assertEquals(12, workout.steps.size)
        val (step, round, rounds) = workout.steps[3]
        assertEquals(800.0, step.metres!!, 0.0)
        assertEquals(2 to 5, round to rounds)
        val target = step.target as Target.Speed
        assertEquals(1000 / 290.0, target.low, 1e-9)
        assertEquals(1000 / 280.0, target.high, 1e-9)
        assertEquals(StepKind.REST, workout.steps[2].step.kind)
        assertEquals(120_000L, workout.steps[2].step.timeMs)
        assertEquals(StepKind.COOL_DOWN, workout.steps.last().step.kind)
        assertEquals(7000.0, workout.steps.sumOf { it.step.metres ?: 0.0 }, 0.0)
    }

    @Test
    fun writesWhatItReads() {
        for (line in
            listOf(
                intervals,
                "Long ride (ride) | 2 h @ 25-28 km/h",
                "Hills | 10 min warm-up, 8 x 200 m uphill, 1:30 min rest, open easy @ zone 2",
                "Tempo | 20 min @ 150-160 bpm",
                "Core (strength)",
                "Steady | 7.5 km @ zone 2-3",
            )) {
            val once = readWorkout(line)
            assertEquals(line, once, readWorkout(writeWorkout(once)))
        }
        assertEquals(intervals, writeWorkout(readWorkout(intervals)))
    }

    @Test
    fun understandsOtherWaysToWriteIt() {
        fun step(text: String) = readSteps(text).single().steps.single()
        assertEquals(90_000L, step("90 sec").timeMs)
        assertEquals(90_000L, step("1:30 min").timeMs)
        assertEquals(5_400_000L, step("1 h 30 min").timeMs)
        assertEquals(7500.0, step("7,5 km easy").metres!!, 0.0)
        assertEquals(400.0, step("400 metres @ 5:00 min/km").metres!!, 0.0)
        assertEquals(1000 / 305.0, (step("1 km @ 5:00/km").target as Target.Speed).low, 1e-9)
        assertEquals(Target.Zone(2, 2), step("5 km @ Z2").target)
        assertEquals(Target.Heart(140, 150), step("5 km @ 150–140 bpm").target)
        assertEquals(6, readSteps("6 × 400m").single().times)
        assertNull(step("open warm up").timeMs)
    }

    @Test
    fun saysWhatItDoesNotUnderstand() {
        fun what(text: String) =
            try {
                readSteps(text)
                null
            } catch (e: PlanException) {
                e.what
            }
        assertEquals(PlanError.What.TARGET, what("5 km @ marathon pace"))
        assertEquals(PlanError.What.TARGET, what("5 km @ 0:30"))
        assertEquals(PlanError.What.AMOUNT, what("some running"))
        assertEquals(PlanError.What.REPEAT, what("3 x (400 m, 1 min rest"))
        assertEquals(PlanError.What.REPEAT, what("3 x (400 m, 2 x (100 m, 10 s rest))"))
        assertEquals(PlanError.What.REPEAT, what("5000 x 400 m"))
    }

    private val plan =
        """
        Sure! Here is your plan:
        ```
        # 10 km in 50 minutes
        Easy days are easy.

        ## Week 1: Base
        - **Tue:** $intervals
        Monday: Rest
        Sun: Long run | 12 km @ zone 2

        ## Week 2
        Wed: Easy | 40 min @ zone 2
        ```
        """
            .trimIndent()

    @Test
    fun readsAPlanFromAChat() {
        val read = readPlan(plan)
        assertEquals(emptyList<PlanError>(), read.errors)
        val done = read.plan!!
        assertEquals("10 km in 50 minutes", done.title)
        assertEquals("Easy days are easy.", done.notes)
        assertEquals(listOf("Base", ""), done.weeks.map { it.title })
        assertEquals(
            listOf(DayOfWeek.TUESDAY, DayOfWeek.SUNDAY),
            done.weeks[0].days.map { it.day },
        )
        assertEquals(done, readPlan(writePlan(done)).plan)
    }

    @Test
    fun aPlanWithErrorsSaysWhere() {
        val read = readPlan(plan.replace("zone 2\n\n", "zone 9\n\n") + "\nSomeday: 5 km")
        assertNull(read.plan)
        assertEquals(
            listOf(9 to PlanError.What.TARGET, 14 to PlanError.What.DAY),
            read.errors.map { it.line to it.what },
        )
        assertEquals(PlanError.What.EMPTY, readPlan("Hello").errors.single().what)
    }

    @Test
    fun lapsSayWhereOneIs() {
        val workout = readWorkout(intervals)
        val first = progress(workout, 1, 0, 1500.0)!!
        assertEquals(500.0, first.leftMetres!!, 0.0)
        assertEquals(0.75, first.part!!, 0.0)
        val rest = progress(workout, 3, 30_000, 70.0)!!
        assertEquals(90_000L, rest.leftMs)
        assertEquals(800.0, rest.next!!.metres!!, 0.0)
        assertTrue(progress(workout, 2, 0, 800.0)!!.over)
        assertNull(progress(workout, 13, 0, 0.0))
    }

    @Test
    fun theCoachSaysItOnceAndThenWaits() {
        val workout = readWorkout("Steady | 30 min @ 5:00-5:20")
        val coach = Coach(190)
        val cues =
            (0..200).flatMap { s ->
                // Far too slow for two minutes, then right.
                val speed = if (s < 120) 1000 / 360.0 else 1000 / 310.0
                val now = s * 1000L
                coach.look(progress(workout, 1, now, 0.0), now, speed, 150).map { s to it }
            }
        assertEquals(listOf(0, 35, 95, 125), cues.map { it.first })
        assertTrue(cues[0].second is Cue.Begins)
        assertTrue((cues[1].second as Cue.Beside).low)
        assertEquals(Cue.Back, cues[3].second)
    }

    @Test
    fun theCoachCountsDownAndEnds() {
        val workout = readWorkout("Short | 60 s, 60 s rest")
        val coach = Coach(null)
        val cues =
            (0..130).flatMap { s ->
                val lap = if (s < 60) 1 else if (s < 120) 2 else 3
                val since = (s - (lap - 1) * 60) * 1000L
                coach.look(progress(workout, lap, since, 0.0), s * 1000L, null, null).map {
                    s to it
                }
            }
        assertEquals(listOf(0, 55, 60, 115, 120), cues.map { it.first })
        assertEquals(Cue.Done, cues.last().second)
        assertNotNull(cues[2].second as? Cue.Begins)
    }

    @Test
    fun zonesAreThoseOfTheApp() {
        for (rate in 60..190) {
            val zone = zoneOf(rate.toDouble(), 190) + 1
            assertEquals("$rate", 0, sideOf(Target.Zone(zone, zone), null, rate, 190))
        }
    }
}

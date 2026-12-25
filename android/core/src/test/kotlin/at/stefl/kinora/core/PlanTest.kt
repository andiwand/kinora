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
        val read = readPlan(plan.replace("zone 2\n\n", "zone 9\nSomeday: 5 km\n\n"))
        assertNull(read.plan)
        assertEquals(
            listOf(9 to PlanError.What.TARGET, 10 to PlanError.What.DAY),
            read.errors.map { it.line to it.what },
        )
        assertEquals(PlanError.What.EMPTY, readPlan("Hello").errors.single().what)
    }

    private fun wrong(steps: String): PlanError.What? =
        readPlan("# x\n## Week 1\nMon: A | $steps").errors.firstOrNull()?.what

    @Test
    fun strangeTextIsAnErrorAndNoCrash() {
        assertEquals(PlanError.What.REPEAT, wrong("99999999999 x 200 m"))
        assertEquals(PlanError.What.AMOUNT, wrong("99999999999:30 min"))
        assertEquals(PlanError.What.AMOUNT, wrong("٥ km"))
        assertEquals(PlanError.What.REPEAT, wrong("(".repeat(30_000)))
        assertNotNull(wrong("(".repeat(20_000) + "5 km" + ")".repeat(20_000)))
        // More than one step can hold.
        assertEquals(PlanError.What.STEP, wrong("6 x 400 m with 90 s rest"))
        assertEquals(PlanError.What.STEP, wrong("6 km with 4 x 100 m strides"))
    }

    @Test
    fun amountsAreWhatWasMeant() {
        fun first(text: String) = readSteps(text).first().steps.first()
        assertEquals(10_000.0, first("10,000 m").metres!!, 0.0)
        assertEquals(1500.0, first("1,5 km").metres!!, 0.0)
        assertEquals("16.1 km", writeSteps(readSteps("16.1 km")))
        assertEquals(readSteps("800 m, 2 min jog"), readSteps("(800 m, 2 min jog)"))
        val framed = "2 km warm-up, 5 x (800 m, 2 min jog)"
        assertEquals(readSteps(framed), readSteps("($framed)"))
    }

    @Test
    fun pointsRepeatsAndNamesAreUnderstood() {
        assertEquals(10_000.0, readSteps("10.000 m").single().steps.single().metres!!, 0.0)
        assertEquals(PlanError.What.STEP, wrong("400 m x 6"))
        // A run may be called like a walk.
        val hills = PlannedWorkout("Hills (walk)", Sport.RUN, emptyList())
        assertEquals(hills, readWorkout(writeWorkout(hills)))
        assertEquals("Hills", writeWorkout(PlannedWorkout("Hills", Sport.RUN, emptyList())))
        // The weeks count without a title too.
        assertEquals("Plan", readPlan("Here it is:\n## Week 1\nMon: A | 5 km").plan!!.title)
    }

    @Test
    fun whatIsWrittenCanBeReadAgain() {
        val long = "8 km easy (keep the heart rate low, and breathe through the nose all the way)"
        for (steps in
            listOf(long, "5 km easy; 1 km float (a|b)", "3 x (1 km (hard), 2 min walk)")) {
            val read = readPlan("# x\n## Week 1\nMon: A | $steps").plan ?: continue
            assertEquals(read, readPlan(writePlan(read)).plan)
        }
        assertNotNull(readPlan("# x\n## Week 1\nMon: A | $long").plan)
    }

    @Test
    fun aGoodbyeIsNoError() {
        assertNotNull(readPlan(plan + "\nGood luck with your training!").plan)
        assertNotNull(readPlan("# x\n```\n## Week 1\nMon: A | 5 km\n```\nTip 1: sleep").plan)
        val between = "# x\n## Week 1\nMon: A | 5 km\nWell done\nTue: B | 5 km"
        assertEquals(4, readPlan(between).errors.single().line)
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

    private val wish =
        PlanWish(
            10_000.0,
            10,
            setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
            22.0,
            48.0,
        )

    private fun km(week: PlanWeek) = week.days.sumOf { it.workout.metres(3.0) } / 1000

    @Test
    fun aMadePlanGrowsSlowly() {
        val plan = makePlan("10 km", wish)
        assertEquals(plan, readPlan(writePlan(plan)).plan)
        assertEquals(10, plan.weeks.size)
        assertTrue(plan.weeks.all { it.days.size == 4 })
        val load = plan.weeks.map(::km)
        assertEquals(22.0, load.first(), 4.0)
        for (i in 1..8) assertTrue("week ${i + 1}: $load", load[i] < load.take(i).max() * 1.12)
        assertTrue(load[3] < load[2] * 0.85)
        val goal = plan.weeks.last().days.last().workout.steps.single().step
        assertEquals(10_000.0, goal.metres!!, 0.0)
    }

    @Test
    fun movedRunsCount() {
        val run = Sport.RUN
        val plan =
            listOf(DayOfWeek.TUESDAY to run, DayOfWeek.THURSDAY to run, DayOfWeek.SUNDAY to run)
        assertEquals(setOf(1), doneOf(plan, listOf(DayOfWeek.THURSDAY to run)))
        val moved = listOf(DayOfWeek.WEDNESDAY to run, DayOfWeek.THURSDAY to run)
        assertEquals(setOf(0, 1), doneOf(plan, moved))
        assertEquals(emptySet<Int>(), doneOf(plan, listOf(DayOfWeek.TUESDAY to Sport.RIDE)))
        // The run on Monday isn't the long one of Sunday.
        val early = listOf(DayOfWeek.TUESDAY to run, DayOfWeek.MONDAY to run)
        assertEquals(setOf(0), doneOf(listOf(plan[0], plan[2]), early))
    }

    @Test
    fun whoRunsLittleGrowsSlowlyToo() {
        for (focus in Focus.entries) for (now in listOf(10.0, 15.0, 30.0, 60.0)) for (days in
            3..6) {
            val some = DayOfWeek.entries.take(days - 1).toSet() + DayOfWeek.SUNDAY
            val plan = makePlan("x", PlanWish(10_000.0, 12, some, now, 45.0, focus))
            val load = plan.weeks.map(::km)
            // The shortest runs of all days together may be more than somebody runs now.
            for (i in 1..10) {
                val before = maxOf(load.take(i).max(), days * 3.5)
                assertTrue("$focus $now $days $load", load[i] <= before * 1.15)
            }
        }
    }

    @Test
    fun enduranceHasFewerHardRuns() {
        val plan = makePlan("x", wish.copy(focus = Focus.ENDURANCE))
        val hard = plan.weeks.dropLast(1).count { w -> w.days.any { it.workout.title == "Tempo" } }
        assertEquals(4, hard)
        assertNull(plan.weeks.last().days.last().workout.steps.single().step.target)
        assertEquals(plan, readPlan(writePlan(plan)).plan)
    }

    @Test
    fun hardDaysAreApart() {
        for (days in
            listOf(
                setOf(DayOfWeek.SUNDAY),
                setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
                setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.SATURDAY),
                DayOfWeek.entries.toSet(),
            )) for (goal in listOf(5000.0, 21_097.5, 42_195.0)) for (vo2max in listOf(null, 35.0)) {
            val plan = makePlan("x", PlanWish(goal, 12, days, 0.0, vo2max))
            assertEquals(plan, readPlan(writePlan(plan)).plan)
            for (week in plan.weeks.dropLast(1)) {
                val long = week.days.single { it.workout.title == "Long run" }.day.value
                val hard = week.days.filter { it.workout.title in setOf("Intervals", "Tempo") }
                assertTrue(hard.size <= if (days.size < 3) 0 else 1)
                for (h in hard) assertTrue(Math.floorMod(long - h.day.value, 7) in 2..5)
                assertTrue(week.days.maxOf { it.workout.metres(3.0) } <= 30_000)
            }
        }
    }

    @Test
    fun speedsAreThoseOfTheTables() {
        // Daniels: VDOT 50 is 4:15 for threshold at 88 %, and 3:55 for intervals.
        assertEquals(255.0, 1000 / speedAt(50.0, 0.88), 4.0)
        assertEquals(235.0, 1000 / speedAt(50.0, 0.975), 5.0)
    }

    @Test
    fun zonesAreThoseOfTheApp() {
        for (rate in 60..190) {
            val zone = zoneOf(rate.toDouble(), 190) + 1
            assertEquals("$rate", 0, sideOf(Target.Zone(zone, zone), null, rate, 190))
        }
    }
}

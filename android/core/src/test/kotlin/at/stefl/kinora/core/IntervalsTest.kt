package at.stefl.kinora.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IntervalsTest {
    @Test
    fun becomesSteps() {
        assertEquals(
            "10 min warm-up, 5 x (800 m @ 4:55-5:05, 2 min rest), 10 min cool-down",
            writeSteps(Intervals(aim = Aim.PACE).blocks()),
        )
        assertEquals(
            "8 x 45 s @ zone 5",
            writeSteps(
                Intervals(0, 8, false, seconds = 45, restSeconds = 0, coolDownMinutes = 0)
                    .copy(aim = Aim.ZONE, zone = 5)
                    .blocks()
            ),
        )
    }

    @Test
    fun comesBackFromText() {
        for (one in
            listOf(
                Intervals(),
                Intervals(aim = Aim.PACE, pace = 285),
                Intervals(aim = Aim.ZONE, zone = 3, metres = 1500),
                Intervals(byMetres = false, seconds = 75, restSeconds = 75),
                Intervals(warmUpMinutes = 0, coolDownMinutes = 0, restSeconds = 0),
                // A single one stands in the text without brackets, beside the warm-up.
                Intervals(times = 1),
            )) assertEquals(one, Intervals.of(readSteps(writeSteps(one.blocks()))))
    }

    @Test
    fun leavesTheRestToTheText() {
        for (text in
            listOf(
                "2 km warm-up, 5 x (800 m, 2 min rest)",
                "5 x (800 m uphill, 2 min rest)",
                "5 x (800 m @ 4:00-4:30, 2 min rest)",
                "5 x (800 m @ 140-150 bpm, 2 min rest)",
                "5 x (800 m, 2 min jog)",
                "3 x (800 m, 2 min rest), 3 x (400 m, 2 min rest)",
                "10 min warm-up",
                "open",
            )) assertNull(text, Intervals.of(readSteps(text)))
    }
}

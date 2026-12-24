package at.stefl.kinora.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StressTest {
    private fun day(steps: (Long) -> Int = { 0 }, heart: (Long) -> Int) =
        (0L until 600).map { Minute(it, Source.WATCH, steps(it), heartRate = heart(it)) }

    @Test
    fun aRaisedHeartCountsOnlyWhileStill() {
        val calm = day { 70 }
        val still = stillHeart(calm, listOf(0L..99L))
        assertEquals(500, still.size)
        assertEquals(70.0, usualStill(still)!!, 0.0)
        assertEquals(0, raisedMinutes(still, 70.0))

        // Twelve minutes count, four don't, and none of a walk and of the time right after it.
        val busy =
            day({ if (it in 300..320) 90 else 0 }) {
                if (it in 200..211 || it in 250..253 || it in 300..325) 95 else 70
            }
        assertEquals(12, raisedMinutes(stillHeart(busy, emptyList()), 70.0))
        assertEquals(0, raisedMinutes(stillHeart(busy, listOf(190L..220L)), 70.0))
    }

    @Test
    fun littleHeartRateSaysNothing() {
        assertNull(usualStill(stillHeart(day { 70 }.take(100), emptyList())))
    }
}

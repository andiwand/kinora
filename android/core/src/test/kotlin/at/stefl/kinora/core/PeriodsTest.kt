package at.stefl.kinora.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeriodsTest {
    private fun day(text: String) = LocalDate.parse(text)

    @Test
    fun monthsOfAPace() {
        // 5 km in 25 minutes and 15 km in 90 minutes are 20 km in 115 minutes.
        val runs =
            listOf(
                Dated(day("2025-11-03"), 300.0, 5000.0),
                Dated(day("2025-11-30"), 360.0, 15_000.0),
                Dated(day("2026-01-01"), 330.0, 8000.0),
            )
        val months = periods(runs, Per.MONTH, Gather.AVERAGE, day("2026-02-10"))
        assertEquals(
            listOf("2025-11-01", "2025-12-01", "2026-01-01", "2026-02-01").map(::day),
            months.map { it.start },
        )
        assertEquals(345.0, months[0].value!!, 1e-9)
        assertEquals(2, months[0].count)
        // Nobody ran, so there is no pace.
        assertNull(months[1].value)
        assertNull(months[3].value)
        assertTrue(periods(emptyList(), Per.MONTH, Gather.TOTAL, day("2026-02-10")).isEmpty())
    }

    @Test
    fun totalsKnowZeroFromUnknown() {
        val climbed =
            listOf(
                Dated(day("2026-03-02"), 120.0),
                Dated(day("2026-03-08"), 80.0),
                Dated(day("2026-03-16"), null),
            )
        val weeks = periods(climbed, Per.WEEK, Gather.TOTAL, day("2026-03-22"))
        assertEquals(listOf(200.0, 0.0, null), weeks.map { it.value })
        assertEquals(day("2026-03-09"), weeks[1].start)
    }

    @Test
    fun weeksGoOverTheYear() {
        assertEquals(day("2025-12-29"), Per.WEEK.of(day("2026-01-04")))
        assertEquals(day("2026-01-05"), Per.WEEK.after(day("2025-12-29")))
    }

    @Test
    fun besideTheTimeBefore() {
        val today = day("2026-06-30")
        val runs = (0L until 20).map { Dated(today.minusDays(it), if (it < 10) 300.0 else 320.0) }
        assertEquals(Change(300.0, 320.0), change(runs, Gather.AVERAGE, 10, today))
        assertEquals(Change(3000.0, 3200.0), change(runs, Gather.TOTAL, 10, today))
        // The first days are missing, so the total would be too small. The average is still one.
        val short = runs.dropLast(1)
        assertEquals(Change(3000.0, null), change(short, Gather.TOTAL, 10, today))
        assertEquals(Change(300.0, 320.0), change(short, Gather.AVERAGE, 10, today))
        // Two values are no usual.
        assertNull(change(runs.take(12), Gather.AVERAGE, 10, today)!!.before)
        assertNull(change(runs, Gather.AVERAGE, 10, today.plusDays(40)))
    }
}

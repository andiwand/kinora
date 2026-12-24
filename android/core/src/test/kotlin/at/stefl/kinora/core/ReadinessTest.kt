package at.stefl.kinora.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadinessTest {
    private val month = (0 until 30).map { if (it % 2 == 0) -1.0 else 1.0 }

    private fun away(sign: NightSign, strain: Double) = Away(sign, 1.0, 1.0, strain)

    private fun night(vararg strains: Pair<NightSign, Double>) = strains.map { (sign, strain) ->
        away(sign, strain)
    }

    @Test
    fun awayFromTheUsual() {
        val pulse = away(NightSign.RESTING, 56.0, month.map { 50 + 2 * it })!!
        assertEquals(50.0, pulse.usual, 0.0)
        assertEquals(2.95, pulse.strain, 0.05)
        // Less variability is worse, and half is as far away as double.
        val before = month.map { 50 + it }
        val half = away(NightSign.VARIABILITY, 25.0, before)!!.strain
        assertTrue(half > 0)
        assertEquals(half, -away(NightSign.VARIABILITY, 100.0, before)!!.strain, 0.1)
        // Somebody as steady as a clock isn't ill because of a tenth.
        assertTrue(away(NightSign.BREATHING, 15.1, List(30) { 15.0 })!!.strain < 0.5)
        assertNull(away(NightSign.RESTING, 56.0, listOf(50.0)))
    }

    @Test
    fun anOrdinaryNight() {
        val usual = readiness(night(NightSign.VARIABILITY to 0.0, NightSign.RESTING to 0.0))!!
        assertEquals(61, usual.score)
        assertEquals(Advice.NORMAL, usual.advice)
        val fresh = readiness(night(NightSign.VARIABILITY to -1.5, NightSign.RESTING to -1.0))!!
        assertEquals(Advice.GO, fresh.advice)
        val tired = readiness(night(NightSign.VARIABILITY to 2.5, NightSign.RESTING to 1.0))!!
        assertEquals(Advice.EASY, tired.advice)
        assertEquals(Unusual.NO, tired.unusual)
        assertNull(readiness(emptyList()))
        assertNull(readiness(night(NightSign.BREATHING to 0.0)))
    }

    @Test
    fun aShortNightCosts() {
        val signs = night(NightSign.VARIABILITY to 0.0)
        assertEquals(61, readiness(signs, asleep = 400, usualSleep = 450)!!.score)
        assertEquals(51, readiness(signs, asleep = 270, usualSleep = 450)!!.score)
        assertEquals(41, readiness(signs, asleep = 60, usualSleep = 480)!!.score)
    }

    @Test
    fun unusualNights() {
        val odd =
            night(
                NightSign.VARIABILITY to 0.0,
                NightSign.RESTING to 2.2,
                NightSign.TEMPERATURE to 2.4,
            )
        val once = readiness(odd)!!
        assertEquals(Unusual.ONCE, once.unusual)
        assertEquals(Advice.EASY, once.advice)
        assertEquals(29, once.score)
        val twice = readiness(odd, before = odd)!!
        assertEquals(Unusual.CLEARLY, twice.unusual)
        assertEquals(Advice.REST, twice.advice)
        assertEquals(15, twice.score)
        assertEquals(
            Unusual.CLEARLY,
            readiness(odd + away(NightSign.BREATHING, 2.0))!!.unusual,
        )
        // Hard training does this too, so it is not unusual.
        val trained = night(NightSign.VARIABILITY to 2.5, NightSign.RESTING to 2.5)
        assertEquals(Unusual.NO, readiness(trained, before = trained)!!.unusual)
    }

    @Test
    fun theUserKnowsBest() {
        val fine = night(NightSign.VARIABILITY to -2.0)
        assertEquals(Advice.REST, readiness(fine, unwell = true)!!.advice)
        assertEquals(15, readiness(fine, unwell = true)!!.score)
        assertEquals(Advice.EASY, readiness(fine, unwellBefore = true)!!.advice)
        val alone = readiness(emptyList(), unwell = true)!!
        assertNull(alone.score)
        assertEquals(Advice.REST, alone.advice)
    }
}

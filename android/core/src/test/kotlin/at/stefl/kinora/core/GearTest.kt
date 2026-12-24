package at.stefl.kinora.core

import org.junit.Assert.assertEquals
import org.junit.Test

class GearTest {
    @Test
    fun shoesWearOutAndBikesDoNot() {
        val usual = GearKind.RUNNING.lasts(null)
        assertEquals(Wear.GOOD, wearOf(499_000.0, usual))
        assertEquals(Wear.LOOK, wearOf(500_000.0, usual))
        assertEquals(Wear.WORN, wearOf(800_000.0, usual))
        assertEquals(Wear.GOOD, wearOf(9_000_000.0, GearKind.BIKE.lasts(null)))
    }

    @Test
    fun theUsersLimitCounts() {
        val own = GearKind.RACING.lasts(1000)
        assertEquals(Wear.GOOD, wearOf(700_000.0, own))
        assertEquals(Wear.LOOK, wearOf(850_000.0, own))
        assertEquals(Wear.WORN, wearOf(1_000_000.0, own))
    }
}

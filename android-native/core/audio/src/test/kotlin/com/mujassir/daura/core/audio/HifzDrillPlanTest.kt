package com.mujassir.daura.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HifzDrillPlanTest {
    private fun HifzDrillPlan.steps(count: Int) = generateSequence(this) { it.advanced() }.take(count).map { "${it.ayah}.${it.round}${if (it.isTurn) " turn" else ""}" }.toList()

    @Test fun `an ayah, a turn, as many times as chosen, and then the next`() {
        val plan = HifzDrillPlan.of(67, 30, listOf(5, 2, 40), times = 2)
        assertEquals(listOf("2.1", "2.1 turn", "2.2", "2.2 turn", "5.1", "5.1 turn", "5.2", "5.2 turn", "2.1"), plan.steps(9))
        assertEquals((1..30).toList(), HifzDrillPlan.of(67, 30).ayat)
        assertEquals(1, HifzDrillPlan.of(67, 30, times = 0).times)
    }

    @Test fun `next and previous are ayat, from their first time`() {
        val plan = HifzDrillPlan.of(112, 4).advanced().advanced()
        assertEquals("1.2", plan.steps(1).single())
        assertEquals("2.1", plan.next().steps(1).single())
        assertEquals("1.1", plan.previous().steps(1).single())
        assertEquals("1.1", plan.next().next().next().next().steps(1).single())
    }

    @Test fun `it goes on where it stopped, with the same ayat only`() {
        val kept = HifzDrillPlan.of(67, 30, listOf(2, 5, 9)).next().kept
        assertEquals("67:2,5,9:5", kept)
        assertEquals(5, HifzDrillPlan.of(67, 30, listOf(2, 5, 9), kept = kept).ayah)
        assertEquals(2, HifzDrillPlan.of(67, 30, listOf(2, 5), kept = kept).ayah)
        assertEquals(2, HifzDrillPlan.of(36, 83, listOf(2, 5, 9), kept = kept).ayah)
        assertTrue(HifzDrillPlan.of(67, 30, kept = "nonsense").ayah == 1)
    }

    @Test fun `what the car shows`() {
        val plan = HifzDrillPlan.of(67, 30)
        assertEquals("Hifz · Al-Mulk · Ayah 1", plan.title("Al-Mulk"))
        assertEquals("Al-Afasy", plan.subtitle("Al-Afasy", listening = true))
        assertEquals("Your turn · 1 of 3", plan.advanced().subtitle("Al-Afasy", listening = false))
        assertEquals("Your turn · 1 of 3 · Listening", plan.advanced().subtitle("Al-Afasy", listening = true))
        assertEquals(4_000.0, HifzDrillPlan.silence(1_000.0), 0.0)
        assertEquals(12_000.0, HifzDrillPlan.silence(10_000.0), 0.001)
    }
}

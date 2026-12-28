package com.mujassir.daura.feature.quiz

import com.mujassir.daura.feature.quiz.QuizCard.Between.Why
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the card says at each moment, by the server's time. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class QuizCardTest {
    private val title = "Daura Live Quiz"
    private fun card(next: QuizNext?, now: Long, joined: String? = null, seen: String = "") = QuizCard.of(next, joined, seen, now)

    @Test fun `no card`() {
        assertNull(card(null, START))
        assertNull(card(next(on = false), START - DAY))
        assertNull(card(next(round = null), START - DAY))
    }

    @Test fun `before the round`() {
        val now = START - DAY
        assertEquals(QuizCard.Register(title, round(), true), card(next(), now))
        assertEquals(QuizCard.Register(title, round(), true), card(next(me = me(registered = false)), now))
        assertEquals(QuizCard.Registered(title, round(), false), card(next(me = me()), now))
        assertEquals(QuizCard.Registered(title, round(), true), card(next(me = me(enrolled = true)), now))
    }

    @Test fun `it changes by itself, before the server is asked again`() {
        // The state in this answer is still "open".
        assertTrue(card(next(), START - MINUTE - 1) is QuizCard.Register)
        assertEquals(QuizCard.Join(title, round(), false), card(next(), START - MINUTE))
        assertEquals(QuizCard.Join(title, round(), true), card(next(me = me()), START - 1))
        assertEquals(QuizCard.Return(title, round()), card(next(), START, joined = "r1"))
        assertEquals(QuizCard.Between(title, Why.Running, QuizFollowing("r2", START + 7 * DAY), false), card(next(), START))
    }

    @Test fun `running, and registered for the next one`() =
        assertEquals(true, (card(next(round("running"), me(following = true)), START + MINUTE) as QuizCard.Between).registered)

    @Test fun `after the round`() {
        val later = START + HOUR
        assertEquals(QuizCard.Results(title, "r1", START + 7 * DAY), card(next(round("finished")), later))
        // Not heard of since, the round is over all the same.
        assertEquals(QuizCard.Results(title, "r1", START + 7 * DAY), card(next(), later))
        assertEquals(Why.Finished, (card(next(round("finished")), later, seen = "r1") as QuizCard.Between).why)
    }

    @Test fun `the last results come first until they are opened`() {
        val now = START - DAY
        assertEquals(QuizCard.Results(title, "r0", START), card(next(last = "r0", me = me()), now))
        assertTrue(card(next(last = "r0", me = me()), now, seen = "r0") is QuizCard.Registered)
        assertTrue(card(next(last = "r0"), START - 1) is QuizCard.Join)
    }

    @Test fun `cancelled`() = assertEquals(Why.Cancelled, (card(next(round("cancelled"), me()), START - HOUR) as QuizCard.Between).why)

    @Test fun `it asks again when something changes`() {
        assertEquals(MINUTE, QuizCard.wait(next(), START - 2 * MINUTE))
        assertEquals(15 * MINUTE, QuizCard.wait(next(), START - DAY))
        assertEquals(10_000, QuizCard.wait(next(), START - 50_000))
        assertEquals(3_000, QuizCard.wait(next(), START - 3_000))
    }

    @Test fun `the round after this one keeps its distances`() {
        val target = next(me = me(following = true)).target("r2")!!
        assertEquals(START + 7 * DAY - MINUTE, target.joinOpensAt)
        assertTrue(target.registered)
        assertNull(next().target("r9"))
    }

    @Test fun `the countdown and the words for a time`() {
        assertEquals(listOf("0:42", "0:01", "0:00", "0:00", "10:00"), listOf(42_000L, 1, 0, -5_000, 600_000).map(QuizTimes::countdown))
        fun times(now: Long) = QuizTimes(Locale.UK, false, ZoneId.of("Asia/Karachi")) { now }
        assertEquals("in 2 days", times(START - 2 * DAY - HOUR).until(START))
        assertEquals("in 1 day", times(START - DAY - HOUR).until(START))
        assertEquals("in 23 hours", times(START - DAY + MINUTE).until(START))
        assertEquals("in 10 minutes", times(START - 10 * MINUTE - 900).until(START))
        // The player's own zone.
        assertEquals("Saturday", times(0).weekday(START))
    }

    @Test fun `the question on now, for a phone that is not connected`() {
        assertEquals(1, round().questionAt(START))
        assertEquals(2, round().questionAt(START + 24_000))
        assertEquals(5, round().questionAt(START + HOUR))
    }
}

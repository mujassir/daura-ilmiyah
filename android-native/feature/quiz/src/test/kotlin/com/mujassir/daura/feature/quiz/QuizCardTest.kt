package com.mujassir.daura.feature.quiz

import com.mujassir.daura.feature.quiz.QuizCard.Between.Why
import java.time.ZoneId
import java.util.Locale
import com.mujassir.daura.core.data.json.DauraJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        assertNull(card(next(round = null, on = false), START - DAY))
    }

    @Test fun `before the round`() {
        val now = START - DAY
        assertEquals(QuizCard.Register(title, round(), true), card(next(), now))
        assertEquals(QuizCard.Register(title, round(), true), card(next(me = me(registered = false)), now))
        assertEquals(QuizCard.Registered(title, round(), false), card(next(me = me()), now))
        assertEquals(QuizCard.Registered(title, round(), true), card(next(me = me(enrolled = true)), now))
    }

    @Test fun `invited, until it is answered`() {
        val now = START - DAY
        val invited = next(me = me(registered = false, invited = true))
        assertEquals(QuizCard.Invited(title, round(), "Bilal", "bilal@example.com"), card(invited, now))
        // "Not this time" is for that quiz alone.
        assertEquals(QuizCard.Register(title, round(), true), QuizCard.of(invited, null, "", now, setOf("r1")))
        assertTrue(QuizCard.of(invited, null, "", now, setOf("r0")) is QuizCard.Invited)
        // Nobody is registered without the tap, and not after registering has closed.
        val closed = round().copy(registerClosesAt = START - HOUR)
        assertEquals(QuizCard.Register(title, closed, false), card(invited.copy(round = closed), START - 30 * MINUTE))
        assertTrue(card(invited, START - 30_000) is QuizCard.Join)
        assertNull(card(invited.copy(on = false), now))
        // A server before version 11 says nothing of it.
        assertEquals(QuizCard.Register(title, round(), true), card(DauraJson.decodeFromString<QuizNext>("""{"serverTime":1,"on":true,"round":${DauraJson.encodeToString(round())},"me":{"name":"Bilal","rounds":[]}}"""), now))
    }

    @Test fun `the prize place comes within a minute, and the server is asked just after`() {
        val due = START - DAY + MINUTE
        val waiting = next(me = me(invited = true, approvesAt = due))
        assertEquals(QuizCard.Registered(title, round(), false, approving = true), card(waiting, due - MINUTE))
        assertEquals(2_000L, QuizCard.wait(waiting, due))
        assertEquals(10_000L, QuizCard.wait(waiting, due + 2_000))
        assertEquals(15 * MINUTE, QuizCard.wait(waiting, due + 12_000))
        // Without a connection the phone knows nothing new, however late it is: the place has probably come.
        assertEquals(QuizCard.Registered(title, round(), false, approving = true), card(waiting, due + QuizCard.PATIENCE))
        assertTrue(waiting.isApproving("r1", due + HOUR))
        // A plan, not a promise: once the server was asked after it was due, its answer counts.
        val asked = waiting.copy(serverTime = due + 2_500)
        assertEquals(QuizCard.Registered(title, round(), false, approving = true), card(asked, due + 2_500))
        assertEquals(QuizCard.Registered(title, round(), false), card(asked, due + QuizCard.PATIENCE))
        assertTrue(!asked.isApproving("r1", due + HOUR))
        // Asked before it was due, and never again.
        assertTrue(waiting.copy(serverTime = due - 1).isApproving("r1", due + HOUR))
        // Only `enrolled` says that they are in, and then nothing is waited for.
        val isIn = next(me = me(enrolled = true, invited = true, approvesAt = due))
        assertEquals(QuizCard.Registered(title, round(), true), card(isIn, due))
        assertEquals(15 * MINUTE, QuizCard.wait(isIn, due))
        // Said for the next quiz only, by a server that has no list of quizzes.
        val old = next(me = QuizMe("Bilal", rounds = listOf(mine()), approvesAt = due))
        assertEquals(due, old.approval("r1"))
        assertNull(old.approval("r2"))
        assertNull(next(me = me(registered = false, invited = true).copy(approvesAt = due)).approval("r1"))
    }

    @Test fun `it changes by itself, before the server is asked again`() {
        // The state in this answer is still "open".
        assertTrue(card(next(), START - MINUTE - 1) is QuizCard.Register)
        assertEquals(QuizCard.Join(title, round(), false), card(next(), START - MINUTE))
        assertEquals(QuizCard.Join(title, round(), true), card(next(me = me()), START - 1))
        assertEquals(QuizCard.Return(title, round()), card(next(), START, joined = "r1"))
        assertEquals(QuizCard.Between(title, Why.Running, null, false), card(next(), START))
    }

    @Test fun `running, and registered for the next one`() =
        assertEquals(true, (card(next(round("running"), me(following = true), following = other), START + MINUTE) as QuizCard.Between).registered)

    @Test fun `after the round, before the server is asked again`() {
        val later = START + HOUR
        assertEquals(QuizCard.Results(title, "r1", null), card(next(round("finished")), later, joined = "r1"))
        assertEquals(QuizCard.Results(title, "r1", null), card(next(me = me()), later))
        assertEquals("neither registered nor played", QuizCard.Unplanned(title), card(next(), later))
        assertEquals(QuizCard.Unplanned(title, "r1"), card(next(round("finished")), later, joined = "r1", seen = "r1"))
    }

    @Test fun `no quiz is planned`() {
        assertEquals(QuizCard.Unplanned(title), card(next(round = null), START - DAY))
        val news = next(round = null, me = me(registered = false), last = "r0")
        assertEquals(QuizCard.Results(title, "r0", null), card(news, START - DAY))
        assertEquals(QuizCard.Unplanned(title, "r0"), card(news, START - DAY, seen = "r0"))
        assertEquals("the winners are not for everyone", QuizCard.Unplanned(title), card(next(round = null, last = "r0"), START - DAY))
        assertEquals("with the key of that round", QuizCard.Results(title, "r0", null), card(next(round = null, last = "r0"), START - DAY, joined = "r0"))
        // Results are news for seven days.
        assertTrue(card(news, START + 5 * DAY - 1) is QuizCard.Results)
        assertEquals(QuizCard.Unplanned(title, "r0"), card(news, START + 5 * DAY))
    }

    @Test fun `the last results come first until they are opened`() {
        val now = START - DAY
        val known = me(registered = false)
        assertEquals(QuizCard.Register(title, round(), true), card(next(last = "r0"), now))
        assertEquals(QuizCard.Results(title, "r0", START), card(next(last = "r0", me = known), now))
        assertEquals(QuizCard.Register(title, round(), true, "r0"), card(next(last = "r0", me = known), now, seen = "r0"))
        assertEquals("they give way to a registration", QuizCard.Registered(title, round(), false, "r0"), card(next(last = "r0", me = me()), now))
        assertEquals(QuizCard.Register(title, round(), true, "r0"), card(next(last = "r0", me = known, lastAt = now - 7 * DAY), now))
        assertTrue(card(next(last = "r0"), START - 1) is QuizCard.Join)
    }

    @Test fun `cancelled, with a new date and without`() {
        assertEquals(QuizCard.Between(title, Why.Cancelled, null, false), card(next(round("cancelled"), me()), START - HOUR))
        assertEquals(other, (card(next(round("cancelled"), following = other), START - HOUR) as QuizCard.Between).next)
    }

    @Test fun `it asks again when something changes`() {
        assertEquals(MINUTE, QuizCard.wait(next(), START - 2 * MINUTE))
        assertEquals(15 * MINUTE, QuizCard.wait(next(), START - DAY))
        assertEquals(10_000, QuizCard.wait(next(), START - 50_000))
        assertEquals(3_000, QuizCard.wait(next(), START - 3_000))
    }

    @Test fun `the round after this one keeps its distances`() {
        val target = next(me = me(following = true), following = other).target("r2")!!
        assertEquals(START + 9 * DAY - MINUTE, target.joinOpensAt)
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
        assertEquals("Friday", times(START - 2 * DAY).soon(START - 6 * HOUR))
        assertEquals("further away than its weekday tells", times(START - 9 * DAY).day(START), times(START - 9 * DAY).soon(START))
        // A quiz still to come: "Today" and "Tomorrow" by the calendar day, the date for any other day.
        assertEquals(listOf("Today", "Tomorrow", "tomorrow"), listOf(times(START - HOUR).comingDay(START), times(START - 6 * HOUR).comingDay(START), times(START - 6 * HOUR).comingDay(START, inSentence = true))) // 2 AM on Saturday there
        assertEquals(times(0).day(START), times(START - 3 * DAY).comingDay(START))
        assertEquals("never for a day that has passed", times(0).day(START), times(START + DAY).comingDay(START))
        assertEquals(listOf("Today, ${times(0).time(START)}", "today at ${times(0).time(START)}", "today"), times(START - HOUR).let { listOf(it.coming(START), it.comingShort(START), it.comingOn(START)) })
        assertEquals(listOf("on ${times(0).weekday(START)} at ${times(0).time(START)}", "on ${times(0).weekday(START)}"), times(START - 3 * DAY).let { listOf(it.comingShort(START), it.comingOn(START)) })
        // The player's own zone.
        assertEquals("Saturday", times(0).weekday(START))
        assertEquals("by the player's own calendar", listOf("Tomorrow", "Today"), listOf("Asia/Karachi", "America/Los_Angeles").map { zone -> QuizTimes(Locale.UK, false, ZoneId.of(zone)) { START - 10 * HOUR }.comingDay(START) })
    }

    @Test fun `the question on now, for a phone that is not connected`() {
        assertEquals(1, round().questionAt(START))
        assertEquals(2, round().questionAt(START + 22_000))
        assertEquals(5, round().questionAt(START + HOUR))
        // Held up by a minute: the server's word counts, and time goes on from there.
        val held = round().copy(current = QuizRound.Current(2, START + 104_000))
        assertEquals(listOf(3, 3, 4), listOf(104_000, 125_999, 126_000).map { held.questionAt(START + it) })
    }

    @Test fun `running, one can join until the last question is on`() {
        val round = round().copy(current = QuizRound.Current(0, START))
        assertEquals(QuizCard.Late(title, round, false), card(next(round), START))
        assertEquals(QuizCard.Late(title, round, true), card(next(round, me()), START + 4 * 22_000 - 1))
        assertEquals(QuizCard.Between(title, Why.Running, null, false), card(next(round), START + 4 * 22_000))
        assertEquals(QuizCard.Return(title, round), card(next(round), START, joined = "r1"))
        assertEquals(listOf("4 questions left", "1 question left", "Last question"), listOf(1, 4, 5).map { questionsLeft(it, 5) })
    }
}

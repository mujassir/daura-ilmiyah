package com.mujassir.daura.feature.quiz

import com.mujassir.daura.core.data.json.DauraJson
import com.mujassir.daura.core.data.people.Child
import com.mujassir.daura.core.data.people.FamilyRole
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Who the player is, and what the phone keeps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class QuizTest {
    private val phone = Phone()
    private val quiz = phone.quiz
    @After fun close() = phone.close()
    private fun says(next: QuizNext) { phone.answer = { json(DauraJson.encodeToString(next)) } }
    private fun fails(status: Int, code: String) { phone.answer = { json("""{"error":{"code":"$code","message":"In words."}}""", status) } }
    private fun problem(work: suspend () -> Unit) = runBlocking { runCatching { work() }.exceptionOrNull() as QuizError }

    @Test fun `registering, once more, taking it back and deleting`() = runBlocking {
        says(next())
        quiz.refresh()
        phone.answer = { json("""{"token":"t1","me":${DauraJson.encodeToString(me())}}""") }
        quiz.register("r1", " Bilal ", " bilal@example.com ", "123456")
        assertEquals("t1", quiz.now.token)
        assertTrue(quiz.now.next!!.me!!.registered)
        // Registered players are reminded, until they choose otherwise.
        assertEquals("r1", phone.reminders.round.value!!.id)

        phone.answer = { json("""{"token":"t1","me":${DauraJson.encodeToString(me(registered = false))}}""") }
        quiz.cancel("r1")
        assertEquals("Bearer t1", phone.requests.last().headers["Authorization"])
        assertEquals("""{"roundId":"r1","cancel":true}""", phone.requests.last().body!!.utf8())
        assertFalse(quiz.now.next!!.me!!.registered)
        assertNull(phone.reminders.round.value)

        phone.answer = { json("", 204) }
        quiz.delete()
        assertEquals("DELETE", phone.requests.last().method)
        assertNull(quiz.now.token)
        assertNull(quiz.now.next!!.me)
        assertEquals("", quiz.now.name)
    }

    @Test fun `it is all there after a new start`() = runBlocking {
        says(next())
        quiz.refresh()
        phone.answer = { json("""{"token":"t1","me":${DauraJson.encodeToString(me())}}""") }
        quiz.register("r1", "Bilal", "bilal@example.com", "123456")
        val again = Phone(phone.memory, phone.settings)
        again.quiz.load()
        assertEquals(quiz.now, again.quiz.now)
        again.close()
    }

    @Test fun `a token the server no longer knows is forgotten, but not while there is no connection`() = runBlocking {
        says(next())
        quiz.refresh()
        phone.answer = { json("""{"token":"t1","me":${DauraJson.encodeToString(me())}}""") }
        quiz.register("r1", "Bilal", "bilal@example.com", "123456")
        phone.answer = { json("<html>", 401) } // a Wi-Fi's own page
        assertTrue(problem { quiz.registerAgain("r1", "Bilal") }.isOffline)
        assertEquals("t1", quiz.now.token)
        says(next(on = false))
        quiz.refresh()
        assertEquals("t1", quiz.now.token)
        says(next())
        quiz.refresh()
        assertNull(quiz.now.token)
    }

    @Test fun `the server's words are shown`() {
        fails(429, "too_many")
        problem { quiz.sendCode("a@example.com") }.let { assertEquals("too_many", it.code); assertEquals("In words.", it.message) }
        phone.answer = { json("nonsense", 500) }
        assertEquals("Something went wrong. Try again.", problem { quiz.refresh() }.message)
    }

    @Test fun `results from before this phone's first quiz are no news`() = runBlocking {
        quiz.load()
        quiz.joined("r1", "k1")
        says(next(last = "r0", lastAt = START - 2 * DAY))
        quiz.refresh()
        assertEquals("r0", quiz.seenNow)
        assertTrue(QuizCard.of(quiz.now.next, "r1", quiz.seenNow, START - DAY) is QuizCard.Register)
        says(next(last = "r1"))
        quiz.refresh()
        assertTrue(QuizCard.of(quiz.now.next, "r1", quiz.seenNow, START - DAY) is QuizCard.Results)
    }

    @Test fun `results with the round's key before the player's token`() = runBlocking {
        phone.answer = { json("""{"roundId":"r1"}""") }
        quiz.load()
        quiz.joined("r1", "k1")
        assertNotNull(quiz.results("r1"))
        assertEquals("Bearer k1", phone.requests.last().headers["Authorization"])
        quiz.results("r2")
        assertNull(phone.requests.last().headers["Authorization"])
    }

    @Test fun `a key the server forgot gives way to the token`() = runBlocking {
        says(next())
        quiz.refresh()
        phone.answer = { json("""{"token":"t1","me":${DauraJson.encodeToString(me())}}""") }
        quiz.register("r1", "Bilal", "bilal@example.com", "123456")
        quiz.joined("r1", "old")
        phone.answer = { if (it.headers["Authorization"] == "Bearer t1") json("""{"roundId":"r1"}""") else json("""{"error":{"code":"unauthorized","message":"No."}}""", 401) }
        assertEquals("r1", quiz.results("r1").roundId)
        assertNull(quiz.now.key)
    }

    @Test fun `hidden from a child`() = runBlocking {
        suspend fun hidden(is_: Boolean) = withTimeout(5_000) { quiz.isHidden.first { it == is_ } }
        hidden(false)
        phone.people.setFamily(FamilyRole.OwnDevice(UUID.randomUUID()), emptySet(), null)
        hidden(true)
        phone.people.setFamily(FamilyRole.None, emptySet(), null)
        hidden(false)
        phone.people.save(Child(name = "Aisha"))
        phone.people.share()
        phone.people.open(phone.people.now.all.single())
        hidden(true)
        Unit
    }
}

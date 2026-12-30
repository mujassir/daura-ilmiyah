package com.mujassir.daura.feature.quiz

import com.mujassir.daura.core.data.json.DauraJson
import com.mujassir.daura.core.data.people.Child
import com.mujassir.daura.core.data.people.FamilyRole
import java.util.UUID
import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import kotlinx.coroutines.delay
import org.robolectric.Shadows.shadowOf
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
        assertTrue(quiz.now.next!!.me!!.of("r1") != null)
        // Registered players are reminded, until they choose otherwise.
        assertEquals("r1", phone.reminders.rounds.value.single().id)

        phone.answer = { json("""{"token":"t1","me":${DauraJson.encodeToString(me(registered = false))}}""") }
        quiz.cancel("r1")
        assertEquals("Bearer t1", phone.requests.last().headers["Authorization"])
        assertEquals("""{"roundId":"r1","cancel":true}""", phone.requests.last().body!!.utf8())
        assertFalse(quiz.now.next!!.me!!.of("r1") != null)
        assertTrue(phone.reminders.rounds.value.isEmpty())

        phone.answer = { json("", 204) }
        quiz.delete()
        assertEquals("DELETE", phone.requests.last().method)
        assertNull(quiz.now.token)
        assertNull(quiz.now.next!!.me)
        assertEquals("", quiz.now.name)
    }

    @Test fun `an invitation is confirmed without a code, or put away on this phone`() = runBlocking {
        shadowOf(phone.context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = phone.context.getSystemService(NotificationManager::class.java)
        fun told() = manager.activeNotifications.map { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString() }
        says(next())
        quiz.refresh()
        phone.answer = { json("""{"token":"t1","me":${DauraJson.encodeToString(me())}}""") }
        quiz.register("r1", "Bilal", "bilal@example.com", "123456")
        // Not on the list: told at once.
        assertEquals(listOf("You’re enrolled"), told())
        quiz.cancel("r1")
        assertEquals(emptyList<String>(), told())
        says(next(me = me(registered = false, invited = true)))
        quiz.refresh()
        assertTrue(QuizCard.of(quiz.now.next, null, "", START - DAY, quiz.declinedNow) is QuizCard.Invited)
        // Nothing is sent before the tap.
        assertEquals("GET", phone.requests.last().method)

        quiz.decline("r1")
        assertTrue(QuizCard.of(quiz.now.next, null, "", START - DAY, quiz.declinedNow) is QuizCard.Register)
        assertEquals(setOf("r1"), Phone(phone.memory, phone.settings).quiz.declinedNow)

        val due = START - DAY + MINUTE
        phone.answer = { json("""{"token":"t1","me":${DauraJson.encodeToString(me(invited = true, approvesAt = due))}}""") }
        quiz.registerAgain("r1", "Bilal")
        assertEquals("""{"roundId":"r1","name":"Bilal","device":"${quiz.now.device}","platform":"android"}""", phone.requests.last().body!!.utf8())
        assertEquals("Bearer t1", phone.requests.last().headers["Authorization"])
        assertEquals(due, quiz.now.next!!.approval("r1"))
        assertEquals(listOf(AwaitedPlace("r1", "Daura Live Quiz", START, due)), phone.reminders.awaited.value)
        // On the list: one notification, of the prize place, when the minute is over.
        assertEquals(emptyList<String>(), told())
        // Taken back: nothing of it stays.
        phone.answer = { json("""{"me":${DauraJson.encodeToString(me(registered = false, invited = true))}}""") }
        quiz.cancel("r1")
        assertTrue(phone.reminders.awaited.value.isEmpty())
        assertTrue(quiz.asksToNotify())
        assertFalse(quiz.asksToNotify())
    }

    @Test fun `with the app open, the server is asked just after the prize place is due`() = runBlocking {
        phone.real = true
        says(next().copy(serverTime = START - DAY))
        phone.people.awaitLoaded()
        quiz.onForeground()
        while (quiz.now.next == null) delay(20)
        val asked = phone.requests.size
        val due = phone.clock.now() + 500
        phone.answer = { json(if (it.method == "POST") """{"token":"t1","me":${DauraJson.encodeToString(me(invited = true, approvesAt = due))}}""" else DauraJson.encodeToString(next(me = me(enrolled = true, invited = true)).copy(serverTime = phone.clock.now()))) }
        quiz.register("r1", "Bilal", "bilal@example.com", "123456")
        assertEquals(asked + 1, phone.requests.size)
        withTimeout(8_000) { while (quiz.now.next?.me?.of("r1")?.enrolled != true) delay(50) }
        assertTrue(phone.clock.now() >= due + 2_000)
        quiz.onBackground()
    }

    @Test fun `the server hears of an enrollment with a name only, later if it must`() = runBlocking {
        val phone = Phone()
        try {
            var named = 503
            val heard = mutableListOf<String>()
            phone.answer = { request ->
                if (request.url.encodedPath != "/v1/named") json(DauraJson.encodeToString(next()))
                else { if (named == 204) heard += request.body!!.utf8(); json(if (named == 400) """{"error":{"code":"bad_name","message":"Please choose another name."}}""" else "{}", if (named == 204) 200 else named) }
            }
            phone.quiz.refresh()
            named = 400
            assertEquals("bad_name", runCatching { phone.quiz.enroll("r1", "Bad") }.exceptionOrNull().let { (it as QuizError).code })
            assertEquals(emptyMap<String, String>(), phone.quiz.now.named)
            named = 503
            phone.quiz.enroll("r1", "Bilal")
            assertEquals(listOf(mapOf("r1" to "Bilal"), mapOf("r1" to "Bilal")), listOf(phone.quiz.now.named, phone.quiz.now.unsent))
            named = 204
            phone.quiz.refresh()
            phone.quiz.refresh()
            assertEquals(listOf("""{"roundId":"r1","device":"${phone.quiz.now.device}","name":"Bilal","platform":"android"}"""), heard)
            phone.quiz.deleteNamed("r1")
            assertEquals("""{"roundId":"r1","device":"${phone.quiz.now.device}","cancel":true}""", heard.last())
            assertEquals(emptyMap<String, String>(), phone.quiz.now.unsent)
        } finally { phone.close() }
    }

    @Test fun `an enrollment with a name only is deleted here, and a confirmed email stays`() = runBlocking {
        val memory = Memory()
        val phone = Phone(memory)
        try {
            phone.answer = { request -> if (request.url.encodedPath.endsWith("/next")) json(DauraJson.encodeToString(next(following = other, me = me(registered = false).takeIf { request.headers["Authorization"] != null }))) else json("""{"token":"t1","me":${DauraJson.encodeToString(me(registered = false))}}""") }
            phone.quiz.refresh()
            phone.quiz.enroll("r1", "Bilal")
            phone.quiz.deleteNamed("r1")
            assertEquals(listOf(emptyMap<String, String>(), ""), listOf(phone.quiz.now.named, phone.quiz.now.name))
            // Also after a new start.
            assertTrue("Bilal" !in memory.kept!!)
            phone.quiz.register("r1", "Bilal", "bilal@example.com", "123456")
            phone.quiz.enroll("r1", "Bilal")
            phone.quiz.deleteNamed("r1")
            assertEquals(listOf("t1", "Bilal", emptyMap<String, String>()), listOf(phone.quiz.now.token, phone.quiz.now.name, phone.quiz.now.named))
            assertTrue(phone.requests.none { it.method == "DELETE" })
        } finally { phone.close() }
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

    private val later = round(id = "r2", startsAt = START + 7 * DAY)
    private fun answers(next: QuizNext, me: QuizMe) { phone.answer = { json(if (it.url.encodedPath == "/v1/next") DauraJson.encodeToString(next) else """{"token":"t1","me":${DauraJson.encodeToString(me)}}""") } }

    @Test fun `a registration stays with its quiz when another becomes the next one`() = runBlocking {
        answers(next(), me())
        quiz.refresh()
        quiz.register("r1", "Bilal", "bilal@example.com", "123456")
        assertEquals("r1", phone.reminders.rounds.value.single().id)
        // The quiz ended.
        says(next(later, me(registered = false), last = "r1"))
        quiz.refresh()
        assertFalse(quiz.now.next!!.target("r2")!!.registered)
        assertTrue(phone.reminders.rounds.value.isEmpty())
        assertEquals("the email stays confirmed", "t1", quiz.now.token)
        me(registered = false, more = listOf(mine("r2", later.startsAt))).let { answers(next(later, it), it) }
        quiz.registerAgain("r2", "Bilal")
        assertEquals("r2", phone.reminders.rounds.value.single().id)
    }

    @Test fun `registered for a quiz while an earlier one has become the next one`() = runBlocking {
        says(next())
        quiz.refresh()
        val earlier = round(id = "r0", startsAt = START - DAY / 2)
        answers(next(earlier, me()), me())
        quiz.register("r1", "Bilal", "bilal@example.com", "123456")
        assertTrue(quiz.now.next!!.target("r1")!!.registered)
        quiz.refresh()
        assertFalse(quiz.now.next!!.target("r0")!!.registered)
        assertEquals(START, quiz.now.next!!.alsoRegistered!!.startsAt)
        assertEquals("the later one keeps its reminders", "r1", phone.reminders.rounds.value.single().id)
    }

    /** A server of version 8 says nothing of the other quizzes. */
    @Test fun `an old server takes no other quiz away`() = runBlocking {
        fun old(registered: Boolean, enrolled: Boolean = false) = QuizMe("Bilal", "bilal@example.com", null, registered, enrolled)
        answers(next(me = old(true, true)), old(true))
        quiz.refresh()
        quiz.register("r1", "Bilal", "bilal@example.com", "123456")
        assertTrue(quiz.now.next!!.target("r1")!!.registered)
        quiz.refresh()
        assertTrue(quiz.now.next!!.target("r1")!!.chosen)
        val earlier = round(id = "r0", startsAt = START - DAY / 2)
        answers(next(earlier, old(false)), old(true))
        quiz.refresh()
        assertFalse(quiz.now.next!!.target("r0")!!.registered)
        assertEquals("r1", quiz.now.next!!.alsoRegistered!!.id)
        assertEquals(listOf("r1"), phone.reminders.rounds.value.map { it.id })
        quiz.registerAgain("r0", "Bilal")
        assertEquals(listOf("r0", "r1"), phone.reminders.rounds.value.map { it.id })
        answers(next(earlier, old(false)), old(false))
        quiz.cancel("r0")
        assertEquals(listOf("r1"), phone.reminders.rounds.value.map { it.id })
        // Cancelled by the organiser, and the player gone.
        says(next(round("cancelled"), old(true)))
        quiz.refresh()
        assertTrue(phone.reminders.rounds.value.isEmpty())
        says(next(me = old(true)))
        quiz.refresh()
        assertEquals(1, phone.reminders.rounds.value.size)
        fails(500, "down")
        problem { quiz.refresh() }
        assertEquals("no answer changes nothing", 1, phone.reminders.rounds.value.size)
        says(next())
        quiz.refresh()
        assertTrue(phone.reminders.rounds.value.isEmpty())
    }

    @Test fun `cancelled for one, and still registered for another`() = runBlocking {
        val both = me(more = listOf(mine("r5", START + 5 * DAY, enrolled = true)))
        answers(next(me = both), both)
        quiz.refresh()
        quiz.register("r1", "Bilal", "bilal@example.com", "123456")
        assertEquals(listOf("r1", "r5"), phone.reminders.rounds.value.map { it.id })
        val left = me(registered = false, more = both.rounds!!.drop(1))
        phone.answer = { json("""{"me":${DauraJson.encodeToString(left)}}""") }
        quiz.cancel("r1")
        assertFalse(quiz.now.next!!.target("r1")!!.registered)
        assertFalse("not chosen for this one either", quiz.now.next!!.target("r1")!!.chosen)
        assertEquals(listOf("r5"), phone.reminders.rounds.value.map { it.id })
    }

    @Test fun `an answer from before the registration does not carry it over to another quiz`() = runBlocking {
        says(next())
        quiz.refresh()
        for ((answered, isKept) in listOf(next(later) to false, next() to true)) {
            quiz.forget()
            says(next())
            quiz.refresh()
            var isFirst = true
            phone.answer = { request ->
                if (request.url.encodedPath != "/v1/next") json("""{"token":"t1","me":${DauraJson.encodeToString(me())}}""")
                else { if (isFirst) { isFirst = false; runBlocking { quiz.register("r1", "Bilal", "bilal@example.com", "123456") } }; json(DauraJson.encodeToString(answered)) }
            }
            quiz.refresh()
            assertEquals(isKept, quiz.now.next!!.target(answered.round!!.id)!!.registered)
            assertEquals("r1", phone.reminders.rounds.value.single().id)
        }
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

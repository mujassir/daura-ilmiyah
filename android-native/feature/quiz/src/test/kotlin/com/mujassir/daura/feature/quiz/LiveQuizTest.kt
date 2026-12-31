package com.mujassir.daura.feature.quiz

import com.mujassir.daura.core.data.json.DauraJson
import com.mujassir.daura.feature.quiz.LiveState.Stage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A round against a server that says what the test wants, over a real connection. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LiveQuizTest {
    private val phone = Phone().apply { real = true }
    private val table = Table()
    private val live = phone.live
    private var me: QuizMe? = null
    private val now get() = phone.clock.now()

    @Before fun start() {
        phone.answer = { request ->
            when {
                request.url.encodedPath.endsWith("/play") -> table.response
                request.url.encodedPath == "/v1/next" -> json(DauraJson.encodeToString(next(round("joining"), me).copy(serverTime = START - 30_000)))
                else -> json("""{"token":"t1","me":${DauraJson.encodeToString(me())}}""")
            }
        }
        runBlocking { phone.quiz.refresh(); phone.quiz.named("Omar") }
    }
    @After fun close() = phone.close()

    private fun wait(what: (LiveState) -> Boolean) = runBlocking { withTimeout(8_000) { live.state.first(what) } }
    private fun until(what: () -> Boolean) { val end = System.nanoTime() + 8_000_000_000; while (!what()) { check(System.nanoTime() < end) { "It took too long: ${table.said}" }; Thread.sleep(10) } }
    private fun welcome() = table.say("""{"type":"welcome","serverTime":$now,"startsAt":$START,"key":"k1","joined":128,"total":5,"languages":["en","ur"],"me":{"name":"Omar","registered":false,"enrolled":false}}""")
    private fun ask(index: Int = 0, mine: String? = null, closes: Long = now + 20_000, opens: Long = now) = table.say(
        """{"type":"question","serverTime":$now,"index":$index,"total":5,"text":{"en":"Q$index","ur":"","roman":""},"options":[{"id":"a","text":{"en":"A","ur":"","roman":""}},{"id":"b","text":{"en":"B","ur":"","roman":""}}],"opensAt":$opens,"closesAt":$closes,"yourChoice":${mine?.let { "\"$it\"" }}}""",
    )
    private fun shut(mine: String?, index: Int = 0, more: String = "") = table.say("""{"type":"closed","serverTime":$now,"index":$index,"yourChoice":${mine?.let { "\"$it\"" }},"until":${now + 2_000}$more}""")
    private fun enter() {
        live.enter("r1")
        until { table.said.isNotEmpty() }
        welcome()
        wait { it.stage == Stage.Waiting }
    }

    private fun ahead(index: Int, opens: Long) = table.say(
        """{"type":"next","serverTime":$now,"index":$index,"total":5,"text":{"en":"Ahead $index","ur":"","roman":""},"options":[{"id":"a","text":{"en":"A","ur":"","roman":""}},{"id":"b","text":{"en":"B","ur":"","roman":""}}],"opensAt":$opens,"closesAt":${opens + 20_000}}""",
    )

    @Test fun `the coming question stays hidden until it opens, and the server's own takes nothing away`() {
        enter()
        val opens = now + 1_000
        ahead(0, opens)
        Thread.sleep(500)
        assertEquals(Stage.Waiting, live.state.value.stage)
        assertFalse("nowhere to be found", "Ahead" in live.state.value.toString())
        val first = wait { it.stage == Stage.Question }.question!!
        assertTrue("not before its time", now >= opens)
        assertEquals("Ahead 0", first.text.en)
        live.choose(0, "a")
        until { table.said.size == 2 }
        table.say("""{"type":"accepted","index":0,"choice":"a"}""")
        wait { it.question!!.isSent }
        ask(closes = now + 9_000)
        val own = wait { it.question!!.text.en == "Q0" }.question!!
        assertEquals("a", own.choice)
        assertTrue(own.isSent)
        assertEquals(first.options.map { it.id }, own.options.map { it.id })
        assertTrue("the server's times count", own.closesAt < first.closesAt)
        // In the pause the old one stays, also while the next one is here.
        shut("a")
        ahead(1, now + 800)
        Thread.sleep(300)
        assertEquals(0, live.state.value.question!!.index)
        assertEquals("Ahead 1", wait { it.question!!.index == 1 }.question!!.text.en)
        // The old one, once more after a reconnect, does not come back.
        ask(0, "a")
        table.say("""{"type":"count","joined":131}""")
        wait { it.joined == 131 }
        assertEquals(1, live.state.value.question!!.index)
    }

    @Test fun `joining late, the first question is a later one`() {
        live.enter("r1")
        until { table.said.isNotEmpty() }
        val opens = now + 700
        table.say("""{"type":"welcome","serverTime":$now,"startsAt":${now - 40_000},"key":"k1","joined":128,"total":5,"languages":["en"],"first":2,"firstOpensAt":$opens,"me":{"name":"Omar","registered":false,"enrolled":false}}""")
        wait { it.stage == Stage.Waiting }.let { assertEquals(listOf(true, 2, opens), listOf(it.isLate, it.first, it.opensAt)) }
        // Nothing about a question from before is for this player.
        shut(null, 1)
        ahead(2, opens)
        assertEquals(2, wait { it.stage == Stage.Question }.question!!.index)
        assertTrue(now >= opens)
    }

    @Test fun `an answer the server got too early is not used up`() {
        enter()
        ahead(0, now)
        wait { it.stage == Stage.Question }
        live.choose(0, "b")
        until { table.said.size == 2 }
        table.say("""{"type":"late","index":0}""")
        table.say("""{"type":"count","joined":131}""")
        wait { it.joined == 131 }
        live.state.value.question!!.let { assertFalse(it.isLate); assertEquals("b", it.choice) }
        ask()
        until { table.said.size == 3 }
        assertEquals("""{"type":"answer","index":0,"choice":"b"}""", table.said[2])
        // Now the server has opened it, and its word is final.
        table.say("""{"type":"late","index":0}""")
        wait { it.question!!.isLate }
    }

    @Test fun `opened again when the server was held up`() {
        enter()
        val opens = now
        table.say("""{"type":"next","serverTime":$opens,"index":0,"total":5,"text":{"en":"Q0","ur":"","roman":""},"options":[{"id":"a","text":{"en":"A","ur":"","roman":""}},{"id":"b","text":{"en":"B","ur":"","roman":""}}],"opensAt":$opens,"closesAt":${opens + 600}}""")
        wait { it.stage == Stage.Question }
        live.choose(0, "a")
        until { table.said.size == 2 }
        Thread.sleep(700)
        // This phone's own timer has run out, and the server does not take the answer.
        table.say("""{"type":"late","index":0}""")
        wait { it.question!!.isLate }
        ask()
        wait { !it.question!!.isLate }.question!!.let { assertNull(it.choice); assertFalse(it.isClosed); assertTrue(it.closesAt > now) }
        live.choose(0, "b")
        until { table.said.size == 3 }
        assertEquals("""{"type":"answer","index":0,"choice":"b"}""", table.said[2])
        table.say("""{"type":"accepted","index":0,"choice":"b"}""")
        wait { it.question!!.isSent }
        // Later once more: what the server has stays.
        ask(closes = now + 40_000)
        wait { it.question!!.closesAt > now + 30_000 }.question!!.let { assertEquals("b", it.choice); assertTrue(it.isSent) }
    }

    @Test fun `held up, an answer without a reply goes out by itself`() {
        enter()
        ahead(0, now)
        wait { it.stage == Stage.Question }
        live.choose(0, "a")
        until { table.said.size == 2 }
        ask(closes = now + 30_000)
        until { table.said.size == 3 }
        assertEquals("""{"type":"answer","index":0,"choice":"a"}""", table.said[2])
        assertEquals("a", live.state.value.question!!.choice)
    }

    @Test fun `it opens on time without a connection, and not after the round was left or cancelled`() {
        enter()
        ahead(0, now + 700)
        table.say("""{"type":"count","joined":131}""")
        wait { it.joined == 131 }
        table.open.last().close(1001, null)
        wait { !it.isConnected }
        assertEquals(Stage.Question, wait { it.question != null }.stage)
        until { table.open.size == 2 && table.said.size == 2 }
        welcome()
        wait { it.isConnected }
        ahead(1, now + 700)
        table.say("""{"type":"cancelled"}""")
        wait { it.stage == Stage.Cancelled }
        Thread.sleep(1_000)
        live.state.value.let { assertEquals(Stage.Cancelled, it.stage); assertEquals(0, it.question!!.index) }
    }

    @Test fun `from the waiting room to the end`() {
        enter()
        assertTrue(table.said[0], table.said[0].contains("\"name\":\"Omar\"") && !table.said[0].contains("token"))
        assertEquals("k1", phone.quiz.now.keyOf("r1"))
        table.say("""{"type":"count","joined":130}""")
        wait { it.joined == 130 }

        ask()
        val question = wait { it.stage == Stage.Question }.question!!
        assertNull(question.choice)
        assertEquals(listOf("en", "ur"), live.state.value.languages)
        live.choose(0, "a")
        live.choose(0, "a") // the same one again is nothing new
        until { table.said.size == 2 }
        assertEquals("""{"type":"answer","index":0,"choice":"a"}""", table.said[1])
        assertFalse(live.state.value.question!!.isSent)
        table.say("""{"type":"accepted","index":0,"choice":"a"}""")
        wait { it.question!!.isSent }

        shut("a")
        wait { it.question!!.isClosed }.let { assertEquals(Stage.Question, it.stage); assertEquals("a", it.question!!.choice) }
        table.say("""{"type":"finished","roundId":"r1"}""")
        wait { it.stage == Stage.Finished }
        assertEquals(2, table.said.size)
    }

    @Test fun `an answer can be changed until the time is up, and the last tap counts`() {
        enter()
        ask(closes = now + 3_000)
        wait { it.stage == Stage.Question }
        live.choose(0, "a")
        until { table.said.size == 2 }
        live.choose(0, "b")
        until { table.said.size == 3 }
        assertEquals("""{"type":"answer","index":0,"choice":"b"}""", table.said[2])
        // The reply to the first tap does not undo the second.
        table.say("""{"type":"accepted","index":0,"choice":"a"}""")
        table.say("""{"type":"count","joined":131}""")
        wait { it.joined == 131 }
        live.state.value.question!!.let { assertEquals("b", it.choice); assertFalse(it.isSent) }
        // Nor does the question, sent again with what the server had before the change.
        ask(mine = "a", closes = live.state.value.question!!.closesAt)
        table.say("""{"type":"count","joined":132}""")
        wait { it.joined == 132 }
        live.state.value.question!!.let { assertEquals("b", it.choice); assertFalse(it.isSent) }
        table.say("""{"type":"accepted","index":0,"choice":"b"}""")
        wait { it.question!!.isSent }
        until { now >= live.state.value.question!!.closesAt }
        live.choose(0, "a")
        live.state.value.question!!.let { assertEquals("locked", "b", it.choice); assertTrue(it.isSent) }
        // The server's word is the one that counts in the end.
        shut("a")
        assertEquals("a", wait { it.question!!.isClosed }.question!!.choice)
    }

    @Test fun `it comes back with its key, and sends what was tapped meanwhile`() {
        enter()
        ask()
        wait { it.stage == Stage.Question }
        table.open.last().close(1001, null)
        wait { !it.isConnected }
        live.choose(0, "b")
        until { table.open.size == 2 && table.said.size == 2 }
        assertTrue(table.said[1], table.said[1].contains("\"key\":\"k1\"") && !table.said[1].contains("name"))
        welcome()
        ask()
        until { table.said.size == 3 }
        assertEquals("""{"type":"answer","index":0,"choice":"b"}""", table.said[2])
        assertEquals("b", live.state.value.question!!.choice)
    }

    @Test fun `without a reply the same answer goes out again, until there is one`() {
        enter()
        ask()
        wait { it.stage == Stage.Question }
        live.choose(0, "a")
        until { table.said.size == 3 }
        assertEquals(listOf("""{"type":"answer","index":0,"choice":"a"}"""), table.said.drop(1).distinct())
        assertFalse("not said before it is confirmed", live.state.value.question!!.isSent)
        table.say("""{"type":"accepted","index":0,"choice":"a"}""")
        assertEquals("a", wait { it.question!!.isSent }.question!!.choice)
        val said = table.said.size
        Thread.sleep(1_800)
        assertEquals(said, table.said.size)
    }

    @Test fun `lost right after the tap, it goes out again after the welcome and no sooner`() {
        enter()
        ask()
        wait { it.stage == Stage.Question }
        live.choose(0, "a")
        until { table.said.size == 2 }
        table.open.last().close(1001, null)
        until { table.open.size == 2 && table.said.size == 3 }
        Thread.sleep(1_800)
        assertEquals("the server does not know yet whose it is", 3, table.said.size)
        welcome()
        until { table.said.size == 4 }
        assertEquals("""{"type":"answer","index":0,"choice":"a"}""", table.said[3])
    }

    @Test fun `closed without it, and confirmed after all`() {
        enter()
        ask()
        wait { it.stage == Stage.Question }
        live.choose(0, "a")
        until { table.said.size == 2 }
        shut(null)
        wait { it.question!!.isClosed }.question!!.let { assertTrue(it.isLate); assertNull(it.choice) }
        table.say("""{"type":"accepted","index":0,"choice":"a"}""")
        wait { it.question!!.isSent }.question!!.let { assertEquals("a", it.choice); assertFalse(it.isLate); assertTrue(it.isClosed) }
        val said = table.said.size
        Thread.sleep(1_800)
        assertEquals("closed, nothing goes out any more", said, table.said.size)
    }

    @Test fun `the server knows better what was answered`() {
        enter()
        ask(mine = "b")
        val question = wait { it.stage == Stage.Question }.question!!
        assertEquals("b", question.choice)
        assertTrue(question.isSent)
        live.choose(0, "a")
        live.state.value.question!!.let { assertEquals("a", it.choice); assertFalse(it.isSent) }
    }

    @Test fun `too late`() {
        enter()
        ask()
        wait { it.stage == Stage.Question }
        live.choose(0, "a")
        table.say("""{"type":"late","index":0}""")
        wait { it.question!!.isLate }
        shut(null)
        wait { it.question!!.isClosed }.question!!.let { assertNull(it.choice); assertTrue(it.isLate) }
    }

    /** Even a server that said too much would not be heard. */
    @Test fun `right and wrong leave no trace in a round`() {
        enter()
        val ends = listOf(""","right":true,"correct":"a","points":10""", ""","right":false,"correct":"b","points":0""").mapIndexed { index, more ->
            ask(index)
            wait { it.question?.index == index }
            live.choose(index, "a")
            shut("a", index, more)
            wait { it.question!!.isClosed }.let { it.copy(question = it.question!!.copy(index = 0, text = QuizText(), options = emptyList(), opensAt = 0, closesAt = 0, pauseUntil = 0)) }
        }
        assertEquals(ends[0], ends[1])
    }

    @Test fun `in the pause of two seconds the question stays, and only the server ends it`() {
        enter()
        val closes = now + 300
        ask(closes = closes)
        wait { it.question?.index == 0 }
        Thread.sleep(400)
        shut(null)
        assertTrue(wait { it.question!!.isClosed }.question!!.let { it.choice == null && !it.isLate })
        Thread.sleep(maxOf(0, closes + 2_100 - now))
        assertEquals("later than two seconds, it still waits", 0, live.state.value.question!!.index)
        ask(1)
        assertFalse(wait { it.question?.index == 1 }.question!!.isClosed)
    }

    @Test fun `back in the pause, nothing is sent any more`() {
        enter()
        ask(closes = now + 200)
        wait { it.stage == Stage.Question }
        Thread.sleep(250)
        shut(null)
        wait { it.question!!.isClosed }
        table.open.last().close(1001, null)
        until { table.open.size == 2 && table.said.size == 2 }
        welcome()
        ask(closes = now - 100, opens = now - 300)
        shut(null)
        Thread.sleep(200)
        assertTrue(live.state.value.question!!.isClosed)
        assertEquals(2, table.said.size)
    }

    @Test fun `after the closing time no tap counts`() {
        enter()
        ask(closes = now + 60)
        wait { it.stage == Stage.Question }
        Thread.sleep(120)
        live.choose(0, "a")
        assertNull(live.state.value.question!!.choice)
    }

    @Test fun `a question sent early waits for its time`() {
        enter()
        val opens = now + 600
        ask(opens = opens)
        wait { it.stage == Stage.Question }
        assertTrue(now >= opens)
    }

    @Test fun `a registered player joins with the token`() {
        me = me()
        runBlocking { phone.quiz.register("r1", "Bilal", "bilal@example.com", "123456"); phone.quiz.refresh() }
        enter()
        assertTrue(table.said[0], table.said[0].contains("\"token\":\"t1\"") && !table.said[0].contains("name"))
    }

    @Test fun `refused, with the reason`() {
        for (code in listOf("full", "closed", "bad_name")) {
            table.said.clear()
            live.enter("r1")
            until { table.said.isNotEmpty() }
            table.say("""{"type":"error","code":"$code","message":"Why."}""")
            assertEquals(LiveState.Problem(code, "Why."), wait { it.stage == Stage.Refused }.problem)
        }
    }

    @Test fun `a key the server forgot is given up for the name`() {
        runBlocking { phone.quiz.joined("r1", "old") }
        live.enter("r1")
        until { table.said.size == 1 }
        assertTrue(table.said[0].contains("\"key\":\"old\""))
        table.say("""{"type":"error","code":"unknown_player","message":"Unknown."}""")
        until { table.said.size == 2 }
        assertTrue(table.said[1].contains("\"name\":\"Omar\""))
    }

    @Test fun `another quiz becomes the next one, and the live one goes on to its end`() {
        enter()
        ask()
        wait { it.stage == Stage.Question }
        val before = phone.answer
        phone.answer = { request -> if (request.url.encodedPath == "/v1/next") json(DauraJson.encodeToString(next(round().copy(id = "r2", startsAt = START + DAY, joinOpensAt = START + DAY - MINUTE), last = "r1").copy(serverTime = now))) else before(request) }
        runBlocking { phone.quiz.refresh() }
        assertEquals("r2", phone.quiz.now.next!!.round!!.id)
        live.choose(0, "a")
        until { table.said.size == 2 }
        table.say("""{"type":"accepted","index":0,"choice":"a"}""")
        wait { it.question!!.isSent }
        table.say("""{"type":"finished","roundId":"r1"}""")
        assertEquals("r1", wait { it.stage == Stage.Finished }.round)
        assertEquals("the key still opens its results", "k1", phone.quiz.now.keyOf("r1"))
        assertEquals("r1", (QuizCard.of(phone.quiz.now.next, "r1", "", now) as QuizCard.Results).round)
    }

    @Test fun `cancelled, and leaving`() {
        enter()
        table.say("""{"type":"cancelled"}""")
        wait { it.stage == Stage.Cancelled }
        live.leave()
        assertEquals(LiveState(), live.state.value)
        assertEquals("the way back stays open", "k1", phone.quiz.now.keyOf("r1"))
    }
}

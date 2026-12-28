package com.mujassir.daura.feature.quiz

import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.data.json.DauraJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The messages of `quiz/API.md`, as the server writes them. */
class QuizContractTest {
    @Test fun `the next round, with what this version does not know`() {
        val next = DauraJson.decodeFromString<QuizNext>(
            """{"serverTime":5,"on":true,"title":"Daura Live Quiz","rules":null,"newer":{"a":1},
            "round":{"id":"r1","startsAt":100,"joinOpensAt":40,"registerClosesAt":40,"state":"open","questions":25,"answerSeconds":20,"revealSeconds":4,"points":10,"joined":0,"extra":true},
            "following":{"id":"r2","startsAt":700},"lastResults":"r0","me":{"name":"Bilal","email":"bilal@example.com","registered":true,"enrolled":false,"followingRegistered":false}}""",
        )
        assertEquals(25 * 24_000L, next.round!!.length)
        assertNull(next.rules)
        assertTrue(next.me!!.registered)
    }

    @Test fun `without a quiz`() {
        val next = DauraJson.decodeFromString<QuizNext>("""{"serverTime":5,"on":false,"title":"","rules":null,"round":null,"following":null,"lastResults":null,"me":null}""")
        assertFalse(next.on)
        assertNull(next.round)
    }

    @Test fun `what is said in a live round`() {
        val question = LiveMessage.of("""{"type":"question","serverTime":1,"index":6,"total":25,"text":{"en":"Q","ur":"س","roman":"S"},"options":[{"id":"a","text":{"en":"One","ur":"ایک","roman":"Aik"}}],"opensAt":1,"closesAt":20001,"yourChoice":null,"points":60}""")
        assertEquals(6, (question as LiveMessage.Question).index)
        assertNull(question.yourChoice)
        assertEquals(LiveMessage.Accepted(6, "a"), LiveMessage.of("""{"type":"accepted","index":6,"choice":"a"}"""))
        assertEquals(LiveMessage.Late(6), LiveMessage.of("""{"type":"late","index":6}"""))
        val reveal = LiveMessage.of("""{"type":"reveal","serverTime":1,"index":6,"correct":"b","yourChoice":"a","right":false,"points":60,"until":5}""") as LiveMessage.Reveal
        assertEquals("b", reveal.correct)
        assertNull(reveal.lesson)
        assertEquals("24.2", (LiveMessage.of("""{"type":"reveal","serverTime":1,"index":6,"correct":"b","yourChoice":null,"right":false,"points":60,"until":5,"chapter":4,"lesson":"24.2"}""") as LiveMessage.Reveal).lesson)
        assertEquals(LiveMessage.Cancelled, LiveMessage.of("""{"type":"cancelled"}"""))
        assertEquals(LiveMessage.Finished("r1"), LiveMessage.of("""{"type":"finished","roundId":"r1"}"""))
        assertEquals("full", (LiveMessage.of("""{"type":"error","code":"full","message":"The quiz is full."}""") as LiveMessage.Error).code)
    }

    @Test fun `what it cannot read is left alone`() {
        for (text in listOf("pong", "", "[]", """{"type":"something_new"}""", """{"no":"type"}""", """{"type":"question","index":"x"}""")) assertNull(text, LiveMessage.of(text))
    }

    @Test fun `the request to register leaves out what is not there`() {
        assertEquals("""{"roundId":"r1","cancel":true}""", DauraJson.encodeToString(RegisterRequest("r1", cancel = true)))
        assertEquals("""{"type":"join","device":"d","platform":"android","key":"k"}""", DauraJson.encodeToString(JoinRequest("join", "d", "android", key = "k")))
    }

    @Test fun `each phone has its own order, and keeps it`() {
        val options = "abcd".map { QuizOption("$it", QuizText("$it")) }
        val order = options.shuffledFor("phone", "r1", 3)
        assertEquals(options.toSet(), order.toSet())
        // Whichever order the server sends them in.
        assertEquals(order, options.reversed().shuffledFor("phone", "r1", 3))
        assertNotEquals(1, (0 until 20).map { options.shuffledFor("phone", "r1", it) }.toSet().size)
        // No place is right more often than another.
        val first = (0 until 4_000).groupingBy { options.shuffledFor("phone$it", "r1", 0).first().id }.eachCount()
        assertTrue("$first", first.values.all { it in 850..1_150 })
    }

    @Test fun `English stands in for a missing translation`() {
        assertEquals("Q", QuizText("Q", " ", "")[SalahLanguage.Urdu])
        assertEquals("S", QuizText("Q", "س", "S")[SalahLanguage.Roman])
    }
}

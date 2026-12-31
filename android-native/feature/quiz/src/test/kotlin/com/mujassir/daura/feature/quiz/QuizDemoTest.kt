package com.mujassir.daura.feature.quiz

import com.mujassir.daura.feature.quiz.LiveState.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The quiz demo: three questions on the phone alone, in the times of a round. */
class QuizDemoTest {
    @Test fun `the questions`() {
        assertEquals(3, QuizDemo.items.size)
        assertEquals(15_000L, QuizDemo.ANSWER)
        for (item in QuizDemo.items) {
            assertEquals(listOf("a", "b", "c", "d"), item.options.map { it.id })
            for (text in item.options.map { it.text } + item.text) assertFalse(text.en.isBlank() || text.ur.isBlank() || text.roman.isBlank())
        }
        assertEquals(listOf("Five", "Fajr", "Three"), QuizDemo.items.map { item -> item.options.first { it.id == item.correct }.text.en })
    }

    @Test fun `a whole demo`() {
        var demo = QuizDemo.start(1_000, "device")
        assertEquals(Stage.Waiting, demo.state.stage)
        assertTrue(demo.state.isConnected)
        assertEquals(6_000L, demo.wakes)
        // Nothing is open yet.
        demo = demo.choose(0, "c", 5_999)
        assertEquals(Stage.Waiting, demo.state.stage)

        demo = demo.pass(6_000)
        assertEquals(Stage.Question, demo.state.stage)
        assertEquals(0, demo.state.question?.index)
        assertEquals(3, demo.state.question?.total)
        assertEquals(21_000L, demo.state.question?.closesAt)
        assertEquals(setOf("a", "b", "c", "d"), demo.state.question?.options?.map { it.id }?.toSet())
        // Changed: the last tap counts.
        demo = demo.choose(0, "a", 7_000).choose(0, "c", 7_001)
        assertEquals("c", demo.state.question?.choice)
        assertTrue(demo.state.question!!.isSent)
        // Answered early, the question still stays for its whole time.
        demo = demo.pass(20_999)
        assertFalse(demo.state.question!!.isClosed)
        demo = demo.pass(21_000)
        assertTrue(demo.state.question!!.isClosed)
        assertEquals(0, demo.state.question?.index)

        demo = demo.pass(23_000)
        assertEquals(1, demo.state.question?.index)
        assertNull(demo.state.question?.choice)
        // Too late, and for a question that is not on.
        demo = demo.choose(0, "a", 25_000).choose(1, "a", 38_000)
        assertNull(demo.state.question?.choice)
        assertTrue(demo.state.question!!.isClosed)

        demo = demo.pass(40_000).choose(2, "a", 40_001).pass(55_000)
        assertFalse(demo.isOver)
        demo = demo.pass(57_000)
        assertTrue(demo.isOver)
        assertNull(demo.wakes)

        val results = demo.results
        assertEquals(listOf("c", null, "a"), results.review.map { it.yourChoice })
        assertEquals(1, results.me?.right)
        assertEquals(3, results.me?.total)
        assertEquals(1, results.missed)
        assertTrue(results.winners.isEmpty())
        assertNull(results.me?.place)
    }

    @Test fun `the first question opens on a full second`() {
        assertEquals(7_000L, QuizDemo.start(1_001, "device").startsAt)
        assertEquals(6_000L, QuizDemo.start(1_000, "device").startsAt)
    }

    /** The app was away for the whole of it. */
    @Test fun `catches up`() {
        val demo = QuizDemo.start(0, "device").pass(3_600_000)
        assertTrue(demo.isOver)
        assertEquals(3, demo.results.missed)
        assertEquals(0, demo.results.me?.right)
    }
}

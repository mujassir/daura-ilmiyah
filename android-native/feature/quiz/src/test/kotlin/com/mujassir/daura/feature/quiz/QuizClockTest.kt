package com.mujassir.daura.feature.quiz

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class QuizClockTest {
    private val phone = Phone()
    private val clock = phone.clock
    @After fun close() = phone.close()
    private fun pass(time: Long) { phone.elapsed += time; phone.wall += time }

    @Test fun `it counts by the server, whatever the phone's clock says`() {
        phone.wall = START + 3 * HOUR
        clock.heard(START)
        pass(5_000)
        assertEquals(START + 5_000, clock.now())
        phone.wall -= 9 * HOUR
        clock.clockSet()
        assertEquals(START + 5_000, clock.now())
        assertEquals(phone.elapsed + 10_000, clock.elapsedAt(START + 15_000))
    }

    @Test fun `the quickest message tells the time best`() {
        clock.heard(START)
        pass(1_000)
        clock.heard(START + 1_000 - 400) // 400 ms slower on its way
        assertEquals(START + 1_000, clock.now())
        clock.heard(START + 1_000 + 80)
        assertEquals(START + 1_080, clock.now())
        // Not a slow message any more: the server's time was set.
        clock.heard(START - HOUR)
        assertEquals(START - HOUR, clock.now())
    }

    @Test fun `the way here counts, by the shortest there and back`() {
        clock.heard(START - 1_500) // 1.5 s old when it came
        clock.travelled(3_000)
        assertEquals(START, clock.now())
        clock.travelled(4_800) // one slow moment
        assertEquals(START, clock.now())
        clock.travelled(60)
        clock.heard(START - 30)
        assertEquals(START, clock.now())
        clock.forgetTrips()
        assertEquals(START - 30, clock.now())
    }

    @Test fun `after a restart it is the phone's clock with its old mistake, until that is set`() {
        phone.wall = START + 2 * MINUTE
        clock.heard(START)
        phone.boot = 2
        phone.elapsed = 9_000
        phone.wall += HOUR
        assertEquals(START + HOUR, clock.now())
        phone.wall = START + HOUR + 1_000
        clock.clockSet()
        assertEquals(START + HOUR + 1_000, clock.now())
    }
}

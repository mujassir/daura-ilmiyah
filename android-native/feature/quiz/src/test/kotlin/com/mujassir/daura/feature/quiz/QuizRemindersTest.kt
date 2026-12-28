package com.mujassir.daura.feature.quiz

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.provider.CalendarContract
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** What is planned and what shows, moment by moment. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class QuizRemindersTest {
    private val phone = Phone()
    private val reminders = phone.reminders
    private val alarms = shadowOf(phone.context.getSystemService(AlarmManager::class.java))
    private val manager = phone.context.getSystemService(NotificationManager::class.java)
    private val round = RemindedRound("r1", "Daura Live Quiz", START, START - MINUTE)
    private val all = ReminderChoices(hour = true)

    @Before fun start() {
        shadowOf(phone.context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        at(START - DAY)
    }
    @After fun close() = phone.close()

    private fun at(time: Long) { val now = phone.clock.now(); phone.elapsed += time - now; phone.wall += time - now }
    private fun go(time: Long) { at(time); runBlocking { reminders.renew() } }
    /** The alarms, in minutes from the start. */
    private val planned get() = alarms.scheduledAlarms.map { assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, it.type); (it.triggerAtMs - phone.clock.elapsedAt(START)) / MINUTE }
    private val shown: Notification? get() = manager.activeNotifications.singleOrNull()?.notification
    private val Notification.title get() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private val kept get() = reminders.rounds.value.singleOrNull()?.id
    private fun set(choices: ReminderChoices = all) = runBlocking { reminders.set(round, choices) }
    private fun follow(next: QuizNext) = runBlocking { reminders.follow(next) }

    @Test fun `one after the other`() {
        set()
        assertEquals(listOf(-60L), planned)
        assertNull(shown)
        go(START - HOUR)
        assertEquals("Daura Live Quiz starts in 1 hour", shown!!.title)
        assertEquals(listOf(-10L), planned)
        go(START - 10 * MINUTE)
        assertEquals("Daura Live Quiz starts in 10 minutes", shown!!.title)
        go(START - MINUTE)
        assertEquals("Daura Live Quiz: joining is open", shown!!.title)
        assertEquals(emptyList<Long>(), planned)
        val opens = shadowOf(shown!!.contentIntent).savedIntent
        assertEquals("daura://quiz", opens.dataString)
        assertEquals(phone.context.packageName, opens.`package`)
    }

    @Test fun `only those that were chosen, with a sound or without`() {
        set(ReminderChoices(hour = false, ten = true, joining = false, sound = false))
        go(START - 10 * MINUTE)
        assertEquals(QuizReminders.SILENT, shown!!.channelId)
        assertEquals(NotificationManager.IMPORTANCE_LOW, manager.getNotificationChannel(QuizReminders.SILENT).importance)
        assertEquals(emptyList<Long>(), planned)
        set(ReminderChoices(false, false, false))
        assertNull(kept)
        assertNull(shown)
    }

    @Test fun `a late one tells the time that is left, and nothing is said after the start`() {
        set()
        go(START - 7 * MINUTE)
        assertEquals("Daura Live Quiz starts in 7 minutes", shown!!.title)
        manager.cancelAll()
        go(START - 6 * MINUTE)
        assertNull(shown)
        go(START + 1)
        assertNull(shown)
    }

    @Test fun `set in the last minutes, those that are over are not made up for`() {
        at(START - 5 * MINUTE)
        set()
        assertNull(shown)
        assertEquals(listOf(-1L), planned)
    }

    @Test fun `they move with the round`() {
        set()
        go(START - HOUR)
        follow(next(round(startsAt = START + HOUR), me(registered = false, more = listOf(mine(startsAt = START + HOUR)))))
        assertNull(shown)
        assertEquals(START + HOUR, reminders.rounds.value.single().startsAt)
        assertEquals(listOf(0L), planned) // an hour before its new time
    }

    @Test fun `they go with the round, or when the quiz is turned off`() {
        for (gone in listOf(next(on = false), next(round("cancelled"), me(registered = false)), next(round = null, me = me(registered = false)), next(round(id = "r9"), me(registered = false)), next(round("finished"), me(registered = false)))) {
            set()
            follow(gone)
            assertNull(kept)
            assertEquals(emptyList<Long>(), planned)
        }
    }

    @Test fun `for the next round by themselves only when registered`() {
        set()
        val later = round(id = "r9", startsAt = START + 7 * DAY)
        follow(next(later, me(registered = false)))
        assertEquals(emptyList<RemindedRound>(), reminders.rounds.value)
        follow(next(later, me(registered = false, more = listOf(mine("r9", later.startsAt)))))
        assertEquals("r9", kept)
        // The last choice was none.
        runBlocking { reminders.set(reminders.rounds.value.single(), ReminderChoices(false, false, false)) }
        follow(next(me = me()))
        assertNull(kept)
    }

    @Test fun `for the two soonest quizzes, each with its own`() {
        set()
        val five = mine("r5", START + 30 * MINUTE, title = "Second")
        follow(next(me = me(more = listOf(mine("r7", START + 9 * DAY), five))))
        assertEquals(listOf("r1", "r5"), reminders.rounds.value.map { it.id })
        assertEquals(listOf(-60L), planned)
        go(START - HOUR)
        assertEquals(listOf(-30L), planned) // an hour before the second
        go(START - 30 * MINUTE)
        assertEquals(setOf("Daura Live Quiz starts in 1 hour", "Second starts in 1 hour"), manager.activeNotifications.map { it.notification.title }.toSet())
        assertEquals(listOf(-10L), planned)
        // The first one moved, and the second did not notice.
        follow(next(round(startsAt = START + 10 * MINUTE), me(registered = false, more = listOf(mine("r1", START + 10 * MINUTE), five))))
        assertEquals("Second starts in 1 hour", shown!!.title)
        assertEquals(listOf(0L), planned)
        // It was cancelled, and is not there any more.
        follow(next(round(id = "r5", startsAt = five.startsAt), me(registered = false, more = listOf(five))))
        assertEquals("r5", kept)
        assertEquals(listOf(20L), planned)
    }

    @Test fun `registered for the 20th, one planned for the 10th, and the phone restarted`() {
        set()
        follow(next(round(id = "b", startsAt = START - 10 * DAY), me()))
        phone.boot = 2
        val again = Phone(settings = phone.settings).also { it.boot = 2; it.elapsed = 5_000; it.wall = START - 9 * DAY }
        alarms.scheduledAlarms.clear()
        runBlocking { again.reminders.renew() }
        assertEquals("r1", again.reminders.rounds.value.single().id)
        assertEquals(5_000 + 9 * DAY - HOUR, alarms.scheduledAlarms.single().triggerAtMs)
        again.close()
    }

    @Test fun `an earlier quiz planned later changes nothing for the later one`() {
        set()
        follow(next(round(id = "r0", startsAt = START - 5 * HOUR), me()))
        assertEquals("r1", kept)
        assertEquals(listOf(-60L), planned)
        // The same for somebody who only asked to be reminded.
        runBlocking { reminders.clear(); reminders.set(round.copy(isAsked = true), all) }
        follow(next(round(id = "r0", startsAt = START - 5 * HOUR)))
        assertEquals("r1", kept)
        follow(next(round(startsAt = START + HOUR)))
        assertEquals(START + HOUR, reminders.rounds.value.single().startsAt)
        for (gone in listOf(next(round = null), next(round(id = "r9", startsAt = START + 7 * DAY)), next(round("cancelled")), next(on = false))) {
            runBlocking { reminders.set(round.copy(isAsked = true), all) }
            follow(gone)
            assertNull(kept)
        }
    }

    @Test fun `after a restart, a new time and a new start of the app`() {
        set()
        alarms.scheduledAlarms.clear()
        phone.boot = 2
        phone.elapsed = 5_000
        phone.wall = START - 2 * HOUR
        val again = Phone(settings = phone.settings).also { it.boot = 2; it.elapsed = 5_000; it.wall = START - 2 * HOUR }
        runBlocking { again.reminders.renew() }
        assertEquals(1, alarms.scheduledAlarms.size)
        assertEquals(5_000 + HOUR, alarms.scheduledAlarms.single().triggerAtMs)
        // The phone's clock was an hour behind.
        again.wall += HOUR - 5 * MINUTE
        again.clock.clockSet()
        runBlocking { again.reminders.renew() }
        assertEquals(5_000 + 5 * MINUTE, alarms.scheduledAlarms.single().triggerAtMs)
        again.close()
    }

    /** Android may keep such an alarm for three quarters of the time until it, at most an hour. */
    @Test fun `without the right to exact alarms they still come in time`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        assertFalse(reminders.exact)
        for (kept in listOf(0.0, 0.4, 0.75)) {
            at(START - DAY)
            runBlocking { reminders.clear() }
            set()
            val shownAt = mutableListOf<Long>()
            var wakes = 0
            while (alarms.scheduledAlarms.isNotEmpty()) {
                val until = alarms.scheduledAlarms.single().triggerAtMs - phone.elapsed
                alarms.scheduledAlarms.clear()
                manager.cancelAll()
                go(phone.clock.now() + until + minOf((until * kept).toLong(), HOUR))
                if (shown != null) shownAt += START - phone.clock.now()
                check(++wakes < 60)
            }
            assertEquals("$kept: $shownAt", 3, shownAt.size)
            for ((moment, at) in listOf(HOUR, 10 * MINUTE, MINUTE).zip(shownAt)) assertTrue("$kept: $at before the start", at in moment - 1_000..moment + QuizReminders.EARLY)
        }
    }

    @Test fun `without notifications nothing shows`() {
        shadowOf(phone.context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        set()
        go(START - HOUR)
        assertNull(shown)
        assertFalse(reminders.allowed)
    }

    @Test fun `the event for the calendar`() {
        val event = calendarEvent(round, 11, "8:59 PM")
        assertEquals(Intent.ACTION_INSERT, event.action)
        assertEquals(START, event.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0))
        assertEquals(START + 11 * MINUTE, event.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, 0))
        assertTrue(event.getStringExtra(CalendarContract.Events.DESCRIPTION)!!.endsWith("daura://quiz"))
    }
}

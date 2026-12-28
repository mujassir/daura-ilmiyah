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
        assertNull(reminders.round.value)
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
        follow(next(round(startsAt = START + HOUR)))
        assertNull(shown)
        assertEquals(START + HOUR, reminders.round.value!!.startsAt)
        assertEquals(listOf(0L), planned) // an hour before its new time
    }

    @Test fun `they go with the round, or when the quiz is turned off`() {
        for (gone in listOf(next(on = false), next(round("cancelled"), me()), next(round = null, me = me()), next(round(id = "r9"), me(registered = false)), next(round("finished"), me()))) {
            set()
            follow(gone)
            assertNull(reminders.round.value)
            assertEquals(emptyList<Long>(), planned)
        }
    }

    @Test fun `for the next round by themselves only when registered`() {
        set()
        follow(next(round(id = "r9", startsAt = START + 7 * DAY), me()))
        assertEquals("r9", reminders.round.value!!.id)
        // The last choice was none.
        runBlocking { reminders.set(reminders.round.value!!, ReminderChoices(false, false, false)) }
        follow(next(me = me()))
        assertNull(reminders.round.value)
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
